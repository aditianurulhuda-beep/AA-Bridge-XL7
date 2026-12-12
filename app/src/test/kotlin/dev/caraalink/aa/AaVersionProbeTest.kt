package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Test

class AaVersionProbeTest {

    @Test
    fun versionResponseDecodesMajorAndMinor() {
        val payload = ByteArray(6)
        AaFraming.putU16(payload, 0, AaFraming.MSG_VERSION_RESPONSE)
        AaFraming.putU16(payload, 2, 5)
        AaFraming.putU16(payload, 4, 2)
        assertEquals(5 to 2, AaVersionProbe.versionFrom(payload))
    }

    @Test
    fun shortPayloadsHaveNoVersion() {
        assertEquals(-1 to -1, AaVersionProbe.versionFrom(ByteArray(0)))
        assertEquals(-1 to -1, AaVersionProbe.versionFrom(ByteArray(5)))
    }
}
