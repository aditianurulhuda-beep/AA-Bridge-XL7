package dev.caraalink

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.LaunchSourceHolder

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
        when {
            running -> {
                AppSettings.setStandbyEnabled(context, false)
                startService(serviceIntent(UsbLinkForegroundService.ACTION_STOP))
            }
            AppSettings.standbyEnabled(context) -> {
                startService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_OFF))
            }
            prereqsReady() -> {
                startForegroundService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_ON))
            }
            else -> openApp()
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
        val running = ConnectionStateHolder.snapshot.link != CarLink.NONE ||
            AppSettings.standbyEnabled(applicationContext)
        tile.setState(if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE)
    }
}
