package dev.caraalink.sensor

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassFilterTest {

    @Test
    fun smoothingMovesPartwayTowardNewHeading() {
        val filter = CompassFilter(smoothingFactor = 0.2f, deadbandDegrees = 0f)
        assertEquals(0f, filter.update(0f), 0.01f)
        assertEquals(20f, filter.update(100f), 0.01f)
        assertEquals(36f, filter.update(100f), 0.01f)
    }

    @Test
    fun smallChangesInsideDeadbandDoNotMoveDisplayedHeading() {
        val filter = CompassFilter(smoothingFactor = 1f, deadbandDegrees = 10f)
        assertEquals(0f, filter.update(0f), 0.01f)
        assertEquals(0f, filter.update(5f), 0.01f)
        assertEquals(0f, filter.update(9.9f), 0.01f)
        assertEquals(10f, filter.update(10f), 0.01f)
        // After moving to 10, a 6 degree change back is still within the deadband.
        assertEquals(10f, filter.update(4f), 0.01f)
        assertEquals(0f, filter.update(0f), 0.01f)
    }

    @Test
    fun smoothingTakesShortestPathAcrossZero() {
        val filter = CompassFilter(smoothingFactor = 0.5f, deadbandDegrees = 0f)
        assertEquals(350f, filter.update(350f), 0.01f)
        // 350 -> 10 is +20 across north, not -340.
        assertEquals(0f, filter.update(10f), 0.01f)
    }

    @Test
    fun deadbandHandlesWrapAroundAtZero() {
        val filter = CompassFilter(smoothingFactor = 1f, deadbandDegrees = 10f)
        assertEquals(355f, filter.update(355f), 0.01f)
        // +7 across north is inside the deadband.
        assertEquals(355f, filter.update(2f), 0.01f)
        // +12 across north crosses the deadband and wraps to 7.
        assertEquals(7f, filter.update(7f), 0.01f)
    }

    @Test
    fun normalizeAndShortestDeltaHandleWrap() {
        assertEquals(0f, CompassFilter.normalize(360f), 0.01f)
        assertEquals(350f, CompassFilter.normalize(-10f), 0.01f)
        assertEquals(20f, CompassFilter.shortestDelta(350f, 10f), 0.01f)
        assertEquals(-20f, CompassFilter.shortestDelta(10f, 350f), 0.01f)
    }

    @Test
    fun nonFiniteInputKeepsLastDisplayedHeading() {
        val filter = CompassFilter(smoothingFactor = 1f, deadbandDegrees = 0f)
        assertEquals(45f, filter.update(45f), 0.01f)
        assertEquals(45f, filter.update(Float.NaN), 0.01f)
    }
}
