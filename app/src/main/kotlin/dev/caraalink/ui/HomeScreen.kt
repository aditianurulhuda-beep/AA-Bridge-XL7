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
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_POLL_MS = 2_000L
private const val MOCK_SEARCH_DELAY_MS = 2_000L
private const val MOCK_CONNECT_DELAY_MS = 1_000L
private const val SEARCH_TICK_MS = 1_000L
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
    elapsedSec < SEARCH_STAGE_EARLY_END_SEC -> dev.aditixl7.R.string.home_search_car_hint
    elapsedSec < SEARCH_STAGE_MID_END_SEC -> dev.aditixl7.R.string.home_search_stage_mid
    else -> dev.aditixl7.R.string.home_search_stage_late
}

/** Tri-state server poll while resumed: null until the first poll lands (unknown is not known-off). */
@Composable
fun rememberServerRunning(): Boolean? {
    var running by remember { mutableStateOf<Boolean?>(null) }
    val env = linkEnvironment()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, env) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    running = env.serverRunning()
                } catch (e: Throwable) {
                    Log.w("HomeScreen", "server check failed", e)
                    running = false
                }
                delay(SERVER_POLL_MS)
            }
        }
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

/** The wordmark on screens without the settings gear. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
        Text(
            stringResource(R.string.app_name).uppercase(),
            color = Dash.Teal,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.5.sp,
        )
        Byline()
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    val mockMode = dev.caraalink.settings.AppSettings.mockMode(context)
    // Tracks whether the user is in the prerequisite setup flow started from the ring.
    var flowInProgress by remember { mutableStateOf(false) }
    // A deep-link CONNECT that arrived before prereqs were ready: connect as
    // soon as the guided flow finishes instead of starting blindly.
    var connectAfterPrereqs by remember { mutableStateOf(false) }
    var showTurnOffServerPrompt by remember { mutableStateOf(false) }
    // The step whose settings the flow last sent the user to; null between steps.
    var awaitedPrereqStep by remember { mutableStateOf<PrereqStep?>(null) }
    // Bumped on every ring tap that starts the flow, so its effect re-runs
    // (and opens the first missing step) even if a previous flow is still set.
    var prereqFlowAttempt by remember { mutableIntStateOf(0) }
    var detectedMode by remember {
        mutableStateOf(LanNetworkModeDetector.detect(context))
    }
    val connectionMode = when (AppSettings.connectionModeOverride(context)) {
        "usb" -> "usb"
        "wireless" -> "wireless"
        else -> if (connection.link == CarLink.CABLE) "usb" else "wireless"
    }
    val modeReady = detectedMode != LanNetworkMode.NONE
    val usbMode = connectionMode == "usb"
    val allPrereqsReady = if (usbMode) {
        serverRunning
    } else {
        serverRunning && modeReady && AppSettings.isBluetoothEnabled(context)
    }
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
    val currentDisplayState by rememberUpdatedState(displayState)
    // Auto-start when Wi-Fi becomes available (if enabled). Cooldown 10s.
    val autoStartEnabled = AppSettings.autoStartOnHeadUnit(context)
    val scope = rememberCoroutineScope()
    var lastAutoStart by remember { mutableStateOf(0L) }
    DisposableEffect(context, autoStartEnabled, allPrereqsReady, displayState, mockMode) {
        if (!autoStartEnabled || !allPrereqsReady || displayState != HomeState.READY) {
            onDispose { }
        } else {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    // Only auto-start when the head unit is on the same network as last time
                    // (hotspot or the same Wi-Fi router), to avoid triggering on unrelated Wi-Fi.
                    val lastGw = AppSettings.lastConnectedGateway(context)
                    val wm = context.getSystemService(android.content.Context.WIFI_SERVICE)
                        as? android.net.wifi.WifiManager
                    val currentGw = wm?.dhcpInfo?.gateway?.let { g ->
                        "${g and 0xFF}.${(g shr 8) and 0xFF}.${(g shr 16) and 0xFF}.${(g shr 24) and 0xFF}"
                    } ?: ""
                    if (lastGw.isNotEmpty() && currentGw.isNotEmpty() && lastGw != currentGw) return
                    val now = System.currentTimeMillis()
                    if (now - lastAutoStart < 10_000) return
                    lastAutoStart = now
                    currentStartConnect()
                }
            }
            val req = android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, callback)
            onDispose { cm.unregisterNetworkCallback(callback) }
        }
    }

    // Auto-start when phone hotspot turns on (experimental): wait for head unit to join, then start.
    DisposableEffect(context, autoStartEnabled, displayState, mockMode) {
        if (!autoStartEnabled || displayState != HomeState.READY) {
            onDispose { }
        } else {
            var pendingJob: Job? = null
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) {
                    val state = intent.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1)
                    if (state == 13) { // WIFI_AP_STATE_ENABLED
                        pendingJob?.cancel()
                        pendingJob = scope.launch {
                            kotlinx.coroutines.delay(5000)
                            if (AppSettings.isLanReady(ctx) && currentDisplayState == HomeState.READY) {
                                currentStartConnect()
                            }
                        }
                    }
                }
            }
            val filter = android.content.IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED")
            context.registerReceiver(receiver, filter)
            onDispose {
                pendingJob?.cancel()
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    val searchName = stringResource(R.string.nearby_your_car)
    // Poll hotspot status so the "turn on hotspot" hint can appear/disappear.
    var hotspotEnabled by remember {
        mutableStateOf(LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT)
    }
    var bluetoothEnabled by remember { mutableStateOf(AppSettings.isBluetoothEnabled(context)) }
    var wifiEnabled by remember { mutableStateOf(AppSettings.isWifiEnabled(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            hotspotEnabled = LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT
            bluetoothEnabled = AppSettings.isBluetoothEnabled(context)
            wifiEnabled = AppSettings.isWifiEnabled(context)
            detectedMode = LanNetworkModeDetector.detect(context)
            delay(5_000)
        }
    }

    val alert = displayState == HomeState.NOT_FOUND ||
        displayState == HomeState.WIFI_OFF

    // Inline hint state: shown when user taps connect but LAN is not ready.
    var hotspotHint by remember { mutableStateOf(false) }

    // Auto-continue prerequisite setup when returning from system settings.
    // Only active while flowInProgress is true; auto-starts only a pending
    // deep-link connect (connectAfterPrereqs) once every prereq holds.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!permissionsGranted(context)) {
                onPermissionsRevoked()
            }
        }
    }
    LaunchedEffect(lifecycle, flowInProgress, prereqFlowAttempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!flowInProgress) return@repeatOnLifecycle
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
            }.getOrDefault(false)
            val freshBluetooth = runCatching {
                AppSettings.isBluetoothEnabled(context)
            }.getOrDefault(false)
            when (val decision = prereqFlowDecision(
                awaitedStep = awaitedPrereqStep,
                serverRunning = freshServerRunning,
                modeReady = freshModeReady,
                bluetoothEnabled = freshBluetooth,
            )) {
                is PrereqFlowDecision.Open -> {
                    val opened = runCatching { openPrereqSettings(decision.step, context) }
                        .onFailure { Log.w("HomeScreen", "open prereq settings failed", it) }
                        .getOrDefault(false)
                    if (opened) {
                        awaitedPrereqStep = decision.step
                    } else {
                        flowInProgress = false
                        awaitedPrereqStep = null
                        connectAfterPrereqs = false
                    }
                }
                PrereqFlowDecision.Finish -> {
                    flowInProgress = false
                    awaitedPrereqStep = null
                    if (connectAfterPrereqs) {
                        connectAfterPrereqs = false
                        // Re-read the live snapshot: a search auto-started
                        // meanwhile must not be torn down by a second start.
                        // A mock session counts as busy for the same reason.
                        val live = ConnectionStateHolder.snapshot
                        val busy = MockLinkSessionHolder.state != null ||
                            live.wireless == WirelessPhase.SEARCHING ||
                            live.wireless == WirelessPhase.CONNECTING ||
                            live.wireless == WirelessPhase.RECONNECTING ||
                            live.phase.isCarConnected()
                        if (!busy) currentStartConnect()
                    }
                }
                PrereqFlowDecision.Cancel -> {
                    flowInProgress = false
                    awaitedPrereqStep = null
                    connectAfterPrereqs = false
                }
                PrereqFlowDecision.FinishWithHotspotHint -> {
                    flowInProgress = false
                    awaitedPrereqStep = null
                    connectAfterPrereqs = false
                    hotspotHint = true
                }
            }
        }
    }

    // Auto-dismiss inline hint once the link is (re)connected or hotspot turns on.
    if (displayState == HomeState.CONNECTED || hotspotEnabled) {
        hotspotHint = false
    }
    // Remember the network gateway on successful connection, for auto-start gating.
    // A mock CONNECTED must not overwrite the real gateway (live holder read).
    LaunchedEffect(displayState) {
        if (displayState == HomeState.CONNECTED && MockLinkSessionHolder.state == null) {
            val wm = context.getSystemService(android.content.Context.WIFI_SERVICE)
                as? android.net.wifi.WifiManager
            val g = wm?.dhcpInfo?.gateway ?: 0
            if (g != 0) {
                val ip = "${g and 0xFF}.${(g shr 8) and 0xFF}.${(g shr 16) and 0xFF}.${(g shr 24) and 0xFF}"
                AppSettings.setLastConnectedGateway(context, ip)
            }
        }
    }

    // Starting the flow only arms it: the RESUMED effect above is the single
    // place that opens a prereq's settings, so a tap can never open one twice
    // (tap handler + effect) or leave the flow awaiting a step nobody opened.
    val startPrereqFlow: (recordTap: Boolean) -> Unit = { recordTap ->
        // Ring taps count toward tap-to-connected; deep-link arrivals do not
        // (their tap happened outside the app, by definition of the metric).
        if (recordTap) ConnectionMetrics.recordConnectTap(context)
        flowInProgress = true
        awaitedPrereqStep = null
        prereqFlowAttempt++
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
                    startPrereqFlow(true)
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
                    startPrereqFlow(true)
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
            android.os.SystemClock.elapsedRealtime() - connectRequestedAtMs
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
                connectAfterPrereqs = true
                startPrereqFlow(false)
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
            HomePrereqs(serverRunning, bluetoothEnabled, connectionMode == "wireless", detectedMode),
            hintConnection,
        )
    } else {
        null
    }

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
                    ModeAndTiles(
                        ui = ModeTilesUi(
                            connectionMode == "wireless", detectedMode,
                            ConnectivityState(serverRunning, hotspotEnabled, bluetoothEnabled, wifiEnabled),
                            showTurnOffServerPrompt,
                        ),
                        onDismissTurnOffPrompt = { showTurnOffServerPrompt = false },
                    )
                    HomeActions(displayState, onRetry = currentStartConnect)
                    if (hintRes != null) {
                        Text(
                            stringResource(hintRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = Dash.Amber,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (BuildConfig.DEBUG) { SendLogsLink() }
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
                )
                Spacer(Modifier.height(24.dp))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ModeAndTiles(
                    ui = ModeTilesUi(
                        connectionMode == "wireless", detectedMode,
                        ConnectivityState(serverRunning, hotspotEnabled, bluetoothEnabled, wifiEnabled),
                        showTurnOffServerPrompt,
                    ),
                    onDismissTurnOffPrompt = { showTurnOffServerPrompt = false },
                )
                if (hintRes != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(hintRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = Dash.Amber,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(16.dp))
                HomeActions(displayState, onRetry = currentStartConnect)
                // Debug builds keep the log export on the home screen for testers.
                // Release builds tuck it away in Settings, About instead.
                if (BuildConfig.DEBUG) {
                    SendLogsLink()
                }
            }
        }
    }
}

/** The start/stop ring for [state]; tapping it reports through [onTap] (handled once by the parent). */
@Composable
private fun StateRing(state: HomeState, ready: Boolean, onTap: (HomeState) -> Unit) {
    val car = painterResource(R.drawable.ic_start_stop)
    val ring = Modifier.testTag(UiTags.HOME_RING)
    when (state) {
        HomeState.READY -> StatusRing(
            RingMode.IDLE, car,
            stringResource(if (ready) R.string.ring_ready else R.string.ring_ready_setup),
            modifier = ring,
            onClick = { onTap(state) },
        )
        HomeState.SEARCHING -> StatusRing(
            RingMode.SEARCHING, car,
            stringResource(R.string.ring_searching),
            modifier = ring,
            onClick = { onTap(state) },
        )
        HomeState.CONNECTING -> StatusRing(
            RingMode.CONNECTING, car,
            stringResource(R.string.ring_connecting),
            modifier = ring,
            onClick = { onTap(state) },
        )
        HomeState.CONNECTED -> StatusRing(
            RingMode.FULL, car,
            stringResource(R.string.ring_connected),
            modifier = ring,
            onClick = { onTap(state) },
        )
        HomeState.NOT_FOUND -> StatusRing(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.ring_not_found),
            modifier = ring,
            onClick = { onTap(state) },
        )
        HomeState.WIFI_OFF -> StatusRing(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Warning),
            stringResource(R.string.ring_wifi_off),
            modifier = ring,
        )
    }
}

