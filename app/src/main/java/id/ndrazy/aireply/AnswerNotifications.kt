package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast

object AnswerNotifications {
    private const val CHANNEL_ID = "ai_reply_answers"

    fun show(context: Context, sender: String, answer: String): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) {
            AppPrefs.setLastStatus(context, "Notifikasi AI Reply diblokir di pengaturan aplikasi")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jawaban AI",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Jawaban singkat dari AI Reply untuk pertanyaan di notifikasi"
            }
            manager.createNotificationChannel(channel)
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
                AppPrefs.setLastStatus(context, "Kanal Jawaban AI dibisukan. Aktifkan kanal ini di pengaturan notifikasi AI Reply")
                return false
            }
        }

        val openIntent = Intent(context, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            context,
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val copyIntent = Intent(context, CopyAnswerReceiver::class.java)
            .putExtra(CopyAnswerReceiver.EXTRA_ANSWER, answer)
        val copyPending = PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt() + 1,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("Jawaban AI · ${sender.take(45)}")
            .setContentText(answer)
            .setStyle(Notification.BigTextStyle().bigText(answer))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(R.drawable.ic_stat_ai, "SALIN", copyPending).build())
            .build()

        return try {
            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            true
        } catch (_: SecurityException) {
            AppPrefs.setLastStatus(context, "Jawaban siap, tetapi izin notifikasi aplikasi belum diberikan")
            false
        }
    }
}

class CopyAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val answer = intent.getStringExtra(EXTRA_ANSWER).orEmpty()
        if (answer.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Jawaban AI", answer))
        Toast.makeText(context, "Jawaban disalin", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_ANSWER = "answer"
    }
}
