package id.ndrazy.aireply

import android.app.NotificationManager
import android.content.Context

object NotificationCleanup {
    /** Remove stale launcher/request/answer notifications left by older app versions. */
    fun clearStale(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.activeNotifications.forEach { active ->
                val keepScreenService = ScreenDetectionService.running && active.id == 9200
                val keepAiRequestService = AiRequestService.running && active.id == 73013
                if (!keepScreenService && !keepAiRequestService) manager.cancel(active.tag, active.id)
            }
        } catch (_: Exception) {
            // Android may temporarily hide activeNotifications before notification access is ready.
        }
        // Explicitly clear the old ID collision from v2.0.0 and the old progress slot.
        try { manager.cancel(71001) } catch (_: Exception) { }
        try { manager.cancel(71002) } catch (_: Exception) { }
    }
}
