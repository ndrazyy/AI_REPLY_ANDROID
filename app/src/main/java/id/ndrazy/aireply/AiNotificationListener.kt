package id.ndrazy.aireply

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.util.LinkedHashMap

class AiNotificationListener : NotificationListenerService() {
    private companion object {
        const val MAX_REPLAY_AGE_MS = 3 * 60 * 1000L
        const val DUPLICATE_BUCKET_MS = 5000L
    }
    override fun onListenerConnected() {
        super.onListenerConnected()
        AppPrefs.setLastStatus(this, "Akses notifikasi tersambung. Memeriksa notifikasi terbaru…")
        if (SecureApiKeyStore.hasKey(this) && AppPrefs.getOperationMode(this) == "CHAT") {
            QuestionRequestNotifications.showChatLauncher(this)
        }
        // Recover recent messages that were posted while Android was reconnecting this listener.
        // Only replay recent active notifications; never replay the entire notification history.
        try {
            activeNotifications
                ?.filter { System.currentTimeMillis() - it.postTime <= MAX_REPLAY_AGE_MS }
                ?.sortedBy { it.postTime }
                ?.forEach { active ->
                    try { handlePostedNotification(active, replay = true) }
                    catch (_: Exception) { /* One malformed notification must not kill the listener. */ }
                }
        } catch (_: Exception) {
            AppPrefs.setLastStatus(this, "Listener tersambung, tetapi daftar notifikasi aktif tidak dapat dibaca.")
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        AppPrefs.setLastStatus(this, "Akses notifikasi terputus. NDRAZY AI meminta Android menyambungkan ulang.")
        try {
            NotificationListenerService.requestRebind(ComponentName(this, AiNotificationListener::class.java))
        } catch (_: Exception) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        try {
            handlePostedNotification(sbn, replay = false)
        } catch (e: Exception) {
            AppPrefs.setLastStatus(this, "Gagal membaca notifikasi sumber: ${e.message?.take(90) ?: "format tidak didukung"}")
        }
    }

    private fun handlePostedNotification(sbn: StatusBarNotification, replay: Boolean) {
        if (sbn.packageName == packageName) return
        if (AppPrefs.getOperationMode(this) != "CHAT" || !AppPrefs.isEnabled(this)) return
        if (replay && System.currentTimeMillis() - sbn.postTime > MAX_REPLAY_AGE_MS) return

        val notification = sbn.notification ?: return
        // Do not discard group summaries: some chat apps put the only readable preview there.
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val sender = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.takeIf { it.isNotBlank() } ?: sbn.packageName
        val messageText = extractMessageText(notification)

        if (messageText.isBlank()) {
            AppPrefs.setLastStatus(this, "Notifikasi dari $sender diterima, tetapi teks tidak tersedia. Aktifkan pratinjau pesan di aplikasi sumber.")
            return
        }
        val replyAction = findReplyAction(notification)

        if (MessageRules.isSensitiveMessage(messageText)) {
            AppPrefs.setLastStatus(this, "Notifikasi dari $sender dilewati karena berisi kemungkinan OTP, password, atau PIN")
            return
        }
        if (!MessageRules.isEligibleQuestion(messageText) && replyAction == null) {
            AppPrefs.setLastStatus(this, "Pesan dari $sender belum terdeteksi sebagai pertanyaan. Teks tetap tidak dikirim.")
            return
        }
        val actionSignature = replyAction?.remoteInputs
            ?.joinToString(",") { it.resultKey }
            ?: "no-quick-reply"
        // Use content + sender + short time bucket rather than notification key. Group summary
        // and child notifications can have different keys while carrying the same message.
        val fingerprint = fingerprint(
            sbn.packageName,
            sender,
            messageText,
            actionSignature,
            sbn.postTime / DUPLICATE_BUCKET_MS
        )
        if (SeenMessages.contains(fingerprint)) return

        val shown = QuestionRequestNotifications.show(this, sender, messageText, replyAction)
        // Only suppress a duplicate after Android accepted the notification. If permission/channel
        // blocks the first attempt, a later update or listener reconnect can retry it.
        if (shown) SeenMessages.add(fingerprint)

        AppPrefs.setLastStatus(
            this,
            if (shown) {
                if (replay) "Notifikasi terbaru dari $sender dipulihkan setelah listener tersambung."
                else if (replyAction != null) "Pesan dari $sender terdeteksi dengan Quick Reply. Tekan TANYA JAWABAN."
                else "Pertanyaan dari $sender menunggu tombol TANYA JAWABAN."
            } else "Gagal menampilkan permintaan dari $sender. Periksa izin dan kanal Permintaan Jawaban AI."
        )
    }

    private fun fingerprint(
        packageName: String,
        sender: String,
        text: String,
        actionSignature: String,
        timeBucket: Long
    ): String {
        val raw = "$packageName|$sender|$text|$actionSignature|$timeBucket".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it) }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        return notification.actions?.firstOrNull { action ->
            action.actionIntent != null && action.remoteInputs?.any { it.allowFreeFormInput } == true
        }
    }

    private fun extractMessageText(notification: Notification): String {
        val extras = notification.extras ?: return ""
        val parts = LinkedHashSet<String>()

        if (android.os.Build.VERSION.SDK_INT >= 24) {
            val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!bundles.isNullOrEmpty()) {
                try {
                    val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles)
                    messages.takeLast(6).forEach { message ->
                        message.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
                    }
                } catch (_: Exception) { }
            }
        }

        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
            line?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        }
        listOf(
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_SUB_TEXT
        ).forEach { key ->
            extras.getCharSequence(key)?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        }
        return parts.joinToString("\n").take(3500)
    }

}

/** Small in-memory de-duplication window. Message text is not written to disk. */
private object SeenMessages {
    private const val MAX_ENTRIES = 200
    private const val MAX_AGE_MS = 10 * 60 * 1000L
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun contains(fingerprint: String): Boolean {
        prune()
        return seen.containsKey(fingerprint)
    }

    @Synchronized
    fun add(fingerprint: String): Boolean {
        prune()
        if (seen.containsKey(fingerprint)) return false
        seen[fingerprint] = System.currentTimeMillis()
        while (seen.size > MAX_ENTRIES) {
            val first = seen.entries.iterator()
            if (first.hasNext()) {
                first.next()
                first.remove()
            } else break
        }
        return true
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) if (now - iterator.next().value > MAX_AGE_MS) iterator.remove()
    }
}
