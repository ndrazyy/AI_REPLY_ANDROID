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
    private val answerBusy = AtomicBoolean(false)
    @Volatile private var lastQuestionHash = ""
    private var isStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_AI -> {
                val enabled = !AppPrefs.isScreenAiEnabled(this)
                AppPrefs.setScreenAiEnabled(this, enabled)
                if (enabled) lastQuestionHash = ""
                AppPrefs.setLastStatus(
                    this,
                    if (enabled) "AI-notif dihidupkan. Rekam layar tetap berjalan; analisis dilanjutkan."
                    else "AI-notif dimatikan. Rekam layar tetap berjalan tanpa analisis/jawaban AI."
                )
                if (isStarted) updateForegroundNotification()
                return START_NOT_STICKY
            }
            ACTION_RESET -> {
                lastQuestionHash = ""
                AppPrefs.setLastStatus(this, "Deteksi layar direset. Siap membaca pertanyaan di aplikasi berikutnya.")
                return START_NOT_STICKY
            }
        }

        if (!isStarted) {
            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
            @Suppress("DEPRECATION")
            val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
            if (resultCode != android.app.Activity.RESULT_OK || data == null) {
                AppPrefs.setLastStatus(this, "Izin rekam layar belum diberikan. Buka AI Reply lalu tekan MULAI DETEKSI.")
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
                    .apply { description = "Status saat AI Reply membaca layar dengan izin pengguna" }
            )
        }
        val notification = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateForegroundNotification() {
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, buildForegroundNotification())
        } catch (_: Exception) { }
    }

    private fun buildForegroundNotification(): Notification {
        val aiEnabled = AppPrefs.isScreenAiEnabled(this)
        val toggleAi = PendingIntent.getService(
            this, 9203, Intent(this, ScreenDetectionService::class.java).setAction(ACTION_TOGGLE_AI),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopRecording = PendingIntent.getService(
            this, 9202, Intent(this, ScreenDetectionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("AI Reply · Rekam layar berjalan")
            .setContentText(
                if (aiEnabled) "AI-NOTIF aktif · layar direkam dan dianalisis penuh"
                else "AI-NOTIF nonaktif · rekam layar tetap berjalan"
            )
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    R.drawable.ic_stat_ai,
                    if (aiEnabled) "MATIKAN AI-NOTIF" else "HIDUPKAN AI-NOTIF",
                    toggleAi
                ).build()
            )
            .addAction(
                Notification.Action.Builder(R.drawable.ic_stat_ai, "STOP REKAM LAYAR", stopRecording).build()
            )
            .build()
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
            AppPrefs.setLastStatus(this, "Deteksi layar aktif. Buka aplikasi soal; AI Reply akan membaca pertanyaan baru.")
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
        if (!isStarted) return
        // The OCR completion callback schedules the next capture. Do not create extra
        // delayed callbacks while a recognizer is still running.
        if (ocrBusy.get()) return
        if (!AppPrefs.isScreenAiEnabled(this)) {
            // MediaProjection and its virtual display remain alive; only AI processing pauses.
            try { imageReader?.acquireLatestImage()?.close() } catch (_: Exception) { }
            scheduleCapture()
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
            AppPrefs.setLastStatus(this, "Gagal menyiapkan OCR: ${e.message?.take(80) ?: "coba lagi"}")
            scheduleCapture()
            return
        }

        try {
            Tasks.whenAllComplete(tasks)
            .addOnSuccessListener { completed ->
                val blocks = completed.mapNotNull { task ->
                    try { (task.result as? Text)?.text?.takeIf { it.isNotBlank() } }
                    catch (_: Exception) { null }
                }.distinct()
                val fullScreenText = blocks.joinToString("\n\n").take(9000)
                if (fullScreenText.isBlank()) {
                    AppPrefs.setLastStatus(this, "Layar tertangkap, tetapi teks belum terbaca. Coba perbesar teks atau ubah tampilan aplikasi.")
                } else {
                    handleRecognizedText(fullScreenText)
                }
            }
            .addOnFailureListener { error ->
                AppPrefs.setLastStatus(this, "OCR layar gagal: ${error.message?.take(80) ?: "coba lagi"}")
            }
            .addOnCompleteListener {
                bitmap.recycle()
                ocrBusy.set(false)
                scheduleCapture()
            }
        } catch (e: Exception) {
            bitmap.recycle()
            ocrBusy.set(false)
            AppPrefs.setLastStatus(this, "Gagal menjalankan OCR: ${e.message?.take(80) ?: "coba lagi"}")
            scheduleCapture()
        }
    }

    private fun handleRecognizedText(rawText: String) {
        if (!AppPrefs.isScreenAiEnabled(this)) return
        // Kirim SEMUA teks OCR dari seluruh layar. Jangan memfilter dengan kata tanya,
        // nama aplikasi, atau format pilihan ganda: soal bisa berupa instruksi, angka,
        // tabel, atau kalimat singkat tanpa tanda tanya.
        val fullScreenText = rawText.trim().take(9000)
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
        // Never queue an unbounded stream of OCR results while a network answer is pending.
        // If another screen is shown, the next capture after this finishes can process it.
        if (!answerBusy.compareAndSet(false, true)) return
        lastQuestionHash = hash

        answerExecutor.execute {
            try {
                if (!AppPrefs.isScreenAiEnabled(this)) return@execute
                val key = SecureApiKeyStore.load(this)
                if (key.isNullOrBlank()) {
                    AppPrefs.setLastStatus(this, "API key OpenRouter belum tersimpan")
                    return@execute
                }
                AppPrefs.setLastStatus(this, "Seluruh teks layar terbaca. AI sedang menganalisis…")
                AnswerNotifications.showProcessing(this, "Menganalisis seluruh teks layar")
                val screenPrompt = """HASIL OCR SELURUH LAYAR (dibaca dari atas ke bawah):
$fullScreenText

TUGAS: Analisis seluruh teks layar sebagai satu konteks. Temukan soal, pertanyaan, instruksi, atau tugas yang sedang ditampilkan, termasuk yang tidak memakai tanda tanya. Gunakan pilihan jawaban, tabel, angka, dan keterangan lain di bagian mana pun layar. Jawab inti tugas secara langsung dan singkat. Jika layar tidak berisi pertanyaan/tugas, jelaskan singkat isi layar."""
                val answer = OpenRouterClient.answer(
                    key, AppPrefs.getModel(this), AppPrefs.getMode(this), screenPrompt
                )
                if (AppPrefs.isScreenAiEnabled(this)) {
                    val shown = AnswerNotifications.show(this, "Analisis Seluruh Layar", answer)
                    AppPrefs.setLastStatus(
                        this,
                        if (shown) "Seluruh teks layar dianalisis. Jawaban tersedia di notifikasi."
                        else "Jawaban selesai, tetapi notifikasi tidak tampil. Periksa izin dan kanal Jawaban AI."
                    )
                } else {
                    AppPrefs.setLastStatus(this, "AI-notif dimatikan saat analisis berlangsung. Rekam layar tetap berjalan.")
                }
            } catch (e: Exception) {
                AppPrefs.setLastStatus(this, "Gagal menganalisis layar: ${e.message?.take(100) ?: "periksa koneksi/API key"}")
            } finally {
                AnswerNotifications.clearProcessing(this)
                answerBusy.set(false)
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
        const val ACTION_TOGGLE_AI = "id.ndrazy.aireply.SCREEN_TOGGLE_AI"
        private const val CHANNEL_ID = "ai_reply_screen_capture"
        private const val NOTIFICATION_ID = 9200
        private const val CAPTURE_INTERVAL_MS = 2200L
        @Volatile var running = false
            private set
    }
}
