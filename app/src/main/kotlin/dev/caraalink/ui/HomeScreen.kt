package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.link.CarSession
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.WifiGateway
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.caraalink.diagnostics.logSwallowedFailure
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.bluetooth.BluetoothAdapter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import android.net.Network

private const val SEARCH_TICK_MS = 1_000L

/** Server poll backs off to [SERVER_POLL_BACKED_OFF_MS] after this long spent waiting for the AA server. */
private const val SERVER_WAIT_BACKOFF_AFTER_MS = 30_000L
private const val SERVER_POLL_BACKED_OFF_MS = 10_000L
private const val MOCK_SEARCH_DELAY_MS = 2_000L
private const val MOCK_CONNECT_DELAY_MS = 1_000L
private const val SEARCH_STAGE_EARLY_END_SEC = 15L
private const val SEARCH_STAGE_MID_END_SEC = 45L
private const val SECONDS_PER_MINUTE = 60L

// Small dashboard buttons: same bezel/disc language as the main status ring
// (DashParts), scaled down; the label sits under the circle like a telltale.
private val TILE_DIAMETER = 56.dp
private val TILE_BORDER_WIDTH = 1.5.dp
private val TILE_ICON_SIZE = 22.dp
private val TILE_LABEL_GAP = 4.dp
private const val TILE_BORDER_ALPHA = 0.7f
private const val ICON_STATUS_PULSE_HALF_MS = 600

internal fun formatElapsed(sec: Long): String =
    "%d:%02d".format(java.util.Locale.ROOT, sec / SECONDS_PER_MINUTE, sec % SECONDS_PER_MINUTE)

