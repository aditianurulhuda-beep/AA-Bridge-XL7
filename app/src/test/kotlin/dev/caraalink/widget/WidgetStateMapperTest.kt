package dev.caraalink.widget

import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class WidgetStateMapperTest {

    @Test
    fun disconnectedIdleServerOffMapsToDisabled() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISABLED, state.connectPhase)
        assertEquals(false, state.connectEnabled)
        assertNull(state.connectAction)
    }

    @Test
    fun searchingWirelessServerOffStillDisabled() {
        // AA server belum aktif → DISABLED meski wireless sedang mencari
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISABLED, state.connectPhase)
        assertEquals(false, state.connectEnabled)
        assertNull(state.connectAction)
    }

    @Test
    fun connectingWirelessServerOffStillDisabled() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.CONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISABLED, state.connectPhase)
        assertEquals(false, state.connectEnabled)
        assertNull(state.connectAction)
    }

    @Test
    fun reconnectingWirelessServerOffStillDisabled() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.RECONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISABLED, state.connectPhase)
        assertEquals(false, state.connectEnabled)
        assertNull(state.connectAction)
    }

    @Test
    fun streamingServerOffStillDisabled() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISABLED, state.connectPhase)
        assertEquals(false, state.connectEnabled)
        assertNull(state.connectAction)
    }

    @Test
    fun disconnectedIdleServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertNotNull(state.connectAction)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun streamingServerOnMapsToConnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.CONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun searchingWirelessServerOnMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun connectingWirelessServerOnMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.CONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun reconnectingWirelessServerOnMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.RECONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun notFoundWirelessServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.NOT_FOUND,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun wifiOffWirelessServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.WIFI_OFF,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun streamingTakesPriorityOverSearchingWirelessServerOn() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.CONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun attachedPhaseServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.ATTACHED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun errorPhaseServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.ERROR,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(true, state.connectEnabled)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }
}
