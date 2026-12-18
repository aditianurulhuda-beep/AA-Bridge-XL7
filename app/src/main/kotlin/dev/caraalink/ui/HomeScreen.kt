@file:Suppress("TooManyFunctions")

package dev.caraalink.ui

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import android.content.res.Configuration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import dev.aditixl7.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.WifiGateway
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.compose.material3.ExperimentalMaterial3Api
import kotlinx.coroutines.flow.StateFlow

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
    val homeConnectivity = rememberHomeConnectivity(context, connection)
    val detectedMode = homeConnectivity.detectedMode
    val hotspotEnabled = homeConnectivity.hotspotEnabled
    val bluetoothEnabled = homeConnectivity.bluetoothEnabled
    val wifiEnabled = homeConnectivity.wifiEnabled
    val connectionMode = homeConnectivity.connectionMode
    val modeReady = homeConnectivity.modeReady
    val usbMode = homeConnectivity.usbMode
    val allPrereqsReady = homePrereqsReady(
        serverRunning = serverRunning,
        modeReady = modeReady,
        bluetoothEnabled = AppSettings.isBluetoothEnabled(context),
        usbMode = usbMode,
    )
    val missingPrereqs = homeMissingPrereqs(serverRunning, usbMode, modeReady, context)
    // Simulated head-unit link (debug mock mode only). While a mock session
    // is active it alone decides SEARCHING/CONNECTING/CONNECTED; with none,
    // Home shows the real state. Nothing else is faked: server polling, LAN
    // detection, the tiles, the prerequisite flow and deep-link validation
    // all keep their real values and gating, exactly as without mock mode.
    // The session lives in MockLinkSessionHolder so it survives navigating
    // away from Home, like the real link persists in its service.
    val mockSessionState = MockLinkSessionHolder.state
    HomeMockSessionEffects(mockMode, mockSessionState, serverRunningState)
    val mockSessionActive = mockMode && mockSessionState != null
    val startConnect = rememberStartConnect(context, mockMode)
    val displayState = displayHomeState(state, mockSessionState?.takeIf { mockSessionActive })
    val currentStartConnect by rememberUpdatedState(startConnect)
    var hotspotHint by remember { mutableStateOf(false) }
    val prereqFlow = rememberPrereqFlow(startConnect) { hotspotHint = true }

    // Speed provider for the speedometer ring. Started only while CONNECTED
    // and the screen is at least STARTED, stopped on ON_STOP and on dispose:
    // navigating to Settings (or another screen) disposes HomeScreen, and
    // leaving GPS running there would also stack a second provider on return.
    val speedProvider = remember(context) { SpeedProvider(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val speedometerVisible = displayState == HomeState.CONNECTED
    DisposableEffect(speedProvider, lifecycle, speedometerVisible) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (speedometerVisible) speedProvider.start()
                Lifecycle.Event.ON_STOP -> speedProvider.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (speedometerVisible && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            speedProvider.start()
        }
        onDispose {
            lifecycle.removeObserver(observer)
            speedProvider.stop()
        }
    }

    HomeScreenSideEffects(
        HomeScreenSideEffectsArgs(
            context = context,
            env = env,
            displayState = displayState,
            hotspotEnabled = hotspotEnabled,
            hotspotHint = hotspotHint,
            setHotspotHint = { hotspotHint = it },
            allPrereqsReady = allPrereqsReady,
            currentStartConnect = currentStartConnect,
            onPermissionsRevoked = onPermissionsRevoked,
            connectRequested = connectRequested,
            connectRequestedAtMs = connectRequestedAtMs,
            prereqFlow = prereqFlow,
            onConnectConsumed = onConnectConsumed,
        ),
    )

    val searchName = stringResource(R.string.nearby_your_car)

    val onRingTap = rememberHomeRingTap(
        HomeRingTapContext(
            context = context,
            modeReady = modeReady,
            serverRunning = serverRunning,
            prereqFlow = prereqFlow,
            mockSessionActive = mockSessionActive,
            currentStartConnect = currentStartConnect,
            allPrereqsReady = allPrereqsReady,
            setHotspotHint = { hotspotHint = it },
            setShowTurnOffServerPrompt = { showTurnOffServerPrompt = it },
        ),
    )
    val homeTitle = homeTitle(displayState, searchName, connection, context)
    val missingText = homeMissingText(displayState, allPrereqsReady, missingPrereqs)
    val hintRes = homeHintRes(
        HomeHintParams(
            displayState = displayState,
            serverRunning = serverRunning,
            hotspotEnabled = hotspotEnabled,
            bluetoothEnabled = bluetoothEnabled,
            connection = connection,
            mockSessionActive = mockSessionActive,
            connectionMode = connectionMode,
            detectedMode = detectedMode,
        ),
    )

    val modeTilesUi = homeModeTilesUi(
        HomeModeTilesParams(
            connectionMode = connectionMode,
            detectedMode = detectedMode,
            serverRunning = serverRunning,
            hotspotEnabled = hotspotEnabled,
            bluetoothEnabled = bluetoothEnabled,
            wifiEnabled = wifiEnabled,
            showTurnOffServerPrompt = showTurnOffServerPrompt,
            onRetry = currentStartConnect,
            onDismissTurnOffPrompt = { showTurnOffServerPrompt = false },
        ),
    )

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val layout = HomeLayoutParams(
        modeTilesUi = modeTilesUi,
        displayState = displayState,
        missingText = missingText,
        hotspotHint = hotspotHint,
        homeTitle = homeTitle,
        onRingTap = onRingTap,
        hintRes = hintRes,
        speedKmhFlow = speedProvider.speedKmh,
        connection = connection,
        isConnected = displayState == HomeState.CONNECTED,
        onOpenSettings = onOpenSettings,
        onDisconnect = {
            if (mockMode && mockSessionState != null) {
                MockLinkSessionHolder.state = null
            } else {
                stopLink(context)
            }
        },
    )
    HomeScreenContent(layout, isLandscape)
}