/** Staged instruction shown while searching/connecting, by elapsed seconds. */
internal fun searchStageRes(elapsedSec: Long): Int = when {
    elapsedSec < SEARCH_STAGE_EARLY_END_SEC -> R.string.home_search_car_hint
    elapsedSec < SEARCH_STAGE_MID_END_SEC -> R.string.home_search_stage_mid
    else -> R.string.home_search_stage_late
}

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
private fun rememberConnection(): ConnectionSnapshot {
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
private data class PolledHomeInputs(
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
private fun rememberConnectivityState(): PolledHomeInputs {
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

/** Auto-starts when Wi-Fi becomes available, if enabled and ready. Cooldown 10s. */
@Composable
private fun rememberAutoStartOnNetwork(enabled: Boolean, ready: Boolean, displayState: HomeState, onStart: () -> Unit) {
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
                    if (now - lastAutoStart < 10_000) return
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
private fun rememberAutoStartOnHotspotTurnedOn(enabled: Boolean, displayState: HomeState, onStart: () -> Unit) {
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
                    if (state == 13) { // WIFI_AP_STATE_ENABLED
                        pendingJob?.cancel()
                        pendingJob = scope.launch {
                            kotlinx.coroutines.delay(5000)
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

/**
 * Guided prerequisite-flow state. Starting only arms it: the RESUMED
 * effect in [rememberPrereqFlow] is the single place that opens a
 * prereq's settings, so a tap can never open one twice (tap handler +
 * effect) or leave the flow awaiting a step nobody opened.
 */
private class PrereqFlowState {
    var inProgress by mutableStateOf(false)
    var awaitedStep by mutableStateOf<PrereqStep?>(null)
    var connectAfterPrereqs by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)

    /**
     * Arms the flow. Ring taps count toward tap-to-connected; deep-link
     * arrivals do not (their tap happened outside the app, by definition
     * of the metric).
     */
    fun start(recordTap: Boolean, context: Context) {
        if (recordTap) ConnectionMetrics.recordConnectTap(context)
        inProgress = true
        awaitedStep = null
        attempt++
    }

    /** One RESUMED evaluation of the flow, from fresh prereq reads. */
    suspend fun evaluateOnce(
        context: Context,
        env: LinkEnvironment,
        onConnect: () -> Unit,
        onFinishWithHotspotHint: () -> Unit,
    ) {
        if (!inProgress) return
        val fresh = readFreshPrereqs(context, env)
        val decision = prereqFlowDecision(
            awaitedStep = awaitedStep,
            serverRunning = fresh.serverRunning,
            modeReady = fresh.modeReady,
            bluetoothEnabled = fresh.bluetoothEnabled,
        )
        applyDecision(decision, context, env, onConnect, onFinishWithHotspotHint)
    }

    private data class FreshPrereqs(
        val serverRunning: Boolean,
        val modeReady: Boolean,
        val bluetoothEnabled: Boolean,
    )

    // Catching Throwable here is deliberate (as in the original inline
    // read): a failed fresh probe must degrade to "not ready", never crash.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun readFreshPrereqs(context: Context, env: LinkEnvironment): FreshPrereqs {
        // Re-check every prereq fresh instead of trusting the polled
        // `serverRunning`/`modeReady` states: those freeze while a
        // settings screen is in front, and the 2 s IO poll races this
        // block on return. Reading the stale `false` here reopened the
        // AA settings the user had just started the server in and come
        // back from, so Back could never land on Home. The decision
        // also ends the flow when the awaited step is still missing,
        // instead of reopening the same screen on every resume.
        val freshServerRunning = try {
            env.serverRunning()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("HomeScreen", "server check failed", e)
            false
        }
        val freshModeReady = runCatching {
            LanNetworkModeDetector.detect(context) != LanNetworkMode.NONE
        }.logSwallowedFailure(context, "home").getOrDefault(false)
        val freshBluetooth = runCatching {
            AppSettings.isBluetoothEnabled(context)
        }.logSwallowedFailure(context, "home").getOrDefault(false)
        return FreshPrereqs(freshServerRunning, freshModeReady, freshBluetooth)
    }

    private fun applyDecision(
        decision: PrereqFlowDecision,
        context: Context,
        env: LinkEnvironment,
        onConnect: () -> Unit,
        onFinishWithHotspotHint: () -> Unit,
    ) {
        when (decision) {
            is PrereqFlowDecision.Open -> {
                val opened = runCatching { openPrereqSettings(decision.step, context) }
                    .logSwallowedFailure(context, "home")
                    .getOrDefault(false)
                if (opened) {
                    awaitedStep = decision.step
                } else {
                    inProgress = false
                    awaitedStep = null
                    connectAfterPrereqs = false
                }
            }
            PrereqFlowDecision.Finish -> {
                inProgress = false
                awaitedStep = null
                if (connectAfterPrereqs) {
                    connectAfterPrereqs = false
                    // Re-read the live snapshot: a search auto-started
                    // meanwhile must not be torn down by a second start.
                    val live = env.snapshot()
                    // A mock session counts as busy for the same reason.
                    val busy = MockLinkSessionHolder.state != null ||
                        live.wireless == WirelessPhase.SEARCHING ||
                        live.wireless == WirelessPhase.CONNECTING ||
                        live.wireless == WirelessPhase.RECONNECTING ||
                        live.phase.isCarConnected()
                    if (!busy) onConnect()
                }
            }
            PrereqFlowDecision.Cancel -> {
                inProgress = false
                awaitedStep = null
                connectAfterPrereqs = false
            }
            PrereqFlowDecision.FinishWithHotspotHint -> {
                inProgress = false
                awaitedStep = null
                connectAfterPrereqs = false
                onFinishWithHotspotHint()
            }
        }
    }


}

/** Runs [PrereqFlowState.evaluateOnce] on every RESUMED entry while the flow is armed. */
@Composable
private fun rememberPrereqFlow(
    startConnect: () -> Unit,
    onFinishWithHotspotHint: () -> Unit,
): PrereqFlowState {
    val context = LocalContext.current
    val env = linkEnvironment()
    val flow = remember { PrereqFlowState() }
    val currentStartConnect by rememberUpdatedState(startConnect)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, flow.inProgress, flow.attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            flow.evaluateOnce(context, env, { currentStartConnect() }, onFinishWithHotspotHint)
        }
    }
    return flow
}

/** The amber workflow hint, shared by both orientations' controls column. */
@Composable
private fun HomeHintText(hintRes: Int) {
    Text(
        stringResource(hintRes),
        style = MaterialTheme.typography.bodySmall,
        color = Dash.Amber,
        textAlign = TextAlign.Center,
    )
}

/**
 * Mode/tiles + hint + actions + log link, shared by portrait and
 * landscape. Only the hint/actions order and portrait spacers differ:
 * landscape (SpaceEvenly column) has always shown actions above the
 * hint, portrait hint above actions.
 */
@Composable
private fun HomeControls(
    ui: ModeTilesUi,
    state: HomeState,
    hintRes: Int?,
    portrait: Boolean,
) {
    ModeAndTiles(ui)
    if (portrait) {
        if (hintRes != null) {
            Spacer(Modifier.height(8.dp))
            HomeHintText(hintRes)
        }
        Spacer(Modifier.height(16.dp))
        HomeActions(state, ui.onRetry)
    } else {
        HomeActions(state, ui.onRetry)
        if (hintRes != null) {
            HomeHintText(hintRes)
        }
    }
    // Debug builds keep the log export on the home screen for testers.
    // Release builds tuck it away in Settings, About instead.
    if (BuildConfig.DEBUG) {
        SendLogsLink()
    }
}

/** The wordmark on screens without the settings gear. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
        Wordmark()
    }
}

/**
 * LAN mode: phone and head unit on the same Wi-Fi network (home router,
 * hotspot, MiFi). The car's IP changes per network, so it is discovered each
 * time instead of remembered.
 */
/** How long a deep-link CONNECT stays actionable after it arrives. */
internal const val CONNECT_COMMAND_TTL_MS = 120_000L

/** True when a deep-link command aged [ageMs] is still fresh enough to honor. */
internal fun shouldHonorConnectCommand(ageMs: Long, ttlMs: Long = CONNECT_COMMAND_TTL_MS): Boolean =
    ageMs in 0..ttlMs

/** Wireless phases during which a deep-link CONNECT must be dropped, not queued. */
internal val CONNECT_BUSY_PHASES = setOf(
    WirelessPhase.SEARCHING,
    WirelessPhase.CONNECTING,
    WirelessPhase.RECONNECTING,
)

/** The override wins; AUTO follows the live link (cable wins only when actually on cable). */
internal fun resolveConnectionMode(
    override: AppSettings.ConnectionMode,
    link: CarLink,
): AppSettings.ConnectionMode = when (override) {
    AppSettings.ConnectionMode.AUTO ->
        if (link == CarLink.CABLE) AppSettings.ConnectionMode.USB else AppSettings.ConnectionMode.WIRELESS
    else -> override
}

fun startLan(context: Context) {
    context.startForegroundService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_LAN),
    )
}

private fun stopLink(context: Context) {
    val intent = Intent(context, UsbLinkForegroundService::class.java)
        .setAction(UsbLinkForegroundService.ACTION_STOP)
    context.startService(intent)
}

/** Opens the system settings for one guided-flow step; false when nothing could be opened. */
private fun openPrereqSettings(step: PrereqStep, context: Context): Boolean = when (step) {
    PrereqStep.SERVER -> AndroidAutoServer.openSettings(context)
    PrereqStep.NETWORK -> {
        AppSettings.openHotspotSettings(context)
        true
    }
    PrereqStep.BLUETOOTH -> {
        AppSettings.openBluetoothSettings(context)
        true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onPermissionsRevoked: () -> Unit = {},
    connectRequested: Boolean = false,
    connectRequestedAtMs: Long = 0L,
    onConnectConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val env = linkEnvironment()
    val serverRunningState = rememberServerRunning()
    val serverRunning: Boolean = serverRunningState == true
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    val state = homeState(serverRunning, carConnected, connection.wireless)
    val mockMode = AppSettings.mockMode(context)
    var showTurnOffServerPrompt by remember { mutableStateOf(false) }
    val connectivity = rememberConnectivityState()
    val detectedMode = connectivity.detectedMode
    val hotspotEnabled = connectivity.hotspotEnabled
    val bluetoothEnabled = connectivity.bluetoothEnabled
    val wifiEnabled = connectivity.wifiEnabled
    val connectionMode = resolveConnectionMode(AppSettings.connectionModeOverride(context), connection.link)
    val modeReady = detectedMode != LanNetworkMode.NONE
    val usbMode = connectionMode == AppSettings.ConnectionMode.USB
    val allPrereqsReady = homePrereqsReady(
        serverRunning = serverRunning,
        modeReady = modeReady,
        bluetoothEnabled = AppSettings.isBluetoothEnabled(context),
        usbMode = usbMode,
    )
    val missingPrereqs = buildList {
        if (!serverRunning) add(stringResource(R.string.home_aa_server))
        if (!usbMode) {
            if (!modeReady) {
                add(stringResource(R.string.home_missing_network))
            }
            if (!AppSettings.isBluetoothEnabled(context)) add(stringResource(R.string.tile_bluetooth))
        }
    }.joinToString(", ")
    // Simulated head-unit link (debug mock mode only). While a mock session
    // is active it alone decides SEARCHING/CONNECTING/CONNECTED; with none,
    // Home shows the real state. Nothing else is faked: server polling, LAN
    // detection, the tiles, the prerequisite flow and deep-link validation
    // all keep their real values and gating, exactly as without mock mode.
    // The session lives in MockLinkSessionHolder so it survives navigating
    // away from Home, like the real link persists in its service.
    val mockSessionState = MockLinkSessionHolder.state
    LaunchedEffect(mockSessionState, mockMode) {
        if (!mockMode) {
            MockLinkSessionHolder.state = null
            return@LaunchedEffect
        }
        val delayMs = when (mockSessionState) {
            HomeState.SEARCHING -> MOCK_SEARCH_DELAY_MS
            HomeState.CONNECTING -> MOCK_CONNECT_DELAY_MS
            else -> return@LaunchedEffect
        }
        delay(delayMs)
        MockLinkSessionHolder.state = nextMockSessionState(mockSessionState) ?: return@LaunchedEffect
    }
    // End the session only on a falling edge of the polled server: a stale
    // false before any true observation (fresh-probe starts lag the poll)
    // must not kill a just-started session. The seen-running flag lives in
    // the holder and the poll is tri-state, so stopping the server while
    // away from Home still fires on return (unknown neither seeds nor fires).
    LaunchedEffect(mockSessionState, serverRunningState) {
        if (mockSessionState == null) {
            MockLinkSessionHolder.sawServerRunning = false
            return@LaunchedEffect
        }
        if (serverRunningState == true) {
            MockLinkSessionHolder.sawServerRunning = true
        } else if (serverStoppedDuringSession(MockLinkSessionHolder.sawServerRunning, serverRunningState)) {
            MockLinkSessionHolder.state = null
        }
    }
    val mockSessionActive = mockMode && mockSessionState != null
    // The single seam where mock mode diverges: starting the link to the
    // head unit. Every caller keeps its real gating (prerequisites, fresh
    // checks, cooldowns) and metrics recording; only this call is swapped.
    // Remembered so its instance stays stable for rememberUpdatedState below
    // (a fresh lambda per recomposition would loop via the SideEffect write).
    val startConnect: () -> Unit = remember(context, mockMode) {
        {
            if (mockMode) {
                MockLinkSessionHolder.sawServerRunning = false
                MockLinkSessionHolder.state = HomeState.SEARCHING
            } else {
                startLan(context)
            }
        }
    }
    val displayState = displayHomeState(state, mockSessionState?.takeIf { mockSessionActive })
    val currentStartConnect by rememberUpdatedState(startConnect)
    // Auto-start when Wi-Fi becomes available or the hotspot turns on
    // (if enabled); each hook gates on the ready state itself.
    rememberAutoStartOnNetwork(
        enabled = AppSettings.autoStartOnHeadUnit(context),
        ready = allPrereqsReady,
        displayState = displayState,
    ) { currentStartConnect() }
    rememberAutoStartOnHotspotTurnedOn(
        enabled = AppSettings.autoStartOnHeadUnit(context),
        displayState = displayState,
    ) { currentStartConnect() }


    val searchName = stringResource(R.string.nearby_your_car)



    val alert = displayState == HomeState.NOT_FOUND ||
        displayState == HomeState.WIFI_OFF

    // Inline hint state: shown when user taps connect but LAN is not ready.
    var hotspotHint by remember { mutableStateOf(false) }

    // Auto-continue prerequisite setup when returning from system settings.
    // Only active while the flow is armed; auto-starts only a pending
    // deep-link connect once every prereq holds.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!permissionsGranted(context)) {
                onPermissionsRevoked()
            }
        }
    }
    val prereqFlow = rememberPrereqFlow(startConnect) { hotspotHint = true }


    // Auto-dismiss inline hint once the link is (re)connected or hotspot turns on.
    // In an effect, not during composition: writing state while composing
    // re-triggers the very composition it clears state for.
    LaunchedEffect(displayState, hotspotEnabled, hotspotHint) {
        if (hotspotHint && (displayState == HomeState.CONNECTED || hotspotEnabled)) {
            hotspotHint = false
        }
    }
    // Remember the network gateway on successful connection, for auto-start gating.
    // A mock CONNECTED must not overwrite the real gateway (live holder read).
    LaunchedEffect(displayState) {
        if (displayState == HomeState.CONNECTED && MockLinkSessionHolder.state == null) {
            val wm = context.getSystemService(Context.WIFI_SERVICE)
                as? WifiManager
            val g = wm?.dhcpInfo?.gateway ?: 0
            if (g != 0) {
                AppSettings.setLastConnectedGateway(context, WifiGateway.format(g))
            }
        }
    }

    val onRingTap: (HomeState) -> Unit = { tapped ->
        when (tapped) {
            HomeState.READY -> {
                if (
                    modeReady && serverRunning &&
                    AppSettings.isBluetoothEnabled(context)
                ) {
                    ConnectionMetrics.recordConnectTap(context)
                    currentStartConnect()
                } else {
                    prereqFlow.start(true, context)
                }
            }
            HomeState.SEARCHING, HomeState.CONNECTING -> {
                Log.i("HomeScreen", "tap stop while $tapped")
                if (mockSessionActive) {
                    MockLinkSessionHolder.state = null
                } else {
                    ConnectionStateHolder.update {
                        it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                    }
                    stopLink(context)
                }
            }
            HomeState.CONNECTED -> {
                if (mockSessionActive) {
                    MockLinkSessionHolder.state = null
                } else {
                    stopLink(context)
                }
                showTurnOffServerPrompt = true
            }
            HomeState.NOT_FOUND -> {
                if (!allPrereqsReady) {
                    prereqFlow.start(true, context)
                } else if (AppSettings.isLanReady(context)) {
                    ConnectionMetrics.recordConnectTap(context)
                    currentStartConnect()
                } else {
                    hotspotHint = true
                }
            }
            HomeState.WIFI_OFF -> Unit
        }
    }
    // Deep-link CONNECT (QS tile fallback / retry notification): validate
    // prerequisites fresh, connect at once when ready, otherwise arm the
    // guided flow to connect when it finishes. Never starts blindly.
    LaunchedEffect(connectRequested, connectRequestedAtMs) {
        if (!connectRequested) return@LaunchedEffect
        // Consume only after validation, synchronously at the end: flipping
        // the effect key mid-suspension would cancel this coroutine before
        // the (already consumed) command could act. The block after the
        // server check contains no suspension point, so it cannot be
        // cancelled halfway.
        val freshServer = try {
            env.serverRunning()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("HomeScreen", "connect deep-link server check failed", e)
            false
        }
        val ageMs = if (connectRequestedAtMs == 0L) {
            0L
        } else {
            SystemClock.elapsedRealtime() - connectRequestedAtMs
        }
        // Judge actionability from the live snapshot, not the polled
        // displayState captured when this effect launched (it lags the
        // server poll and can still say READY mid-search), and not via
        // homeState() (its server-first precedence would call a streaming
        // link READY when the fresh probe momentarily misses).
        val live = env.snapshot()
        val actionable = !live.phase.isCarConnected() &&
            live.wireless !in CONNECT_BUSY_PHASES &&
            MockLinkSessionHolder.state == null
        if (shouldHonorConnectCommand(ageMs) && actionable) {
            val freshReady = freshServer &&
                LanNetworkModeDetector.detect(context) != LanNetworkMode.NONE &&
                runCatching { AppSettings.isBluetoothEnabled(context) }.getOrDefault(false)
            if (freshReady) {
                currentStartConnect()
            } else {
                prereqFlow.connectAfterPrereqs = true
                prereqFlow.start(false, context)
            }
        }
        onConnectConsumed()
    }
    val homeTitle = when (displayState) {
        HomeState.READY -> stringResource(R.string.home_ready_title)
        HomeState.CONNECTED -> AppSettings.carDisplayName(context)
        HomeState.SEARCHING, HomeState.CONNECTING -> searchName
        HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
            stringResource(R.string.home_failed_title, searchName)
        } else {
            stringResource(R.string.home_not_found_title)
        }
        HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
    }
    val missingText = if (displayState == HomeState.READY && !allPrereqsReady) {
        stringResource(R.string.home_missing_prereqs, missingPrereqs)
    } else {
        null
    }
    // Only the link is synthetic while a mock session is active; every
    // prerequisite input (server, Bluetooth, detected mode) stays real.
    val hintConnection = if (mockSessionActive) connection.copy(link = CarLink.WIRELESS) else connection
    val allReady = serverRunning && hotspotEnabled && bluetoothEnabled && hintConnection.link != CarLink.NONE
    val hintRes = if (!allReady) {
        workflowHint(
            displayState,
            HomePrereqs(
                serverRunning,
                bluetoothEnabled,
                connectionMode == AppSettings.ConnectionMode.WIRELESS,
                detectedMode,
            ),
            hintConnection,
        )
    } else {
        null
    }

    val modeTilesUi = ModeTilesUi(
        connectionMode == AppSettings.ConnectionMode.WIRELESS,
        detectedMode,
        ConnectivityState(serverRunning, hotspotEnabled, bluetoothEnabled, wifiEnabled),
        showTurnOffServerPrompt,
        onDismissTurnOffPrompt = { showTurnOffServerPrompt = false },
        onRetry = currentStartConnect,
    )

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(
        Modifier
            .fillMaxSize()
            .testTag(UiTags.HOME_SCREEN)
            .dashGlow(
                when {
                    alert -> Dash.GlowAmber
                    displayState == HomeState.READY -> Dash.GlowIdle
                    else -> Dash.GlowTeal
                },
            )
            .systemBarsPadding(),
    ) {
        DashTopBar(onOpenSettings)
        if (isLandscape) {
            // Landscape: controls on the left, the start/stop ring on the right.
            Row(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    HomeControls(
                        ui = modeTilesUi,
                        state = displayState,
                        hintRes = null,
                        portrait = false,
                    )
                }
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    RingTitleBlock(
                        state = displayState,
                        missingText = missingText,
                        hotspotHint = hotspotHint,
                        title = homeTitle,
                        onRingTap = onRingTap,
                        hintRes = null,
                    )
                }
            }
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(20.dp))
                RingTitleBlock(
                    state = displayState,
                    missingText = missingText,
                    hotspotHint = hotspotHint,
                    title = homeTitle,
                    onRingTap = onRingTap,
                    hintRes = hintRes,
                )
                Spacer(Modifier.height(24.dp))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HomeControls(
                    ui = modeTilesUi,
                    state = displayState,
                    hintRes = null,
                    portrait = true,
                )



            }
        }
    }
}

