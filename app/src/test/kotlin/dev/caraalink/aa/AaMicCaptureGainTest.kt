package dev.caraalink.aa

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure-JVM tests for the PCM gain loop in [applyMicGain]. */
class AaMicCaptureGainTest {

    /** Encodes signed 16-bit samples as little-endian bytes. */
    private fun pcm(vararg samples: Int): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            out[i * 2] = (samples[i] and 0xFF).toByte()
            out[i * 2 + 1] = (samples[i] shr 8).toByte()
        }
        return out
    }

    /** Decodes little-endian bytes back into signed 16-bit samples. */
    private fun samples(buf: ByteArray): IntArray {
        val out = IntArray(buf.size / 2)
        for (i in out.indices) {
            out[i] = (buf[i * 2].toInt() and 0xFF) or (buf[i * 2 + 1].toInt() shl 8)
        }
        return out
    }

    @Test
    fun unityGainLeavesSamplesUnchanged() {
        val buf = pcm(0, 1, -1, 1234, -1234, 32767, -32768)
        val before = buf.copyOf()
        applyMicGain(buf, buf.size, 1.0f)
        assertArrayEquals(before, buf)
    }

    @Test
    fun doublesPositiveAndNegativeSamples() {
        val buf = pcm(100, -100, 1000, -1000, 0)
        applyMicGain(buf, buf.size, 2.0f)
        assertEquals(listOf(200, -200, 2000, -2000, 0), samples(buf).toList())
    }

    @Test
    fun fractionalGainTruncatesTowardZero() {
        // 3 * 0.5 = 1.5 -> 1, -3 * 0.5 = -1.5 -> -1 (Float.toInt truncates).
        val buf = pcm(3, -3, 5, -5, 7, -7)
        applyMicGain(buf, buf.size, 0.5f)
        assertEquals(listOf(1, -1, 2, -2, 3, -3), samples(buf).toList())
    }

    @Test
    fun clampsPositiveSamplesToMaxShort() {
        val buf = pcm(30000, 16384, 32767)
        applyMicGain(buf, buf.size, 2.0f)
        assertEquals(listOf(32767, 32767, 32767), samples(buf).toList())
    }

    @Test
    fun clampsNegativeSamplesToMinShort() {
        val buf = pcm(-30000, -16384, -32768)
        applyMicGain(buf, buf.size, 2.0f)
        assertEquals(listOf(-32768, -32768, -32768), samples(buf).toList())
    }

    @Test
    fun highGainClampsAtRange() {
        val buf = pcm(100, -100, 1, -1)
        applyMicGain(buf, buf.size, 5.0f)
        assertEquals(listOf(500, -500, 5, -5), samples(buf).toList())

        val loud = pcm(10000, -10000)
        applyMicGain(loud, loud.size, 5.0f)
        assertEquals(listOf(32767, -32768), samples(loud).toList())
    }

    @Test
    fun smallGainPreservesSignAndRoundsDownMagnitude() {
        // 100 * 0.1 = 10, -100 * 0.1 = -10.
        val buf = pcm(100, -100, 1, -1)
        applyMicGain(buf, buf.size, 0.1f)
        assertEquals(listOf(10, -10, 0, 0), samples(buf).toList())
    }

    @Test
    fun onlyProcessesFirstLengthBytesAndLeavesTrailingOddByte() {
        val buf = pcm(100, -100, 100)
        buf[4] = 42
        buf[5] = 7 // trailing odd byte of a 5-byte read, stays untouched
        applyMicGain(buf, 5, 2.0f)
        assertEquals(200, (buf[0].toInt() and 0xFF) or (buf[1].toInt() shl 8))
        assertEquals(-200, (buf[2].toInt() and 0xFF) or (buf[3].toInt() shl 8))
        assertEquals(42, buf[4].toInt())
        assertEquals(7, buf[5].toInt())
    }
}
