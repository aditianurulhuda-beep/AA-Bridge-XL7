package dev.caraalink.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM tests for [PerfStats]. No Android needed -- only the string
 * summary and counter fields are exercised (FrameRateCounter's real-time
 * window depends on wall-clock and is covered implicitly).
 */
class PerfStatsTest {

    @Before
    fun reset() {
        PerfStats.mirrorFramesDropped = 0L
        PerfStats.aaReconnects = 0
        PerfStats.aaDecoderMisses = 0L
    }

    @Test
    fun `summary reports no active stream when nothing recorded`() {
        assertEquals("No active stream", PerfStats.summary())
    }

    @Test
    fun `summary includes dropped mirror frames`() {
        PerfStats.mirrorFramesDropped = 7
        val out = PerfStats.summary()
        assertTrue(out.contains("dropped 7"))
    }

    @Test
    fun `summary includes AA reconnects`() {
        PerfStats.aaReconnects = 3
        val out = PerfStats.summary()
        assertTrue(out.contains("AA reconnects 3"))
    }

    @Test
    fun `summary includes AA decoder misses`() {
        PerfStats.aaDecoderMisses = 2
        val out = PerfStats.summary()
        assertTrue(out.contains("AA decoder misses 2"))
    }

    @Test
    fun `summary combines multiple conditions`() {
        PerfStats.mirrorFramesDropped = 1
        PerfStats.aaReconnects = 2
        val out = PerfStats.summary()
        assertTrue(out.contains("dropped 1"))
        assertTrue(out.contains("AA reconnects 2"))
    }
}