private data class StateRingSpec(
    val mode: RingMode,
    val icon: Painter,
    val labelRes: Int,
    val clickable: Boolean,
)

/** The start/stop ring for [state]; tapping it reports through [onTap] (handled once by the parent). */
@Composable
private fun StateRing(state: HomeState, ready: Boolean, onTap: (HomeState) -> Unit) {
    val car = painterResource(R.drawable.ic_start_stop)
    val spec = when (state) {
        HomeState.READY -> StateRingSpec(
            RingMode.IDLE, car,
            if (ready) R.string.ring_ready else R.string.ring_ready_setup,
            clickable = true,
        )
        HomeState.SEARCHING -> StateRingSpec(RingMode.SEARCHING, car, R.string.ring_searching, clickable = true)
        HomeState.CONNECTING -> StateRingSpec(RingMode.CONNECTING, car, R.string.ring_connecting, clickable = true)
        HomeState.CONNECTED -> StateRingSpec(RingMode.FULL, car, R.string.ring_connected, clickable = true)
        HomeState.NOT_FOUND -> StateRingSpec(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Refresh),
            R.string.ring_not_found,
            clickable = true,
        )
        HomeState.WIFI_OFF -> StateRingSpec(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Warning),
            R.string.ring_wifi_off,
            clickable = false,
        )
    }
    StatusRing(
        spec.mode,
        spec.icon,
        stringResource(spec.labelRes),
        modifier = Modifier.testTag(UiTags.HOME_RING),
        onClick = if (spec.clickable) ({ onTap(state) }) else null,
    )
}


