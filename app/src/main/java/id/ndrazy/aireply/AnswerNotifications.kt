package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import java.util.concurrent.atomic.AtomicInteger

object AnswerNotifications {
    private const val CHANNEL_ID = "ai_reply_answers"
    private val sequence = AtomicInteger((System.currentTimeMillis() % 1_000_000_000L).toInt())

    private const val PROCESSING_NOTIFICATION_ID = 71002

    fun showProcessing(context: Context, question: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Jawaban AI",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "Jawaban dan status pemrosesan AI Reply" }
            )
        }
        val notice = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("AI Reply sedang berpikir…")
            .setContentText(question.take(100))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try { manager.notify(PROCESSING_NOTIFICATION_ID, notice) } catch (_: Exception) { }
    }

    fun clearProcessing(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(PROCESSING_NOTIFICATION_ID)
        } catch (_: Exception) { }
    }

    fun show(
        context: Context,
        sender: String,
        answer: String,
        replyAction: Notification.Action? = null
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) {
            AppPrefs.setLastStatus(context, "Notifikasi AI Reply diblokir di pengaturan Android")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Jawaban AI",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Jawaban AI, tombol salin, dan kolom pertanyaan lanjutan"
                }
            )
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
                AppPrefs.setLastStatus(context, "Kanal Jawaban AI dibisukan. Aktifkan di pengaturan notifikasi AI Reply.")
                return false
            }
        }

        val id = nextId()
        val openPending = PendingIntent.getActivity(
            context,
            id + 100_000_000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val copyIntent = Intent(context, CopyAnswerReceiver::class.java)
            .putExtra(CopyAnswerReceiver.EXTRA_ANSWER, answer)
        val copyPending = PendingIntent.getBroadcast(
            context,
            id,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("Jawaban AI · ${sender.take(40)}")
            .setContentText(answer.take(180))
            .setStyle(Notification.BigTextStyle().bigText(answer))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openPending)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .addAction(
                Notification.Action.Builder(R.drawable.ic_stat_ai, "SALIN", copyPending).build()
            )

        // Keep asking without opening the app. This is a real Android inline text field.
        val followUpIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_SENDER, sender)
            .putExtra(AskAnswerReceiver.EXTRA_QUESTION, "")
            .putExtra(AskAnswerReceiver.EXTRA_REPLY_ACTION, replyAction)
        val followUpPending = PendingIntent.getBroadcast(
            context,
            id + 300_000_000,
            followUpIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        )
        val followUpInput = RemoteInput.Builder(AskAnswerReceiver.EXTRA_TYPED_QUESTION)
            .setLabel("Ketik pertanyaan berikutnya…")
            .setAllowFreeFormInput(true)
            .build()
        builder.addAction(
            Notification.Action.Builder(
                R.drawable.ic_stat_ai,
                "TANYA LAGI",
                followUpPending
            ).addRemoteInput(followUpInput)
                .setAllowGeneratedReplies(true)
                .build()
        )

        val remoteInputs = replyAction?.remoteInputs
        val canQuickReply = replyAction?.actionIntent != null &&
            !remoteInputs.isNullOrEmpty() &&
            remoteInputs.any { it.allowFreeFormInput && it.resultKey.isNotBlank() }

        if (canQuickReply) {
            val sendIntent = Intent(context, SendQuickReplyReceiver::class.java)
                .putExtra(SendQuickReplyReceiver.EXTRA_ANSWER, answer)
                .putExtra(SendQuickReplyReceiver.EXTRA_ACTION, replyAction)
            val sendPending = PendingIntent.getBroadcast(
                context,
                id + 200_000_000,
                sendIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                Notification.Action.Builder(
                    R.drawable.ic_stat_ai,
                    "KIRIM KE CHAT",
                    sendPending
                ).build()
            )
        }

        return try {
            manager.notify(id, builder.build())
            true
        } catch (e: Exception) {
            AppPrefs.setLastStatus(context, "Gagal menampilkan jawaban: ${e.message ?: "kesalahan sistem"}")
            false
        }
    }

    private fun nextId(): Int {
        val id = sequence.incrementAndGet()
        return if (id > 0) id else sequence.updateAndGet { 6000 }
    }
}

class CopyAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val answer = intent.getStringExtra(EXTRA_ANSWER).orEmpty()
        if (answer.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Jawaban AI", answer))
        Toast.makeText(context, "Jawaban disalin", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_ANSWER = "answer"
    }
}

class SendQuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val answer = intent.getStringExtra(EXTRA_ANSWER).orEmpty()
        @Suppress("DEPRECATION")
        val action = intent.getParcelableExtra<Notification.Action>(EXTRA_ACTION)
        val success = send(context, action, answer)
        Toast.makeText(
            context,
            if (success) "Jawaban dikirim ke aplikasi chat"
            else "Gagal mengirim. Aksi Quick Reply mungkin kedaluwarsa atau tidak didukung aplikasi sumber.",
            Toast.LENGTH_LONG
        ).show()
        AppPrefs.setLastStatus(
            context,
            if (success) "Jawaban berhasil dikirim ke aplikasi chat"
            else "Gagal mengirim jawaban: Quick Reply tidak tersedia atau sudah kedaluwarsa"
        )
    }

    private fun send(context: Context, action: Notification.Action?, answer: String): Boolean {
        if (answer.isBlank() || action?.actionIntent == null) return false
        return try {
            val inputs = action.remoteInputs ?: return false
            val input = inputs.firstOrNull { it.allowFreeFormInput && it.resultKey.isNotBlank() }
                ?: return false
            val fillIn = Intent()
            val results = Bundle().apply { putCharSequence(input.resultKey, answer) }
            RemoteInput.addResultsToIntent(inputs, fillIn, results)
            action.actionIntent.send(context, 0, fillIn)
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val EXTRA_ANSWER = "quick_reply_answer"
        const val EXTRA_ACTION = "quick_reply_action"
    }
}
