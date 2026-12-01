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
import android.widget.FrameLayout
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
    private lateinit var pageHost: FrameLayout
    private var currentPage: String = "home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = background
        window.navigationBarColor = background
        window.decorView.systemUiVisibility = 0
        NotificationCleanup.clearStale(this)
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
            setPadding(dp(24), dp(28), dp(24), dp(28))
            setBackgroundColor(this@MainActivity.background)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mark = TextView(this).apply {
            text = "N"
            gravity = Gravity.CENTER
            textSize = 24f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(90, 130, 255), Color.rgb(72, 90, 190))).apply {
                cornerRadius = dp(17).toFloat()
            }
        }
        brand.addView(mark, LinearLayout.LayoutParams(dp(54), dp(54)))
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        brandText.addView(text("NDRAZY AI", 25f, white, Typeface.BOLD))
        brandText.addView(text("SMART NOTIFICATION ASSISTANT", 9f, muted, Typeface.BOLD))
        brand.addView(brandText)
        root.addView(brand)
        root.addView(text("Notifikasi masuk.\nJawaban lebih cepat.", 27f, white, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(34), 0, dp(10))
        })
        root.addView(text("Asisten AI yang membantu kamu memahami pesan dan menjawab langsung dari notifikasi.", 14f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), dp(26))
        })

        val registered = LocalAccountStore.hasAccount(this)
        val panel = card()
        panel.addView(sectionHeading(if (registered) "SELAMAT DATANG KEMBALI" else "MULAI DENGAN AKUN BARU"))
        panel.addView(text(
            if (registered) "Masuk untuk membuka ruang kerja NDRAZY AI." else "Buat akun perangkat untuk menyimpan sesi aplikasi di HP ini.",
            13f, muted
        ), spacedParams(top = 7))
        val user = editField("Nama pengguna")
        if (registered) {
            user.setText(LocalAccountStore.username(this))
            user.isEnabled = false
        }
        panel.addView(user, spacedParams(top = 16))
        val pass = editField("Password minimal 6 karakter", password = true)
        panel.addView(pass, spacedParams(top = 10))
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
        root.addView(text("Akun lokal hanya tersimpan di perangkat ini. Tidak ada sinkronisasi cloud.", 11f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(16), dp(12), 0)
        })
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(this@MainActivity.background)
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(12, 18, 29))
                setStroke(dp(1), Color.rgb(30, 43, 64))
            }
        }
        val mark = TextView(this).apply {
            text = "N"
            gravity = Gravity.CENTER
            textSize = 21f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(93, 132, 255), Color.rgb(72, 90, 190))).apply {
                cornerRadius = dp(14).toFloat()
            }
        }
        topBar.addView(mark, LinearLayout.LayoutParams(dp(44), dp(44)))
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), 0, 0, 0) }
        brand.addView(text("NDRAZY AI", 19f, white, Typeface.BOLD))
        brand.addView(text("SMART NOTIFICATION ASSISTANT", 9f, muted, Typeface.BOLD))
        topBar.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val userChip = text(LocalAccountStore.username(this).take(12), 11f, white, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(8), dp(11), dp(8))
            background = rounded(surface, 18)
        }
        topBar.addView(userChip)
        root.addView(topBar)

        pageHost = FrameLayout(this).apply { setBackgroundColor(this@MainActivity.background) }
        root.addView(pageHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(7), dp(6), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(12, 18, 29))
                setStroke(dp(1), Color.rgb(30, 43, 64))
            }
        }
        listOf(
            Triple("home", "BERANDA", "⌂"),
            Triple("automation", "OTOMATIS", "↻"),
            Triple("models", "MODEL", "◈"),
            Triple("settings", "PENGATURAN", "⚙")
        ).forEach { item ->
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(5), dp(2), dp(5))
                minimumHeight = dp(52)
                tag = "nav_${item.first}"
                setOnClickListener { renderPage(item.first) }
            }
            val symbol = text(item.third, 18f, muted, Typeface.BOLD).apply { gravity = Gravity.CENTER; tag = "nav_symbol_${item.first}" }
            val label = text(item.second, 9f, muted, Typeface.BOLD).apply { gravity = Gravity.CENTER; tag = "nav_label_${item.first}" }
            tab.addView(symbol)
            tab.addView(label, spacedParams(top = 2))
            navigation.addView(tab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(navigation)
        renderPage("home")
        return root
    }

    private fun renderPage(page: String) {
        if (!::pageHost.isInitialized) return
        currentPage = page
        pageHost.removeAllViews()
        val view = when (page) {
            "automation" -> buildAutomationPage()
            "models" -> buildModelsPage()
            "settings" -> buildSettingsPage()
            else -> buildHomePage()
        }
        pageHost.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        listOf("home", "automation", "models", "settings").forEach { key ->
            val selected = key == page
            pageHost.rootView.findViewWithTag<View>("nav_$key")?.background = if (selected) rounded(Color.rgb(24, 36, 58), 12) else null
            pageHost.rootView.findViewWithTag<TextView>("nav_symbol_$key")?.setTextColor(if (selected) blue else muted)
            pageHost.rootView.findViewWithTag<TextView>("nav_label_$key")?.setTextColor(if (selected) white else muted)
        }
        refreshStatus()
        refreshModelLog()
    }

    private fun pageScroll(): Pair<ScrollView, LinearLayout> {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(22))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(this@MainActivity.background)
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        scroll.addView(content)
        return scroll to content
    }

    private fun addPageIntro(content: LinearLayout, eyebrow: String, title: String, subtitle: String) {
        content.addView(sectionHeading(eyebrow))
        content.addView(text(title, 25f, white, Typeface.BOLD).apply {
            setLineSpacing(dp(1).toFloat(), 1f)
            setPadding(0, dp(5), 0, dp(6))
        }, spacedParams(top = 3))
        content.addView(text(subtitle, 13f, muted).apply { setPadding(0, 0, 0, dp(16)) })
    }

    private fun buildHomePage(): View {
        val (scroll, content) = pageScroll()
        val hero = card().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(32, 49, 82), Color.rgb(20, 29, 48))).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.rgb(65, 91, 145))
            }
        }
        hero.addView(text("YOUR SMART NOTIFICATION COMPANION", 9f, Color.rgb(164, 188, 255), Typeface.BOLD))
        hero.addView(text("Notifikasi masuk.\nJawaban lebih cepat.", 27f, white, Typeface.BOLD).apply {
            setLineSpacing(dp(1).toFloat(), 1f)
            setPadding(0, dp(9), 0, dp(8))
        })
        hero.addView(text("Tetap fokus pada aktivitasmu. NDRAZY AI membantu membaca konteks dan menyiapkan jawaban tanpa perlu berpindah aplikasi.", 13f, Color.rgb(202, 213, 232)))
        val openAuto = actionButton("ATUR OTOMATISASI", true)
        openAuto.setOnClickListener { renderPage("automation") }
        hero.addView(openAuto, spacedParams(top = 15))
        content.addView(hero, spacedParams(bottom = 14))

        val overview = card()
        overview.addView(sectionHeading("STATUS PERANGKAT"))
        accessStatus = text("Memeriksa akses dan layanan…", 13f, white)
        overview.addView(accessStatus, spacedParams(top = 10))
        activityStatus = text("Belum ada aktivitas.", 12f, muted)
        overview.addView(activityStatus, spacedParams(top = 8))
        content.addView(overview, spacedParams(bottom = 14))

        val feature = card()
        feature.addView(sectionHeading("RUANG KERJA"))
        feature.addView(text("Pilih cara NDRAZY AI membantu kamu", 17f, white, Typeface.BOLD), spacedParams(top = 5))
        feature.addView(text("Dua mode, satu pusat kendali. Kamu bisa berpindah kapan saja.", 12f, muted), spacedParams(top = 5, bottom = 12))
        val modeChat = actionButton("MODE 1  ·  TANYA JAWAB NOTIFIKASI", AppPrefs.getOperationMode(this) == "CHAT")
        modeChat.setOnClickListener { applyOperationMode("CHAT"); renderPage("automation") }
        feature.addView(modeChat, spacedParams(bottom = 8))
        val modeScreen = actionButton("MODE 2  ·  ANALISIS LAYAR", AppPrefs.getOperationMode(this) == "SCREEN")
        modeScreen.setOnClickListener { applyOperationMode("SCREEN"); renderPage("automation") }
        feature.addView(modeScreen)
        content.addView(feature, spacedParams(bottom = 14))

        val model = card()
        model.addView(sectionHeading("MODEL AI"))
        model.addView(text(AppPrefs.getModel(this), 15f, white, Typeface.BOLD), spacedParams(top = 6))
        model.addView(text("Atur API, model otomatis, dan riwayat pergantian model di satu tempat.", 12f, muted), spacedParams(top = 4))
        val manage = actionButton("KELOLA MODEL & API", false)
        manage.setOnClickListener { renderPage("models") }
        model.addView(manage, spacedParams(top = 12))
        content.addView(model, spacedParams(bottom = 14))
        content.addView(text("NDRAZY AI  ·  Dibuat untuk alur kerja yang lebih praktis", 10f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        return scroll
    }

    private fun buildAutomationPage(): View {
        val (scroll, content) = pageScroll()
        addPageIntro(content, "AUTOMATION CENTER", "Kendali otomatisasi", "Atur sumber yang dipantau, mode analisis, dan izin Android.")

        val modeCard = card()
        modeCard.addView(sectionHeading("MODE OPERASI"))
        modeCard.addView(text("Pilih satu mode utama NDRAZY AI.", 13f, muted), spacedParams(top = 5, bottom = 9))
        operationModeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            val chat = RadioButton(this@MainActivity).apply {
                id = 8101
                text = "MODE 1  ·  TANYA JAWAB NOTIFIKASI"
                textSize = 14f
                setTextColor(white)
                isChecked = AppPrefs.getOperationMode(this@MainActivity) == "CHAT"
            }
            val screen = RadioButton(this@MainActivity).apply {
                id = 8102
                text = "MODE 2  ·  ANALISIS SELURUH LAYAR"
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
                applyOperationMode(selected)
            }
        }
        modeCard.addView(operationModeGroup)
        content.addView(modeCard, spacedParams(bottom = 14))

        val chatCard = card()
        chatCard.addView(sectionHeading("MONITOR NOTIFIKASI MASUK"))
        chatCard.addView(text("NDRAZY AI membaca teks notifikasi yang diizinkan Android. Pesan yang terdeteksi sebagai pertanyaan atau memiliki Quick Reply akan ditampilkan sebagai permintaan jawaban.", 12f, muted), spacedParams(top = 6))
        enabledSwitch = Switch(this).apply {
            text = "Aktifkan pemantauan notifikasi"
            textSize = 14f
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
                    if (checked && !hasNotificationListenerAccess()) openListenerAccessSettings()
                }
            }
        }
        chatCard.addView(enabledSwitch, spacedParams(top = 12))
        chatCard.addView(text("Catatan: Android hanya meneruskan teks yang tersedia pada pratinjau notifikasi. Pesan yang disembunyikan oleh aplikasi sumber tidak dapat dibaca.", 11f, muted), spacedParams(top = 8))
        content.addView(chatCard, spacedParams(bottom = 14))

        val screenCard = card()
        screenCard.addView(sectionHeading("ANALISIS SELURUH LAYAR"))
        screenCard.addView(text("Sesi layar berjalan dengan izin berbagi layar Android. Tombol AI di notifikasi hanya menjeda atau melanjutkan analisis; sesi layar tidak dimulai ulang.", 12f, muted), spacedParams(top = 6, bottom = 10))
        val start = actionButton("MULAI / IZINKAN SESI LAYAR", true)
        start.setOnClickListener { requestScreenCapture() }
        screenCard.addView(start)
        val screenActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val reset = actionButton("RESET PEMBACAAN", false)
        reset.setOnClickListener {
            try {
                startService(Intent(this, ScreenDetectionService::class.java).setAction(ScreenDetectionService.ACTION_RESET))
                toast("Pembacaan direset")
            } catch (_: Exception) { toast("Mulai sesi layar terlebih dahulu") }
        }
        screenActions.addView(reset, LinearLayout.LayoutParams(0, dp(46), 1f))
        val stop = actionButton("AKHIRI SESI", false)
        stop.setOnClickListener {
            stopService(Intent(this, ScreenDetectionService::class.java))
            if (AppPrefs.getOperationMode(this) == "SCREEN") ScreenModeNotifications.showLauncher(this)
            refreshStatus()
            toast("Sesi layar diakhiri")
        }
        val stopLp = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) }
        screenActions.addView(stop, stopLp)
        screenCard.addView(screenActions, spacedParams(top = 9))
        content.addView(screenCard, spacedParams(bottom = 14))

        val permission = card()
        permission.addView(sectionHeading("IZIN ANDROID"))
        permission.addView(text("Agar fitur bekerja stabil, aktifkan akses pembaca notifikasi dan izin notifikasi NDRAZY AI.", 12f, muted), spacedParams(top = 6, bottom = 9))
        val listener = actionButton("BUKA AKSES NOTIFIKASI", true)
        listener.setOnClickListener { openListenerAccessSettings() }
        permission.addView(listener)
        val post = actionButton("IZINKAN NOTIFIKASI JAWABAN", false)
        post.setOnClickListener { requestAnswerNotificationPermission() }
        permission.addView(post, spacedParams(top = 8))
        val test = actionButton("KIRIM NOTIFIKASI UJI", false)
        test.setOnClickListener {
            val shown = AnswerNotifications.show(this, "UJI SISTEM", "Notifikasi NDRAZY AI berhasil dikirim.")
            AppPrefs.setLastStatus(this, if (shown) "Uji notifikasi berhasil" else "Uji notifikasi gagal. Periksa izin dan kanal Android.")
            toast(if (shown) "Notifikasi uji terkirim" else "Notifikasi tidak dapat ditampilkan")
            refreshStatus()
        }
        permission.addView(test, spacedParams(top = 8))
        content.addView(permission)
        return scroll
    }

    private fun buildModelsPage(): View {
        val (scroll, content) = pageScroll()
        addPageIntro(content, "AI ENGINE", "Model & koneksi", "Simpan API key, pilih model, dan pantau pemakaian model cadangan.")

        val apiCard = card()
        apiCard.addView(sectionHeading("OPENROUTER API KEY"))
        apiKeyInput = editField("Tempel API key OpenRouter", password = true)
        apiCard.addView(apiKeyInput, spacedParams(top = 10))
        apiCard.addView(text(
            if (SecureApiKeyStore.hasKey(this)) "API key tersimpan terenkripsi di Android Keystore." else "Belum ada API key tersimpan di perangkat.",
            11f, muted
        ), spacedParams(top = 6))
        apiCard.addView(sectionHeading("MODEL UTAMA"), spacedParams(top = 16))
        modelInput = editField("AUTO GRATIS")
        modelInput.setText(AppPrefs.getModel(this))
        apiCard.addView(modelInput, spacedParams(top = 7))
        apiCard.addView(text("AUTO GRATIS mencoba model gratis yang tersedia dan berpindah ke cadangan ketika model terkena limit atau gangguan sementara.", 11f, muted), spacedParams(top = 6))
        val discover = actionButton("MUAT DAFTAR MODEL GRATIS", false)
        discover.setOnClickListener { discoverModels() }
        apiCard.addView(discover, spacedParams(top = 10))
        testResult = text("Belum ada tes koneksi.", 12f, muted)
        apiCard.addView(testResult, spacedParams(top = 9))
        val test = actionButton("TES KONEKSI OPENROUTER", false)
        test.setOnClickListener { testApi() }
        apiCard.addView(test, spacedParams(top = 8))
        val save = actionButton("SIMPAN PENGATURAN", true)
        save.setOnClickListener { saveSettings() }
        apiCard.addView(save, spacedParams(top = 12))
        val clear = actionButton("HAPUS API KEY", false)
        clear.setOnClickListener {
            SecureApiKeyStore.clear(this)
            stopService(Intent(this, ScreenDetectionService::class.java))
            QuestionRequestNotifications.hideChatLauncher(this)
            ScreenModeNotifications.hideLauncher(this)
            AppPrefs.setOperationMode(this, "CHAT")
            AppPrefs.setEnabled(this, false)
            if (::enabledSwitch.isInitialized) enabledSwitch.isChecked = false
            apiKeyInput.setText("")
            refreshStatus()
            toast("API key dihapus")
        }
        apiCard.addView(clear, spacedParams(top = 8))
        content.addView(apiCard, spacedParams(bottom = 14))

        val format = card()
        format.addView(sectionHeading("GAYA JAWABAN"))
        format.addView(text("Atur seberapa ringkas jawaban yang dikirim ke notifikasi.", 12f, muted), spacedParams(top = 6))
        val modes = listOf(
            "AUTO · pilihan ganda = huruf dan opsi",
            "HURUF SAJA · A / B / C / D / E",
            "JAWABAN SINGKAT · satu kalimat"
        )
        modeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modes)
            setSelection(when (AppPrefs.getMode(this@MainActivity)) { "LETTER" -> 1; "SHORT" -> 2; else -> 0 })
            setOnItemSelectedListener(SimpleItemSelectedListener { position ->
                AppPrefs.setMode(this@MainActivity, when (position) { 1 -> "LETTER"; 2 -> "SHORT"; else -> "AUTO" })
            })
        }
        format.addView(modeSpinner, spacedParams(top = 8))
        content.addView(format, spacedParams(bottom = 14))

        val logs = card()
        logs.addView(sectionHeading("RIWAYAT PERGANTIAN MODEL"))
        logs.addView(text("Log berisi model yang dicoba, hasil request, dan alasan perpindahan.", 11f, muted), spacedParams(top = 5))
        logs.addView(text(AppPrefs.getModelLog(this), 11f, Color.rgb(190, 202, 223)).apply {
            tag = "ndrazy_model_log"
            setTextIsSelectable(true)
            setPadding(0, dp(9), 0, 0)
        }, spacedParams(top = 4))
        val refresh = actionButton("SEGARKAN LOG", false)
        refresh.setOnClickListener { refreshModelLog() }
        logs.addView(refresh, spacedParams(top = 10))
        content.addView(logs)
        return scroll
    }

    private fun buildSettingsPage(): View {
        val (scroll, content) = pageScroll()
        addPageIntro(content, "PREFERENCES", "Pengaturan aplikasi", "Kelola akun perangkat, izin, dan privasi NDRAZY AI.")

        val account = card()
        account.addView(sectionHeading("AKUN PERANGKAT"))
        account.addView(text("${LocalAccountStore.username(this)}\nAkun lokal · hanya tersimpan di perangkat ini", 14f, white, Typeface.BOLD), spacedParams(top = 8))
        val logout = actionButton("KELUAR AKUN", false)
        logout.setOnClickListener { LocalAccountStore.signOut(this); setContentView(buildAuthScreen()) }
        account.addView(logout, spacedParams(top = 12))
        content.addView(account, spacedParams(bottom = 14))

        val diagnostics = card()
        diagnostics.addView(sectionHeading("DIAGNOSTIK NOTIFIKASI"))
        diagnostics.addView(text("Gunakan uji notifikasi untuk memastikan izin Android dan kanal jawaban tidak diblokir.", 12f, muted), spacedParams(top = 6))
        val test = actionButton("KIRIM NOTIFIKASI UJI", true)
        test.setOnClickListener {
            val ok = AnswerNotifications.show(this, "UJI NOTIFIKASI", "NDRAZY AI dapat menampilkan notifikasi.")
            AppPrefs.setLastStatus(this, if (ok) "Notifikasi uji berhasil" else "Notifikasi uji gagal. Periksa izin dan kanal.")
            toast(if (ok) "Notifikasi uji terkirim" else "Notifikasi diblokir")
        }
        diagnostics.addView(test, spacedParams(top = 10))
        content.addView(diagnostics, spacedParams(bottom = 14))

        val privacy = card()
        privacy.addView(sectionHeading("PRIVASI & KETERBATASAN"))
        privacy.addView(text("Mode notifikasi hanya membaca informasi yang disediakan pada notifikasi Android. Mode analisis layar memakai izin MediaProjection dan OCR; teks yang terlihat dikirim ke OpenRouter untuk dianalisis. Layar yang dilindungi aplikasi/DRM dapat tidak tertangkap. Jangan tampilkan PIN, OTP, atau data rahasia.", 12f, muted), spacedParams(top = 8))
        content.addView(privacy, spacedParams(bottom = 14))
        content.addView(text("NDRAZY AI · ANDROID · v2.2.0", 10f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        return scroll
    }

    private fun applyOperationMode(selected: String) {
        if (selected == "SCREEN" && !SecureApiKeyStore.hasKey(this)) {
            toast("Simpan API key OpenRouter terlebih dahulu")
            return
        }
        AppPrefs.setOperationMode(this, selected)
        if (selected == "SCREEN") {
            AppPrefs.setEnabled(this, false)
            if (::enabledSwitch.isInitialized) enabledSwitch.isChecked = false
            QuestionRequestNotifications.hideChatLauncher(this)
            if (!ScreenDetectionService.running) ScreenModeNotifications.showLauncher(this)
            toast("Mode analisis layar dipilih")
        } else {
            stopService(Intent(this, ScreenDetectionService::class.java))
            ScreenModeNotifications.hideLauncher(this)
            if (SecureApiKeyStore.hasKey(this)) QuestionRequestNotifications.showChatLauncher(this)
            toast("Mode tanya jawab notifikasi dipilih")
        }
        refreshStatus()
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
            if (::enabledSwitch.isInitialized) enabledSwitch.isChecked = false
        }
        hideKeyboard()
        refreshStatus()
        if (SecureApiKeyStore.hasKey(this)) {
            if (AppPrefs.getOperationMode(this) == "CHAT") {
                QuestionRequestNotifications.showChatLauncher(this)
            } else if (!ScreenDetectionService.running) {
                ScreenModeNotifications.showLauncher(this)
            }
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
        if (ScreenDetectionService.running) {
            toast("Sesi layar sudah berjalan. Gunakan RESET atau AKHIRI SESI.")
            return
        }
        if (!SecureApiKeyStore.hasKey(this)) {
            toast("Simpan API key OpenRouter terlebih dahulu")
            return
        }
        applyOperationMode("SCREEN")
        if (::operationModeGroup.isInitialized) operationModeGroup.check(8102)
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

        val summary = buildString {
            append("Akses pembaca notifikasi  ·  "); append(if (granted) "AKTIF" else "BELUM AKTIF")
            append("\nNotifikasi jawaban  ·  "); append(if (notificationAllowed) "DIIZINKAN" else "BELUM DIIZINKAN")
            append("\nAPI key  ·  "); append(if (keyReady) "TERSIMPAN" else "BELUM ADA")
            append("\nMode  ·  "); append(if (AppPrefs.getOperationMode(this@MainActivity) == "SCREEN") "ANALISIS LAYAR" else "TANYA JAWAB")
            append("\nPemantauan pesan  ·  "); append(if (AppPrefs.isEnabled(this@MainActivity)) "AKTIF" else "NONAKTIF")
            append("\nSesi layar  ·  "); append(if (ScreenDetectionService.running) "BERJALAN" else "BERHENTI")
            append("\nAI  ·  "); append(if (AppPrefs.isAiNotificationsEnabled(this@MainActivity)) "AKTIF" else "DIJEDA")
        }
        if (currentPage == "home") {
            if (::accessStatus.isInitialized) accessStatus.text = summary
            if (::activityStatus.isInitialized) activityStatus.text = AppPrefs.getLastStatus(this)
        }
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
