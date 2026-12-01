package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

object QuestionRequestNotifications {
    private const val REQUEST_CHANNEL = "ai_reply_requests"
    private const val CHAT_CHANNEL = "ai_reply_chat_input"
    private const val CHAT_NOTIFICATION_ID = 71001
    private val sequence = AtomicInteger((System.currentTimeMillis() % 1_000_000_000L).toInt())

    fun hideChatLauncher(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(CHAT_NOTIFICATION_ID)
        } catch (_: Exception) { }
    }

    /** Persistent entry point: type any question directly from the notification shade. */
    fun showChatLauncher(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled() || !SecureApiKeyStore.hasKey(context)) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHAT_CHANNEL,
                    "Tanya AI dari Notifikasi",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Kolom untuk mengetik pertanyaan AI langsung dari notifikasi"
                    setShowBadge(false)
                }
            )
            if (manager.getNotificationChannel(CHAT_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                AppPrefs.setLastStatus(context, "Kanal Tanya AI dibisukan. Aktifkan kanal ini di pengaturan notifikasi AI Reply.")
                return false
            }
        }

        val inputIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_SENDER, "Pertanyaan kamu")
            .putExtra(AskAnswerReceiver.EXTRA_QUESTION, "")
        val pending = PendingIntent.getBroadcast(
            context,
            CHAT_NOTIFICATION_ID,
            inputIntent,
            mutableRemoteInputFlags()
        )
        val remoteInput = RemoteInput.Builder(AskAnswerReceiver.EXTRA_TYPED_QUESTION)
            .setLabel("Ketik pertanyaan, lalu kirim…")
            .setAllowFreeFormInput(true)
            .build()
        val action = Notification.Action.Builder(
            R.drawable.ic_stat_ai,
            "TANYA AI",
            pending
        ).addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val notification = Notification.Builder(context, CHAT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("AI Reply siap")
            .setContentText("Tekan TANYA AI untuk mengetik pertanyaan tanpa membuka aplikasi")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(action)
            .build()

        return try {
            manager.notify(CHAT_NOTIFICATION_ID, notification)
            true
        } catch (e: Exception) {
            AppPrefs.setLastStatus(context, "Tidak bisa menampilkan kolom Tanya AI: ${e.message ?: "izin notifikasi"}")
            false
        }
    }

    /** Incoming message notification: answer its text or type a different question inline. */
    fun show(
        context: Context,
        sender: String,
        question: String,
        replyAction: Notification.Action?,
        messageFingerprint: String
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) {
            AppPrefs.setLastStatus(context, "Notifikasi AI Reply diblokir di pengaturan Android")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    REQUEST_CHANNEL,
                    "Permintaan Jawaban AI",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Permintaan menjawab pesan atau mengetik pertanyaan langsung"
                }
            )
            if (manager.getNotificationChannel(REQUEST_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                AppPrefs.setLastStatus(context, "Kanal Permintaan Jawaban AI dibisukan. Aktifkan di pengaturan notifikasi AI Reply.")
                return false
            }
        }

        val id = nextId()
        val openPending = PendingIntent.getActivity(
            context,
            id + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val manualIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_SENDER, sender)
            .putExtra(AskAnswerReceiver.EXTRA_QUESTION, "")
            .putExtra(AskAnswerReceiver.EXTRA_REPLY_ACTION, replyAction)
            .putExtra(AskAnswerReceiver.EXTRA_REQUEST_NOTIFICATION_ID, id)
            .putExtra(AskAnswerReceiver.EXTRA_REQUEST_FINGERPRINT, messageFingerprint)
        val manualPending = PendingIntent.getBroadcast(
            context,
            id + 10_000,
            manualIntent,
            mutableRemoteInputFlags()
        )
        val manualInput = RemoteInput.Builder(AskAnswerReceiver.EXTRA_TYPED_QUESTION)
            .setLabel("Tulis pertanyaan untuk AI…")
            .setAllowFreeFormInput(true)
            .build()
        val manualAction = Notification.Action.Builder(
            R.drawable.ic_stat_ai,
            "TANYA AI",
            manualPending
        ).addRemoteInput(manualInput)
            .setAllowGeneratedReplies(true)
            .build()

        val answerIntent = Intent(context, AskAnswerReceiver::class.java)
            .putExtra(AskAnswerReceiver.EXTRA_SENDER, sender)
            .putExtra(AskAnswerReceiver.EXTRA_QUESTION, question)
            .putExtra(AskAnswerReceiver.EXTRA_REPLY_ACTION, replyAction)
            .putExtra(AskAnswerReceiver.EXTRA_REQUEST_NOTIFICATION_ID, id)
            .putExtra(AskAnswerReceiver.EXTRA_REQUEST_FINGERPRINT, messageFingerprint)
        val answerPending = PendingIntent.getBroadcast(
            context,
            id,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, REQUEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("PESAN BARU · ${sender.take(40)}")
            .setContentText(question.take(180))
            .setStyle(Notification.BigTextStyle().bigText(question))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openPending)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .addAction(manualAction)
            .addAction(
                Notification.Action.Builder(
                    R.drawable.ic_stat_ai,
                    "TANYA JAWABAN",
                    answerPending
                ).build()
            )
            .build()

        return try {
            manager.notify(id, notification)
            true
        } catch (e: Exception) {
            AppPrefs.setLastStatus(context, "Gagal membuat notifikasi pertanyaan: ${e.message ?: "kesalahan sistem"}")
            false
        }
    }

    private fun mutableRemoteInputFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)

    private fun nextId(): Int {
        val id = sequence.incrementAndGet()
        return if (id > 0) id else sequence.updateAndGet { 5000 }
    }
}

class AskAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sender = intent.getStringExtra(EXTRA_SENDER).orEmpty().ifBlank { "Pertanyaan kamu" }
        val typedQuestion = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(EXTRA_TYPED_QUESTION)
            ?.toString()
            ?.trim()
            .orEmpty()
        val question = typedQuestion.ifBlank {
            intent.getStringExtra(EXTRA_QUESTION).orEmpty().trim()
        }
        @Suppress("DEPRECATION")
        val replyAction = intent.getParcelableExtra<Notification.Action>(EXTRA_REPLY_ACTION)

        if (question.isBlank()) {
            AppPrefs.setLastStatus(context, "Pertanyaan kosong. Tekan TANYA AI lalu ketik pertanyaan.")
            return
        }
        if (question.length > 2500) {
            AppPrefs.setLastStatus(context, "Pertanyaan terlalu panjang. Maksimal 2.500 karakter.")
            return
        }
        if (MessageRules.isSensitiveMessage(question)) {
            AppPrefs.setLastStatus(context, "Pertanyaan tidak dikirim karena terdeteksi mengandung OTP, password, atau PIN.")
            return
        }

        val pendingResult = goAsync()
        executor.execute {
            try {
                AppPrefs.setLastStatus(context, "Sedang menjawab: ${question.take(70)}")
                val apiKey = SecureApiKeyStore.load(context)
                if (apiKey.isNullOrBlank()) {
                    AppPrefs.setLastStatus(context, "API key OpenRouter belum disimpan")
                    return@execute
                }

                AnswerNotifications.showProcessing(context, question)
                val answer = OpenRouterClient.answer(
                    apiKey = apiKey,
                    model = AppPrefs.getModel(context),
                    mode = AppPrefs.getMode(context),
                    question = question
                )
                val shown = AnswerNotifications.show(context, sender, answer, replyAction)
                if (shown) {
                    val fingerprint = intent.getStringExtra(EXTRA_REQUEST_FINGERPRINT).orEmpty()
                    AppPrefs.markNotificationHandled(context, fingerprint)
                    val requestNotificationId =
                        intent.getIntExtra(EXTRA_REQUEST_NOTIFICATION_ID, 0)
                    NotificationCleanup.schedule(context, requestNotificationId)
                }
                AppPrefs.setLastStatus(
                    context,
                    if (shown) "Jawaban siap dan bisa disalin dari notifikasi AI Reply."
                    else "Jawaban selesai, tetapi notifikasi tidak tampil. Periksa izin dan kanal Jawaban AI."
                )
            } catch (e: Exception) {
                val reason = e.message?.take(120).orEmpty().ifBlank { "periksa koneksi dan API key" }
                AppPrefs.setLastStatus(context, "Gagal meminta jawaban: $reason")
            } finally {
                AnswerNotifications.clearProcessing(context)
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_SENDER = "request_sender"
        const val EXTRA_QUESTION = "request_question"
        const val EXTRA_REPLY_ACTION = "request_reply_action"
        const val EXTRA_TYPED_QUESTION = "typed_question"
        const val EXTRA_REQUEST_NOTIFICATION_ID = "request_notification_id"
        const val EXTRA_REQUEST_FINGERPRINT = "request_notification_fingerprint"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
