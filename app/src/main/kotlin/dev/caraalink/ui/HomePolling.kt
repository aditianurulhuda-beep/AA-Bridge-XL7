package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.link.CarSession
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.bluetooth.BluetoothAdapter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.net.Network

/** Server poll backs off to [SERVER_POLL_BACKED_OFF_MS] after this long spent waiting for the AA server. */
private const val SERVER_WAIT_BACKOFF_AFTER_MS = 30_000L
private const val SERVER_POLL_BACKED_OFF_MS = 10_000L

/**
 * Runs [block] now and then every [intervalMs] while the screen is
 * RESUMED (and [active]). Replaces the hand-rolled `while (true) { work;
 * delay }` polling loops on Home/Setup; decisions stay in the caller.
 * [keys] restart the effect when they change (e.g. the link environment).
 * Loops that used to run ungated are RESUMED-gated now; they refresh
 * immediately on resume, which is when their values are visible anyway.
 */
@Composable
internal fun rememberPolling(
    intervalMs: Long,
    active: Boolean = true,
    vararg keys: Any?,
    block: suspend () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(intervalMs, active, *keys) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                block()
                delay(intervalMs)
            }
        }
    }
}

/**
 * Interval for the next server poll. While the server is simply not up yet
 * (waiting), the fast 2 s cadence only matters for the first moments --
 * after [SERVER_WAIT_BACKOFF_AFTER_MS] of waiting it backs off to 10 s, and
 * any sighting of the server (or a fresh wait) returns to the fast cadence.
 */
internal fun serverPollIntervalMs(serverRunning: Boolean?, waitingSinceMs: Long, nowMs: Long): Long = when {
    serverRunning == true -> CarSession.SERVER_POLL_MS
    waitingSinceMs <= 0L -> CarSession.SERVER_POLL_MS
    nowMs - waitingSinceMs >= SERVER_WAIT_BACKOFF_AFTER_MS -> SERVER_POLL_BACKED_OFF_MS
    else -> CarSession.SERVER_POLL_MS
}

/** Tri-state server poll while resumed: null until the first poll lands (unknown is not known-off). */
@Composable
fun rememberServerRunning(): Boolean? {
    var running by remember { mutableStateOf<Boolean?>(null) }
    val env = linkEnvironment()
    var waitingSinceMs by remember(env) { mutableLongStateOf(0L) }
    var intervalMs by remember(env) { mutableLongStateOf(CarSession.SERVER_POLL_MS) }
    rememberPolling(intervalMs, true, env) {
        val result = try {
            env.serverRunning()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("HomeScreen", "server check failed", e)
            false
        }
        running = result
        val now = SystemClock.elapsedRealtime()
        waitingSinceMs = when {
            result -> 0L
            waitingSinceMs <= 0L -> now
            else -> waitingSinceMs
        }
        intervalMs = serverPollIntervalMs(result, waitingSinceMs, now)
    }
    return running
}


@Composable
internal fun rememberConnection(): ConnectionSnapshot {
    val env = linkEnvironment()
    var snapshot by remember(env) { mutableStateOf(env.snapshot()) }
    DisposableEffect(env) {
        val main = Handler(Looper.getMainLooper())
        val dispose = env.observeConnection { s -> main.post { snapshot = s } }
        onDispose { dispose() }
    }
    return snapshot
}

/** Radio/mode inputs for the Home tiles and hints. */
internal data class PolledHomeInputs(
    val hotspotEnabled: Boolean,
    val bluetoothEnabled: Boolean,
    val wifiEnabled: Boolean,
    val detectedMode: LanNetworkMode,
)

/**
 * Hotspot/Bluetooth/Wi-Fi/mode inputs, event-driven (no polling): network
 * callbacks for Wi-Fi station changes, plain state broadcasts for the two
 * inputs callbacks cannot see -- the phone's own AP toggle never surfaces
 * as a client network, and Bluetooth has no callback API. Any event
 * refreshes all four inputs, because each of them can flip the LAN mode.
 * Registrations live with the composition (DisposableEffect), so changes
 * while backgrounded are already reflected on return.
 */
@Composable
internal fun rememberConnectivityState(): PolledHomeInputs {
    val context = LocalContext.current
    var hotspotEnabled by remember {
        mutableStateOf(LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT)
    }
    var bluetoothEnabled by remember { mutableStateOf(AppSettings.isBluetoothEnabled(context)) }
    var wifiEnabled by remember { mutableStateOf(AppSettings.isWifiEnabled(context)) }
    var detectedMode by remember {
        mutableStateOf(LanNetworkModeDetector.detect(context))
    }
    DisposableEffect(context) {
        fun refresh() {
            hotspotEnabled = LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT
            bluetoothEnabled = AppSettings.isBluetoothEnabled(context)
            wifiEnabled = AppSettings.isWifiEnabled(context)
            detectedMode = LanNetworkModeDetector.detect(context)
        }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        // Callbacks are pinned to the main handler: they then write state on
        // the same thread as composition (and as the receivers below).
        val mainHandler = Handler(Looper.getMainLooper())
        // One callback object per registration: ConnectivityManager tracks
        // callbacks by identity, so reusing one would drop a registration.
        fun newCallback() = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()

            override fun onLost(network: Network) = refresh()

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()

            override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) = refresh()
        }
        val defaultCallback = newCallback()
        val wifiCallback = newCallback()
        // Two receiver instances, so each registration is released on its own
        // without an unregisterReceiver() pair that throws on a doubly-
        // registered intent filter.
        fun newReceiver() = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) = refresh()
        }
        val apStateReceiver = newReceiver()
        val bluetoothStateReceiver = newReceiver()
        val wifiRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        // Baseline refresh: pick up changes since composition read the inputs.
        refresh()
        var defaultRegistered = false
        var wifiRegistered = false
        if (cm != null) {
            defaultRegistered =
                runCatching { cm.registerDefaultNetworkCallback(defaultCallback, mainHandler) }.isSuccess
            wifiRegistered =
                runCatching { cm.registerNetworkCallback(wifiRequest, wifiCallback, mainHandler) }.isSuccess
        }
        val apRegistered = runCatching {
            context.registerReceiver(
                apStateReceiver,
                IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED"),
            )
        }.isSuccess
        val bluetoothRegistered = runCatching {
            context.registerReceiver(
                bluetoothStateReceiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            )
        }.isSuccess
        onDispose {
            if (defaultRegistered) runCatching { cm?.unregisterNetworkCallback(defaultCallback) }
            if (wifiRegistered) runCatching { cm?.unregisterNetworkCallback(wifiCallback) }
            if (apRegistered) runCatching { context.unregisterReceiver(apStateReceiver) }
            if (bluetoothRegistered) runCatching { context.unregisterReceiver(bluetoothStateReceiver) }
        }
    }
    return PolledHomeInputs(hotspotEnabled, bluetoothEnabled, wifiEnabled, detectedMode)
}
