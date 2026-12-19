package dev.caraalink.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import dev.aditixl7.R
import dev.caraalink.connection.CarDisplayNames
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.isCarConnected

/**
 * The foreground-service notification builders, extracted from
 * [UsbLinkForegroundService] so the service keeps lifecycle/foreground
 * handling and these stay one small, testable concern.
 */
internal object FgsNotifications {

    fun build(
        context: Context,
        snapshot: ConnectionSnapshot,
        standbyMode: Boolean,
        wirelessTargetName: String?,
    ): Notification {
        val openAppIntent = UsbLinkForegroundService.openAppPendingIntent(context)
        val stopIntent = UsbLinkForegroundService.stopServicePendingIntent(context)

        // Drivers see this on every drive, so plain words; the raw error stays in the logs.
        val carName = CarDisplayNames.sanitizeHeadUnitName(wirelessTargetName ?: snapshot.carName)
            ?: AppSettings.carDisplayName(context)
        val statusText = when {
            standbyMode && snapshot.link == CarLink.NONE -> context.getString(R.string.fgs_standby)
            snapshot.link == CarLink.WIRELESS && snapshot.wireless == WirelessPhase.RECONNECTING ->
                context.getString(R.string.fgs_reconnecting_wireless, carName)
            snapshot.link == CarLink.WIRELESS && snapshot.phase == ConnectionPhase.STREAMING ->
                context.getString(R.string.fgs_connected_wireless, carName)
            else -> cableStatus(context, snapshot)
        }

        val isStreaming = snapshot.phase.isCarConnected()
        val builder = NotificationCompat.Builder(context, UsbLinkForegroundService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_app)
            .setContentTitle(context.getString(R.string.app_name))
            .setSubText(context.getString(R.string.made_by))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
        if (isStreaming) {
            // Connected: only Stop makes sense.
            builder.addAction(0, context.getString(R.string.fgs_stop), stopIntent)
        } else {
            // Not connected: Connect (open app to resume the flow) plus Stop.
            builder.addAction(0, context.getString(R.string.fgs_connect), openAppIntent)
            builder.addAction(1, context.getString(R.string.fgs_stop), stopIntent)
        }
        return builder.build()
    }

    /**
     * The one retry notification: posted only after a failure/disconnect or
     * a standby blocker, never persistently. Its action deep-links into the
     * app with `COMMAND_CONNECT`; Home validates prerequisites (and walks
     * the guided flow) before anything is started.
     */
    fun notifyRetry(context: Context, text: String) {
        val open = UsbLinkForegroundService.retryConnectPendingIntent(context)
        val n = NotificationCompat.Builder(context, UsbLinkForegroundService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_app)
            .setContentTitle(context.getString(R.string.app_name))
            .setSubText(context.getString(R.string.made_by))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.notif_connect_again), open)
            .setAutoCancel(true)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .notify(UsbLinkForegroundService.OPEN_TO_RECONNECT_ID, n)
        }
    }

    private fun cableStatus(context: Context, snapshot: ConnectionSnapshot): String = when (snapshot.phase) {
        ConnectionPhase.STREAMING -> context.getString(R.string.fgs_connected)
        ConnectionPhase.ERROR -> context.getString(R.string.fgs_problem)
        ConnectionPhase.SNIFFING -> "Diagnostic sniffer running (${snapshot.bytesRead} bytes)"
        else -> context.getString(R.string.fgs_connecting)
    }
}
