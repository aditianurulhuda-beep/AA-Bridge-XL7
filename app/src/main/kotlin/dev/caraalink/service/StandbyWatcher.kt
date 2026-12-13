package dev.caraalink.service

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.settings.AppSettings
import android.net.Network
import android.net.NetworkRequest
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.aa.AndroidAutoServer

/** What a standby evaluation decided. */
internal enum class StandbyDecision { TRIGGER, WAIT, SERVER_DEAD }

/**
 * Pure standby gate: trigger a search only when idle, off cooldown, the AA
 * server and Bluetooth are ready, a LAN exists, and the current network
 * matches the last successful one. A ready network with a dead server is
 * reported separately so the service can post its retry reminder instead
 * of silently searching (or silently doing nothing).
 */
/** Everything [standbyDecision] needs to know about this evaluation round. */
internal data class StandbyInputs(
    val linkNone: Boolean,
    val wirelessIdle: Boolean,
    val cooldownElapsed: Boolean,
    val serverRunning: Boolean,
    val bluetoothEnabled: Boolean,
    val lanReady: Boolean,
    val gatewayMatches: Boolean,
    val withinAttemptBudget: Boolean,
)

/** The standby watcher's network gate: every input except the server and cooldown gates. */
internal fun standbyNetworkReady(inputs: StandbyInputs): Boolean =
    inputs.linkNone && inputs.wirelessIdle && inputs.bluetoothEnabled &&
        inputs.lanReady && inputs.gatewayMatches && inputs.withinAttemptBudget

internal fun standbyDecision(inputs: StandbyInputs): StandbyDecision = when {
    // The server-dead reminder promises standby will connect once the server
    // is started, so it is gated on the same network/Bluetooth readiness and
    // attempt budget as the trigger itself. The connect cooldown below is
    // separate: reminder repeats are throttled by their own persisted timestamp.
    !standbyNetworkReady(inputs) -> StandbyDecision.WAIT
    !inputs.serverRunning -> StandbyDecision.SERVER_DEAD
    !inputs.cooldownElapsed -> StandbyDecision.WAIT
    else -> StandbyDecision.TRIGGER
}

/**
 * Watches for the Wi-Fi network returning while standby is on, and starts
 * one LAN search ([onTrigger]) when the prerequisites line up. Kept out of
 * the service class so the standby logic stays in one small place. The
 * cooldown is persisted in preferences so a service restart cannot burst
 * searches; [onServerDead] fires (throttled) when the network is right but
 * the Android Auto server is not running.
 */
internal class StandbyWatcher(
    private val context: Context,
    private val handler: Handler,
    private val onTrigger: () -> Unit,
    private val onServerDead: () -> Unit,
) {
    private var callback: ConnectivityManager.NetworkCallback? = null

    /**
     * Periodic re-evaluation while armed: `onAvailable` only fires on
     * network changes, so server/Bluetooth becoming ready later (with the
     * network already up) would otherwise never be noticed.
     */
    private val recheckRunnable = object : Runnable {
        override fun run() {
            if (callback == null) return
            maybeTrigger()
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    /** Hotspot AP state changes do not reliably deliver a Wi-Fi `onAvailable`. */
    private val apStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handler.post { maybeTrigger() }
        }
    }

    /** Bluetooth becoming ready likewise has no network callback. */
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_ON) {
                handler.post { maybeTrigger() }
            }
        }
    }

    fun register() {
        if (callback != null) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handler.post { maybeTrigger() }
            }
        }
        callback = networkCallback
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching { cm.registerNetworkCallback(request, networkCallback) }
        registerCompat(apStateReceiver, IntentFilter(WIFI_AP_STATE_CHANGED))
        registerCompat(
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
        )
        handler.postDelayed(recheckRunnable, RECHECK_MS)
    }

    fun unregister() {
        val networkCallback = callback ?: return
        callback = null
        handler.removeCallbacks(recheckRunnable)
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback)
        }
        runCatching { context.unregisterReceiver(apStateReceiver) }
        runCatching { context.unregisterReceiver(bluetoothStateReceiver) }
    }

    private fun registerCompat(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    fun maybeTrigger() {
        // A stale watcher (queued post after unregister, abnormal destroy)
        // must never start a search once standby is off or unregistered.
        if (callback == null || !AppSettings.standbyEnabled(context)) return
        val snap = ConnectionStateHolder.snapshot
        val now = System.currentTimeMillis()
        val mode = LanNetworkModeDetector.detect(context)
        val currentSignature =
            LanNetworkModeDetector.signature(context)
        val lastSignature = AppSettings.lastSuccessNetworkSignature(context)
        val gatewayMatches = lastSignature.isEmpty() || currentSignature == lastSignature
        // Attempt budget for the most recent network signature: failures
        // count only against the signature they happened on, so switching
        // networks (or a success, which resets the counter) restores the
        // budget. This bounds the recheck loop instead of searching every
        // ~2 minutes forever.
        val failuresOnCurrentNetwork =
            if (AppSettings.standbyFailureSignature(context) == currentSignature) {
                AppSettings.standbyFailures(context)
            } else {
                0
            }
        val withinAttemptBudget = failuresOnCurrentNetwork < MAX_STANDBY_ATTEMPTS_PER_NETWORK
        val decision = standbyDecision(
            StandbyInputs(
                linkNone = snap.link == CarLink.NONE,
                wirelessIdle = snap.wireless == WirelessPhase.IDLE,
                cooldownElapsed = now - AppSettings.standbyLastAttemptMs(context) >= STANDBY_COOLDOWN_MS,
                serverRunning = AndroidAutoServer.isRunning(),
                bluetoothEnabled = AppSettings.isBluetoothEnabled(context),
                lanReady = mode != LanNetworkMode.NONE,
                gatewayMatches = gatewayMatches,
                withinAttemptBudget = withinAttemptBudget,
            ),
        )
        when (decision) {
            StandbyDecision.TRIGGER -> {
                AppSettings.setStandbyLastAttemptMs(context, now)
                AppSettings.setStandbyFailures(context, failuresOnCurrentNetwork + 1)
                AppSettings.setStandbyFailureSignature(context, currentSignature)
                onTrigger()
            }
            StandbyDecision.SERVER_DEAD -> {
                val lastNotified = AppSettings.standbyLastServerDeadNotifMs(context)
                if (now - lastNotified >= SERVER_DEAD_NOTIF_COOLDOWN_MS) {
                    AppSettings.setStandbyLastServerDeadNotifMs(context, now)
                    onServerDead()
                }
            }
            StandbyDecision.WAIT -> Unit
        }
    }

    private companion object {
        const val STANDBY_COOLDOWN_MS = 30_000L
        const val SERVER_DEAD_NOTIF_COOLDOWN_MS = 5 * 60_000L
        const val RECHECK_MS = 30_000L
        const val MAX_STANDBY_ATTEMPTS_PER_NETWORK = 3
        const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    }
}
