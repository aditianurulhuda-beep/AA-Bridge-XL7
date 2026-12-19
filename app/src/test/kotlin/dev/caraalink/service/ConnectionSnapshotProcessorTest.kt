package dev.caraalink.service

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionSnapshotProcessorTest {

    private val processor = ConnectionSnapshotProcessor()

    private fun snapshot(
        phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
        link: CarLink = CarLink.NONE,
        wireless: WirelessPhase = WirelessPhase.IDLE,
    ) = ConnectionSnapshot(phase = phase, link = link, wireless = wireless)

    @Test
    fun wirelessStreamingTransitionNotifies() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.WIRELESS, WirelessPhase.SEARCHING),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertTrue(effects.notifyWirelessStreaming)
    }

    @Test
    fun wirelessStreamingRequiresNonIdleWirelessPhase() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.WIRELESS, WirelessPhase.IDLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.notifyWirelessStreaming)
    }

    @Test
    fun wirelessStreamingRequiresPreviousNonStreaming() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.WIRELESS, WirelessPhase.SEARCHING),
            previousPhase = ConnectionPhase.STREAMING,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.notifyWirelessStreaming)
    }

    @Test
    fun cableNonStreamingAttachArmsUsbMetrics() {
        // previousPhase DISCONNECTED (non-streaming) + CABLE link + ATTACHED phase:
        // arm the flag, but do not record yet (not STREAMING).
        val (effects, newArmed) = processor.process(
            snapshot(ConnectionPhase.ATTACHED, CarLink.CABLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.recordUsbStreaming)
        assertTrue(newArmed)
    }

    @Test
    fun cableStreamingWhileArmedRecordsAndDisarms() {
        val (effects, newArmed) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.CABLE),
            previousPhase = ConnectionPhase.ATTACHED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = true,
        )
        assertTrue(effects.recordUsbStreaming)
        assertFalse(newArmed)
    }

    @Test
    fun cableStreamingWhileNotArmedDoesNotRecord() {
        // previousPhase already STREAMING, so the cable is not newly armed this round.
        val (effects, newArmed) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.CABLE),
            previousPhase = ConnectionPhase.STREAMING,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.recordUsbStreaming)
        assertFalse(newArmed)
    }

    @Test
    fun repeatedStreamingSnapshotDoesNotRecordAgain() {
        // Round 1: attach (arms the flag).
        val (_, armed1) = processor.process(
            snapshot(ConnectionPhase.ATTACHED, CarLink.CABLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertTrue(armed1)

        // Round 2: stream (records and disarms).
        val (effects2, armed2) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.CABLE),
            previousPhase = ConnectionPhase.ATTACHED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = armed1,
        )
        assertTrue(effects2.recordUsbStreaming)
        assertFalse(armed2)

        // Round 3: another streaming snapshot while disarmed → no re-record.
        val (effects3, armed3) = processor.process(
            snapshot(ConnectionPhase.STREAMING, CarLink.CABLE),
            previousPhase = ConnectionPhase.STREAMING,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = armed2,
        )
        assertFalse(effects3.recordUsbStreaming)
        assertFalse(armed3)
    }

    @Test
    fun anyStreamingResetsReconnectSchedulerAndMarksConnectedOnce() {
        for (link in listOf(CarLink.CABLE, CarLink.WIRELESS)) {
            val (effects, _) = processor.process(
                snapshot(ConnectionPhase.STREAMING, link),
                previousPhase = ConnectionPhase.DISCONNECTED,
                previousWireless = WirelessPhase.IDLE,
                usbMetricsArmed = false,
            )
            assertTrue("resetReconnectScheduler for $link", effects.resetReconnectScheduler)
            assertTrue("setCarConnectedOnce for $link", effects.setCarConnectedOnce)
        }
    }

    @Test
    fun nonStreamingDoesNotResetOrMark() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.ATTACHED, CarLink.CABLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.resetReconnectScheduler)
        assertFalse(effects.setCarConnectedOnce)
    }

    @Test
    fun refreshWidgetWhenPhaseChanges() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.ATTACHED, CarLink.CABLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertTrue(effects.refreshWidget)
    }

    @Test
    fun refreshWidgetWhenWirelessPhaseChanges() {
        val (effects, _) = processor.process(
            snapshot(ConnectionPhase.DISCONNECTED, CarLink.NONE, WirelessPhase.SEARCHING),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertTrue(effects.refreshWidget)
    }

    @Test
    fun noRefreshWhenNothingChanged() {
        val (effects, newArmed) = processor.process(
            snapshot(ConnectionPhase.DISCONNECTED, CarLink.NONE, WirelessPhase.IDLE),
            previousPhase = ConnectionPhase.DISCONNECTED,
            previousWireless = WirelessPhase.IDLE,
            usbMetricsArmed = false,
        )
        assertFalse(effects.refreshWidget)
        assertFalse(effects.notifyWirelessStreaming)
        assertFalse(effects.resetReconnectScheduler)
        assertFalse(effects.setCarConnectedOnce)
        assertFalse(effects.recordUsbStreaming)
        assertEquals(false, newArmed)
    }
}
