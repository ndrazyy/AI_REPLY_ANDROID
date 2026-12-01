package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap

class ScreenDetectionService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    // OCR seluruh layar dengan model multi-skrip; aplikasi sumber tidak perlu dikenal.
    private val recognizers by lazy {
        listOf(
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS),
            TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()),
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()),
            TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()),
            TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        )
    }
    private val answerExecutor = Executors.newSingleThreadExecutor()
    private val ocrBusy = AtomicBoolean(false)
    @Volatile private var lastQuestionHash = "" // last successfully delivered screen
    @Volatile private var lastFailedHash = ""
    @Volatile private var lastAttemptAt = 0L
    @Volatile private var lastPublishedAnswer = ""
    private val inFlightHashes = ConcurrentHashMap.newKeySet<String>()
    private var isStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESET -> {
                lastQuestionHash = ""
                lastFailedHash = ""
                lastAttemptAt = 0L
                AppPrefs.setLastStatus(this, "Pembacaan direset. Layar aktif akan dianalisis kembali.")
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_AI -> {
                val enabled = !AppPrefs.isAiNotificationsEnabled(this)
                AppPrefs.setAiNotificationsEnabled(this, enabled)
                if (enabled) {
                    // Force a fresh analysis of the currently visible screen after resume.
                    lastQuestionHash = ""
                    lastFailedHash = ""
                    lastAttemptAt = 0L
                }
                updateForegroundNotification()
                AppPrefs.setLastStatus(this, if (enabled) "AI dilanjutkan. Sesi rekam layar tetap berjalan." else "AI dijeda. Sesi rekam layar tetap berjalan.")
                return START_NOT_STICKY
            }
        }

        if (!isStarted) {
            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
            @Suppress("DEPRECATION")
            val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
            if (resultCode != android.app.Activity.RESULT_OK || data == null) {
                AppPrefs.setLastStatus(this, "Izin rekam layar belum diberikan. Buka NDRAZY AI lalu tekan MULAI DETEKSI.")
                stopSelf()
                return START_NOT_STICKY
            }
            startForegroundCompat()
            startProjection(resultCode, data)
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Deteksi Layar AI", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Status saat NDRAZY AI membaca layar dengan izin pengguna" }
            )
        }
        val notification = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }


    private fun buildForegroundNotification(): Notification {
        val aiEnabled = AppPrefs.isAiNotificationsEnabled(this)
        val toggle = PendingIntent.getService(
            this, 9203, Intent(this, ScreenDetectionService::class.java).setAction(ACTION_TOGGLE_AI),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("NDRAZY AI · Sesi layar aktif")
            .setContentText(if (aiEnabled) "AI AKTIF · analisis layar dan kirim jawaban" else "AI DIJEDA · rekam layar tetap berjalan")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(R.drawable.ic_stat_ai, if (aiEnabled) "MATIKAN AI" else "HIDUPKAN AI", toggle).build())
            .build()
    }

    private fun updateForegroundNotification() {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, buildForegroundNotification())
        } catch (_: Exception) { }
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)
            val density = metrics.densityDpi

            workerThread = HandlerThread("AIReplyScreenCapture").also { it.start() }
            workerHandler = Handler(workerThread!!.looper)
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    AppPrefs.setLastStatus(this@ScreenDetectionService, "Izin rekam layar dihentikan Android")
                    stopSelf()
                }
            }, workerHandler)
            virtualDisplay = projection?.createVirtualDisplay(
                "AIReplyScreenCapture", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface, null, workerHandler
            )
            isStarted = true
            AppPrefs.setLastStatus(this, "Deteksi layar aktif. Buka aplikasi soal; NDRAZY AI akan membaca pertanyaan baru.")
            scheduleCapture()
        } catch (e: Exception) {
            AppPrefs.setLastStatus(this, "Gagal memulai deteksi layar: ${e.message?.take(100) ?: "kesalahan sistem"}")
            stopSelf()
        }
    }

    private fun scheduleCapture() {
        workerHandler?.postDelayed({ captureAndRead() }, CAPTURE_INTERVAL_MS)
    }

    private fun captureAndRead() {
        // Keep MediaProjection alive while AI is paused; do not OCR or call the API.
        if (isStarted && !AppPrefs.isAiNotificationsEnabled(this)) {
            // Drain the latest frame so the ImageReader producer stays alive while paused.
            try { imageReader?.acquireLatestImage()?.close() } catch (_: Exception) { }
            scheduleCapture()
            return
        }
        if (!isStarted || ocrBusy.get()) {
            if (isStarted) scheduleCapture()
            return
        }
        val image = try { imageReader?.acquireLatestImage() } catch (_: Exception) { null }
        if (image == null) {
            scheduleCapture()
            return
        }
        if (!ocrBusy.compareAndSet(false, true)) {
            image.close()
            scheduleCapture()
            return
        }
        val bitmap = try { imageToBitmap(image) } catch (_: Exception) { null } finally { image.close() }
        if (bitmap == null) {
            ocrBusy.set(false)
            scheduleCapture()
            return
        }
        val tasks = try {
            val input = InputImage.fromBitmap(bitmap, 0)
            recognizers.map { it.process(input) }
        } catch (e: Exception) {
            bitmap.recycle()
            ocrBusy.set(false)
            AppPrefs.setLastStatus(this, "OCR tidak dapat dimulai: ${e.message?.take(80) ?: "kesalahan recognizer"}")
            scheduleCapture()
            return
        }
        Tasks.whenAllComplete(tasks)
            .addOnSuccessListener { completed ->
                val blocks = completed.mapNotNull { task ->
                    try { (task.result as? Text)?.text?.takeIf { it.isNotBlank() } }
                    catch (_: Exception) { null }
                }.distinct()
                val fullScreenText = blocks.joinToString("\n\n").take(9000)
                if (fullScreenText.isBlank()) {
                    AppPrefs.setLastStatus(this, "Layar tertangkap, tetapi OCR tidak menemukan teks. Perbesar teks atau pastikan layar tidak dilindungi aplikasi sumber.")
                } else {
                    handleRecognizedText(fullScreenText)
                }
            }
            .addOnFailureListener { error ->
                AppPrefs.setLastStatus(this, "OCR layar gagal: ${error.message?.take(80) ?: "coba lagi"}")
            }
            .addOnCompleteListener {
                if (!bitmap.isRecycled) bitmap.recycle()
                ocrBusy.set(false)
                scheduleCapture()
            }
    }

    private fun handleRecognizedText(rawText: String) {
        if (!AppPrefs.isAiNotificationsEnabled(this)) return
        // Prevent the app's own persistent answer notification from being re-read as a new screen.
        // All other visible screen content is retained as OCR context.
        val fullScreenText = MessageRules.removeOwnNotificationOverlay(rawText, lastPublishedAnswer).trim().take(9000)
        if (fullScreenText.length < 2) return
        if (MessageRules.isSensitiveMessage(fullScreenText)) {
            AppPrefs.setLastStatus(this, "Teks layar terbaca, tetapi pengiriman dihentikan karena tampak berisi OTP/PIN/password.")
            return
        }
        val normalized = fullScreenText.lowercase().replace(Regex("\\s+"), " ").trim()
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray())
            .joinToString("") { "%02x".format(it) }
        if (hash == lastQuestionHash) return
        val now = System.currentTimeMillis()
        if (hash == lastFailedHash && now - lastAttemptAt < SCREEN_RETRY_DELAY_MS) return
        if (!inFlightHashes.add(hash)) return
        lastAttemptAt = now

        answerExecutor.execute {
            var delivered = false
            try {
                val key = SecureApiKeyStore.load(this)
                if (key.isNullOrBlank()) {
                    AppPrefs.setLastStatus(this, "API key OpenRouter belum tersimpan")
                    return@execute
                }
                if (!AppPrefs.isAiNotificationsEnabled(this)) return@execute
                AppPrefs.setLastStatus(this, "Seluruh teks layar terbaca. AI sedang menganalisis…")
                AnswerNotifications.showProcessing(this, "Menganalisis seluruh teks layar")
                val screenPrompt = """HASIL OCR SELURUH LAYAR (dibaca dari atas ke bawah):
$fullScreenText

TUGAS: Analisis seluruh teks layar sebagai satu konteks. Temukan soal, pertanyaan, instruksi, atau tugas yang sedang ditampilkan, termasuk yang tidak memakai tanda tanya. Gunakan pilihan jawaban, tabel, angka, dan keterangan lain di bagian mana pun layar. Jawab inti tugas secara langsung dan singkat. Jika layar tidak berisi pertanyaan/tugas, jelaskan singkat isi layar."""
                val answer = OpenRouterClient.answerSmart(
                    this, key, AppPrefs.getModel(this), AppPrefs.getMode(this), screenPrompt
                )
                // A user may pause AI while the network request is in progress. In that case
                // keep the capture session running but discard the late response.
                if (!AppPrefs.isAiNotificationsEnabled(this)) return@execute
                delivered = AnswerNotifications.show(this, "Analisis Seluruh Layar", answer)
                if (delivered) {
                    lastPublishedAnswer = answer
                    lastQuestionHash = hash
                    lastFailedHash = ""
                    AppPrefs.setLastStatus(this, "Analisis selesai. Jawaban sudah dikirim ke notifikasi.")
                } else {
                    lastFailedHash = hash
                    AppPrefs.setLastStatus(this, "AI sudah menjawab, tetapi notifikasi diblokir. Coba cek izin/kanal; sistem akan mencoba lagi.")
                }
            } catch (e: Exception) {
                lastFailedHash = hash
                AppPrefs.setLastStatus(this, "Analisis layar gagal: ${e.message?.take(120) ?: "periksa koneksi/API key"}. Akan dicoba ulang otomatis.")
            } finally {
                inFlightHashes.remove(hash)
                AnswerNotifications.clearProcessing(this)
            }
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPixels = rowStride / pixelStride
        val full = Bitmap.createBitmap(rowPixels, image.height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        full.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
        full.recycle()
        return cropped
    }

    override fun onDestroy() {
        isStarted = false
        try { virtualDisplay?.release() } catch (_: Exception) { }
        try { imageReader?.close() } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        try { recognizers.forEach { it.close() } } catch (_: Exception) { }
        try { answerExecutor.shutdownNow() } catch (_: Exception) { }
        try { workerThread?.quitSafely() } catch (_: Exception) { }
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID) } catch (_: Exception) { }
        running = false
        if (AppPrefs.getOperationMode(this) == "SCREEN" && SecureApiKeyStore.hasKey(this)) {
            ScreenModeNotifications.showLauncher(this)
        }
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    companion object {
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val ACTION_RESET = "id.ndrazy.aireply.SCREEN_RESET"
        const val ACTION_STOP = "id.ndrazy.aireply.SCREEN_STOP"
        const val ACTION_TOGGLE_AI = "id.ndrazy.aireply.TOGGLE_AI_NOTIFICATIONS"
        private const val CHANNEL_ID = "ai_reply_screen_capture"
        private const val NOTIFICATION_ID = 9200
        private const val CAPTURE_INTERVAL_MS = 2800L
        private const val SCREEN_RETRY_DELAY_MS = 20_000L
        @Volatile var running = false
            private set
    }
}
