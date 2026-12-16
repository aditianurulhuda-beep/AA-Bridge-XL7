package dev.caraalink.widget

import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetStateMapperTest {

    @Test
    fun disconnectedIdleMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun streamingMapsToConnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.CONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun searchingWirelessMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun connectingWirelessMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.CONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun reconnectingWirelessMapsToSearching() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.RECONNECTING,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.SEARCHING, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun notFoundWirelessMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.NOT_FOUND,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun wifiOffWirelessMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.DISCONNECTED,
            wireless = WirelessPhase.WIFI_OFF,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun streamingTakesPriorityOverSearchingWireless() {
        // Karena phase STREAMING dicek sebelum wireless, streaming menang.
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.STREAMING,
            wireless = WirelessPhase.SEARCHING,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.CONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_STOP, state.connectAction)
    }

    @Test
    fun attachedPhaseMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.ATTACHED,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }

    @Test
    fun errorPhaseMapsToDisconnected() {
        val snapshot = ConnectionSnapshot(
            phase = ConnectionPhase.ERROR,
            wireless = WirelessPhase.IDLE,
        )
        val state = WidgetStateMapper.from(snapshot)

        assertEquals(ConnectPhase.DISCONNECTED, state.connectPhase)
        assertEquals(UsbLinkForegroundService.ACTION_START_LAN, state.connectAction)
    }
}
