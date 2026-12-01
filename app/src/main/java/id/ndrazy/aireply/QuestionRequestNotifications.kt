package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

object QuestionRequestNotifications {
    private const val CHANNEL = "ai_reply_requests"
    private const val EXTRA_SENDER = "request_sender"
    private const val EXTRA_QUESTION = "request_question"
    private const val EXTRA_REPLY_ACTION = "request_reply_action"
    private val sequence = AtomicInteger((System.currentTimeMillis() % 1_000_000_000L).toInt())

    fun show(
        context: Context,
        sender: String,
        question: String,
        replyAction: Notification.Action?
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager

        if (!manager.areNotificationsEnabled()) {
            AppPrefs.setLastStatus(context, "Notifikasi AI Reply diblokir di pengaturan Android")
            return false
        }

        manager.createNotificationChannelIfNeeded()
        if (Build.VERSION.SDK_INT >= 26 &&
            manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            AppPrefs.setLastStatus(context, "Kanal Permintaan Jawaban AI dibisukan. Aktifkan di pengaturan notifikasi AI Reply.")
            return false
        }

        val id = nextId()
        val askIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_ID, id)
            .putExtra(EXTRA_SENDER, sender)
            .putExtra(EXTRA_QUESTION, question)
            .putExtra(EXTRA_REPLY_ACTION, replyAction)

        val askPending = PendingIntent.getBroadcast(
            context,
            id,
            askIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openPending = PendingIntent.getActivity(
            context,
            id + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("PERTANYAAN BARU · ${sender.take(45)}")
            .setContentText(question.take(180))
            .setStyle(Notification.BigTextStyle().bigText(question))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .addAction(
                Notification.Action.Builder(
                    R.drawable.ic_stat_ai,
                    "TANYA JAWABAN",
                    askPending
                ).build()
            )
            .build()

        return try {
            manager.notify(id, notification)
            true
        } catch (e: SecurityException) {
            AppPrefs.setLastStatus(context, "Android menolak notifikasi permintaan jawaban: ${e.message ?: "izin notifikasi"}")
            false
        } catch (e: Exception) {
            AppPrefs.setLastStatus(context, "Gagal membuat notifikasi permintaan: ${e.message ?: "kesalahan sistem"}")
            false
        }
    }

    private fun NotificationManager.createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= 26) {
            createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    "Permintaan Jawaban AI",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Tombol untuk meminta AI menjawab pesan masuk"
                }
            )
        }
    }

    private fun nextId(): Int {
        val id = sequence.incrementAndGet()
        return if (id > 0) id else sequence.updateAndGet { 5000 }
    }
}

class AskAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sender = intent.getStringExtra(EXTRA_SENDER).orEmpty()
        val question = intent.getStringExtra(EXTRA_QUESTION).orEmpty()
        @Suppress("DEPRECATION")
        val replyAction = intent.getParcelableExtra<Notification.Action>(EXTRA_REPLY_ACTION)

        if (question.isBlank()) {
            AppPrefs.setLastStatus(context, "Teks pertanyaan tidak tersedia. Kirim pesan baru lalu coba lagi.")
            return
        }

        val pendingResult = goAsync()
        executor.execute {
            try {
                AppPrefs.setLastStatus(context, "Sedang meminta jawaban AI untuk $sender")

                val apiKey = SecureApiKeyStore.load(context)
                if (apiKey.isNullOrBlank()) {
                    AppPrefs.setLastStatus(context, "API key OpenRouter belum disimpan")
                    return@execute
                }

                val answer = OpenRouterClient.answer(
                    apiKey = apiKey,
                    model = AppPrefs.getModel(context),
                    mode = AppPrefs.getMode(context),
                    question = question
                )

                val shown = AnswerNotifications.show(context, sender, answer, replyAction)
                AppPrefs.setLastStatus(
                    context,
                    if (shown) {
                        if (replyAction != null) "Jawaban siap. Periksa notifikasi Jawaban AI dan tekan KIRIM KE CHAT."
                        else "Jawaban siap. Pesan asal tidak menyediakan Quick Reply; gunakan SALIN."
                    } else "Jawaban dibuat, tetapi notifikasi jawaban tidak dapat ditampilkan. Periksa izin dan kanal notifikasi."
                )
            } catch (e: Exception) {
                val reason = e.message?.take(120).orEmpty().ifBlank { "periksa koneksi dan API key" }
                AppPrefs.setLastStatus(context, "Gagal meminta jawaban: $reason")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_ID = "question_request_id"
        private const val EXTRA_SENDER = "request_sender"
        private const val EXTRA_QUESTION = "request_question"
        private const val EXTRA_REPLY_ACTION = "request_reply_action"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