/**
 * Elapsed seconds since the current SEARCHING/CONNECTING run began,
 * ticking once a second; resets when the state leaves searching.
 */
@Composable
private fun rememberSearchElapsedSec(state: HomeState): Long {
    var startMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableLongStateOf(0L) }
    val searching = state == HomeState.SEARCHING || state == HomeState.CONNECTING
    LaunchedEffect(state) {
        if (!searching) {
            startMs = 0L
            elapsedSec = 0L
        }
    }
    rememberPolling(SEARCH_TICK_MS, active = searching) {
        if (startMs == 0L) startMs = System.currentTimeMillis()
        elapsedSec = (System.currentTimeMillis() - startMs) / SEARCH_TICK_MS
    }
    return elapsedSec
}


/** Running elapsed timer plus the staged instruction while searching/connecting. */
@Composable
private fun SearchHint(state: HomeState, elapsedSec: Long) {
    if (state == HomeState.SEARCHING || state == HomeState.CONNECTING) {
        val stageRes = searchStageRes(elapsedSec)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.home_search_elapsed, formatElapsed(elapsedSec)),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(stageRes),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Muted,
            textAlign = TextAlign.Center,
        )
    }
}

/** Ring plus its title/body block, shared by portrait and landscape. */
@Suppress("LongParameterList")
@Composable
private fun RingTitleBlock(
    state: HomeState,
    missingText: String?,
    hotspotHint: Boolean,
    title: String,
    onRingTap: (HomeState) -> Unit,
    hintRes: Int? = null,
) {
    val context = LocalContext.current
    val portrait = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    val searchElapsedSec = rememberSearchElapsedSec(state)
    StateRing(state, missingText == null, onRingTap)
    Spacer(Modifier.height(if (portrait) 22.dp else 8.dp))
    Text(
        title,
        modifier = Modifier.testTag(UiTags.HOME_TITLE),
        style = if (portrait) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
        color = Dash.Text,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        stringResource(state.bodyRes()),
        style = if (portrait) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        color = Dash.Muted,
        textAlign = TextAlign.Center,
    )
    if (missingText != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            missingText,
            style = MaterialTheme.typography.bodySmall,
            color = Dash.Amber,
            textAlign = TextAlign.Center,
        )
    }
    if (hintRes != null) {
        Spacer(Modifier.height(6.dp))
        HomeHintText(hintRes)
    }
    SearchHint(state, searchElapsedSec)
    if (hotspotHint && !AppSettings.isLanReady(context)) {
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.home_hotspot_required_body),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Amber,
            textAlign = TextAlign.Center,
        )
    }
}

