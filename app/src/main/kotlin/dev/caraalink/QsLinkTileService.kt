package dev.caraalink

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.LaunchSourceHolder

/** What a tap on the QS tile should do, decided by [qsTileAction]. */
internal enum class QsTileAction { STOP_ALL, STANDBY_OFF, STANDBY_ON, OPEN_APP }

/**
 * The tile toggle decision: a live link stops everything, standby leaves
 * standby, otherwise enter standby when the prerequisites are ready, else
 * open the app to the guided flow. Kept pure so it can be unit tested.
 */
internal fun qsTileAction(running: Boolean, standbyEnabled: Boolean, prereqsReady: Boolean): QsTileAction =
    when {
        running -> QsTileAction.STOP_ALL
        standbyEnabled -> QsTileAction.STANDBY_OFF
        prereqsReady -> QsTileAction.STANDBY_ON
        else -> QsTileAction.OPEN_APP
    }

/** The tile renders active while the link runs or standby is on. */
internal fun qsTileIsActive(running: Boolean, standbyEnabled: Boolean): Boolean = running || standbyEnabled

/**
 * The "AA-Bridge XL7" Quick Settings tile. Tapping it toggles the link:
 * connected/searching -> stop everything; standby -> leave standby;
 * otherwise enter standby (which also tries one immediate LAN search).
 * If prerequisites are missing it opens the app to the guided flow.
 */
class QsLinkTileService : TileService() {

    override fun onClick(): Unit {
        val context = applicationContext
        val running = ConnectionStateHolder.snapshot.link != CarLink.NONE
        when (
            qsTileAction(
                running = running,
                standbyEnabled = AppSettings.standbyEnabled(context),
                prereqsReady = prereqsReady(),
            )
        ) {
            QsTileAction.STOP_ALL -> {
                AppSettings.setStandbyEnabled(context, false)
                startService(serviceIntent(UsbLinkForegroundService.ACTION_STOP))
            }
            QsTileAction.STANDBY_OFF -> {
                startService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_OFF))
            }
            QsTileAction.STANDBY_ON -> {
                startForegroundService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_ON))
            }
            QsTileAction.OPEN_APP -> openApp()
        }
    }

    override fun onStartListening() {
        updateTileState()
    }

    private fun serviceIntent(action: String) =
        Intent(this, UsbLinkForegroundService::class.java).setAction(action)

    private fun prereqsReady(): Boolean {
        val context = applicationContext
        return dev.caraalink.aa.AndroidAutoServer.isRunning() && AppSettings.isBluetoothEnabled(context)
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(LaunchSourceHolder.EXTRA_SOURCE, LaunchSourceHolder.SOURCE_QS_TILE)
        }
        startActivity(intent)
    }

    private fun updateTileState() {
        val tile = getQsTile() ?: return
        val active = qsTileIsActive(
            running = ConnectionStateHolder.snapshot.link != CarLink.NONE,
            standbyEnabled = AppSettings.standbyEnabled(applicationContext),
        )
        tile.setState(if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE)
    }
}
