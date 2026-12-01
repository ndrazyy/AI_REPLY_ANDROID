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
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicInteger
import android.widget.Toast

object AnswerNotifications {
    private const val CHANNEL_ID = "ai_reply_answers"

    fun show(
        context: Context,
        sender: String,
        answer: String,
        replyAction: Notification.Action? = null
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) {
            AppPrefs.setLastStatus(context, "Notifikasi AI Reply diblokir di pengaturan aplikasi")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jawaban AI",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Jawaban singkat dari AI Reply untuk pertanyaan di notifikasi"
            }
            manager.createNotificationChannel(channel)
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
                AppPrefs.setLastStatus(context, "Kanal Jawaban AI dibisukan. Aktifkan kanal ini di pengaturan notifikasi AI Reply")
                return false
            }
        }

        val openIntent = Intent(context, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            context,
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val copyIntent = Intent(context, CopyAnswerReceiver::class.java)
            .putExtra(CopyAnswerReceiver.EXTRA_ANSWER, answer)
        val copyPending = PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt() + 1,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("Jawaban AI · ${sender.take(45)}")
            .setContentText(answer)
            .setStyle(Notification.BigTextStyle().bigText(answer))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(R.drawable.ic_stat_ai, "SALIN", copyPending).build())

        // Tombol hanya muncul jika notifikasi asal menyediakan RemoteInput.
        val replyId = replyAction?.let { QuickReplyStore.register(it, answer) }
        if (replyId != null) {
            val sendIntent = Intent(context, SendQuickReplyReceiver::class.java)
                .putExtra(SendQuickReplyReceiver.EXTRA_ID, replyId)

            val sendPending = PendingIntent.getBroadcast(
                context,
                replyId,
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

        val notification = builder.build()

        return try {
            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            true
        } catch (_: SecurityException) {
            AppPrefs.setLastStatus(context, "Jawaban siap, tetapi izin notifikasi aplikasi belum diberikan")
            false
        }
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


/** Menyimpan aksi balas cepat sementara di memori aplikasi. */
private object QuickReplyStore {
    private data class Entry(
        val action: Notification.Action,
        val answer: String,
        val created: Long
    )

    private val lock = Any()
    private val sequence = AtomicInteger(2000)
    private val entries = LinkedHashMap<Int, Entry>()

    fun register(action: Notification.Action, answer: String): Int {
        val id = sequence.incrementAndGet()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            entries.entries.removeAll {
                now - it.value.created > 15 * 60 * 1000L
            }
            while (entries.size >= 40) {
                val first = entries.keys.firstOrNull() ?: break
                entries.remove(first)
            }
            entries[id] = Entry(action, answer, now)
        }
        return id
    }

    fun send(context: Context, id: Int): Boolean {
        val entry = synchronized(lock) { entries.remove(id) } ?: return false
        return try {
            val inputs = entry.action.remoteInputs ?: return false
            val input = inputs.firstOrNull {
                it.allowFreeFormInput && it.resultKey.isNotBlank()
            } ?: return false
            val actionIntent = entry.action.actionIntent ?: return false

            val fillIn = Intent()
            val results = Bundle().apply {
                putCharSequence(input.resultKey, entry.answer)
            }
            RemoteInput.addResultsToIntent(inputs, fillIn, results)
            actionIntent.send(context, 0, fillIn)
            true
        } catch (_: Exception) {
            false
        }
    }
}

class SendQuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val success = QuickReplyStore.send(context, id)
        Toast.makeText(
            context,
            if (success) "Jawaban dikirim ke aplikasi chat"
            else "Gagal mengirim. Aksi balas cepat tidak tersedia atau kedaluwarsa.",
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        const val EXTRA_ID = "quick_reply_id"
    }
}