@Composable
private fun HomeScreenContent(
    layout: HomeLayoutParams,
    isLandscape: Boolean,
) {
    Column(
        Modifier
            .fillMaxSize()
            .testTag(UiTags.HOME_SCREEN)
            .dashGlow()
            .systemBarsPadding(),
    ) {
        DashTopBar(
            onOpenSettings = layout.onOpenSettings,
            onDisconnect = layout.onDisconnect,
            isConnected = layout.isConnected,
        )
        if (isLandscape) {
            HomeLandscapeLayout(layout)
        } else {
            HomePortraitLayout(layout)
        }
    }
}

internal data class HomeLayoutParams(
    val modeTilesUi: ModeTilesUi,
    val displayState: HomeState,
    val missingText: String?,
    val hotspotHint: Boolean,
    val homeTitle: String,
    val onRingTap: (HomeState) -> Unit,
    val hintRes: Int?,
    val speedKmhFlow: StateFlow<Float>?,
    val connection: ConnectionSnapshot,
    val isConnected: Boolean,
    val onOpenSettings: () -> Unit,
    val onDisconnect: () -> Unit,
)

@Composable
private fun ColumnScope.HomeLandscapeLayout(p: HomeLayoutParams) {
    if (p.displayState == HomeState.CONNECTED) {
        HomeConnectedScreen(
            connection = p.connection,
            speedKmhFlow = requireNotNull(p.speedKmhFlow),
        )
        return@HomeLandscapeLayout
    }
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
                ui = p.modeTilesUi,
                state = p.displayState,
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
                p = p,
                hintRes = null,
            )
        }
    }
}

@Composable
private fun ColumnScope.HomePortraitLayout(p: HomeLayoutParams) {
    if (p.displayState == HomeState.CONNECTED) {
        HomeConnectedScreen(
            connection = p.connection,
            speedKmhFlow = requireNotNull(p.speedKmhFlow),
        )
        return@HomePortraitLayout
    }
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(20.dp))
        RingTitleBlock(p = p)
        Spacer(Modifier.height(24.dp))
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HomeControls(
            ui = p.modeTilesUi,
            state = p.displayState,
            hintRes = null,
            portrait = true,
        )
    }
}

