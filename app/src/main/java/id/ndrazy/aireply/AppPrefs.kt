package id.ndrazy.aireply

import android.content.Context

object AppPrefs {
    private const val FILE = "ai_reply_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SCREEN_AI_ENABLED = "screen_ai_notifications_enabled"
    private const val KEY_OPERATION_MODE = "operation_mode"
    private const val KEY_MODEL = "model"
    private const val KEY_MODE = "mode"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_HANDLED_NOTIFICATIONS = "handled_notification_fingerprints"
    private const val HANDLED_TTL_MS = 24 * 60 * 60 * 1000L
    private const val MAX_HANDLED_FINGERPRINTS = 200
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

    /** Controls AI analysis/answer notifications only; it must never stop MediaProjection. */
    fun isScreenAiEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SCREEN_AI_ENABLED, true)

    fun setScreenAiEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCREEN_AI_ENABLED, enabled).apply()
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

    /** Stores hashes only (never message text) to prevent answered active notifications reappearing. */
    @Synchronized
    fun wasNotificationHandled(context: Context, fingerprint: String): Boolean {
        if (fingerprint.isBlank()) return false
        val store = prefs(context)
        val now = System.currentTimeMillis()
        val entries = store.getStringSet(KEY_HANDLED_NOTIFICATIONS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val valid = entries.mapNotNull { decodeHandledEntry(it) }
            .filter { now - it.first in 0..HANDLED_TTL_MS }
        if (valid.size != entries.size) {
            store.edit().putStringSet(KEY_HANDLED_NOTIFICATIONS, valid.map { encodeHandledEntry(it.first, it.second) }.toSet()).apply()
        }
        return valid.any { it.second == fingerprint }
    }

    @Synchronized
    fun markNotificationHandled(context: Context, fingerprint: String) {
        if (fingerprint.isBlank()) return
        val store = prefs(context)
        val now = System.currentTimeMillis()
        val entries = store.getStringSet(KEY_HANDLED_NOTIFICATIONS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val valid = entries.mapNotNull { decodeHandledEntry(it) }
            .filter { now - it.first in 0..HANDLED_TTL_MS }
            .filterNot { it.second == fingerprint }
            .plus(now to fingerprint)
            .sortedBy { it.first }
            .takeLast(MAX_HANDLED_FINGERPRINTS)
        store.edit()
            .putStringSet(KEY_HANDLED_NOTIFICATIONS, valid.map { encodeHandledEntry(it.first, it.second) }.toSet())
            .apply()
    }

    /** Keep a short rolling log of model selection and fallback attempts. */
    @Synchronized
    fun addModelLog(context: Context, line: String) {
        val store = prefs(context)
        val old = store.getString(KEY_MODEL_LOG, "").orEmpty()
        val entries = (listOf(line) + old.lines().filter { it.isNotBlank() }).take(30)
        store.edit().putString(KEY_MODEL_LOG, entries.joinToString("\n")).apply()
    }

    /** Reuse the free-model list for six hours to avoid repeated discovery requests. */
    fun getCachedFreeModels(context: Context): List<String>? {
        val store = prefs(context)
        val savedAt = store.getLong(KEY_FREE_MODELS_TIME, 0L)
        if (System.currentTimeMillis() - savedAt > 6 * 60 * 60 * 1000L) return null
        return store.getString(KEY_FREE_MODELS, "").orEmpty()
            .lines().filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
    }

    fun setCachedFreeModels(context: Context, models: List<String>) {
        prefs(context).edit()
            .putString(KEY_FREE_MODELS, models.joinToString("\n"))
            .putLong(KEY_FREE_MODELS_TIME, System.currentTimeMillis())
            .apply()
    }

    fun getModelLog(context: Context): String =
        prefs(context).getString(KEY_MODEL_LOG, "Belum ada aktivitas model")
            ?: "Belum ada aktivitas model"

    private fun encodeHandledEntry(timestamp: Long, fingerprint: String): String = "$timestamp|$fingerprint"

    private fun decodeHandledEntry(value: String): Pair<Long, String>? {
        val separator = value.indexOf('|')
        if (separator <= 0 || separator == value.lastIndex) return null
        val timestamp = value.substring(0, separator).toLongOrNull() ?: return null
        val fingerprint = value.substring(separator + 1)
        return if (fingerprint.isBlank()) null else timestamp to fingerprint
    }
}
