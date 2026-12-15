package dev.caraalink.ui

import dev.aditixl7.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.LanNetworkMode
import org.junit.Assert.assertEquals
import org.junit.Test

class HomePrereqsTest {

    private fun prereqs(
        serverRunning: Boolean = true,
        bluetoothEnabled: Boolean = true,
        wireless: Boolean = false,
        detectedMode: LanNetworkMode = LanNetworkMode.WIFI,
    ) = HomePrereqs(serverRunning, bluetoothEnabled, wireless, detectedMode)

    private fun conn(link: CarLink = CarLink.WIRELESS) = ConnectionSnapshot(link = link)

    @Test
    fun missingServerBeatsEveryOtherHint() {
        assertEquals(
            R.string.hint_turn_on_aa_server,
            workflowHint(
                HomeState.SEARCHING,
                prereqs(
                serverRunning = false,
                bluetoothEnabled = false,
                wireless = true,
                detectedMode = LanNetworkMode.NONE,
            ),
                conn(CarLink.NONE),
            ),
        )
    }

    @Test
    fun missingHotspotBeatsBluetoothAndLinkHints() {
        assertEquals(
            R.string.hint_turn_on_hotspot,
            workflowHint(
                HomeState.READY,
                prereqs(bluetoothEnabled = false, wireless = true, detectedMode = LanNetworkMode.NONE),
                conn(CarLink.NONE),
            ),
        )
    }

    @Test
    fun wirelessWithoutBluetoothBeatsConnectHint() {
        assertEquals(
            R.string.hint_turn_on_bluetooth,
            workflowHint(
                HomeState.READY,
                prereqs(bluetoothEnabled = false, wireless = true, detectedMode = LanNetworkMode.HOTSPOT),
                conn(CarLink.NONE),
            ),
        )
    }

    @Test
    fun bluetoothHintDoesNotApplyToCablePath() {
        assertEquals(
            R.string.hint_connect_headunit,
            workflowHint(
                HomeState.READY,
                prereqs(bluetoothEnabled = false, wireless = false),
                conn(CarLink.NONE),
            ),
        )
    }

    @Test
    fun noLinkAtAllHintsToConnectTheHeadUnit() {
        assertEquals(R.string.hint_connect_headunit, workflowHint(HomeState.READY, prereqs(), conn(CarLink.NONE)))
    }

    @Test
    fun connectionModeOverrideWinsOverLiveLink() {
        assertEquals(
            AppSettings.ConnectionMode.USB,
            resolveConnectionMode(AppSettings.ConnectionMode.USB, CarLink.WIRELESS),
        )
        assertEquals(
            AppSettings.ConnectionMode.WIRELESS,
            resolveConnectionMode(AppSettings.ConnectionMode.WIRELESS, CarLink.CABLE),
        )
    }

    @Test
    fun connectionModeAutoFollowsLiveLink() {
        assertEquals(
            AppSettings.ConnectionMode.USB,
            resolveConnectionMode(AppSettings.ConnectionMode.AUTO, CarLink.CABLE),
        )
        assertEquals(
            AppSettings.ConnectionMode.WIRELESS,
            resolveConnectionMode(AppSettings.ConnectionMode.AUTO, CarLink.WIRELESS),
        )
        assertEquals(
            AppSettings.ConnectionMode.WIRELESS,
            resolveConnectionMode(AppSettings.ConnectionMode.AUTO, CarLink.NONE),
        )
    }

    @Test
    fun homeReadyForCableNeedsOnlyTheServer() {
        assertEquals(true, homePrereqsReady(
serverRunning = true,
modeReady = false,
bluetoothEnabled = false,
usbMode = true)
)
        assertEquals(false, homePrereqsReady(
serverRunning = false,
modeReady = true,
bluetoothEnabled = true,
usbMode = true)
)
    }

    @Test
    fun homeReadyForWirelessNeedsServerNetworkAndBluetooth() {
        assertEquals(true, homePrereqsReady(
serverRunning = true,
modeReady = true,
bluetoothEnabled = true,
usbMode = false)
)
        assertEquals(false, homePrereqsReady(
serverRunning = true,
modeReady = false,
bluetoothEnabled = true,
usbMode = false)
)
        assertEquals(false, homePrereqsReady(
serverRunning = true,
modeReady = true,
bluetoothEnabled = false,
usbMode = false)
)
        assertEquals(false, homePrereqsReady(
serverRunning = false,
modeReady = true,
bluetoothEnabled = true,
usbMode = false)
)
    }

    @Test
    fun qsTileReadyIsServerPlusBluetoothOnly() {
        // No network input at all: arming standby before the hotspot is
        // on is the point, the watcher fires when the network matches.
        assertEquals(true, qsTilePrereqsReady(serverRunning = true, bluetoothEnabled = true))
        assertEquals(false, qsTilePrereqsReady(serverRunning = true, bluetoothEnabled = false))
        assertEquals(false, qsTilePrereqsReady(serverRunning = false, bluetoothEnabled = true))
        assertEquals(false, qsTilePrereqsReady(serverRunning = false, bluetoothEnabled = false))
    }

    @Test
    fun linkedStatesFollowTheHomeState() {
        assertEquals(R.string.hint_searching, workflowHint(HomeState.SEARCHING, prereqs(), conn()))
        assertEquals(R.string.hint_searching, workflowHint(HomeState.CONNECTING, prereqs(), conn()))
        assertEquals(R.string.hint_not_found, workflowHint(HomeState.NOT_FOUND, prereqs(), conn()))
        assertEquals(R.string.hint_wifi_off, workflowHint(HomeState.WIFI_OFF, prereqs(), conn()))
        assertEquals(R.string.hint_ready, workflowHint(HomeState.READY, prereqs(), conn()))
        assertEquals(R.string.hint_ready, workflowHint(HomeState.CONNECTED, prereqs(), conn()))
    }
}
