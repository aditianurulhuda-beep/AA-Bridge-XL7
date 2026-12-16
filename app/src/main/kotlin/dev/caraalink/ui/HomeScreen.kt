package dev.caraalink.ui

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.aditixl7.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.WifiGateway
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.compose.material3.ExperimentalMaterial3Api

private const val MOCK_SEARCH_DELAY_MS = 2_000L
private const val MOCK_CONNECT_DELAY_MS = 1_000L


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
