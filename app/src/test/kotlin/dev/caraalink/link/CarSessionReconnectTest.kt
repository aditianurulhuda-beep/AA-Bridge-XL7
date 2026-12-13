package dev.caraalink.link

import dev.caraalink.connection.CarLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSessionReconnectTest {

    @Test
    fun wirelessNeverReconnectsInternally() {
        // Regression (user log 2026-12-10 19:23): re-listening alone never brings
        // the car back -- LAN discovery/hello is the service's job, so a wireless
        // drop must fall through to onEnded at any retry count.
        assertFalse(
            CarSession.shouldInternalReconnect(
                sessionMode = CarLink.WIRELESS,
                released = false,
                reason = "read failed on tcp:10922: Connection reset",
                retryCount = 0,
            ),
        )
        assertFalse(
            CarSession.shouldInternalReconnect(
                sessionMode = CarLink.WIRELESS,
                released = false,
                reason = "car closed tcp:10922",
                retryCount = 2,
            ),
        )
    }

    @Test
    fun cableReconnectsWithinBudgetOnly() {
        val reason = "read failed: EIO"
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, reason, retryCount = 0))
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, reason, retryCount = 1))
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, reason, retryCount = 2))
        assertFalse(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, reason, retryCount = 3))
    }

    @Test
    fun userStopAndReleasedNeverReconnectInternally() {
        assertFalse(
            CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, reason = "stopped by user", retryCount = 0),
        )
        assertFalse(
            CarSession.shouldInternalReconnect(CarLink.CABLE, released = true, reason = "read failed: EIO", retryCount = 0),
        )
    }

    @Test
    fun internalBackoffDoubles() {
        // The budget is only refilled once streaming resumes, never by start(),
        // so attempts must actually advance through this sequence.
        assertEquals(2_000L, CarSession.internalReconnectDelayMs(retryCount = 1))
        assertEquals(4_000L, CarSession.internalReconnectDelayMs(retryCount = 2))
        assertEquals(8_000L, CarSession.internalReconnectDelayMs(retryCount = 3))
    }

    @Test
    fun historyModeKeepsPersistedLabels() {
        assertEquals("usb", CarSession.historyMode(CarLink.CABLE))
        assertEquals("wireless", CarSession.historyMode(CarLink.WIRELESS))
    }

    @Test
    fun powerCycleDropDetection() {
        assertTrue(CarSession.isCarPowerCycleDrop("read failed on tcp:10922: Connection reset"))
        assertTrue(CarSession.isCarPowerCycleDrop("car closed tcp:10922"))
        assertTrue(CarSession.isCarPowerCycleDrop("write failed: Broken pipe"))
        assertFalse(CarSession.isCarPowerCycleDrop("stopped by user"))
        assertFalse(CarSession.isCarPowerCycleDrop("Socket closed"))
    }
}