/** Snapshot of the radio states shown by the tiles. */
/** Everything [ModeAndTiles] renders, grouped so the composable stays small. */
private data class ModeTilesUi(
    val wireless: Boolean,
    val mode: LanNetworkMode,
    val connectivity: ConnectivityState,
    val showTurnOffPrompt: Boolean,
    val onDismissTurnOffPrompt: () -> Unit,
    val onRetry: () -> Unit,
)

private data class ConnectivityState(
    val server: Boolean,
    val hotspot: Boolean,
    val bluetooth: Boolean,
    val wifi: Boolean,
)

/**
 * Detected LAN mode as plain information, not a button: no surface, border or
 * click handling. A card would read as pressable next to the real tiles above,
 * so this is intentionally just a text line; the active mode is conveyed by the
 * blue ring on the relevant connectivity tile.
 */
@Composable
private fun ModeStatusBox(mode: LanNetworkMode) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.HOME_MODE_STATUS),
    ) {
        ModeStatusLabels(mode)
    }
}

@Composable
private fun ModeStatusLabels(mode: LanNetworkMode) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(
                R.string.home_mode_label,
                stringResource(
                    when (mode) {
                        LanNetworkMode.HOTSPOT -> R.string.tile_hotspot
                        LanNetworkMode.WIFI -> R.string.tile_wifi
                        LanNetworkMode.NONE -> R.string.home_mode_none
                    },
                ),
            ),
            color = if (mode == LanNetworkMode.NONE) Dash.Muted else ModeBlue,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(
                when (mode) {
                    LanNetworkMode.HOTSPOT -> R.string.home_mode_hotspot_desc
                    LanNetworkMode.WIFI -> R.string.home_mode_wifi_desc
                    LanNetworkMode.NONE -> R.string.home_mode_none_desc
                },
            ),
            color = Dash.Amber,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Connectivity tiles plus the detected-mode status (wireless), or the lone AA server tile (USB). */
