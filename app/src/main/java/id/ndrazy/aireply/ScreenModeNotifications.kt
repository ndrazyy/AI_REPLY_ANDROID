package id.ndrazy.aireply

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object ScreenModeNotifications {
    private const val CHANNEL_ID = "ai_reply_screen_ready"
    private const val NOTIFICATION_ID = 9199
    const val EXTRA_START_SCREEN_MODE = "start_screen_mode_from_notification"

    fun showLauncher(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled() || !SecureApiKeyStore.hasKey(context)) return false
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Kontrol Deteksi Layar", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Tombol untuk memulai sesi deteksi layar NDRAZY AI" }
            )
        }
        val startIntent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_START_SCREEN_MODE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val startPending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            startIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ai)
            .setContentTitle("NDRAZY AI · Mode Deteksi Layar")
            .setContentText("Sesi layar belum berjalan · tekan HIDUPKAN DETEKSI untuk memberi izin Android.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(R.drawable.ic_stat_ai, "HIDUPKAN DETEKSI", startPending).build()
            )
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: Exception) { false }
    }

    fun hideLauncher(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(NOTIFICATION_ID)
        } catch (_: Exception) { }
    }
}
