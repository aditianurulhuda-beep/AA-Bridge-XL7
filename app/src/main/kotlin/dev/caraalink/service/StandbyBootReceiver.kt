package dev.caraalink.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.aditixl7.R
import dev.caraalink.MainActivity
import dev.caraalink.settings.AppSettings

/** The boot reminder is posted only on a real boot broadcast while standby was on. */
internal fun shouldPostStandbyResume(action: String?, standbyEnabled: Boolean): Boolean =
    action == Intent.ACTION_BOOT_COMPLETED && standbyEnabled

/**
 * The boot reminder's open-app PendingIntent. Its own request code and
 * action keep it from ever being conflated with the FGS or retry
 * PendingIntents (PendingIntent identity ignores extras).
 */
internal fun standbyResumePendingIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        REQUEST_STANDBY_RESUME,
        Intent(context, MainActivity::class.java).setAction(ACTION_STANDBY_RESUME),
        PendingIntent.FLAG_IMMUTABLE,
    )

internal const val ACTION_STANDBY_RESUME = "dev.caraalink.action.STANDBY_RESUME"
internal const val REQUEST_STANDBY_RESUME = 44

/**
 * After a reboot the standby service is gone (services cannot start from
 * boot), so this only posts a reminder: standby was on, tap to resume.
 * It never starts the service itself.
 */
class StandbyBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (shouldPostStandbyResume(intent.action, AppSettings.standbyEnabled(context))) {
            postResumeReminder(context)
        }
    }

    private fun postResumeReminder(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.fgs_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val open = standbyResumePendingIntent(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.notif_standby_resume_title))
            .setContentText(context.getString(R.string.notif_standby_resume_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private companion object {
        const val CHANNEL_ID = "usb_link"
        const val NOTIFICATION_ID = 5
    }
}
