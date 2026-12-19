package dev.caraalink.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class GyroSensorTest {

    @Test
    fun zeroThenSmallRotationProducesTilt() {
        val sensor = GyroSensor(RuntimeEnvironment.getApplication())
        // Baseline at identity orientation.
        sensor.zero()
        sensor.applyOrientation(floatArrayOf(0f, 0f, 0f, 1f))
        assertTrue(kotlin.math.abs(sensor.tiltLr.value) < 0.5f)
        assertTrue(kotlin.math.abs(sensor.tiltFb.value) < 0.5f)

        // Small rotation around X axis should move pitch.
        sensor.applyOrientation(floatArrayOf(0.1f, 0f, 0f, 0.995f))
        assertTrue(kotlin.math.abs(sensor.tiltFb.value) > 0.5f)
        assertTrue(kotlin.math.abs(sensor.tiltLr.value) < 0.5f)
    }

    @Test
    fun yAxisRotationMovesLeftRightTilt() {
        val sensor = GyroSensor(RuntimeEnvironment.getApplication())
        sensor.zero()
        sensor.applyOrientation(floatArrayOf(0f, 0f, 0f, 1f))

        sensor.applyOrientation(floatArrayOf(0f, 0.1f, 0f, 0.995f))
        assertTrue(kotlin.math.abs(sensor.tiltLr.value) > 0.5f)
        assertTrue(kotlin.math.abs(sensor.tiltFb.value) < 0.5f)
    }

    @Test
    fun leftRightTiltIsConsistentBeforeAndAfterZero() {
        val context = RuntimeEnvironment.getApplication()
        val upright = floatArrayOf(0.70710678f, 0f, 0f, 0.70710678f)
        val uprightLean = floatArrayOf(0.704416f, -0.0616284f, 0.0616284f, 0.704416f)

        val beforeZero = GyroSensor(context)
        beforeZero.applyOrientation(upright)
        assertTrue(kotlin.math.abs(beforeZero.tiltLr.value) < 0.5f)
        assertTrue(kotlin.math.abs(beforeZero.tiltFb.value) < 0.5f)
        beforeZero.applyOrientation(uprightLean)
        val beforeLr = beforeZero.tiltLr.value
        assertTrue(kotlin.math.abs(beforeLr) > 5f)
        assertTrue(kotlin.math.abs(beforeZero.tiltFb.value) < 1f)

        val afterZero = GyroSensor(context)
        afterZero.zero()
        afterZero.applyOrientation(upright)
        afterZero.applyOrientation(uprightLean)
        assertTrue(kotlin.math.abs(afterZero.tiltLr.value) > 5f)
        assertEquals(beforeLr, afterZero.tiltLr.value, 0.5f)
        assertTrue(kotlin.math.abs(afterZero.tiltFb.value) < 1f)
    }

    @Test
    fun pitchIsConsistentBeforeAndAfterZero() {
        val context = RuntimeEnvironment.getApplication()
        val upright = floatArrayOf(0.70710678f, 0f, 0f, 0.70710678f)
        val uprightPitch = floatArrayOf(0.7660444f, 0f, 0f, 0.6427876f)

        val beforeZero = GyroSensor(context)
        beforeZero.applyOrientation(upright)
        beforeZero.applyOrientation(uprightPitch)
        val beforeFb = beforeZero.tiltFb.value
        assertTrue(kotlin.math.abs(beforeFb) > 5f)
        assertTrue(kotlin.math.abs(beforeZero.tiltLr.value) < 1f)

        val afterZero = GyroSensor(context)
        afterZero.zero()
        afterZero.applyOrientation(upright)
        afterZero.applyOrientation(uprightPitch)
        assertTrue(kotlin.math.abs(afterZero.tiltFb.value) > 5f)
        assertEquals(beforeFb, afterZero.tiltFb.value, 0.5f)
        assertTrue(kotlin.math.abs(afterZero.tiltLr.value) < 1f)
    }
}
