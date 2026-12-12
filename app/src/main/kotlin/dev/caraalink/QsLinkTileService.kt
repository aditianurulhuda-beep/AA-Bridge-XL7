package dev.caraalink

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.ui.LaunchSourceHolder
import dev.caraalink.service.UsbLinkForegroundService

/**
 * The "AA-Bridge XL7" Quick Settings tile. Tapping it toggles the link:
 * if a link is running, stop it; otherwise start the LAN connect flow.
 * Status is refreshed from the shared connection snapshot.
 */
class QsLinkTileService : TileService() {

    override fun onClick(): Unit {
        val running = ConnectionStateHolder.snapshot.link != CarLink.NONE
        if (!running && !prereqsReady()) {
            // Prerequisites are missing: open the app so the existing
            // prerequisite flow can guide the driver.
            openApp()
            return
        }
        val intent = Intent(this, UsbLinkForegroundService::class.java).apply {
            setAction(
                if (running) UsbLinkForegroundService.ACTION_STOP
                else UsbLinkForegroundService.ACTION_START_LAN,
            )
        }
        if (running) {
            startService(intent)
        } else {
            startForegroundService(intent)
        }
    }

    private fun prereqsReady(): Boolean {
        val context = applicationContext
        val server = dev.caraalink.aa.AndroidAutoServer.isRunning()
        val bluetooth = dev.caraalink.settings.AppSettings.isBluetoothEnabled(context)
        return server && bluetooth
    }

    private fun openApp() {
        val intent = Intent(this, dev.caraalink.MainActivity::class.java).apply {
            putExtra(LaunchSourceHolder.EXTRA_SOURCE, LaunchSourceHolder.SOURCE_QS_TILE)
        }
        startActivity(intent)
    }

    override fun onStartListening() {
        updateTileState()
    }

    private fun updateTileState() {
        val tile = getQsTile() ?: return
        val running = ConnectionStateHolder.snapshot.link != CarLink.NONE
        tile.setState(
            if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE,
        )
    }
}