@Composable
private fun ModeAndTiles(
    ui: ModeTilesUi,
) {
    val context = LocalContext.current
    if (ui.wireless) {
        ConnectivityToggles(ui.connectivity, ui.mode, context, ui.onDismissTurnOffPrompt)
        if (ui.showTurnOffPrompt) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.home_turn_off_aa_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Amber,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(12.dp))
        ModeStatusBox(ui.mode)
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ConnectivityTile(
                label = stringResource(R.string.home_aa_server),
                iconRes = R.drawable.ic_aa_server,
                on = ui.connectivity.server,
                onClick = { AndroidAutoServer.openSettings(context) },
                warning = !ui.connectivity.server,
            )
        }
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(
    state: HomeState,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        // READY/SEARCHING/CONNECTING render nothing here (the toggles are
        // always-visible above); CONNECTED disconnects via the ring tap.
        HomeState.READY, HomeState.SEARCHING, HomeState.CONNECTING, HomeState.CONNECTED -> Unit
        HomeState.NOT_FOUND -> {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.home_still_failing_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
            )
        }
        HomeState.WIFI_OFF -> {
            AmberButton(
                stringResource(R.string.home_wifi_settings),
                {
                    context.startActivity(
                        Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )
            Spacer(Modifier.height(4.dp))
            DashLink(stringResource(R.string.home_try_again), onRetry)
        }
    }

}

