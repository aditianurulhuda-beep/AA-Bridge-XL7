package dev.caraalink.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import dev.aditixl7.R
import dev.caraalink.QsLinkTileService
import dev.caraalink.connection.ConnectionSnapshot

/**
 * Owns the foreground-service notification and the Quick Settings tile sync:
 * asks the system to re-listen (which re-renders via
 * `QsLinkTileService.onStartListening`) whenever a tile-visible part of the
 * snapshot changes.
 */
internal class FgsStatusNotifier(
    private val context: Context,
    private val isStandby: () -> Boolean,
    private val targetName: () -> String?,
) {
    /** Last tile-relevant snapshot combo already sent to the QS tile listener. */
    private var lastTileVisualKey: String? = null

    fun createChannel() {
        val channel = NotificationChannel(
            UsbLinkForegroundService.CHANNEL_ID,
            context.getString(R.string.fgs_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun updateNotification(snapshot: ConnectionSnapshot) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.notify(
            UsbLinkForegroundService.NOTIFICATION_ID,
            FgsNotifications.build(context, snapshot, isStandby(), targetName()),
        )
    }

    fun syncQsTile(snapshot: ConnectionSnapshot) {
        val key = "${snapshot.phase}|${snapshot.link}|${snapshot.wireless}|${isStandby()}"
        if (key == lastTileVisualKey) return
        lastTileVisualKey = key
        runCatching {
            TileService.requestListeningState(
                context,
                ComponentName(context, QsLinkTileService::class.java),
            )
        }
    }

    /** Forces the next [syncQsTile] to notify the tile (standby toggled). */
    fun resetQsTileKey() {
        lastTileVisualKey = null
    }
}
