package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs user-triggered AI requests in a foreground service so a long network request
 * is not tied to the short lifetime of a BroadcastReceiver/goAsync callback.
 */
class AiRequestService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val pendingJobs = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sender = intent?.getStringExtra(EXTRA_SENDER).orEmpty().ifBlank { "NDRAZY AI" }
        val question = intent?.getStringExtra(EXTRA_QUESTION).orEmpty().trim()
        @Suppress("DEPRECATION")
        val replyAction = intent?.getParcelableExtra<Notification.Action>(EXTRA_REPLY_ACTION)

        if (question.isBlank()) {
            AppPrefs.setLastStatus(this, "Permintaan kosong. Tidak ada teks yang dikirim ke AI.")
            if (pendingJobs.get() == 0) stopSelfResult(startId)
            return START_NOT_STICKY
        }

        val isFirst = pendingJobs.getAndIncrement() == 0
        acquireProcessingWakeLock()
        if (isFirst) {
            try {
                startForegroundCompat()
            } catch (e: Exception) {
                pendingJobs.decrementAndGet()
                releaseProcessingWakeLock()
                AppPrefs.setLastStatus(this, "Layanan pemrosesan tidak dapat berjalan: ${e.message?.take(100) ?: "foreground service ditolak"}")
                AnswerNotifications.show(this, "NDRAZY AI", "Tidak dapat memulai layanan AI. Buka aplikasi dan periksa izin notifikasi.")
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
        } else {
            updateForeground("Ada ${pendingJobs.get()} permintaan dalam antrean…")
        }

        executor.execute {
            processRequest(sender, question, replyAction)
            val remaining = pendingJobs.decrementAndGet().coerceAtLeast(0)
            mainHandler.post {
                if (remaining == 0 && pendingJobs.get() == 0) {
                    stopForegroundCompat()
                    releaseProcessingWakeLock()
                    stopSelfResult(startId)
                } else {
                    updateForeground("Memproses ${pendingJobs.get()} permintaan berikutnya…")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun processRequest(sender: String, question: String, replyAction: Notification.Action?) {
        try {
            val apiKey = SecureApiKeyStore.load(this)
            if (apiKey.isNullOrBlank()) {
                AppPrefs.setLastStatus(this, "API key OpenRouter belum tersimpan")
                AnswerNotifications.show(this, "NDRAZY AI", "API key belum disimpan. Buka halaman Model & Koneksi.")
                return
            }

            AppPrefs.setLastStatus(this, "Sedang menjawab dari $sender…")
            updateForeground("Menghubungi model AI…")
            val answer = OpenRouterClient.answerSmart(
                context = this,
                apiKey = apiKey,
                preferredModel = AppPrefs.getModel(this),
                mode = AppPrefs.getMode(this),
                question = question
            )
            val shown = AnswerNotifications.show(this, sender, answer, replyAction)
            AppPrefs.setLastStatus(
                this,
                if (shown) "Jawaban berhasil ditampilkan. Model: ${AppPrefs.getModel(this)}"
                else "AI selesai menjawab, tetapi notifikasi diblokir Android. Periksa kanal Jawaban AI."
            )
        } catch (e: Exception) {
            val reason = e.message?.replace(Regex("\\s+"), " ")?.take(160)
                ?: "Periksa koneksi dan API key."
            AppPrefs.setLastStatus(this, "Permintaan AI gagal: $reason")
            // Surface the failure in the same answer slot. Never fail silently.
            AnswerNotifications.show(this, "Permintaan gagal", reason)
        }
    }

    private fun acquireProcessingWakeLock() {
        try {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = wakeLock ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:NDRAZY_AI_Request").also {
                it.setReferenceCounted(false)
                wakeLock = it
            }
            if (lock.isHeld) lock.release()
            lock.acquire(10 * 60 * 1000L)
        } catch (_: Exception) { }
    }

    private fun releaseProcessingWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) { }
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Pemrosesan NDRAZY AI", NotificationManager.IMPORTANCE_LOW)
                    .apply {
                        description = "Status selama NDRAZY AI memproses permintaan yang dikirim pengguna"
                        setShowBadge(false)
                    }
            )
        }
        val notice = buildNotice("Menyiapkan jawaban…")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(FOREGROUND_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(FOREGROUND_ID, notice)
        }
    }

    private fun updateForeground(message: String) {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(FOREGROUND_ID, buildNotice(message))
        } catch (_: Exception) { }
    }

    private fun buildNotice(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, FOREGROUND_ID,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("NDRAZY AI sedang bekerja")
            .setContentText(message)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        releaseProcessingWakeLock()
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(FOREGROUND_ID) } catch (_: Exception) { }
        running = false
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SENDER = "ai_request_sender"
        const val EXTRA_QUESTION = "ai_request_question"
        const val EXTRA_REPLY_ACTION = "ai_request_reply_action"
        private const val CHANNEL_ID = "ndrazy_ai_request_service"
        private const val FOREGROUND_ID = 73013
        @Volatile var running = false
            private set
    }
}
