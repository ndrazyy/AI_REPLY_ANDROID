package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.LinkedHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

private data class QuestionRequest(
    val sender: String,
    val question: String,
    val replyAction: Notification.Action?
)

private object QuestionRequestStore {
    private val lock = Any()
    private val ids = AtomicInteger(4000)
    private val requests = LinkedHashMap<Int, QuestionRequest>()

    fun add(sender: String, question: String, action: Notification.Action?): Int {
        val id = ids.incrementAndGet()
        synchronized(lock) {
            while (requests.size >= 40) {
                requests.remove(requests.keys.first())
            }
            requests[id] = QuestionRequest(sender, question, action)
        }
        return id
    }

    fun take(id: Int): QuestionRequest? =
        synchronized(lock) { requests.remove(id) }
}

object QuestionRequestNotifications {
    private const val CHANNEL = "ai_reply_requests"

    fun show(
        context: Context,
        sender: String,
        question: String,
        replyAction: Notification.Action?
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager

        if (!manager.areNotificationsEnabled()) return false

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    "Permintaan Jawaban AI",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Tombol untuk meminta AI menjawab pesan masuk"
                }
            )
        }

        val id = QuestionRequestStore.add(sender, question, replyAction)

        val askIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_ID, id)

        val askPending = PendingIntent.getBroadcast(
            context,
            id,
            askIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openPending = PendingIntent.getActivity(
            context,
            id + 50000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("PERTANYAAN BARU · $sender")
            .setContentText(question.take(180))
            .setStyle(Notification.BigTextStyle().bigText(question))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(Notification.PRIORITY_HIGH)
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
        } catch (_: SecurityException) {
            false
        }
    }
}

class AskAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val request = QuestionRequestStore.take(id) ?: run {
            AppPrefs.setLastStatus(
                context,
                "Permintaan kedaluwarsa. Tunggu pesan baru dan coba lagi."
            )
            return
        }

        val pendingResult = goAsync()

        executor.execute {
            try {
                AppPrefs.setLastStatus(
                    context,
                    "Sedang meminta jawaban AI untuk ${request.sender}"
                )

                val apiKey = SecureApiKeyStore.load(context)
                if (apiKey.isNullOrBlank()) {
                    AppPrefs.setLastStatus(context, "API key OpenRouter belum disimpan")
                    return@execute
                }

                val answer = OpenRouterClient.answer(
                    apiKey = apiKey,
                    model = AppPrefs.getModel(context),
                    mode = AppPrefs.getMode(context),
                    question = request.question
                )

                val shown = AnswerNotifications.show(
                    context,
                    request.sender,
                    answer,
                    request.replyAction
                )

                AppPrefs.setLastStatus(
                    context,
                    if (shown) "Jawaban AI tersedia di notifikasi"
                    else "Jawaban dibuat tetapi notifikasi tidak dapat ditampilkan"
                )
            } catch (e: Exception) {
                val reason = e.message?.take(120)
                    .orEmpty().ifBlank { "periksa koneksi dan API key" }
                AppPrefs.setLastStatus(context, "Gagal meminta jawaban: $reason")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_ID = "question_request_id"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
