package dev.caraalink.widget

import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetStateMapperTest {

    @Test
    fun disconnectedIdleServerOffMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun searchingWirelessServerOffStillDisconnected() {
        // AA server belum aktif → jangan pernah menunjukkan SEARCHING meski wireless sedang mencari
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun connectingWirelessServerOffStillDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.CONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun reconnectingWirelessServerOffStillDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.RECONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun streamingServerOffStillDisconnected() {
        // Jika server mati, tidak bisa STREAMING. Tapi jika snapshot aneh, tetap DISCONNECTED.
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = false)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun disconnectedIdleServerOnMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot, serverRunning = true)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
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
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }
}
