package id.ndrazy.aireply

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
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
    private lateinit var autoSendSwitch: Switch
    private lateinit var testResult: TextView
    private val testWorker = Executors.newSingleThreadExecutor()
    private var startupPermissionFlowStarted = false
    private var listenerSettingsOpenedThisLaunch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = background
        window.navigationBarColor = background
        window.decorView.systemUiVisibility = 0
        setContentView(buildScreen())
        refreshStatus()
        window.decorView.post { startStartupPermissionFlow() }
    }

    override fun onResume() {
        super.onResume()
        if (::accessStatus.isInitialized) refreshStatus()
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
            text = "AI REPLY"
            setTextColor(white)
            textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.04f
        }
        content.addView(brand)
        content.addView(text(
            "NOTIFICATION ANSWER ASSISTANT",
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
            "AI memindai teks notifikasi yang terlihat, mendeteksi pertanyaan, lalu mengirim hasilnya sebagai notifikasi jawaban di HP.",
            13f,
            muted
        ), spacedParams(top = 8))

        enabledSwitch = Switch(this).apply {
            text = "Aktifkan AI otomatis"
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

        autoSendSwitch = Switch(this).apply {
            text = "Balas pengirim otomatis"
            textSize = 15f
            setTextColor(white)
            isChecked = AppPrefs.isAutoSendEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                AppPrefs.setAutoSendEnabled(this@MainActivity, checked)
                if (checked) toast("Balasan hanya terkirim jika notifikasi punya tombol Balas")
            }
        }
        behaviorCard.addView(autoSendSwitch, spacedParams(top = 10))
        behaviorCard.addView(text(
            "Jika aktif, jawaban juga dikirim ke pengirim melalui tombol balas cepat yang disediakan aplikasi chat. Fitur ini nonaktif secara default.",
            11f,
            muted
        ), spacedParams(top = 3))
        behaviorCard.addView(text(
            "Hanya notifikasi dengan teks yang terdeteksi sebagai pertanyaan. Kode OTP, password, PIN, dan pesan verifikasi dilewati.",
            11f,
            muted
        ), spacedParams(top = 10))
        content.addView(behaviorCard, spacedParams(bottom = 12))

        val answerCard = card()
        answerCard.addView(sectionHeading("FORMAT JAWABAN"))
        answerCard.addView(text("Pilih cara AI menyusun jawaban.", 12f, muted), spacedParams(top = 6))
        val modes = listOf(
            "AUTO · pilihan ganda = huruf, lainnya = singkat",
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
        modelInput = editField("openrouter/auto")
        modelInput.setText(AppPrefs.getModel(this))
        apiCard.addView(modelInput, spacedParams(top = 6))
        apiCard.addView(text(
            "Mode Auto memakai openrouter/auto. Kamu bisa mengganti model dengan slug dari OpenRouter.",
            11f,
            muted
        ), spacedParams(top = 6))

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
            "Akses membaca notifikasi berbeda dari izin notifikasi biasa. Saat aplikasi dibuka, AI Reply akan otomatis meminta izin yang diperlukan. Aktifkan sakelar AI Reply pada halaman Akses Notifikasi Android.",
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

        val testNotificationButton = actionButton("TES NOTIFIKASI AI REPLY", primary = false)
        testNotificationButton.setOnClickListener {
            val shown = AnswerNotifications.show(
                this,
                "UJI NOTIFIKASI",
                "Jika pesan ini muncul, izin notifikasi AI Reply sudah berfungsi."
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
            "Teks notifikasi yang terdeteksi sebagai pertanyaan diproses oleh model OpenRouter untuk menghasilkan jawaban. Riwayat isi pesan tidak disimpan oleh aplikasi. API key dienkripsi dengan Android Keystore. Balas otomatis hanya bisa bekerja pada aplikasi yang menyediakan aksi Quick Reply; aplikasi lain tetap hanya menampilkan notifikasi jawaban.",
            12f,
            muted
        ), spacedParams(top = 8))
        content.addView(privacyCard, spacedParams(bottom = 12))

        content.addView(text(
            "AI REPLY  ·  ANDROID  ·  v1.0.0",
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
        val model = modelInput.text?.toString()?.trim().orEmpty().ifBlank { "openrouter/auto" }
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
        toast("Pengaturan disimpan")
    }

    private fun testApi() {
        val enteredKey = apiKeyInput.text?.toString()?.trim().orEmpty()
        val key = if (enteredKey.isNotBlank()) enteredKey else SecureApiKeyStore.load(this)
        if (key.isNullOrBlank()) {
            toast("Masukkan API key terlebih dahulu")
            return
        }
        val model = modelInput.text?.toString()?.trim().orEmpty().ifBlank { "openrouter/auto" }
        val mode = when (modeSpinner.selectedItemPosition) {
            1 -> "LETTER"
            2 -> "SHORT"
            else -> "AUTO"
        }
        testResult.text = "Menghubungi OpenRouter..."
        testWorker.execute {
            try {
                val result = OpenRouterClient.answer(
                    key,
                    model,
                    mode,
                    "Ibu kota Indonesia adalah ...\nA. Bandung\nB. Jakarta\nC. Medan\nD. Surabaya"
                )
                runOnUiThread { testResult.text = "Berhasil · Jawaban tes: $result" }
            } catch (e: Exception) {
                val message = e.message?.take(140) ?: "Koneksi gagal"
                runOnUiThread { testResult.text = "Gagal · $message" }
            }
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
        if (hasNotificationListenerAccess()) {
            refreshStatus()
            return
        }

        if (listenerSettingsOpenedThisLaunch) return
        listenerSettingsOpenedThisLaunch = true

        toast("Aktifkan sakelar AI REPLY pada halaman berikutnya")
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
            append("\nAI otomatis: ")
            append(if (AppPrefs.isEnabled(this@MainActivity)) "AKTIF" else "NONAKTIF")
        }
        activityStatus.text = AppPrefs.getLastStatus(this)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(surface, 18)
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

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun hideKeyboard() {
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        manager.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }
}
