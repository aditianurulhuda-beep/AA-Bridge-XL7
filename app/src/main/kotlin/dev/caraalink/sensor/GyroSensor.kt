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
 * Membaca rotation vector telepon dan menyediakan tilt dalam derajat:
 * - [tiltLr]: tilt kiri-kanan (roll). Negatif = kiri, positif = kanan.
 * - [tiltFb]: tilt depan-belakang (pitch). Negatif = depan, positif = belakang.
 *
 * Pemanggil memegang start/stop (sama seperti SpeedProvider).
 * [zero] menyimpan orientasi saat ini sebagai baseline; setelahnya tilt
 * dihitung relatif terhadap baseline agar bekerja di orientasi pemasangan
 * apa pun (mis. holder dashboard).
 */
class GyroSensor(private val context: Context) {

    private val _tiltLr = MutableStateFlow(0f)
    private val _tiltFb = MutableStateFlow(0f)

    val tiltLr: StateFlow<Float> = _tiltLr.asStateFlow()
    val tiltFb: StateFlow<Float> = _tiltFb.asStateFlow()

    private val sensorManager: SensorManager by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    private val rotationVectorSensor: Sensor? by lazy {
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    }

    private var sensorEventListener: SensorEventListener? = null
    private var registered = false

    @Volatile
    private var baselineMatrix: FloatArray? = null

    fun start() {
        if (registered) return
        val sensor = rotationVectorSensor ?: return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
                applyOrientation(event.values)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensorEventListener = listener
        registered = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        if (!registered) sensorEventListener = null
    }

    /** Simpan orientasi saat ini sebagai titik nol. */
    fun zero() {
        // Baseline akan diisi pada pembacaan sensor berikutnya.
        pendingZero = true
    }

    @Volatile
    private var pendingZero = false

    /** Hitung orientasi dari rotation vector dan perbarui kedua tilt. */
    internal fun applyOrientation(values: FloatArray) {
        val rotationMatrix = FloatArray(ROTATION_MATRIX_SIZE)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)

        if (pendingZero) {
            pendingZero = false
            baselineMatrix = rotationMatrix.copyOf()
        }

        val base = baselineMatrix
        if (base == null) {
            // Sebelum zero: tampilkan tilt absolut berbasis gravitasi.
            val gx = rotationMatrix[INDEX_GRAVITY_X]
            val gy = rotationMatrix[INDEX_GRAVITY_Y]
            val gz = rotationMatrix[INDEX_GRAVITY_Z]
            val safeGy = if (kotlin.math.abs(gy) < MIN_GZ) (if (gy >= 0f) MIN_GZ else -MIN_GZ) else gy
            val roll = Math.toDegrees(kotlin.math.atan2(gx.toDouble(), safeGy.toDouble())).toFloat()
            val pitch = Math.toDegrees(kotlin.math.atan2(gz.toDouble(), safeGy.toDouble())).toFloat()
            if (roll.isFinite() && pitch.isFinite()) {
                _tiltLr.value = roll.coerceIn(-MAX_TILT, MAX_TILT)
                _tiltFb.value = pitch.coerceIn(-MAX_TILT, MAX_TILT)
            }
            return
        }

        // Relatif terhadap baseline: R_rel = R_current * R_baseline^T
        val rel = multiplyMatrix(rotationMatrix, transpose(base))
        val r20 = rel[2 * MATRIX_DIM + 0]
        val r21 = rel[2 * MATRIX_DIM + 1]
        val r22 = rel[2 * MATRIX_DIM + 2]
        // Sama seperti sebelum zero: kiri-kanan = roll (sumbu Y, r20),
        // depan-belakang = pitch (sumbu X, r21/r22).
        val rollRad = kotlin.math.atan2(r20.toDouble(), kotlin.math.sqrt((r21 * r21 + r22 * r22).toDouble()))
        val pitchRad = kotlin.math.atan2((-r21).toDouble(), r22.toDouble())
        val roll = Math.toDegrees(rollRad).toFloat()
        val pitch = Math.toDegrees(pitchRad).toFloat()
        if (pitch.isFinite() && roll.isFinite()) {
            _tiltLr.value = roll.coerceIn(-MAX_TILT, MAX_TILT)
            _tiltFb.value = pitch.coerceIn(-MAX_TILT, MAX_TILT)
        }
    }

    fun stop() {
        sensorEventListener?.let { sensorManager.unregisterListener(it) }
        sensorEventListener = null
        registered = false
        pendingZero = false
        _tiltLr.value = 0f
        _tiltFb.value = 0f
    }

    private fun multiplyMatrix(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(ROTATION_MATRIX_SIZE)
        for (i in 0 until MATRIX_DIM) {
            for (j in 0 until MATRIX_DIM) {
                var s = 0f
                for (k in 0 until MATRIX_DIM) {
                    s += a[i * MATRIX_DIM + k] * b[k * MATRIX_DIM + j]
                }
                r[i * MATRIX_DIM + j] = s
            }
        }
        return r
    }

    private fun transpose(m: FloatArray): FloatArray {
        val r = FloatArray(ROTATION_MATRIX_SIZE)
        for (i in 0 until MATRIX_DIM) {
            for (j in 0 until MATRIX_DIM) {
                r[j * MATRIX_DIM + i] = m[i * MATRIX_DIM + j]
            }
        }
        return r
    }

    private companion object {
        const val ROTATION_MATRIX_SIZE = 9
        const val MATRIX_DIM = 3
        const val INDEX_GRAVITY_X = 6
        const val INDEX_GRAVITY_Y = 7
        const val INDEX_GRAVITY_Z = 8
        const val MIN_GZ = 0.1f
        const val MAX_TILT = 90f
    }
}
