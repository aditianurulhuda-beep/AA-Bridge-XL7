package dev.caraalink.ui

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStateTest {

    @Test
    fun homeStates() {
        assertEquals(HomeState.READY, homeState(serverRunning = false, carConnected = false))
        assertEquals(HomeState.READY, homeState(serverRunning = false, carConnected = true))
        assertEquals(HomeState.READY, homeState(serverRunning = true, carConnected = false))
        assertEquals(HomeState.CONNECTED, homeState(serverRunning = true, carConnected = true))
    }

    @Test
    fun setupSteps() {
        assertEquals(1, SetupProgress(false, false, false, false).currentStep())
        assertEquals(2, SetupProgress(true, false, false, false).currentStep())
        assertEquals(3, SetupProgress(true, true, false, false).currentStep())
        assertEquals(4, SetupProgress(true, false, true, false).currentStep())
        assertEquals(5, SetupProgress(true, false, true, true).currentStep())
    }

    @Test
    fun wirelessHomeStates() {
        assertEquals(HomeState.READY, homeState(false, false, WirelessPhase.SEARCHING))
        assertEquals(HomeState.SEARCHING, homeState(true, false, WirelessPhase.SEARCHING))
        assertEquals(HomeState.SEARCHING, homeState(true, false, WirelessPhase.RECONNECTING))
        assertEquals(HomeState.CONNECTING, homeState(true, false, WirelessPhase.CONNECTING))
        assertEquals(HomeState.NOT_FOUND, homeState(true, false, WirelessPhase.NOT_FOUND))
        assertEquals(HomeState.NOT_FOUND, homeState(true, false, WirelessPhase.FAILED))
        assertEquals(HomeState.WIFI_OFF, homeState(true, false, WirelessPhase.WIFI_OFF))
        assertEquals(HomeState.CONNECTED, homeState(true, true, WirelessPhase.IDLE))
    }

    @Test
    fun mockSessionReplacesOnlyTheLinkState() {
        // No mock session: the real state is shown unchanged, including the
        // WIFI_OFF -> READY allowance and NOT_FOUND (nothing is faked away).
        assertEquals(HomeState.READY, displayHomeState(HomeState.READY, mockSession = null))
        assertEquals(HomeState.CONNECTED, displayHomeState(HomeState.CONNECTED, mockSession = null))
        assertEquals(HomeState.SEARCHING, displayHomeState(HomeState.SEARCHING, mockSession = null))
        assertEquals(HomeState.CONNECTING, displayHomeState(HomeState.CONNECTING, mockSession = null))
        assertEquals(HomeState.NOT_FOUND, displayHomeState(HomeState.NOT_FOUND, mockSession = null))
        assertEquals(HomeState.READY, displayHomeState(HomeState.WIFI_OFF, mockSession = null))

        // Active mock session: only the simulated link state takes over.
        assertEquals(HomeState.SEARCHING, displayHomeState(HomeState.READY, mockSession = HomeState.SEARCHING))
        assertEquals(HomeState.CONNECTING, displayHomeState(HomeState.READY, mockSession = HomeState.CONNECTING))
        assertEquals(HomeState.CONNECTED, displayHomeState(HomeState.READY, mockSession = HomeState.CONNECTED))
        assertEquals(HomeState.CONNECTED, displayHomeState(HomeState.NOT_FOUND, mockSession = HomeState.CONNECTED))
    }

    @Test
    fun mockProgressionAdvancesOnlySearchingAndConnecting() {
        assertEquals(HomeState.CONNECTING, nextMockSessionState(HomeState.SEARCHING))
        assertEquals(HomeState.CONNECTED, nextMockSessionState(HomeState.CONNECTING))
        assertEquals(null, nextMockSessionState(HomeState.READY))
        assertEquals(null, nextMockSessionState(HomeState.CONNECTED))
        assertEquals(null, nextMockSessionState(HomeState.NOT_FOUND))
        assertEquals(null, nextMockSessionState(HomeState.WIFI_OFF))
        assertEquals(null, nextMockSessionState(null))
    }

    @Test
    fun mockSessionEndsOnlyOnServerFallingEdge() {
        assertFalse(serverStoppedDuringSession(wasRunning = true, isRunning = true))
        assertTrue(serverStoppedDuringSession(wasRunning = true, isRunning = false))
        assertFalse(serverStoppedDuringSession(wasRunning = false, isRunning = true))
        // Stale false before any true observation must not end a fresh session.
        assertFalse(serverStoppedDuringSession(wasRunning = false, isRunning = false))
        // Null = poll not landed yet: never ends a session, seen-running or not.
        assertFalse(serverStoppedDuringSession(wasRunning = true, isRunning = null))
        assertFalse(serverStoppedDuringSession(wasRunning = false, isRunning = null))
    }

    @Test
    fun onlyARepeatedPlugInEventLeavesTheRunningCableSessionAlone() {
        val cable = ConnectionSnapshot(link = CarLink.CABLE)
        assertTrue(isRepeatedAttach(redelivered = true, cable))
        assertFalse(isRepeatedAttach(redelivered = false, cable))
        assertFalse(isRepeatedAttach(redelivered = true, ConnectionSnapshot()))
    }

    @Test
    fun retriesTheCarTheServiceWasLookingFor() {
        val picked = dev.caraalink.wireless.RememberedCar("Car B", "02:bb:bb:bb:bb:bb")
        val remembered = dev.caraalink.wireless.RememberedCar("Car A", "02:aa:aa:aa:aa:aa")
        assertEquals(picked, carToRetry(ConnectionSnapshot(target = picked), remembered))
        assertEquals(remembered, carToRetry(ConnectionSnapshot(), remembered))
    }
}
