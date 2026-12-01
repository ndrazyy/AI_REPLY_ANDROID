package id.ndrazy.aireply

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.media.projection.MediaProjectionManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val background = Color.rgb(9, 13, 20)
    private val surface = Color.rgb(20, 27, 39)
    private val surfaceSoft = Color.rgb(15, 21, 31)
    private val white = Color.rgb(242, 245, 250)
    private val muted = Color.rgb(151, 163, 181)
    private val blue = Color.rgb(103, 139, 255)

    private lateinit var accessStatus: TextView
    private lateinit var activityStatus: TextView
    private lateinit var apiKeyInput: EditText
    private lateinit var modelInput: EditText
    private lateinit var modeSpinner: Spinner
    private lateinit var enabledSwitch: Switch
    private lateinit var operationModeGroup: RadioGroup
    private lateinit var testResult: TextView
    private val testWorker = Executors.newSingleThreadExecutor()
    private var startupPermissionFlowStarted = false
    private var listenerSettingsOpenedThisLaunch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = background
        window.navigationBarColor = background
        window.decorView.systemUiVisibility = 0
        if (LocalAccountStore.isSignedIn(this)) showDashboard() else setContentView(buildAuthScreen())
    }

    override fun onResume() {
        super.onResume()
        if (!LocalAccountStore.isSignedIn(this)) return
        if (::accessStatus.isInitialized) refreshStatus()
        refreshModelLog()
        if (SecureApiKeyStore.hasKey(this) && AppPrefs.getOperationMode(this) == "CHAT") {
            QuestionRequestNotifications.showChatLauncher(this)
        } else {
            QuestionRequestNotifications.hideChatLauncher(this)
            if (SecureApiKeyStore.hasKey(this) && !ScreenDetectionService.running) {
                ScreenModeNotifications.showLauncher(this)
            } else {
                ScreenModeNotifications.hideLauncher(this)
            }
        }
    }

    private fun showDashboard() {
        setContentView(buildScreen())
        refreshStatus()
        window.decorView.post {
            startStartupPermissionFlow()
            if (intent.getBooleanExtra(ScreenModeNotifications.EXTRA_START_SCREEN_MODE, false)) requestScreenCapture()
        }
    }

    private fun buildAuthScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(this@MainActivity.background)
        }
        root.addView(text("NDRAZY AI", 30f, white, Typeface.BOLD))
        root.addView(text("SMART NOTIFICATION ASSISTANT", 11f, muted, Typeface.BOLD).apply {
            letterSpacing = 0.1f
            setPadding(0, dp(5), 0, dp(22))
        })
        val registered = LocalAccountStore.hasAccount(this)
        val panel = card()
        panel.addView(sectionHeading(if (registered) "MASUK" else "DAFTAR AKUN"))
        panel.addView(text("Akun lokal hanya tersimpan di HP ini dan tidak tersinkron ke perangkat lain.", 12f, muted), spacedParams(top = 8))
        val user = editField("Nama pengguna")
        if (registered) {
            user.setText(LocalAccountStore.username(this))
            user.isEnabled = false
        }
        panel.addView(user, spacedParams(top = 14))
        val pass = editField("Password minimal 6 karakter", password = true)
        panel.addView(pass, spacedParams(top = 8))
        val submit = actionButton(if (registered) "MASUK KE NDRAZY AI" else "BUAT AKUN", true)
        submit.setOnClickListener {
            val ok = if (registered) LocalAccountStore.login(this, pass.text.toString())
                else LocalAccountStore.register(this, user.text.toString(), pass.text.toString())
            if (ok) {
                toast(if (registered) "Login berhasil" else "Akun berhasil dibuat")
                showDashboard()
            } else toast(if (registered) "Password salah" else "Nama minimal 3 karakter, password minimal 6 karakter")
        }
        panel.addView(submit, spacedParams(top = 14))
        root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (registered) {
            val delete = actionButton("HAPUS AKUN LOKAL", false)
            delete.setOnClickListener {
                getSharedPreferences("ndrazy_local_account", MODE_PRIVATE).edit().clear().apply()
                setContentView(buildAuthScreen())
                toast("Akun lokal dihapus")
            }
            root.addView(delete, spacedParams(top = 10))
        }
        return root
    }

    private fun buildScreen(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(this@MainActivity.background)
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        scroll.addView(content)

        val brand = TextView(this).apply {
            text = "NDRAZY AI"
            setTextColor(white)
            textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.06f
            setPadding(0, 0, 0, dp(2))
        }
        content.addView(brand)
        content.addView(text(
            "SMART NOTIFICATION ASSISTANT",
            11f,
            muted,
            Typeface.BOLD
        ).apply { letterSpacing = 0.13f; setPadding(0, dp(3), 0, dp(16)) })

        val statusCard = card()
        statusCard.addView(sectionHeading("STATUS"))
        accessStatus = text("Akses notifikasi: memeriksa...", 14f, white)
        statusCard.addView(accessStatus, spacedParams(top = 8))
        activityStatus = text("Belum ada pertanyaan diproses", 12f, muted)
        statusCard.addView(activityStatus, spacedParams(top = 5))
        content.addView(statusCard, spacedParams(bottom = 12))

        val behaviorCard = card()
        behaviorCard.addView(sectionHeading("CARA KERJA"))
        behaviorCard.addView(text(
            "Setelah API key tersimpan, notifikasi NDRAZY AI siap menyediakan kolom TANYA AI. Ketik pertanyaan langsung dari notifikasi; jawaban muncul sebagai notifikasi baru dan bisa disalin tanpa membuka aplikasi.",
            13f,
            muted
        ), spacedParams(top = 8))

        enabledSwitch = Switch(this).apply {
            text = "Mode 1: baca pesan masuk dari notifikasi aplikasi lain (opsional)"
            textSize = 15f
            setTextColor(white)
            isChecked = AppPrefs.isEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                if (checked && !SecureApiKeyStore.hasKey(this@MainActivity)) {
                    isChecked = false
                    AppPrefs.setEnabled(this@MainActivity, false)
                    toast("Simpan API key terlebih dahulu")
                } else {
                    AppPrefs.setEnabled(this@MainActivity, checked)
                    refreshStatus()
                }
            }
        }
        behaviorCard.addView(enabledSwitch, spacedParams(top = 14))

        behaviorCard.addView(text(
            "TANYA AI menerima pertanyaan yang kamu ketik di notifikasi. TANYA JAWABAN dapat menjawab teks dari pesan masuk. Jawaban bisa disalin; OTP, password, dan PIN tetap dilewati.",
            11f,
            muted
        ), spacedParams(top = 10))
        content.addView(behaviorCard, spacedParams(bottom = 12))

        val operationCard = card()
        operationCard.addView(sectionHeading("MODE OPERASI"))
        operationCard.addView(text(
            "Pilih salah satu mode. Mode 1 untuk chat melalui notifikasi. Mode 2 membaca teks pada layar setelah kamu memberi izin rekam layar Android.",
            12f,
            muted
        ), spacedParams(top = 7))
        operationModeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            val chat = RadioButton(this@MainActivity).apply {
                id = 8101
                text = "MODE 1 · TANYA JAWAB NOTIFIKASI"
                textSize = 14f
                setTextColor(white)
                isChecked = AppPrefs.getOperationMode(this@MainActivity) == "CHAT"
            }
            val screen = RadioButton(this@MainActivity).apply {
                id = 8102
                text = "MODE 2 · DETEKSI LAYAR APK"
                textSize = 14f
                setTextColor(white)
                isChecked = AppPrefs.getOperationMode(this@MainActivity) == "SCREEN"
            }
            addView(chat)
            addView(screen)
            setOnCheckedChangeListener { _, checkedId ->
                val selected = if (checkedId == 8102) "SCREEN" else "CHAT"
                if (selected == "SCREEN" && !SecureApiKeyStore.hasKey(this@MainActivity)) {
                    check(8101)
                    toast("Simpan API key OpenRouter terlebih dahulu")
                    return@setOnCheckedChangeListener
                }
                AppPrefs.setOperationMode(this@MainActivity, selected)
                if (selected == "SCREEN") {
                    AppPrefs.setEnabled(this@MainActivity, false)
                    if (::enabledSwitch.isInitialized) enabledSwitch.isChecked = false
                    QuestionRequestNotifications.hideChatLauncher(this@MainActivity)
                    ScreenModeNotifications.showLauncher(this@MainActivity)
                    refreshStatus()
                    toast("Mode Deteksi Layar dipilih. Tekan MULAI DETEKSI.")
                } else {
                    stopService(Intent(this@MainActivity, ScreenDetectionService::class.java))
                    ScreenModeNotifications.hideLauncher(this@MainActivity)
                    if (SecureApiKeyStore.hasKey(this@MainActivity)) {
                        QuestionRequestNotifications.showChatLauncher(this@MainActivity)
                    }
                    refreshStatus()
                    toast("Mode Tanya Jawab Notifikasi aktif")
                }
            }
        }
        operationCard.addView(operationModeGroup, spacedParams(top = 8))
        operationCard.addView(text(
            "Mode 2: tekan MULAI, setujui dialog berbagi layar Android, lalu pindah ke aplikasi yang ingin dibaca. NDRAZY AI akan memindai teks baru dan mengirim jawaban ke notifikasi. Tekan RESET saat pindah ke aplikasi/soal lain; STOP untuk mengakhiri rekam layar.",
            11f,
            muted
        ), spacedParams(top = 8))
        val startDetection = actionButton("MULAI DETEKSI LAYAR", primary = true)
        startDetection.setOnClickListener { requestScreenCapture() }
        operationCard.addView(startDetection, spacedParams(top = 12))
        val resetDetection = actionButton("RESET / PINDAH APLIKASI", primary = false)
        resetDetection.setOnClickListener {
            val command = Intent(this, ScreenDetectionService::class.java).setAction(ScreenDetectionService.ACTION_RESET)
            try {
                startService(command)
                toast("Deteksi direset. Pertanyaan baru akan dibaca.")
            } catch (_: Exception) { toast("Mulai deteksi layar terlebih dahulu") }
        }
        operationCard.addView(resetDetection, spacedParams(top = 8))
        val stopDetection = actionButton("AKHIRI SESI REKAM LAYAR", primary = false)
        stopDetection.setOnClickListener {
            stopService(Intent(this, ScreenDetectionService::class.java))
            if (AppPrefs.getOperationMode(this) == "SCREEN") ScreenModeNotifications.showLauncher(this)
            refreshStatus()
            toast("Deteksi layar dihentikan")
        }
        operationCard.addView(stopDetection, spacedParams(top = 8))
        content.addView(operationCard, spacedParams(bottom = 12))

        val answerCard = card()
        answerCard.addView(sectionHeading("FORMAT JAWABAN"))
        answerCard.addView(text("Pilih cara AI menyusun jawaban.", 12f, muted), spacedParams(top = 6))
        val modes = listOf(
            "AUTO · pilihan ganda = C. Opsi, lainnya = singkat",
            "HURUF SAJA · A / B / C / D / E",
            "JAWABAN SINGKAT · satu kalimat"
        )
        modeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                modes
            )
            setSelection(when (AppPrefs.getMode(this@MainActivity)) {
                "LETTER" -> 1
                "SHORT" -> 2
                else -> 0
            })
            setOnItemSelectedListener(SimpleItemSelectedListener { position ->
                val value = when (position) {
                    1 -> "LETTER"
                    2 -> "SHORT"
                    else -> "AUTO"
                }
                AppPrefs.setMode(this@MainActivity, value)
            })
        }
        answerCard.addView(modeSpinner, spacedParams(top = 10))
        content.addView(answerCard, spacedParams(bottom = 12))

        val apiCard = card()
        apiCard.addView(sectionHeading("OPENROUTER API"))
        apiCard.addView(text("API KEY", 11f, muted, Typeface.BOLD), spacedParams(top = 12))
        apiKeyInput = editField("Tempel API key OpenRouter di sini", password = true)
        apiCard.addView(apiKeyInput, spacedParams(top = 6))
        apiCard.addView(text(
            if (SecureApiKeyStore.hasKey(this)) "Key sudah tersimpan secara terenkripsi di Android Keystore." else "Key belum tersimpan.",
            11f,
            muted
        ), spacedParams(top = 6))

        apiCard.addView(text("MODEL", 11f, muted, Typeface.BOLD), spacedParams(top = 14))
        modelInput = editField("AUTO GRATIS")
        modelInput.setText(AppPrefs.getModel(this))
        apiCard.addView(modelInput, spacedParams(top = 6))
        apiCard.addView(text(
            "AUTO GRATIS memilih model gratis yang tersedia. Jika model limit/error, NDRAZY AI mencoba model cadangan dan mencatat hasilnya.",
            11f,
            muted
        ), spacedParams(top = 6))
        val discover = actionButton("CEK DAFTAR MODEL GRATIS", false)
        discover.setOnClickListener { discoverModels() }
        apiCard.addView(discover, spacedParams(top = 8))
        val logView = text(AppPrefs.getModelLog(this), 10f, muted).apply { tag = "ndrazy_model_log" }
        apiCard.addView(logView, spacedParams(top = 8))

        val saveButton = actionButton("SIMPAN PENGATURAN", primary = true)
        saveButton.setOnClickListener { saveSettings() }
        apiCard.addView(saveButton, spacedParams(top = 14))

        val keyButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val clearKey = actionButton("HAPUS API KEY", primary = false).apply {
            setOnClickListener {
                SecureApiKeyStore.clear(this@MainActivity)
                stopService(Intent(this@MainActivity, ScreenDetectionService::class.java))
                QuestionRequestNotifications.hideChatLauncher(this@MainActivity)
                ScreenModeNotifications.hideLauncher(this@MainActivity)
                AppPrefs.setOperationMode(this@MainActivity, "CHAT")
                apiKeyInput.setText("")
                AppPrefs.setEnabled(this@MainActivity, false)
                enabledSwitch.isChecked = false
                refreshStatus()
                toast("API key dihapus")
            }
        }
        keyButtons.addView(clearKey, LinearLayout.LayoutParams(0, dp(46), 1f))
        apiCard.addView(keyButtons, spacedParams(top = 8))

        testResult = text("Tes API belum dijalankan.", 12f, muted)
        apiCard.addView(testResult, spacedParams(top = 10))
        val testButton = actionButton("TES KONEKSI API", primary = false)
        testButton.setOnClickListener { testApi() }
        apiCard.addView(testButton, spacedParams(top = 8))
        content.addView(apiCard, spacedParams(bottom = 12))

        val permissionCard = card()
        permissionCard.addView(sectionHeading("IZIN ANDROID"))
        permissionCard.addView(text(
            "Akses membaca notifikasi berbeda dari izin notifikasi biasa. Saat aplikasi dibuka, NDRAZY AI akan otomatis meminta izin yang diperlukan. Aktifkan sakelar NDRAZY AI pada halaman Akses Notifikasi Android.",
            12f,
            muted
        ), spacedParams(top = 8))
        val accessButton = actionButton("AKTIFKAN AKSES NOTIFIKASI", primary = true)
        accessButton.setOnClickListener {
            openListenerAccessSettings()
        }
        permissionCard.addView(accessButton, spacedParams(top = 12))
        val notificationButton = actionButton("IZINKAN NOTIFIKASI JAWABAN", primary = false)
        notificationButton.setOnClickListener { requestAnswerNotificationPermission() }
        permissionCard.addView(notificationButton, spacedParams(top = 8))

        val testNotificationButton = actionButton("TES NOTIFIKASI NDRAZY AI", primary = false)
        testNotificationButton.setOnClickListener {
            val shown = AnswerNotifications.show(
                this,
                "UJI NOTIFIKASI",
                "Jika pesan ini muncul, izin notifikasi NDRAZY AI sudah berfungsi."
            )
            AppPrefs.setLastStatus(
                this,
                if (shown) "Tes notifikasi berhasil dikirim"
                else "Tes gagal: periksa izin notifikasi dan kanal Jawaban AI"
            )
            refreshStatus()
            toast(if (shown) "Notifikasi tes dikirim" else "Notifikasi diblokir")
        }
        permissionCard.addView(testNotificationButton, spacedParams(top = 8))
        content.addView(permissionCard, spacedParams(bottom = 12))

        val privacyCard = card()
        privacyCard.addView(sectionHeading("PRIVASI & BATASAN"))
        privacyCard.addView(text(
            "Mode 1 mengirim pertanyaan yang kamu ketik atau pilih dari notifikasi. Mode 2 memakai izin Rekam Layar Android. OCR membaca teks yang terlihat di seluruh layar; teks OCR dikirim ke OpenRouter untuk dianalisis. Tombol MATIKAN AI hanya menjeda pemrosesan dan notifikasi, bukan sesi rekam layar. Gunakan AKHIRI SESI untuk menghentikan rekam layar. Hindari menampilkan data rahasia; layar yang dilindungi aplikasi mungkin tidak bisa ditangkap.",
            12f,
            muted
        ), spacedParams(top = 8))
        content.addView(privacyCard, spacedParams(bottom = 12))

        val accountCard = card()
        accountCard.addView(sectionHeading("AKUN PERANGKAT"))
        accountCard.addView(text("Masuk sebagai ${LocalAccountStore.username(this)} · akun lokal perangkat", 12f, muted), spacedParams(top = 7))
        val logout = actionButton("KELUAR AKUN", false)
        logout.setOnClickListener {
            LocalAccountStore.signOut(this)
            setContentView(buildAuthScreen())
        }
        accountCard.addView(logout, spacedParams(top = 10))
        content.addView(accountCard, spacedParams(bottom = 12))

        content.addView(text(
            "NDRAZY AI  ·  ANDROID  ·  v2.0.0",
            10f,
            muted
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })

        return scroll
    }

    private fun saveSettings() {
        val enteredKey = apiKeyInput.text?.toString()?.trim().orEmpty()
        if (enteredKey.isNotBlank()) {
            try {
                SecureApiKeyStore.save(this, enteredKey)
                apiKeyInput.setText("")
                apiKeyInput.hint = "API key tersimpan dengan aman"
            } catch (e: Exception) {
                toast("Gagal menyimpan API key: ${e.message ?: "error"}")
                return
            }
        }
        val model = modelInput.text?.toString()?.trim().orEmpty().ifBlank { "AUTO GRATIS" }
        AppPrefs.setModel(this, model)
        AppPrefs.setMode(this, when (modeSpinner.selectedItemPosition) {
            1 -> "LETTER"
            2 -> "SHORT"
            else -> "AUTO"
        })
        if (!SecureApiKeyStore.hasKey(this)) {
            AppPrefs.setEnabled(this, false)
            enabledSwitch.isChecked = false
        }
        hideKeyboard()
        refreshStatus()
        if (SecureApiKeyStore.hasKey(this)) {
            QuestionRequestNotifications.showChatLauncher(this)
        }
        toast("Pengaturan disimpan")
    }

    private fun testApi() {
        val enteredKey = apiKeyInput.text?.toString()?.trim().orEmpty()
        val key = if (enteredKey.isNotBlank()) enteredKey else SecureApiKeyStore.load(this)
        if (key.isNullOrBlank()) {
            toast("Masukkan API key terlebih dahulu")
            return
        }
        val model = modelInput.text?.toString()?.trim().orEmpty().ifBlank { "AUTO GRATIS" }
        val mode = when (modeSpinner.selectedItemPosition) {
            1 -> "LETTER"
            2 -> "SHORT"
            else -> "AUTO"
        }
        testResult.text = "Menghubungi OpenRouter..."
        testWorker.execute {
            try {
                val result = OpenRouterClient.answerSmart(
                    this, key, model, mode,
                    "Ibu kota Indonesia adalah ...\nA. Bandung\nB. Jakarta\nC. Medan\nD. Surabaya"
                )
                runOnUiThread { testResult.text = "Berhasil · Jawaban tes: $result"; refreshModelLog() }
            } catch (e: Exception) {
                val message = e.message?.take(140) ?: "Koneksi gagal"
                runOnUiThread { testResult.text = "Gagal · $message"; refreshModelLog() }
            }
        }
    }

    private fun refreshModelLog() {
        try {
            window.decorView.findViewWithTag<TextView>("ndrazy_model_log")?.text = AppPrefs.getModelLog(this)
        } catch (_: Exception) { }
    }

    private fun discoverModels() {
        val entered = apiKeyInput.text?.toString()?.trim().orEmpty()
        val key = if (entered.isNotBlank()) entered else SecureApiKeyStore.load(this)
        if (key.isNullOrBlank()) { toast("Masukkan dan simpan API key dahulu"); return }
        testResult.text = "Memuat model gratis dari OpenRouter..."
        testWorker.execute {
            try {
                val models = OpenRouterClient.fetchFreeModels(key)
                AppPrefs.setCachedFreeModels(this, models)
                runOnUiThread {
                    testResult.text = "Ditemukan ${models.size} model gratis"
                    refreshModelLog()
                    if (models.isEmpty()) {
                        toast("Tidak ada model gratis yang dikembalikan API")
                    } else {
                        val choices = (listOf("AUTO GRATIS") + models).toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("Pilih model NDRAZY AI")
                            .setItems(choices) { _, which ->
                                modelInput.setText(choices[which])
                                toast("Model dipilih: ${choices[which]}")
                            }
                            .setNegativeButton("TUTUP", null)
                            .show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { testResult.text = "Gagal memuat model: ${e.message?.take(120)}" }
            }
        }
    }

    private fun requestScreenCapture() {
        if (!SecureApiKeyStore.hasKey(this)) {
            toast("Simpan API key OpenRouter terlebih dahulu")
            return
        }
        AppPrefs.setOperationMode(this, "SCREEN")
        operationModeGroup.check(8102)
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try {
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE)
        } catch (e: Exception) {
            toast("Dialog izin rekam layar gagal dibuka: ${e.message ?: "coba lagi"}")
        }
    }

    @Deprecated("Deprecated by Android API; retained for compatibility with MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SCREEN_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            AppPrefs.setLastStatus(this, "Izin rekam layar dibatalkan. Deteksi layar belum dimulai.")
            ScreenModeNotifications.showLauncher(this)
            refreshStatus()
            return
        }
        val serviceIntent = Intent(this, ScreenDetectionService::class.java)
            .putExtra(ScreenDetectionService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(ScreenDetectionService.EXTRA_RESULT_DATA, data)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            ScreenModeNotifications.hideLauncher(this)
            AppPrefs.setLastStatus(this, "Izin layar diterima. Pindah ke aplikasi yang ingin dideteksi.")
            refreshStatus()
        } catch (e: Exception) {
            AppPrefs.setLastStatus(this, "Gagal menjalankan layanan deteksi: ${e.message ?: "kesalahan sistem"}")
            toast("Gagal memulai deteksi layar")
        }
    }

    private fun startStartupPermissionFlow() {
        if (startupPermissionFlowStarted) return
        startupPermissionFlowStarted = true

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                502
            )
        } else {
            openListenerAccessIfNeeded()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 502) {
            refreshStatus()
            window.decorView.post { openListenerAccessIfNeeded() }
        }
    }

    private fun openListenerAccessIfNeeded() {
        if (AppPrefs.getOperationMode(this) != "CHAT" || !AppPrefs.isEnabled(this)) {
            refreshStatus()
            return
        }
        if (hasNotificationListenerAccess()) {
            refreshStatus()
            return
        }

        if (listenerSettingsOpenedThisLaunch) return
        listenerSettingsOpenedThisLaunch = true

        toast("Aktifkan sakelar NDRAZY AI pada halaman berikutnya")
        openListenerAccessSettings()
    }

    private fun openListenerAccessSettings() {
        val component = ComponentName(this, AiNotificationListener::class.java)

        try {
            val intent = if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                    putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        component.flattenToString()
                    )
                }
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }

            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {
                toast("Halaman Akses Notifikasi tidak dapat dibuka")
            }
        }
    }

    private fun hasNotificationListenerAccess(): Boolean {
        val component = ComponentName(this, AiNotificationListener::class.java)

        return if (Build.VERSION.SDK_INT >= 27) {
            getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(component)
        } else {
            Settings.Secure.getString(
                contentResolver,
                "enabled_notification_listeners"
            ).orEmpty().split(':').any {
                ComponentName.unflattenFromString(it) == component
            }
        }
    }

    private fun requestAnswerNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 501)
        } else {
            toast("Izin notifikasi sudah tersedia")
            refreshStatus()
        }
    }

    private fun refreshStatus() {
        val granted = hasNotificationListenerAccess()
        val notificationAllowed = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val keyReady = SecureApiKeyStore.hasKey(this)

        accessStatus.text = buildString {
            append("Akses pembaca: ")
            append(if (granted) "AKTIF" else "BELUM DIIZINKAN")
            append("\nNotifikasi jawaban: ")
            append(if (notificationAllowed) "DIIZINKAN" else "BELUM DIIZINKAN")
            append("\nAPI key: ")
            append(if (keyReady) "TERSIMPAN" else "BELUM ADA")
            append("\nMode operasi: ")
            append(if (AppPrefs.getOperationMode(this@MainActivity) == "SCREEN") "DETEKSI LAYAR" else "TANYA JAWAB NOTIFIKASI")
            append("\nPemantauan notifikasi masuk: ")
            append(if (AppPrefs.isEnabled(this@MainActivity)) "AKTIF" else "NONAKTIF")
            append("\nSesi rekam layar: ")
            append(if (ScreenDetectionService.running) "BERJALAN" else "BERHENTI")
            append("\nAI notifikasi: ")
            append(if (AppPrefs.isAiNotificationsEnabled(this@MainActivity)) "AKTIF" else "DIJEDA")
        }
        activityStatus.text = AppPrefs.getLastStatus(this)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.rgb(38, 52, 74))
        }
        clipToPadding = false
    }

    private fun sectionHeading(value: String) = text(value, 12f, blue, Typeface.BOLD).apply {
        letterSpacing = 0.1f
    }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        style: Int = Typeface.NORMAL
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = Typeface.create("sans-serif", style)
        includeFontPadding = true
    }

    private fun editField(hintText: String, password: Boolean = false): EditText = EditText(this).apply {
        hint = hintText
        setTextColor(white)
        setHintTextColor(muted)
        textSize = 14f
        setSingleLine(true)
        inputType = if (password) {
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            android.text.InputType.TYPE_CLASS_TEXT
        }
        setPadding(dp(12), dp(2), dp(12), dp(2))
        background = rounded(surfaceSoft, 12)
    }

    private fun actionButton(label: String, primary: Boolean): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setTextColor(if (primary) Color.WHITE else white)
        background = rounded(if (primary) blue else surfaceSoft, 12)
        minHeight = dp(46)
        stateListAnimator = null
        setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun spacedParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            if (top > 0) topMargin = dp(top)
            if (bottom > 0) bottomMargin = dp(bottom)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_SCREEN_CAPTURE = 7401
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun hideKeyboard() {
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        manager.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }
}
