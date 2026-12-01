package id.ndrazy.aireply

import android.content.Context

object AppPrefs {
    private const val FILE = "ai_reply_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_OPERATION_MODE = "operation_mode"
    private const val KEY_MODEL = "model"
    private const val KEY_MODE = "mode"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_AI_NOTIFICATIONS_ENABLED = "ai_notifications_enabled"
    private const val KEY_MODEL_LOG = "model_log"
    private const val KEY_FREE_MODELS = "free_models_cache"
    private const val KEY_FREE_MODELS_TIME = "free_models_cache_time"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getOperationMode(context: Context): String =
        prefs(context).getString(KEY_OPERATION_MODE, "CHAT") ?: "CHAT"

    fun setOperationMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_OPERATION_MODE, if (mode == "SCREEN") "SCREEN" else "CHAT").apply()
    }

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getModel(context: Context): String =
        prefs(context).getString(KEY_MODEL, "AUTO GRATIS") ?: "AUTO GRATIS"

    fun setModel(context: Context, model: String) {
        prefs(context).edit().putString(KEY_MODEL, model).apply()
    }

    fun getMode(context: Context): String =
        prefs(context).getString(KEY_MODE, "AUTO") ?: "AUTO"

    fun setMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_MODE, mode).apply()
    }

    fun setLastStatus(context: Context, status: String) {
        prefs(context).edit().putString(KEY_LAST_STATUS, status).apply()
    }

    // Pause AI responses without stopping the MediaProjection screen-capture session.
    fun isAiNotificationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AI_NOTIFICATIONS_ENABLED, true)

    fun setAiNotificationsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AI_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    @Synchronized
    fun addModelLog(context: Context, line: String) {
        val old = prefs(context).getString(KEY_MODEL_LOG, "").orEmpty()
        val entries = (listOf(line) + old.lines().filter { it.isNotBlank() }).take(30)
        prefs(context).edit().putString(KEY_MODEL_LOG, entries.joinToString("\n")).apply()
    }

    fun getCachedFreeModels(context: Context): List<String>? {
        val p = prefs(context)
        val savedAt = p.getLong(KEY_FREE_MODELS_TIME, 0L)
        if (System.currentTimeMillis() - savedAt > 6 * 60 * 60 * 1000L) return null
        val raw = p.getString(KEY_FREE_MODELS, "").orEmpty()
        return raw.lines().filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
    }

    fun setCachedFreeModels(context: Context, models: List<String>) {
        prefs(context).edit().putString(KEY_FREE_MODELS, models.joinToString("\n"))
            .putLong(KEY_FREE_MODELS_TIME, System.currentTimeMillis()).apply()
    }

    fun getModelLog(context: Context): String =
        prefs(context).getString(KEY_MODEL_LOG, "Belum ada aktivitas model") ?: "Belum ada aktivitas model"

    fun getLastStatus(context: Context): String =
        prefs(context).getString(KEY_LAST_STATUS, "Belum ada pertanyaan diproses")
            ?: "Belum ada pertanyaan diproses"
}