/** Always-visible connectivity toggles (AA server / hotspot / Bluetooth / Wi-Fi) as small dashboard buttons. */
@Composable
private fun ConnectivityToggles(
    state: ConnectivityState,
    mode: LanNetworkMode = LanNetworkMode.HOTSPOT,
    context: Context,
    onDismissTurnOffPrompt: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().testTag(UiTags.HOME_TILES_ROW),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top,
    ) {
        ConnectivityTile(
            label = stringResource(R.string.home_aa_server),
            iconRes = R.drawable.ic_aa_server,
            on = state.server,
            onClick = { AndroidAutoServer.openSettings(context); onDismissTurnOffPrompt() },
            warning = !state.server,
            modeActive = false,
            modifier = Modifier.testTag(UiTags.HOME_TILE_AA_SERVER),
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_hotspot),
            iconRes = R.drawable.ic_hotspot,
            on = state.hotspot,
            onClick = { AppSettings.openHotspotSettings(context) },
            warning = !state.hotspot && mode != LanNetworkMode.WIFI,
            modeActive = mode == LanNetworkMode.HOTSPOT && state.hotspot,
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_bluetooth),
            iconRes = R.drawable.ic_bluetooth,
            on = state.bluetooth,
            onClick = { AppSettings.openBluetoothSettings(context) },
            warning = !state.bluetooth,
            modeActive = false,
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_wifi),
            iconRes = R.drawable.ic_wifi,
            on = state.wifi,
            onClick = { AppSettings.openWifiSettings(context) },
            warning = !state.wifi && mode != LanNetworkMode.HOTSPOT,
            modeActive = mode == LanNetworkMode.WIFI && state.wifi,
        )
    }
}

