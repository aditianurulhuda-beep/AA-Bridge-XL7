package dev.caraalink.aa

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Day/night for AA's night-mode sensor, from the sun's position at the phone's last known location. */
object NightMode {

    /** Null when there's no location, so nothing is sent and AA keeps its own default. */
    fun current(context: Context): Boolean? =
        lastLocation(context)?.let { isNight(it.latitude, it.longitude, System.currentTimeMillis()) }

    private fun lastLocation(context: Context): Location? {
        if (
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val lm = context.getSystemService(LocationManager::class.java)
        return try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (e: SecurityException) {
            Log.w("NightMode", "last known location unavailable: ${e.message}")
            null
        }
    }

    private const val MILLIS_PER_DAY = 86_400_000.0
    private const val UNIX_EPOCH_JDN = 2440587.5
    private const val J2000_JDN = 2451545.0
    private const val MEAN_LONGITUDE_BASE = 280.460
    private const val MEAN_LONGITUDE_RATE = 0.9856474
    private const val ANOMALY_BASE = 357.528
    private const val ANOMALY_RATE = 0.9856003
    private const val EQUATION_CENTER_FIRST = 1.915
    private const val EQUATION_CENTER_SECOND = 0.020
    private const val OBLIQUITY_BASE = 23.439
    private const val OBLIQUITY_RATE = 0.0000004
    private const val SIDEREAL_BASE_HOURS = 18.697374558
    private const val SIDEREAL_RATE_HOURS = 24.06570982441908
    private const val DEGREES_PER_HOUR = 15.0
    private const val SUNSET_ALTITUDE_DEGREES = -0.833

    /** Sun below the standard sunset altitude (-0.833°). Low-precision Astronomical Almanac formula. */
    fun isNight(latitude: Double, longitude: Double, epochMillis: Long): Boolean {
        val n = epochMillis / MILLIS_PER_DAY + UNIX_EPOCH_JDN - J2000_JDN
        val meanLongitude = MEAN_LONGITUDE_BASE + MEAN_LONGITUDE_RATE * n
        val anomaly = Math.toRadians(ANOMALY_BASE + ANOMALY_RATE * n)
        val eclipticLongitude = Math.toRadians(
            meanLongitude + EQUATION_CENTER_FIRST * sin(anomaly) + EQUATION_CENTER_SECOND * sin(2 * anomaly),
        )
        val obliquity = Math.toRadians(OBLIQUITY_BASE - OBLIQUITY_RATE * n)
        val declination = asin(sin(obliquity) * sin(eclipticLongitude))
        val rightAscension = Math.toDegrees(
            atan2(cos(obliquity) * sin(eclipticLongitude), cos(eclipticLongitude)),
        )
        val siderealDegrees = (SIDEREAL_BASE_HOURS + SIDEREAL_RATE_HOURS * n) * DEGREES_PER_HOUR
        val hourAngle = Math.toRadians(siderealDegrees + longitude - rightAscension)
        val lat = Math.toRadians(latitude)
        val altitude = Math.toDegrees(
            asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)),
        )
        return altitude < SUNSET_ALTITUDE_DEGREES
    }
}