/**
 * Elapsed seconds since the current SEARCHING/CONNECTING run began,
 * ticking once a second; resets when the state leaves searching.
 */
@Composable
private fun rememberSearchElapsedSec(state: HomeState): Long {
    var startMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state) {
        if (state == HomeState.SEARCHING || state == HomeState.CONNECTING) {
            if (startMs == 0L) startMs = System.currentTimeMillis()
            while (true) {
                elapsedSec = (System.currentTimeMillis() - startMs) / SEARCH_TICK_MS
                delay(SEARCH_TICK_MS)
            }
        } else {
            startMs = 0L
            elapsedSec = 0L
        }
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
@Composable
private fun RingTitleBlock(
    state: HomeState,
    missingText: String?,
    hotspotHint: Boolean,
    title: String,
    onRingTap: (HomeState) -> Unit,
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
)

private data class ConnectivityState(
    val server: Boolean,
    val hotspot: Boolean,
    val bluetooth: Boolean,
    val wifi: Boolean,
)

/**
 * Detected LAN mode as plain information, not a button: no surface, border or
 * click handling. A card would read as pressable next to the real tiles below,
 * so this is intentionally just an icon + text line.
 */
@Composable
private fun ModeStatusBox(mode: LanNetworkMode) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.HOME_MODE_STATUS),
    ) {
        Icon(
            painterResource(if (mode == LanNetworkMode.HOTSPOT) R.drawable.ic_hotspot else R.drawable.ic_wifi),
            contentDescription = null,
            tint = if (mode == LanNetworkMode.NONE) Dash.Muted else Dash.Success,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(8.dp))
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
            color = Dash.Text,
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

/** Detected-mode status plus connectivity tiles (wireless), or the lone AA server tile (USB). */
@Composable
private fun ModeAndTiles(
    ui: ModeTilesUi,
    onDismissTurnOffPrompt: () -> Unit,
) {
    val context = LocalContext.current
    if (ui.wireless) {
        ModeStatusBox(ui.mode)
        Spacer(Modifier.height(12.dp))
        ConnectivityToggles(ui.connectivity, ui.mode, context, onDismissTurnOffPrompt)
        if (ui.showTurnOffPrompt) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.home_turn_off_aa_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Amber,
                textAlign = TextAlign.Center,
            )
        }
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
        HomeState.READY -> {
            // (toggles moved to always-visible ConnectivityToggles above)
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> {}
        HomeState.CONNECTED -> {} // Disconnect handled by tapping the status ring.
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
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top,
    ) {
        ConnectivityTile(
            label = stringResource(R.string.home_aa_server),
            iconRes = R.drawable.ic_aa_server,
            on = state.server,
            onClick = { AndroidAutoServer.openSettings(context); onDismissTurnOffPrompt() },
            warning = !state.server,
            modifier = Modifier.testTag(UiTags.HOME_TILE_AA_SERVER),
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_hotspot),
            iconRes = R.drawable.ic_hotspot,
            on = state.hotspot,
            onClick = { AppSettings.openHotspotSettings(context) },
            warning = !state.hotspot && mode != LanNetworkMode.WIFI,
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_bluetooth),
            iconRes = R.drawable.ic_bluetooth,
            on = state.bluetooth,
            onClick = { AppSettings.openBluetoothSettings(context) },
            warning = !state.bluetooth,
        )
        ConnectivityTile(
            label = stringResource(R.string.tile_wifi),
            iconRes = R.drawable.ic_wifi,
            on = state.wifi,
            onClick = { AppSettings.openWifiSettings(context) },
            warning = !state.wifi && mode != LanNetworkMode.HOTSPOT,
        )
    }
}

@Composable
private fun ConnectivityTile(
    label: String,
    iconRes: Int,
    on: Boolean,
    onClick: () -> Unit,
    warning: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val color = if (on) Dash.Teal else Color(0xFF9A9388)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(TILE_DIAMETER)
                // Circular, echoing the main ring's layered bezel/disc shape
                // at a smaller scale (palette follows the dashboard theme).
                .background(Brush.radialGradient(listOf(Dash.TileBorder, Dash.Muted)), CircleShape)
                .border(TILE_BORDER_WIDTH, color.copy(alpha = TILE_BORDER_ALPHA), CircleShape)
                .clip(CircleShape)
                .clickable(onClick = {
                    haptic.performHapticFeedback(
                        androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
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
            color = color,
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
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "icon-status")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    ICON_STATUS_PULSE_HALF_MS,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "iconPulse",
        )
    return if (warning) {
        androidx.compose.ui.graphics.lerp(alertColor, Dash.Amber, pulse)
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

