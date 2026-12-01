package id.ndrazy.aireply

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Removes the source-message request after its AI answer has been available for 30 seconds. */
object NotificationCleanup {
    private const val EXTRA_NOTIFICATION_ID = "request_notification_id_to_dismiss"
    private const val DELAY_MS = 30_000L

    fun schedule(context: Context, notificationId: Int) {
        if (notificationId <= 0) return

        // Prefer Android's own notification timeout. It survives process death and does
        // not depend on an exact-alarm permission or the app staying alive.
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val active = manager.activeNotifications
                ?.firstOrNull { it.id == notificationId }
                ?.notification
            if (active != null) {
                val timed = Notification.Builder.recoverBuilder(context, active)
                    .setTimeoutAfter(DELAY_MS)
                    .setOnlyAlertOnce(true)
                    .build()
                manager.notify(notificationId, timed)
                return
            }
        } catch (_: Exception) { }

        // Fallback for devices that do not expose the active notification to this app.
        val intent = Intent(context, DismissRequestNotificationReceiver::class.java)
            .setAction("${context.packageName}.DISMISS_REQUEST_NOTIFICATION.$notificationId")
            .putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        val pending = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + DELAY_MS
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                @Suppress("DEPRECATION")
                alarm.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (_: SecurityException) {
            // Exact alarms may be restricted on Android 12+. Keep a best-effort 30s cleanup.
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                } else {
                    alarm.set(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                }
            } catch (_: Exception) { }
        } catch (_: Exception) {
            // Do not interfere with the answer flow if the device rejects background alarms.
        }
    }

    internal fun notificationId(intent: Intent): Int =
        intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
}

class DismissRequestNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = NotificationCleanup.notificationId(intent)
        if (id <= 0) return
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(id)
        } catch (_: Exception) { }
    }
}
