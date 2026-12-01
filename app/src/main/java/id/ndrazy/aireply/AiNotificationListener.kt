package id.ndrazy.aireply

import android.app.Notification
import android.content.ComponentName
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.util.LinkedHashMap

class AiNotificationListener : NotificationListenerService() {
    override fun onCreate() {
        super.onCreate()
        currentListener = this
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        currentListener = this
        AppPrefs.setLastStatus(this, "Akses notifikasi tersambung")
        if (SecureApiKeyStore.hasKey(this) && AppPrefs.getOperationMode(this) == "CHAT") {
            QuestionRequestNotifications.showChatLauncher(this)
        }
        // Some Android/OEM builds bind the listener after a message has already arrived.
        // Re-check active notifications so those messages are not silently missed.
        rescanActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        AppPrefs.setLastStatus(this, "Akses pembaca notifikasi terputus. Android diminta menyambungkan kembali.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(this, AiNotificationListener::class.java)
                )
            } catch (_: Exception) { }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        processNotificationSafely(sbn)
    }

    override fun onDestroy() {
        if (currentListener === this) currentListener = null
        super.onDestroy()
    }

    private fun rescanActiveNotifications() {
        if (!AppPrefs.isEnabled(this) || AppPrefs.getOperationMode(this) != "CHAT") return
        try {
            activeNotifications?.forEach { processNotificationSafely(it) }
        } catch (e: Exception) {
            AppPrefs.setLastStatus(
                this,
                "Gagal memeriksa notifikasi aktif: ${e.message?.take(90) ?: "akses Android"}"
            )
        }
    }

    private fun processNotificationSafely(sbn: StatusBarNotification) {
        try {
            processNotification(sbn)
        } catch (e: Exception) {
            AppPrefs.setLastStatus(
                this,
                "Gagal membaca notifikasi: ${e.message?.take(100) ?: "format tidak didukung"}"
            )
        }
    }

    private fun processNotification(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (AppPrefs.getOperationMode(this) != "CHAT") return
        if (!AppPrefs.isEnabled(this)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        // Do not discard FLAG_ONGOING_EVENT globally: some messaging apps update a valid
        // message notification in place while retaining this flag.

        val extras = notification.extras
        val sender = extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.takeIf { it.isNotBlank() } ?: sbn.packageName
        val messageText = extractMessageText(notification)
        if (messageText.isBlank()) return

        val replyAction = findReplyAction(notification)
        if (MessageRules.isSensitiveMessage(messageText)) {
            AppPrefs.setLastStatus(this, "Notifikasi dari $sender dilewati karena berisi kemungkinan OTP, password, atau PIN")
            return
        }
        if (!MessageRules.isEligibleQuestion(messageText) && replyAction == null) return

        val actionSignature = replyAction?.remoteInputs
            ?.joinToString(",") { it.resultKey }
            ?: "no-quick-reply"
        val fingerprint = fingerprint(sbn.packageName, sbn.key, sbn.postTime, messageText, actionSignature)
        if (AppPrefs.wasNotificationHandled(this, fingerprint)) return
        if (!SeenMessages.shouldShow(fingerprint)) return

        val shown = QuestionRequestNotifications.show(this, sender, messageText, replyAction, fingerprint)
        // A failed post must not poison the de-duplication cache. A later repost/rescan can retry.
        if (shown) SeenMessages.markShown(fingerprint)

        AppPrefs.setLastStatus(
            this,
            if (shown) {
                if (replyAction != null) {
                    "Pesan dari $sender terdeteksi dengan Quick Reply. Buka notifikasi AI Reply dan tekan TANYA JAWABAN."
                } else {
                    "Pertanyaan dari $sender menunggu tombol TANYA JAWABAN. Pesan asal tidak memiliki Quick Reply."
                }
            } else "Gagal menampilkan permintaan jawaban. Periksa izin dan kanal notifikasi AI Reply."
        )
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        return notification.actions?.firstOrNull { action ->
            action.actionIntent != null && action.remoteInputs?.any { it.allowFreeFormInput } == true
        }
    }

    private fun extractMessageText(notification: Notification): String {
        val extras = notification.extras ?: return ""

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!bundles.isNullOrEmpty()) {
                try {
                    val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles)
                    val recentText = messages.takeLast(8)
                        .mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }
                        .joinToString("\n")
                    if (recentText.isNotBlank()) return recentText.take(2500)
                } catch (_: Exception) {
                    // Continue with standard extras used by other notification styles.
                }
            }
        }

        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!lines.isNullOrEmpty()) {
            val joined = lines.joinToString("\n") { it?.toString().orEmpty() }
                .trim()
            if (joined.isNotBlank()) return joined.take(2500)
        }

        val candidates = listOf(
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_INFO_TEXT
        )
        for (key in candidates) {
            val value = extras.getCharSequence(key)?.toString()?.trim().orEmpty()
            if (value.isNotBlank()) return value.take(2500)
        }
        return ""
    }

    private fun fingerprint(
        packageName: String,
        key: String,
        postTime: Long,
        text: String,
        actionSignature: String
    ): String {
        val raw = "$packageName|$key|$postTime|$text|$actionSignature".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        @Volatile private var currentListener: AiNotificationListener? = null

        /** Re-read currently visible messages after the user enables monitoring. */
        fun rescanActiveNotifications() {
            currentListener?.rescanActiveNotifications()
        }
    }
}

/** Message payloads stay in memory only; successful posts are de-duplicated briefly. */
private object SeenMessages {
    private const val MAX_ENTRIES = 250
    private const val MAX_AGE_MS = 45 * 1000L
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun shouldShow(fingerprint: String): Boolean {
        prune()
        return !seen.containsKey(fingerprint)
    }

    @Synchronized
    fun markShown(fingerprint: String) {
        prune()
        seen[fingerprint] = System.currentTimeMillis()
        while (seen.size > MAX_ENTRIES) {
            val iterator = seen.entries.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value > MAX_AGE_MS) iterator.remove()
        }
    }
}
