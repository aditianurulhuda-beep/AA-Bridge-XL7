package dev.caraalink.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ClinoTiltTest {

    @Test
    fun smallLeftRightTiltMovesHorizon() {
        assertEquals(2.5f, clinoHorizonRollDegrees(2.5f), 0.001f)
        assertEquals(-4f, clinoHorizonRollDegrees(-4f), 0.001f)
    }

    @Test
    fun tiltIsClampedAndNonFiniteIsZero() {
        assertEquals(45f, clinoHorizonRollDegrees(80f), 0.001f)
        assertEquals(-45f, clinoHorizonRollDegrees(-80f), 0.001f)
        assertEquals(0f, clinoHorizonRollDegrees(Float.NaN), 0.001f)
        assertEquals(0f, clinoHorizonRollDegrees(Float.POSITIVE_INFINITY), 0.001f)
    }
}