@Composable
internal fun HomeDeepLinkHandler(
    connectRequested: Boolean,
    connectRequestedAtMs: Long,
    args: HomeDeepLinkArgs,
) {
    LaunchedEffect(connectRequested, connectRequestedAtMs) {
        if (!connectRequested) return@LaunchedEffect
        // Consume only after validation, synchronously at the end: flipping
        // the effect key mid-suspension would cancel this coroutine before
        // the (already consumed) command could act. The block after the
        // server check contains no suspension point, so it cannot be
        // cancelled halfway.
        val freshServer = try {
            args.env.serverRunning()
        } catch (e: CancellationException) {
            throw e
        } catch (ignored: Throwable) {
            Log.w("HomeScreen", "connect deep-link server check failed", ignored)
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
        val live = args.env.snapshot()
        val actionable = !live.phase.isCarConnected() &&
            live.wireless !in CONNECT_BUSY_PHASES &&
            MockLinkSessionHolder.state == null
        if (shouldHonorConnectCommand(ageMs) && actionable) {
            val freshReady = freshServer &&
                LanNetworkModeDetector.detect(args.context) != LanNetworkMode.NONE &&
                runCatching { AppSettings.isBluetoothEnabled(args.context) }.getOrDefault(false)
            if (freshReady) {
                args.currentStartConnect()
            } else {
                args.prereqFlow.connectAfterPrereqs = true
                args.prereqFlow.start(false, args.context)
            }
        }
        args.onConnectConsumed()
    }
}

internal data class HomeDeepLinkArgs(
    val env: LinkEnvironment,
    val context: Context,
    val currentStartConnect: () -> Unit,
    val prereqFlow: PrereqFlowState,
    val onConnectConsumed: () -> Unit,
)

private data class HomeRingTapContext(
    val context: Context,
    val modeReady: Boolean,
    val serverRunning: Boolean,
    val prereqFlow: PrereqFlowState,
    val mockSessionActive: Boolean,
    val currentStartConnect: () -> Unit,
    val allPrereqsReady: Boolean,
    val setHotspotHint: (Boolean) -> Unit,
    val setShowTurnOffServerPrompt: (Boolean) -> Unit,
)

private fun homeRingTap(c: HomeRingTapContext): (HomeState) -> Unit = { tapped ->
    when (tapped) {
        HomeState.READY -> {
            if (c.modeReady && c.serverRunning && AppSettings.isBluetoothEnabled(c.context)) {
                ConnectionMetrics.recordConnectTap(c.context)
                c.currentStartConnect()
            } else {
                c.prereqFlow.start(true, c.context)
            }
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> {
            Log.i("HomeScreen", "tap stop while $tapped")
            if (c.mockSessionActive) {
                MockLinkSessionHolder.state = null
            } else {
                ConnectionStateHolder.update {
                    it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                }
                stopLink(c.context)
            }
        }
        HomeState.CONNECTED -> {
            if (c.mockSessionActive) {
                MockLinkSessionHolder.state = null
            } else {
                stopLink(c.context)
            }
            c.setShowTurnOffServerPrompt(true)
        }
        HomeState.NOT_FOUND -> {
            if (!c.allPrereqsReady) {
                c.prereqFlow.start(true, c.context)
            } else if (AppSettings.isLanReady(c.context)) {
                ConnectionMetrics.recordConnectTap(c.context)
                c.currentStartConnect()
            } else {
                c.setHotspotHint(true)
            }
        }
        HomeState.WIFI_OFF -> Unit
    }
}

@Composable
private fun HomeMockSessionEffects(
    mockMode: Boolean,
    mockSessionState: HomeState?,
    serverRunningState: Boolean?,
) {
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
}

@Composable
private fun homeTitle(
    displayState: HomeState,
    searchName: String,
    connection: ConnectionSnapshot,
    context: Context,
): String = when (displayState) {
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

@Composable
private fun homeMissingPrereqs(
    serverRunning: Boolean,
    usbMode: Boolean,
    modeReady: Boolean,
    context: Context,
): String = buildList {
    if (!serverRunning) add(stringResource(R.string.home_aa_server))
    if (!usbMode) {
        if (!modeReady) {
            add(stringResource(R.string.home_missing_network))
        }
        if (!AppSettings.isBluetoothEnabled(context)) add(stringResource(R.string.tile_bluetooth))
    }
}.joinToString(", ")

private data class HomeConnectivity(
    val detectedMode: LanNetworkMode,
    val hotspotEnabled: Boolean,
    val bluetoothEnabled: Boolean,
    val wifiEnabled: Boolean,
    val connectionMode: AppSettings.ConnectionMode,
    val modeReady: Boolean,
    val usbMode: Boolean,
)

@Composable
private fun rememberHomeConnectivity(context: Context, connection: ConnectionSnapshot): HomeConnectivity {
    val connectivity = rememberConnectivityState()
    val connectionMode = resolveConnectionMode(AppSettings.connectionModeOverride(context), connection.link)
    val modeReady = connectivity.detectedMode != LanNetworkMode.NONE
    val usbMode = connectionMode == AppSettings.ConnectionMode.USB
    return HomeConnectivity(
        detectedMode = connectivity.detectedMode,
        hotspotEnabled = connectivity.hotspotEnabled,
        bluetoothEnabled = connectivity.bluetoothEnabled,
        wifiEnabled = connectivity.wifiEnabled,
        connectionMode = connectionMode,
        modeReady = modeReady,
        usbMode = usbMode,
    )
}

@Composable
private fun rememberStartConnect(context: Context, mockMode: Boolean): () -> Unit =
    remember(context, mockMode) {
        {
            if (mockMode) {
                MockLinkSessionHolder.sawServerRunning = false
                MockLinkSessionHolder.state = HomeState.SEARCHING
            } else {
                startLan(context)
            }
        }
    }

internal data class HomeScreenSideEffectsArgs(
    val context: Context,
    val env: LinkEnvironment,
    val displayState: HomeState,
    val hotspotEnabled: Boolean,
    val hotspotHint: Boolean,
    val setHotspotHint: (Boolean) -> Unit,
    val allPrereqsReady: Boolean,
    val currentStartConnect: () -> Unit,
    val onPermissionsRevoked: () -> Unit,
    val connectRequested: Boolean,
    val connectRequestedAtMs: Long,
    val prereqFlow: PrereqFlowState,
    val onConnectConsumed: () -> Unit,
)


@Composable
private fun rememberHomeRingTap(c: HomeRingTapContext): (HomeState) -> Unit = remember(
    c.context, c.modeReady, c.serverRunning, c.prereqFlow, c.mockSessionActive,
    c.currentStartConnect, c.allPrereqsReady,
) {
    homeRingTap(c)
}

@Composable
private fun homeMissingText(displayState: HomeState, allPrereqsReady: Boolean, missingPrereqs: String): String? =
    if (displayState == HomeState.READY && !allPrereqsReady) {
        stringResource(R.string.home_missing_prereqs, missingPrereqs)
    } else {
        null
    }

private data class HomeHintParams(
    val displayState: HomeState,
    val serverRunning: Boolean,
    val hotspotEnabled: Boolean,
    val bluetoothEnabled: Boolean,
    val connection: ConnectionSnapshot,
    val mockSessionActive: Boolean,
    val connectionMode: AppSettings.ConnectionMode,
    val detectedMode: LanNetworkMode,
)

private fun homeHintRes(p: HomeHintParams): Int? {
    val hintConnection = if (p.mockSessionActive) p.connection.copy(link = CarLink.WIRELESS) else p.connection
    val allReady = p.serverRunning && p.hotspotEnabled && p.bluetoothEnabled && hintConnection.link != CarLink.NONE
    return if (!allReady) {
        workflowHint(
            p.displayState,
            HomePrereqs(
                p.serverRunning,
                p.bluetoothEnabled,
                p.connectionMode == AppSettings.ConnectionMode.WIRELESS,
                p.detectedMode,
            ),
            hintConnection,
        )
    } else {
        null
    }
}

internal data class HomeModeTilesParams(
    val connectionMode: AppSettings.ConnectionMode,
    val detectedMode: LanNetworkMode,
    val serverRunning: Boolean,
    val hotspotEnabled: Boolean,
    val bluetoothEnabled: Boolean,
    val wifiEnabled: Boolean,
    val showTurnOffServerPrompt: Boolean,
    val onRetry: () -> Unit,
    val onDismissTurnOffPrompt: () -> Unit,
)

internal fun homeModeTilesUi(p: HomeModeTilesParams): ModeTilesUi = ModeTilesUi(
    p.connectionMode == AppSettings.ConnectionMode.WIRELESS,
    p.detectedMode,
    ConnectivityState(p.serverRunning, p.hotspotEnabled, p.bluetoothEnabled, p.wifiEnabled),
    p.showTurnOffServerPrompt,
    onDismissTurnOffPrompt = p.onDismissTurnOffPrompt,
    onRetry = p.onRetry,
)
