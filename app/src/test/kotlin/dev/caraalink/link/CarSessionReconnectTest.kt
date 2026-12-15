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
                end = TransportEnd.IO_FAILURE,
                retryCount = 0,
            ),
        )
        assertFalse(
            CarSession.shouldInternalReconnect(
                sessionMode = CarLink.WIRELESS,
                released = false,
                end = TransportEnd.CAR_CLOSED,
                retryCount = 2,
            ),
        )
    }

    @Test
    fun cableReconnectsWithinBudgetOnly() {
        val end = TransportEnd.IO_FAILURE
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, end, retryCount = 0))
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, end, retryCount = 1))
        assertTrue(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, end, retryCount = 2))
        assertFalse(CarSession.shouldInternalReconnect(CarLink.CABLE, released = false, end, retryCount = 3))
    }

    @Test
    fun userStopAndReleasedNeverReconnectInternally() {
        assertFalse(
            CarSession.shouldInternalReconnect(
                CarLink.CABLE, released = false, end = TransportEnd.USER_STOP, retryCount = 0,
            ),
        )
        assertFalse(
            CarSession.shouldInternalReconnect(
                CarLink.CABLE, released = true, end = TransportEnd.IO_FAILURE, retryCount = 0,
            ),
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
    fun powerCycleDropUsesTransportEnd() {
        assertTrue(CarSession.isCarPowerCycleDrop(TransportEnd.CAR_CLOSED))
        assertTrue(CarSession.isCarPowerCycleDrop(TransportEnd.IO_FAILURE))
        assertFalse(CarSession.isCarPowerCycleDrop(TransportEnd.USER_STOP))
        assertFalse(CarSession.isCarPowerCycleDrop(TransportEnd.WRITE_FAILURE))
        assertFalse(CarSession.isCarPowerCycleDrop(TransportEnd.WATCHDOG))
        assertFalse(CarSession.isCarPowerCycleDrop(TransportEnd.OTHER))
    }

    @Test
    fun transportEndClassificationPreservesReconnectSemantics() {
        // The legacy string fallback must classify exactly the strings
        // the old substring checks acted on.
        assertEquals(TransportEnd.IO_FAILURE, TransportEnd.fromReason("read failed on tcp:10922: Connection reset"))
        assertEquals(TransportEnd.CAR_CLOSED, TransportEnd.fromReason("car closed tcp:10922"))
        assertEquals(TransportEnd.IO_FAILURE, TransportEnd.fromReason("write failed: Broken pipe"))
        assertEquals(TransportEnd.WRITE_FAILURE, TransportEnd.fromReason("write failed: Input/output error"))
        assertEquals(TransportEnd.USER_STOP, TransportEnd.fromReason("stopped by user"))
        assertEquals(TransportEnd.USER_STOP, TransportEnd.fromReason("session stopped by user"))
        // IO wording outranks car-closed in a composite (both old predicates fired).
        assertEquals(TransportEnd.IO_FAILURE, TransportEnd.fromReason("car closed tcp:10922 (read failed)"))
        // Bare OS message (AdbTransport readLoop): now IO_FAILURE/service-retryable (documented deviation).
        assertEquals(TransportEnd.IO_FAILURE, TransportEnd.fromReason("Broken pipe"))
        assertEquals(TransportEnd.WATCHDOG, TransportEnd.fromReason("watchdog: no bytes from the car for 20s"))
        assertEquals(TransportEnd.OTHER, TransportEnd.fromReason("Socket closed"))

        assertTrue(TransportEnd.IO_FAILURE.isIoFailure)
        assertTrue(TransportEnd.WRITE_FAILURE.isIoFailure)
        assertTrue(TransportEnd.WATCHDOG.isIoFailure)
        assertFalse(TransportEnd.USER_STOP.isIoFailure)
        assertFalse(TransportEnd.CAR_CLOSED.isIoFailure)
        assertFalse(TransportEnd.OTHER.isIoFailure)
    }
}
