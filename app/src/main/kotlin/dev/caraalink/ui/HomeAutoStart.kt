package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.WifiGateway
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.Network

private const val AUTO_START_COOLDOWN_MS = 10_000L
private const val WIFI_AP_STATE_ENABLED = 13
private const val HOTSPOT_JOIN_DELAY_MS = 5000L

/** Auto-starts when Wi-Fi becomes available, if enabled and ready. Cooldown 10s. */
@Composable
internal fun rememberAutoStartOnNetwork(
    enabled: Boolean,
    ready: Boolean,
    displayState: HomeState,
    onStart: () -> Unit,
) {
    val context = LocalContext.current
    var lastAutoStart by remember { mutableStateOf(0L) }
    DisposableEffect(context, enabled, ready, displayState) {
        if (!enabled || !ready || displayState != HomeState.READY) {
            onDispose { }
        } else {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Only auto-start when the head unit is on the same network as last time
                    // (hotspot or the same Wi-Fi router), to avoid triggering on unrelated Wi-Fi.
                    val lastGw = AppSettings.lastConnectedGateway(context)
                    val wm = context.getSystemService(Context.WIFI_SERVICE)
                        as? WifiManager
                    val currentGw = wm?.dhcpInfo?.gateway?.let { WifiGateway.format(it) }.orEmpty()
                    if (lastGw.isNotEmpty() && currentGw.isNotEmpty() && lastGw != currentGw) return
                    val now = System.currentTimeMillis()
                    if (now - lastAutoStart < AUTO_START_COOLDOWN_MS) return
                    lastAutoStart = now
                    onStart()
                }
            }
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, callback)
            onDispose { cm.unregisterNetworkCallback(callback) }
        }
    }
}

/** Auto-starts when the phone hotspot turns on (experimental): waits for the head unit to join, then starts. */
@Composable
internal fun rememberAutoStartOnHotspotTurnedOn(enabled: Boolean, displayState: HomeState, onStart: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentDisplayState by rememberUpdatedState(displayState)
    DisposableEffect(context, enabled, displayState) {
        if (!enabled || displayState != HomeState.READY) {
            onDispose { }
        } else {
            var pendingJob: Job? = null
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val state = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)
                    if (state == WIFI_AP_STATE_ENABLED) {
                        pendingJob?.cancel()
                        pendingJob = scope.launch {
                            kotlinx.coroutines.delay(HOTSPOT_JOIN_DELAY_MS)
                            if (AppSettings.isLanReady(ctx) && currentDisplayState == HomeState.READY) {
                                onStart()
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED")
            context.registerReceiver(receiver, filter)
            onDispose {
                pendingJob?.cancel()
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }
}
