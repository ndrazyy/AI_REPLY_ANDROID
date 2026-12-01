package id.ndrazy.aireply

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.Executors

class AiNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        AppPrefs.setLastStatus(this, "Akses notifikasi tersambung")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        if (sbn.packageName == packageName) return
        if (!AppPrefs.isEnabled(this)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val replyAction = findReplyAction(notification)
        val messageText = extractMessageText(notification)
        if (messageText.isBlank()) return

        // Process readable notification text only when it looks like an actual question.
        // Quick-reply actions are optional; without one, the answer is still shown locally.
        if (!MessageRules.isEligibleQuestion(messageText)) return

        val sender = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.takeIf { it.isNotBlank() } ?: sbn.packageName
        val fingerprint = fingerprint(sbn.packageName, sbn.key, messageText)
        if (!SeenMessages.add(fingerprint)) return

        worker.execute {
            val apiKey = SecureApiKeyStore.load(this)
            if (apiKey.isNullOrBlank()) {
                AppPrefs.setLastStatus(this, "API key belum disimpan")
                return@execute
            }
            try {
                val answer = OpenRouterClient.answer(
                    apiKey = apiKey,
                    model = AppPrefs.getModel(this),
                    mode = AppPrefs.getMode(this),
                    question = messageText
                )

                var autoSent = false
                if (AppPrefs.isAutoSendEnabled(this) && replyAction != null) {
                    autoSent = sendQuickReply(replyAction, answer)
                }
                AnswerNotifications.show(this, sender, answer)
                AppPrefs.setLastStatus(
                    this,
                    if (autoSent) "Jawaban dibuat dan dikirim ke $sender"
                    else "Jawaban dari $sender siap di notifikasi"
                )
            } catch (e: Exception) {
                val reason = e.message?.take(100).orEmpty().ifBlank { "periksa koneksi atau API key" }
                AppPrefs.setLastStatus(this, "Gagal menjawab: $reason")
            }
        }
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
                    val latest = messages.lastOrNull { !it.text.isNullOrBlank() }
                    if (latest?.text?.isNotBlank() == true) return latest.text.toString().take(2500)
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

    private fun sendQuickReply(action: Notification.Action, answer: String): Boolean {
        return try {
            val remoteInputs = action.remoteInputs ?: return false
            val input = remoteInputs.firstOrNull { it.allowFreeFormInput && it.resultKey.isNotBlank() }
                ?: return false
            val fillInIntent = Intent()
            val results = Bundle().apply { putCharSequence(input.resultKey, answer) }
            RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, results)
            action.actionIntent.send(this, 0, fillInIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun fingerprint(packageName: String, key: String, text: String): String {
        val raw = "$packageName|$key|$text".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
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
