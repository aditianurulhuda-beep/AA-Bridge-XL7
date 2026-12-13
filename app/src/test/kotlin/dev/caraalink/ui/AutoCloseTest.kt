package dev.caraalink.ui

import dev.caraalink.connection.ConnectionPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCloseTest {

    @Test
    fun autoCloseNeedsConnectedAndEligible() {
        assertTrue(shouldAutoClose(connected = true, eligible = true))
        assertFalse(shouldAutoClose(connected = true, eligible = false))
        assertFalse(shouldAutoClose(connected = false, eligible = true))
        assertFalse(shouldAutoClose(connected = false, eligible = false))
    }

    @Test
    fun autoCloseFiresOnlyOnTheConnectTransition() {
        assertTrue(isConnectTransition(wasConnected = false, nowConnected = true))
        assertFalse(isConnectTransition(wasConnected = true, nowConnected = true))
        assertFalse(isConnectTransition(wasConnected = false, nowConnected = false))
        assertFalse(isConnectTransition(wasConnected = true, nowConnected = false))
    }

    @Test
    fun autoCloseWaitsOneSecond() {
        assertEquals(1_000L, AUTO_CLOSE_DELAY_MS)
    }

    @Test
    fun connectedPhasesAreAttachedStreamingAndReconnecting() {
        assertTrue(ConnectionPhase.ATTACHED.isCarConnected())
        assertTrue(ConnectionPhase.STREAMING.isCarConnected())
        assertTrue(ConnectionPhase.RECONNECTING.isCarConnected())
        assertFalse(ConnectionPhase.DISCONNECTED.isCarConnected())
        assertFalse(ConnectionPhase.SNIFFING.isCarConnected())
        assertFalse(ConnectionPhase.ERROR.isCarConnected())
    }
}
