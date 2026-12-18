package dev.caraalink.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dev.aditixl7.BuildConfig
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Provides vehicle speed from phone GPS via FusedLocationProviderClient,
 * exposed in km/h through [speedKmh]. Updates roughly once a second.
 *
 * Lifecycle contract: the caller owns start/stop. Call [start] when a speed
 * readout is wanted and the screen is at least STARTED, stop on ON_STOP and
 * on dispose (a `DisposableEffect` covers all three). The provider registers
 * no observer of its own, so an undisplayed screen cannot keep GPS running.
 * Start/stop are idempotent and safe to call repeatedly; each start re-checks
 * the permission, so granting it later (and returning to the screen) retries
 * on its own. Requires ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION
 * (already in the manifest).
 *
 * In debug builds with mock mode enabled, simulates the [mockSpeedAt] cycle so
 * the speedometer UI can be tested without moving or a fake GPS app.
 */
class SpeedProvider(
    private val context: Context,
) {

    private val _speedKmh = MutableStateFlow(0f)

    /** Current speed in km/h; 0 when stopped, without a fix, or without permission. */
    val speedKmh: StateFlow<Float> = _speedKmh.asStateFlow()

    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }
    private var locationCallback: LocationCallback? = null
    private var scope: CoroutineScope? = null
    private var registered = false
    private var retryScheduled = false

    private companion object {
        const val TAG = "SpeedProvider"
        const val LOCATION_UPDATE_INTERVAL_MS = 1000L
        const val LOCATION_MIN_UPDATE_INTERVAL_MS = 500L
        const val LOCATION_MAX_UPDATE_DELAY_MS = 2000L
        const val REQUEST_RETRY_DELAY_MS = 5_000L
        const val MOCK_UPDATE_INTERVAL_MS = 200L
        const val MS_TO_KMH = 3.6f
    }

    @SuppressLint("MissingPermission")
    fun start() {
        // Already running (real updates or the mock loop): nothing to do.
        if (registered || scope != null) return

        when {
            mockSpeedEnabled() -> startMockSpeedSimulation(newScope())
            hasLocationPermission() -> requestLocationUpdates(newScope())
            else -> {
                // Leave scope null so a later start() (for example after the
                // permission is granted) can try again.
                Log.i(TAG, "location permission not granted; speed stays 0 until start() is retried")
                _speedKmh.value = 0f
            }
        }
    }

    private fun newScope(): CoroutineScope = MainScope().also { scope = it }

    fun stop() {
        scope?.cancel()
        scope = null
        locationCallback?.let { callback ->
            runCatching { fusedClient.removeLocationUpdates(callback) }
                .onFailure { Log.w(TAG, "removeLocationUpdates failed", it) }
        }
        locationCallback = null
        registered = false
        retryScheduled = false
        _speedKmh.value = 0f
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates(scope: CoroutineScope) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(LOCATION_MIN_UPDATE_INTERVAL_MS)
            .setMaxUpdateDelayMillis(LOCATION_MAX_UPDATE_DELAY_MS)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location: Location? = result.lastLocation
                _speedKmh.value = if (location != null && location.hasSpeed()) {
                    // Location.speed is m/s.
                    (location.speed * MS_TO_KMH).coerceAtLeast(0f)
                } else {
                    0f
                }
            }
        }
        locationCallback = callback
        // Registered before the async call resolves so a failure can undo it;
        // requestLocationUpdates can fail when Play Services is missing or the
        // permission was revoked between the check and the call.
        registered = true
        fusedClient.requestLocationUpdates(request, context.mainExecutor, callback)
            .addOnFailureListener { error ->
                Log.w(TAG, "requestLocationUpdates failed; retrying in ${REQUEST_RETRY_DELAY_MS}ms", error)
                registered = false
                locationCallback = null
                _speedKmh.value = 0f
                scheduleRetry(scope)
            }
    }

    private fun scheduleRetry(scope: CoroutineScope) {
        if (retryScheduled) return
        retryScheduled = true
        scope.launch {
            delay(REQUEST_RETRY_DELAY_MS)
            retryScheduled = false
            if (!registered && hasLocationPermission()) {
                requestLocationUpdates(scope)
            }
        }
    }

    private fun startMockSpeedSimulation(scope: CoroutineScope) {
        scope.launch {
            var elapsedMs = 0L
            while (true) {
                delay(MOCK_UPDATE_INTERVAL_MS)
                elapsedMs += MOCK_UPDATE_INTERVAL_MS
                _speedKmh.value = mockSpeedAt(elapsedMs)
            }
        }
    }

    private fun mockSpeedEnabled(): Boolean =
        BuildConfig.DEBUG && AppSettings.mockMode(context)

    private fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
