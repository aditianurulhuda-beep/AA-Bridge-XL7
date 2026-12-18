package dev.caraalink.sensor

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
    }
}
