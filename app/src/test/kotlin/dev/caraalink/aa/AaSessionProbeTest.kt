package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for [AaFraming.containsIdr] and [AaServiceDiscovery.serviceName].
 * No Android needed -- all functions under test are pure.
 */
class AaSessionProbeTest {

    @Test
    fun `stopActiveAndAwait returns true when no probe is active`() {
        assertTrue(AaSessionProbe.stopActiveAndAwait(100))
    }

    @Test
    fun `awaitThread returns true when teardown finishes before timeout`() {
        val fast = Thread { }.apply { isDaemon = true; start() }
        assertTrue(AaSessionProbe.awaitThread(fast, 2_000))
        assertFalse(fast.isAlive)
    }

    @Test
    fun `awaitThread returns false when teardown exceeds timeout`() {
        val slow = Thread {
            try {
                Thread.sleep(2_000)
            } catch (_: InterruptedException) {
            }
        }.apply { isDaemon = true; start() }
        assertFalse(AaSessionProbe.awaitThread(slow, 50))
        assertTrue(slow.isAlive)
        slow.interrupt()
    }

    @Test
    fun `serviceName maps every known protobuf field`() {
        assertEquals("sensor_source", AaServiceDiscovery.serviceName(2))
        assertEquals("media_sink", AaServiceDiscovery.serviceName(3))
        assertEquals("input_source", AaServiceDiscovery.serviceName(4))
        assertEquals("media_source", AaServiceDiscovery.serviceName(5))
        assertEquals("bluetooth", AaServiceDiscovery.serviceName(6))
        assertEquals("radio", AaServiceDiscovery.serviceName(7))
        assertEquals("navigation_status", AaServiceDiscovery.serviceName(8))
        assertEquals("media_playback", AaServiceDiscovery.serviceName(9))
        assertEquals("phone_status", AaServiceDiscovery.serviceName(10))
        assertEquals("media_browser", AaServiceDiscovery.serviceName(11))
        assertEquals("vendor_extension", AaServiceDiscovery.serviceName(12))
        assertEquals("generic_notification", AaServiceDiscovery.serviceName(13))
        assertEquals("wifi_projection", AaServiceDiscovery.serviceName(14))
    }

    @Test
    fun `serviceName falls back to fieldN for unknown fields`() {
        assertEquals("field1", AaServiceDiscovery.serviceName(1))
        assertEquals("field15", AaServiceDiscovery.serviceName(15))
        assertEquals("field99", AaServiceDiscovery.serviceName(99))
        assertEquals("field0", AaServiceDiscovery.serviceName(0))
    }

    @Test
    fun `statusOk is the single-field success body the replies share`() {
        val fields = AaProtobuf.parse(AaSessionProbe.statusOk())
        assertEquals(1, fields.size)
        assertEquals(1, fields[0].number)
        assertEquals(0L, fields[0].varint)
    }

    @Test
    fun `maxUnacked grants pipelining to video and lockstep to the mic`() {
        assertEquals(10, AaSessionProbe.maxUnackedForChannel(AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO))
        assertEquals(1, AaSessionProbe.maxUnackedForChannel(AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE))
        assertEquals(16, AaSessionProbe.maxUnackedForChannel(AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO))
        assertEquals(16, AaSessionProbe.maxUnackedForChannel(AaServiceDiscovery.CHANNEL_SENSOR))
    }

    @Test
    fun `containsIdr returns true for NAL with IDR slice (type 5, 3-byte start code)`() {
        // NAL unit: 00 00 01 | 0x25 (0010 0101 -> type 5 = IDR), plus trailing byte
        // so the loop has room to run (size >= 5).
        val nal = byteArrayOf(0x00, 0x00, 0x01, 0x25, 0x00)
        assertTrue(AaFraming.containsIdr(nal))
    }

    @Test
    fun `containsIdr returns true for NAL with IDR slice (type 5, 4-byte start code)`() {
        // NAL unit: 00 00 00 01 | 0x25 (type 5 = IDR), plus trailing byte.
        val nal = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x25, 0x00)
        assertTrue(AaFraming.containsIdr(nal))
    }

    @Test
    fun `containsIdr returns false for non-IDR slice (type 1 = non-IDR)`() {
        // NAL unit: 00 00 01 | 0x21 (0010 0001 -> type 1 = coded slice non-IDR)
        val nal = byteArrayOf(0x00, 0x00, 0x01, 0x21)
        assertFalse(AaFraming.containsIdr(nal))
    }

    @Test
    fun `containsIdr returns false for empty or too-short NAL`() {
        assertFalse(AaFraming.containsIdr(byteArrayOf()))
        assertFalse(AaFraming.containsIdr(byteArrayOf(0x00, 0x00, 0x01)))
    }

    @Test
    fun `containsIdr scans multiple NAL units in one buffer`() {
        // Two NAL units: first is type 1 (non-IDR), second is type 5 (IDR).
        // Trailing byte after each header so the loop can advance past unit 1.
        val nal = byteArrayOf(
            0x00, 0x00, 0x01, 0x21, 0x00, // NAL type 1
            0x00, 0x00, 0x00, 0x01, 0x25, 0x00, // NAL type 5 (IDR), 4-byte start code
        )
        assertTrue(AaFraming.containsIdr(nal))
    }
}
