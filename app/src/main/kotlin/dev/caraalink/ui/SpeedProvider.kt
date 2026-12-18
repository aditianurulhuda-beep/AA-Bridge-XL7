package dev.caraalink.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.OnLifecycleEvent
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dev.aditixl7.BuildConfig
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Provides vehicle speed from phone GPS via FusedLocationProviderClient.
 * Updates ~1 Hz when location changes. Exposes speed in km/h via StateFlow.
 *
 * Lifecycle-aware: call start()/stop() from a LaunchedEffect keyed by connection state.
 * Requires ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION (already in manifest).
 *
 * In debug builds with mock mode enabled, simulates a speed cycle (0→120→0 km/h)
 * so the speedometer UI can be tested without moving or a fake GPS app.
 */
class SpeedProvider(
    private val context: Context,
    private val lifecycle: Lifecycle
) : LifecycleObserver {

    /** Current speed in km/h. 0 when no fix or permission denied. */
    val speedKmh: MutableStateFlow<Float> = MutableStateFlow(0f)

    private val fusedClient: FusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(context)
    private var locationCallback: LocationCallback? = null
    private var isStarted = false
    private var mockJob: Job? = null

    private companion object {
        const val LOCATION_UPDATE_INTERVAL_MS = 1000L
        const val LOCATION_MIN_UPDATE_INTERVAL_MS = 500L
        const val LOCATION_MAX_UPDATE_DELAY_MS = 2000L
        const val MS_TO_KMH = 3.6f
        // Mock speed cycle: 0 → 120 → 0 km/h over ~20 seconds
        const val MOCK_MAX_SPEED_KMH = 120f
        const val MOCK_CYCLE_DURATION_MS = 20_000L
        const val MOCK_UPDATE_INTERVAL_MS = 200L
    }

    init {
        lifecycle.addObserver(this)
    }

    @OnLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    fun onDestroy() {
        stop()
        lifecycle.removeObserver(this)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (isStarted) return

        if (BuildConfig.DEBUG && AppSettings.mockMode(context)) {
            startMockSpeedSimulation()
            isStarted = true
        } else if (hasLocationPermission()) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_UPDATE_INTERVAL_MS)
                .setMinUpdateIntervalMillis(LOCATION_MIN_UPDATE_INTERVAL_MS)
                .setMaxUpdateDelayMillis(LOCATION_MAX_UPDATE_DELAY_MS)
                .build()

            locationCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val loc = result.lastLocation
                    if (loc != null && loc.hasSpeed()) {
                        // loc.speed is in m/s, convert to km/h
                        speedKmh.value = (loc.speed * MS_TO_KMH).coerceAtLeast(0f)
                    } else {
                        speedKmh.value = 0f
                    }
                }
            }

            locationCallback?.let { callback ->
                fusedClient.requestLocationUpdates(request, context.mainExecutor, callback)
                isStarted = true
            }
        } else {
            speedKmh.value = 0f
        }
    }

    fun stop() {
        // Stop mock simulation
        mockJob?.cancel()
        mockJob = null

        // Stop real GPS
        if (!isStarted) return
        locationCallback?.let { fusedClient.removeLocationUpdates(it) }
        locationCallback = null
        isStarted = false
        speedKmh.value = 0f
    }

    private fun startMockSpeedSimulation() {
        mockJob = CoroutineScope(Dispatchers.Main).launch {
            var elapsedMs = 0L
            while (true) {
                delay(MOCK_UPDATE_INTERVAL_MS)
                elapsedMs += MOCK_UPDATE_INTERVAL_MS
                val cyclePos = (elapsedMs % MOCK_CYCLE_DURATION_MS).toFloat() / MOCK_CYCLE_DURATION_MS
                // Triangle wave: 0 → 1 → 0
                val triangle = 1f - kotlin.math.abs(cyclePos * 2f - 1f) * 2f
                speedKmh.value = (triangle * MOCK_MAX_SPEED_KMH).coerceAtLeast(0f)
            }
        }
    }

    private fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Expose as read-only StateFlow for Compose collectAsState() */
    val speedFlow = speedKmh.asStateFlow()
}
