package dev.caraalink.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Membaca magnetometer + accelerometer dan menyediakan heading kompas (0..360, 0° = Utara).
 * Pemanggil memegang start/stop (sama seperti SpeedProvider).
 */
class CompassSensor(private val context: Context) {

    private val _heading = MutableStateFlow(0f)
    val heading: StateFlow<Float> = _heading.asStateFlow()

    private val sensorManager: SensorManager by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    private val accelerometer: Sensor? by lazy {
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }
    private val magnetometer: Sensor? by lazy {
        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    }

    private var sensorEventListener: SensorEventListener? = null
    private var registered = false
    private var lastAccelerometer: FloatArray? = null
    private var lastMagnetometer: FloatArray? = null

    fun start() {
        if (registered) return
        val accSensor = accelerometer
        val magSensor = magnetometer
        if (accSensor == null || magSensor == null) return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = applyReading(event)
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensorEventListener = listener
        val accOk = sensorManager.registerListener(listener, accSensor, SensorManager.SENSOR_DELAY_NORMAL)
        val magOk = sensorManager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_NORMAL)
        registered = accOk && magOk
        if (!registered) {
            if (accOk) sensorManager.unregisterListener(listener, accSensor)
            if (magOk) sensorManager.unregisterListener(listener, magSensor)
            sensorEventListener = null
            lastAccelerometer = null
            lastMagnetometer = null
        }
    }

    /** Simpan pembacaan sensor lalu hitung azimuth hanya jika kedua nilai tersedia. */
    private fun applyReading(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> lastAccelerometer = event.values.clone()
            Sensor.TYPE_MAGNETIC_FIELD -> lastMagnetometer = event.values.clone()
            else -> return
        }
        updateHeading()
    }

    private fun updateHeading() {
        val acc = lastAccelerometer
        val mag = lastMagnetometer
        if (acc == null || mag == null) return
        val rotationMatrix = FloatArray(ROTATION_MATRIX_SIZE)
        if (SensorManager.getRotationMatrix(rotationMatrix, null, acc, mag)) {
            val orientation = FloatArray(ORIENTATION_SIZE)
            SensorManager.getOrientation(rotationMatrix, orientation)
            var headingDeg = Math.toDegrees(orientation[INDEX_AZIMUTH].toDouble()).toFloat()
            if (headingDeg < 0f) headingDeg += FULL_CIRCLE_DEGREES
            _heading.value = headingDeg.coerceIn(0f, FULL_CIRCLE_DEGREES)
        }
    }

    fun stop() {
        sensorEventListener?.let { listener ->
            sensorManager.unregisterListener(listener, accelerometer)
            sensorManager.unregisterListener(listener, magnetometer)
        }
        sensorEventListener = null
        registered = false
        lastAccelerometer = null
        lastMagnetometer = null
        _heading.value = 0f
    }

    private companion object {
        const val ROTATION_MATRIX_SIZE = 16
        const val ORIENTATION_SIZE = 3
        const val INDEX_AZIMUTH = 0
        const val FULL_CIRCLE_DEGREES = 360f
    }
}
