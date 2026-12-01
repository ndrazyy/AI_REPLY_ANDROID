package id.ndrazy.aireply

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.util.LinkedHashMap

class AiNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        AppPrefs.setLastStatus(this, "Akses notifikasi tersambung")
        if (SecureApiKeyStore.hasKey(this) && AppPrefs.getOperationMode(this) == "CHAT") {
            QuestionRequestNotifications.showChatLauncher(this)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        if (sbn.packageName == packageName) return
        if (AppPrefs.getOperationMode(this) != "CHAT") return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val sender = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.takeIf { it.isNotBlank() } ?: sbn.packageName
        val messageText = extractMessageText(notification)

        if (!AppPrefs.isEnabled(this)) {
            AppPrefs.setLastStatus(this, "Pemantauan notifikasi NONAKTIF. Aktifkan sakelar pemantauan di NDRAZY AI.")
            return
        }
        if (messageText.isBlank()) {
            AppPrefs.setLastStatus(this, "Notifikasi dari $sender diterima, tetapi teks tidak tersedia. Periksa pratinjau notifikasi aplikasi sumber.")
            return
        }
        val replyAction = findReplyAction(notification)

        if (MessageRules.isSensitiveMessage(messageText)) {
            AppPrefs.setLastStatus(this, "Notifikasi dari $sender dilewati karena berisi kemungkinan OTP, password, atau PIN")
            return
        }
        if (!MessageRules.isEligibleQuestion(messageText) && replyAction == null) {
            AppPrefs.setLastStatus(this, "Pesan dari $sender dilewati: bukan pertanyaan dan tidak memiliki tombol Quick Reply")
            return
        }
        val actionSignature = replyAction?.remoteInputs
            ?.joinToString(",") { it.resultKey }
            ?: "no-quick-reply"
        val fingerprint = fingerprint(sbn.packageName, sbn.key, messageText, actionSignature)
        if (!SeenMessages.add(fingerprint)) return

        val shown = QuestionRequestNotifications.show(
            this,
            sender,
            messageText,
            replyAction
        )

        AppPrefs.setLastStatus(
            this,
            if (shown) {
                if (replyAction != null) "Pesan dari $sender terdeteksi dengan Quick Reply. Buka notifikasi NDRAZY AI dan tekan TANYA JAWABAN."
                else "Pertanyaan dari $sender menunggu tombol TANYA JAWABAN. Pesan asal tidak memiliki Quick Reply."
            } else "Gagal menampilkan permintaan jawaban. Periksa izin dan kanal notifikasi NDRAZY AI."
        )
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        return notification.actions?.firstOrNull { action ->
            action.actionIntent != null && action.remoteInputs?.any { it.allowFreeFormInput } == true
        }
    }

    private fun extractMessageText(notification: Notification): String {
        val extras = notification.extras ?: return ""
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!bundles.isNullOrEmpty()) {
                try {
                    val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles)
                    val recentText = messages.takeLast(5)
                        .mapNotNull { it.text?.toString()?.takeIf { value -> value.isNotBlank() } }
                        .joinToString("\n")
                    if (recentText.isNotBlank()) return recentText.take(2500)
                } catch (_: Exception) {
                    // Fall through to the standard notification text fields.
                }
            }
        }

        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!lines.isNullOrEmpty()) {
            val joined = lines.joinToString("\n") { it?.toString().orEmpty() }
                .trim()
            if (joined.isNotBlank()) return joined.take(2500)
        }

        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        if (big.isNotBlank()) return big.take(2500)
        return extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.take(2500).orEmpty()
    }

    private fun fingerprint(
        packageName: String,
        key: String,
        text: String,
        actionSignature: String
    ): String {
        val raw = "$packageName|$key|$text|$actionSignature".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it) }
    }

}

/** Small in-memory de-duplication window. Message text is not written to disk. */
private object SeenMessages {
    private const val MAX_ENTRIES = 200
    private const val MAX_AGE_MS = 10 * 60 * 1000L
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun add(fingerprint: String): Boolean {
        val now = System.currentTimeMillis()
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value > MAX_AGE_MS) iterator.remove()
        }
        if (seen.containsKey(fingerprint)) return false
        seen[fingerprint] = now
        while (seen.size > MAX_ENTRIES) {
            val first = seen.entries.iterator()
            if (first.hasNext()) {
                first.next()
                first.remove()
            } else break
        }
        return true
    }
}
