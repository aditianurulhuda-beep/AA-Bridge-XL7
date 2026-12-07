package dev.caraalink.aa

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/**
 * Pure-JVM tests for [AaSessionProbe]'s helper functions. No Android needed --
 * a mocked Context is enough to construct the probe.
 */
class AaSessionProbeTest {

    private val probe: AaSessionProbe = AaSessionProbe(mock(Context::class.java))

    @Test
    fun `serviceName maps every known protobuf field`() {
        assertEquals("sensor_source", probe.serviceName(2))
        assertEquals("media_sink", probe.serviceName(3))
        assertEquals("input_source", probe.serviceName(4))
        assertEquals("media_source", probe.serviceName(5))
        assertEquals("bluetooth", probe.serviceName(6))
        assertEquals("radio", probe.serviceName(7))
        assertEquals("navigation_status", probe.serviceName(8))
        assertEquals("media_playback", probe.serviceName(9))
        assertEquals("phone_status", probe.serviceName(10))
        assertEquals("media_browser", probe.serviceName(11))
        assertEquals("vendor_extension", probe.serviceName(12))
        assertEquals("generic_notification", probe.serviceName(13))
        assertEquals("wifi_projection", probe.serviceName(14))
    }

    @Test
    fun `serviceName falls back to fieldN for unknown fields`() {
        assertEquals("field1", probe.serviceName(1))
        assertEquals("field15", probe.serviceName(15))
        assertEquals("field99", probe.serviceName(99))
        assertEquals("field0", probe.serviceName(0))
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
