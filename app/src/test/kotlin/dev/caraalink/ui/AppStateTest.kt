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
