package id.ndrazy.aireply

import android.content.Context

object AppPrefs {
    private const val FILE = "ai_reply_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO_SEND = "auto_send"
    private const val KEY_MODEL = "model"
    private const val KEY_MODE = "mode"
    private const val KEY_LAST_STATUS = "last_status"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isAutoSendEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SEND, false)

    fun setAutoSendEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SEND, enabled).apply()
    }

    fun getModel(context: Context): String =
        prefs(context).getString(KEY_MODEL, "openrouter/auto") ?: "openrouter/auto"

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

    fun getLastStatus(context: Context): String =
        prefs(context).getString(KEY_LAST_STATUS, "Belum ada pertanyaan diproses")
            ?: "Belum ada pertanyaan diproses"
}