@Suppress("MagicNumber")
private val ModeBlue = Color(0xFF2196F3)
@Suppress("MagicNumber")
private val ModeBlueLight = Color(0xFFBBDEFB)

@Suppress("LongParameterList")
@Composable
private fun ConnectivityTile(
    label: String,
    iconRes: Int,
    on: Boolean,
    onClick: () -> Unit,
    warning: Boolean = false,
    modeActive: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val color = if (on) Dash.Teal else Color(0xFF9A9388)
    val ringColor = if (modeActive) ModeBlue else color.copy(alpha = TILE_BORDER_ALPHA)
    val fillColor = if (modeActive) ModeBlueLight else Dash.Muted
    val haptic = LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(TILE_DIAMETER)
                // Circular, echoing the main ring's layered bezel/disc shape
                // at a smaller scale (palette follows the dashboard theme).
                .background(Brush.radialGradient(listOf(Dash.TileBorder, fillColor)), CircleShape)
                .border(TILE_BORDER_WIDTH, ringColor, CircleShape)
                .clip(CircleShape)
                .clickable(onClick = {
                    haptic.performHapticFeedback(
                        HapticFeedbackType.LongPress,
                    )
                    onClick()
                }),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(iconRes),
                contentDescription = label,
                tint = connectivityStatusColor(on, warning),
                modifier = Modifier.size(TILE_ICON_SIZE),
            )
        }
        Spacer(Modifier.height(TILE_LABEL_GAP))
        Text(
            label,
            color = if (modeActive) ModeBlue else color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.width(TILE_DIAMETER),
        )
    }
}

/**
 * Icon tint follows the link state, like the main ring: solid green when on,
 * solid red when off, and a slow red/amber pulse while attention is needed.
 */
@Composable
private fun connectivityStatusColor(on: Boolean, warning: Boolean): Color {
    val alertColor = Color(0xFFEF4444)
    // Always declare the animation (Compose requires unconditional calls);
    // only the returned colour depends on the current state.
    val pulse by rememberInfiniteTransition(label = "icon-status")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    ICON_STATUS_PULSE_HALF_MS,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "iconPulse",
        )
    return if (warning) {
        lerp(alertColor, Dash.Amber, pulse)
    } else if (on) Dash.Success else alertColor
}

/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(4.dp))
    DashLink(stringResource(R.string.home_send_logs)) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess {
                    context.startActivity(
                        Intent.createChooser(it, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}

