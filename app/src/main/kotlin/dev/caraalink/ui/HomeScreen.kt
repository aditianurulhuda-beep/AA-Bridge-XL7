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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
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
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_POLL_MS = 2_000L

/** True while the screen is resumed: polls the head unit server every 2 s. */
@Composable
fun rememberServerRunning(): Boolean {
    var running by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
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
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: (ConnectionSnapshot) -> Unit = { s -> main.post { snapshot = s } }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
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
fun startLan(context: Context) {
    context.startForegroundService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_LAN),
    )
}

private fun retryLan(context: Context) {
    startLan(context)
}

private fun stopLink(context: Context) {
    val intent = Intent(context, UsbLinkForegroundService::class.java)
        .setAction(UsbLinkForegroundService.ACTION_STOP)
    context.startService(intent)
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenSettings: () -> Unit, onPermissionsRevoked: () -> Unit = {}) {
    val context = LocalContext.current
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    val state = homeState(serverRunning, carConnected, connection.wireless)
    val mockMode = dev.caraalink.settings.AppSettings.mockMode(context)
    // Tracks whether the user is in the prerequisite setup flow started from the ring.
    var flowInProgress by remember { mutableStateOf(false) }
    var showTurnOffServerPrompt by remember { mutableStateOf(false) }
    var prereqSettingsOpened by remember { mutableStateOf(false) }
    var lanMode by remember { mutableStateOf(AppSettings.linkMode(context)) }
    val connectionMode = when (AppSettings.connectionModeOverride(context)) {
        "usb" -> "usb"
        "wireless" -> "wireless"
        else -> if (connection.link == CarLink.CABLE) "usb" else "wireless"
    }
    val modeReady = if (lanMode == "wifi") AppSettings.isWifiEnabled(context) else AppSettings.isHotspotEnabled(context)
    val usbMode = connectionMode == "usb"
    val allPrereqsReady = if (usbMode) {
        AndroidAutoServer.isRunning()
    } else {
        AndroidAutoServer.isRunning() && modeReady && AppSettings.isBluetoothEnabled(context)
    }
    val missingPrereqs = buildList {
        if (!AndroidAutoServer.isRunning()) add(stringResource(R.string.home_aa_server))
        if (!usbMode) {
            if (!modeReady) {
                val tile = if (lanMode == "wifi") R.string.tile_wifi else R.string.tile_hotspot
                add(stringResource(tile))
            }
            if (!AppSettings.isBluetoothEnabled(context)) add(stringResource(R.string.tile_bluetooth))
        }
    }.joinToString(", ")
    var mockState by remember { mutableStateOf(HomeState.READY) }
    LaunchedEffect(mockState, mockMode) {
        if (!mockMode) return@LaunchedEffect
        when (mockState) {
            HomeState.SEARCHING -> { delay(2000); mockState = HomeState.CONNECTING }
            HomeState.CONNECTING -> { delay(1000); mockState = HomeState.CONNECTED }
            else -> {}
        }
    }
    // LAN mode works over a phone hotspot: the phone doesn't need to be
    // connected to any Wi-Fi network, it can be the access point itself.
    // Don't let WIFI_OFF hide the LAN button.
    val displayState = if (mockMode) mockState else (if (state == HomeState.WIFI_OFF) HomeState.READY else state)
    // Auto-start when Wi-Fi becomes available (if enabled). Cooldown 10s.
    val autoStartEnabled = AppSettings.autoStartOnHeadUnit(context)
    val scope = rememberCoroutineScope()
    var lastAutoStart by remember { mutableStateOf(0L) }
    DisposableEffect(context, autoStartEnabled, allPrereqsReady, displayState) {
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
                    startLan(context)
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
    DisposableEffect(context, autoStartEnabled, displayState) {
        if (!autoStartEnabled || displayState != HomeState.READY) {
            onDispose { }
        } else {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) {
                    val state = intent.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1)
                    if (state == 13) { // WIFI_AP_STATE_ENABLED
                        scope.launch {
                            kotlinx.coroutines.delay(5000)
                            if (AppSettings.isLanReady(ctx) && displayState == HomeState.READY) {
                                startLan(ctx)
                            }
                        }
                    }
                }
            }
            val filter = android.content.IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED")
            context.registerReceiver(receiver, filter)
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
    }

    val searchName = stringResource(R.string.nearby_your_car)
    // Poll hotspot status so the "turn on hotspot" hint can appear/disappear.
    var hotspotEnabled by remember { mutableStateOf(if (mockMode) true else AppSettings.isHotspotEnabled(context)) }
    var bluetoothEnabled by remember { mutableStateOf(if (mockMode) true else AppSettings.isBluetoothEnabled(context)) }
    var wifiEnabled by remember { mutableStateOf(if (mockMode) true else AppSettings.isWifiEnabled(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            hotspotEnabled = AppSettings.isHotspotEnabled(context)
            bluetoothEnabled = AppSettings.isBluetoothEnabled(context)
            wifiEnabled = AppSettings.isWifiEnabled(context)
            delay(5_000)
        }
    }

    val alert = displayState == HomeState.NEEDS_TAP ||
        displayState == HomeState.NOT_FOUND ||
        displayState == HomeState.WIFI_OFF

    // Inline hint state: shown when user taps connect but LAN is not ready.
    var hotspotHint by remember { mutableStateOf(false) }

    // Auto-continue prerequisite setup when returning from system settings.
    // Only active while flowInProgress is true; never auto-starts the connection.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!permissionsGranted(context)) {
                onPermissionsRevoked()
            }
        }
    }
    LaunchedEffect(lifecycle, flowInProgress) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!flowInProgress || mockMode) return@repeatOnLifecycle
            when {
                !AndroidAutoServer.isRunning() -> {
                    AndroidAutoServer.openSettings(context)
                    prereqSettingsOpened = true
                }
                !modeReady -> {
                    if (!prereqSettingsOpened) {
                        if (lanMode == "wifi") {
                            AppSettings.openWifiSettings(context)
                        } else {
                            AppSettings.openHotspotSettings(context)
                        }
                        prereqSettingsOpened = true
                    } else if (!AppSettings.isBluetoothEnabled(context)) {
                        AppSettings.openBluetoothSettings(context)
                        prereqSettingsOpened = true
                    } else {
                        // Hotspot detection is unreliable; proceed and let user retry if needed.
                        flowInProgress = false
                        prereqSettingsOpened = false
                        hotspotHint = true
                    }
                }
                !AppSettings.isBluetoothEnabled(context) -> {
                    AppSettings.openBluetoothSettings(context)
                    prereqSettingsOpened = true
                }
                else -> { flowInProgress = false; prereqSettingsOpened = false }
            }
        }
    }

    // State machine: if a reconnect attempt fails while hotspot is still on,
    // the head unit likely still holds the old session -> ask the user to
    // restart (toggle) the hotspot before trying again.
    var needsHotspotRestart by remember { mutableStateOf(false) }
    var prevWireless by remember { mutableStateOf(connection.wireless) }
    var prevHotspot by remember { mutableStateOf(hotspotEnabled) }
    LaunchedEffect(connection.wireless, displayState) {
        if (connection.wireless == WirelessPhase.FAILED && displayState == HomeState.NOT_FOUND &&
            prevWireless != WirelessPhase.FAILED) {
            needsHotspotRestart = true
        }
        prevWireless = connection.wireless
    }
    LaunchedEffect(hotspotEnabled) {
        if (hotspotEnabled != prevHotspot) {
            needsHotspotRestart = false
        }
        prevHotspot = hotspotEnabled
    }
    // Auto-dismiss inline hint once the link is (re)connected or hotspot turns on.
    if (displayState == HomeState.CONNECTED || hotspotEnabled) {
        hotspotHint = false
    }
    // Remember the network gateway on successful connection, for auto-start gating.
    LaunchedEffect(displayState) {
        if (displayState == HomeState.CONNECTED) {
            val wm = context.getSystemService(android.content.Context.WIFI_SERVICE)
                as? android.net.wifi.WifiManager
            val g = wm?.dhcpInfo?.gateway ?: 0
            if (g != 0) {
                val ip = "${g and 0xFF}.${(g shr 8) and 0xFF}.${(g shr 16) and 0xFF}.${(g shr 24) and 0xFF}"
                AppSettings.setLastConnectedGateway(context, ip)
            }
        }
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(
        Modifier
            .fillMaxSize()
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
            Row(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val car = painterResource(R.drawable.ic_start_stop)
                    val warning = rememberVectorPainter(Icons.Rounded.Warning)
                     val touchApp = painterResource(R.drawable.ic_touch_app)
                    when (displayState) {
                            HomeState.READY -> StatusRing(
                                RingMode.IDLE,
                                car,
                                stringResource(
                                    if (allPrereqsReady) R.string.ring_ready else R.string.ring_ready_setup,
                                ),
                                onClick = {
                                if (mockMode) mockState = HomeState.SEARCHING
                                else if (
                                    modeReady && AndroidAutoServer.isRunning() &&
                                    AppSettings.isBluetoothEnabled(context)
                                ) startLan(context)
                                else {
                                    flowInProgress = true
                                    prereqSettingsOpened = false
                                    when {
                                        !AndroidAutoServer.isRunning() -> AndroidAutoServer.openSettings(context)
                                        !modeReady -> {
                                            if (lanMode == "wifi") {
                                                AppSettings.openWifiSettings(context)
                                            } else {
                                                AppSettings.openHotspotSettings(context)
                                            }
                                        }
                                        !AppSettings.isBluetoothEnabled(context) ->
                                            AppSettings.openBluetoothSettings(context)
                                        else -> { flowInProgress = false; hotspotHint = true }
                                    }
                                }
                            })
                            HomeState.SEARCHING -> StatusRing(
                                RingMode.SEARCHING,
                                car,
                                stringResource(R.string.ring_searching),
                                onClick = {
                                    android.util.Log.i("HomeScreen", "tap stop while SEARCHING")
                                    if (mockMode) {
                                        mockState = HomeState.READY
                                    } else {
                                        ConnectionStateHolder.update {
                                            it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                                        }
                                        stopLink(context)
                                    }
                                },
                            )
                            HomeState.CONNECTING -> StatusRing(
                                RingMode.CONNECTING,
                                car,
                                stringResource(R.string.ring_connecting),
                                onClick = {
                                    android.util.Log.i("HomeScreen", "tap stop while CONNECTING")
                                    if (mockMode) {
                                        mockState = HomeState.READY
                                    } else {
                                        ConnectionStateHolder.update {
                                            it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                                        }
                                        stopLink(context)
                                    }
                                },
                            )
                            HomeState.CONNECTED -> StatusRing(
                                RingMode.FULL,
                                car,
                                stringResource(R.string.ring_connected),
                                onClick = {
                                    if (mockMode) {
                                        mockState = HomeState.READY
                                        showTurnOffServerPrompt = true
                                    } else {
                                        stopLink(context)
                                        showTurnOffServerPrompt = true
                                    }
                                },
                            )
                            HomeState.NEEDS_TAP -> StatusRing(
                                RingMode.ALERT,
                                touchApp,
                                stringResource(R.string.ring_needs_tap),
                                onClick = { AndroidAutoServer.openSettings(context) },
                            )
                            HomeState.NOT_FOUND -> StatusRing(
                                RingMode.ALERT,
                                rememberVectorPainter(Icons.Rounded.Refresh),
                                stringResource(R.string.ring_not_found),
                                onClick = {
                                if (mockMode) mockState = HomeState.READY
                                 else if (!allPrereqsReady) {
                                     flowInProgress = true
                                     prereqSettingsOpened = false
                                     when {
                                         !AndroidAutoServer.isRunning() -> AndroidAutoServer.openSettings(context)
                                         !modeReady -> {
                                             if (lanMode == "wifi") {
                                                 AppSettings.openWifiSettings(context)
                                             } else {
                                                 AppSettings.openHotspotSettings(context)
                                             }
                                         }
                                         !AppSettings.isBluetoothEnabled(context) ->
                                             AppSettings.openBluetoothSettings(context)
                                         else -> { flowInProgress = false; hotspotHint = true }
                                     }
                                 } else if (AppSettings.isLanReady(context)) retryLan(context) else hotspotHint = true
                            })
            HomeState.WIFI_OFF -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_wifi_off))
        }
                    Spacer(Modifier.height(8.dp))
                    val title = when (displayState) {
                        HomeState.READY -> stringResource(R.string.home_ready_title)
                        HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
                        HomeState.CONNECTED -> AppSettings.carDisplayName(context)
                        HomeState.SEARCHING, HomeState.CONNECTING -> searchName
                        HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
                            stringResource(R.string.home_failed_title, searchName)
                        } else {
                            stringResource(R.string.home_not_found_title)
                        }
                        HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Dash.Text,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(displayState.bodyRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Dash.Muted,
                        textAlign = TextAlign.Center,
                    )
                    if (displayState == HomeState.READY && !allPrereqsReady) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.home_missing_prereqs, missingPrereqs),
                            style = MaterialTheme.typography.bodySmall,
                            color = Dash.Amber,
                            textAlign = TextAlign.Center,
                        )
                    }
                    // Turn-off reminder is shown via AA server tile (blinking amber) + hint below tiles.
                }
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    if (connectionMode == "wireless") {
                        Box(
                        Modifier
                            .wrapContentWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Dash.Tile)
                            .border(1.5.dp, Dash.Teal.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .clickable {
                                val next = if (lanMode == "hotspot") "wifi" else "hotspot"
                                lanMode = next
                                AppSettings.setLinkMode(context, next)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                painterResource(
                                    if (lanMode == "hotspot") R.drawable.ic_hotspot else R.drawable.ic_wifi,
                                ),
                                contentDescription = null,
                                tint = Color(0xFF22C55E),
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    stringResource(
                                        R.string.home_mode_label,
                                        if (lanMode == "hotspot") {
                                            stringResource(R.string.tile_hotspot)
                                        } else {
                                            stringResource(R.string.tile_wifi)
                                        },
                                    ),
                                    color = Dash.Text,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    stringResource(
                                        R.string.home_mode_switch_hint,
                                        if (lanMode == "hotspot") {
                                            stringResource(R.string.tile_wifi)
                                        } else {
                                            stringResource(R.string.tile_hotspot)
                                        },
                                    ),
                                    color = Dash.Muted,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    if (lanMode == "hotspot") stringResource(R.string.home_mode_hotspot_desc)
                                    else stringResource(R.string.home_mode_wifi_desc),
                                    color = Dash.Amber,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    }
                    Spacer(Modifier.height(12.dp))
            if (connectionMode == "wireless") {
                ConnectivityToggles(
                    hotspotEnabled,
                    bluetoothEnabled,
                    wifiEnabled,
                    lanMode,
                    mockMode,
                    context,
                    { showTurnOffServerPrompt = false },
                )
            if (showTurnOffServerPrompt) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.home_turn_off_aa_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Amber,
                    textAlign = TextAlign.Center,
                )
            }
            } else {
                ConnectivityTile(
                    label = stringResource(R.string.home_aa_server),
                    iconRes = R.drawable.ic_aa_server,
                    on = AndroidAutoServer.isRunning(),
                    onClick = { AndroidAutoServer.openSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
                    HomeActions(displayState)
                    val allReady = serverRunning && hotspotEnabled && bluetoothEnabled &&
                        connection.link != CarLink.NONE
                    if (!allReady) {
                        val hint = workflowHint(
                            displayState, serverRunning, hotspotEnabled, bluetoothEnabled,
                            connection, connectionMode, lanMode, wifiEnabled,
                        )
                        Text(
                            stringResource(hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = Dash.Amber,
                            textAlign = TextAlign.Center,
                        )
                    }
                    // Disconnect is handled by tapping the status ring (primary button).
                    if (BuildConfig.DEBUG) { SendLogsLink() }
                }
            }
        } else {
        // Auto-connect flow will be wired here in a later pass.
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(20.dp))
            val car = painterResource(R.drawable.ic_start_stop)
            val warning = rememberVectorPainter(Icons.Rounded.Warning)
                     val touchApp = painterResource(R.drawable.ic_touch_app)
            when (displayState) {
                    HomeState.READY -> StatusRing(
                        RingMode.IDLE,
                        car,
                        stringResource(
                            if (allPrereqsReady) R.string.ring_ready else R.string.ring_ready_setup,
                        ),
                        onClick = {
                        if (mockMode) mockState = HomeState.SEARCHING
                        else if (
                            modeReady && AndroidAutoServer.isRunning() &&
                            AppSettings.isBluetoothEnabled(context)
                        ) startLan(context)
                        else {
                            flowInProgress = true
                            prereqSettingsOpened = false
                            when {
                                !AndroidAutoServer.isRunning() -> AndroidAutoServer.openSettings(context)
                                !modeReady -> {
                                    if (lanMode == "wifi") {
                                        AppSettings.openWifiSettings(context)
                                    } else {
                                        AppSettings.openHotspotSettings(context)
                                    }
                                }
                                !AppSettings.isBluetoothEnabled(context) ->
                                    AppSettings.openBluetoothSettings(context)
                                else -> { flowInProgress = false; hotspotHint = true }
                            }
                        }
                    })
                    HomeState.SEARCHING -> StatusRing(
                        RingMode.SEARCHING,
                        car,
                        stringResource(R.string.ring_searching),
                        onClick = {
                            android.util.Log.i("HomeScreen", "tap stop while SEARCHING")
                            if (mockMode) {
                                mockState = HomeState.READY
                            } else {
                                ConnectionStateHolder.update {
                                    it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                                }
                                stopLink(context)
                            }
                        },
                    )
                    HomeState.CONNECTING -> StatusRing(
                        RingMode.CONNECTING,
                        car,
                        stringResource(R.string.ring_connecting),
                        onClick = {
                            android.util.Log.i("HomeScreen", "tap stop while CONNECTING")
                            if (mockMode) {
                                mockState = HomeState.READY
                            } else {
                                ConnectionStateHolder.update {
                                    it.copy(phase = ConnectionPhase.DISCONNECTED, wireless = WirelessPhase.IDLE)
                                }
                                stopLink(context)
                            }
                        },
                    )
                    HomeState.CONNECTED -> StatusRing(
                        RingMode.FULL,
                        car,
                        stringResource(R.string.ring_connected),
                        onClick = {
                            if (mockMode) {
                                mockState = HomeState.READY
                                showTurnOffServerPrompt = true
                            } else {
                                stopLink(context)
                                showTurnOffServerPrompt = true
                            }
                        },
                    )
                    HomeState.NEEDS_TAP -> StatusRing(
                        RingMode.ALERT,
                        touchApp,
                        stringResource(R.string.ring_needs_tap),
                        onClick = { AndroidAutoServer.openSettings(context) },
                    )
                    HomeState.NOT_FOUND -> StatusRing(
                        RingMode.ALERT,
                        rememberVectorPainter(Icons.Rounded.Refresh),
                        stringResource(R.string.ring_not_found),
                        onClick = {
                        if (mockMode) mockState = HomeState.READY
                                 else if (!allPrereqsReady) {
                                     flowInProgress = true
                                     prereqSettingsOpened = false
                                     when {
                                         !AndroidAutoServer.isRunning() -> AndroidAutoServer.openSettings(context)
                                         !modeReady -> {
                                             if (lanMode == "wifi") {
                                                 AppSettings.openWifiSettings(context)
                                             } else {
                                                 AppSettings.openHotspotSettings(context)
                                             }
                                         }
                                         !AppSettings.isBluetoothEnabled(context) ->
                                             AppSettings.openBluetoothSettings(context)
                                         else -> { flowInProgress = false; hotspotHint = true }
                                     }
                                 } else if (AppSettings.isLanReady(context)) retryLan(context) else hotspotHint = true
                    })
                    HomeState.WIFI_OFF -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_wifi_off))
            }
            Spacer(Modifier.height(22.dp))
            val title = when (displayState) {
                HomeState.READY -> stringResource(R.string.home_ready_title)
                HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
                HomeState.CONNECTED -> AppSettings.carDisplayName(context)
                HomeState.SEARCHING, HomeState.CONNECTING -> searchName
                HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
                    stringResource(R.string.home_failed_title, searchName)
                } else {
                    stringResource(R.string.home_not_found_title)
                }
                HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
            }
             val body = displayState.bodyRes()
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                color = Dash.Text,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(body),
                style = MaterialTheme.typography.bodyLarge,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
            )
            if (displayState == HomeState.READY && !allPrereqsReady) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.home_missing_prereqs, missingPrereqs),
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Amber,
                    textAlign = TextAlign.Center,
                )
            }
            // Turn-off reminder is shown via the AA server tile (blinking amber) instead of a button.
            if (hotspotHint && !AppSettings.isLanReady(context)) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.home_hotspot_required_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Dash.Amber,
                    textAlign = TextAlign.Center,
                )
            }
            if (displayState == HomeState.NEEDS_TAP) {
                Spacer(Modifier.height(20.dp))
                MenuHint(stringResource(R.string.menu_start_server))
            }

            Spacer(Modifier.height(24.dp))
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (connectionMode == "wireless") {
                Box(
                Modifier
                    .wrapContentWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.Tile)
                    .border(1.5.dp, Dash.Teal.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .clickable {
                        val next = if (lanMode == "hotspot") "wifi" else "hotspot"
                        lanMode = next
                        AppSettings.setLinkMode(context, next)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painterResource(
                            if (lanMode == "hotspot") R.drawable.ic_hotspot else R.drawable.ic_wifi,
                        ),
                        contentDescription = null,
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(
                                R.string.home_mode_label,
                                if (lanMode == "hotspot") {
                                    stringResource(R.string.tile_hotspot)
                                } else {
                                    stringResource(R.string.tile_wifi)
                                },
                            ),
                            color = Dash.Text,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(
                                R.string.home_mode_switch_hint,
                                if (lanMode == "hotspot") {
                                    stringResource(R.string.tile_wifi)
                                } else {
                                    stringResource(R.string.tile_hotspot)
                                },
                            ),
                            color = Dash.Muted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (lanMode == "hotspot") stringResource(R.string.home_mode_hotspot_desc)
                            else stringResource(R.string.home_mode_wifi_desc),
                            color = Dash.Amber,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            }
            Spacer(Modifier.height(12.dp))
            if (connectionMode == "wireless") {
                ConnectivityToggles(
                    hotspotEnabled,
                    bluetoothEnabled,
                    wifiEnabled,
                    lanMode,
                    mockMode,
                    context,
                    { showTurnOffServerPrompt = false },
                )
            if (showTurnOffServerPrompt) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.home_turn_off_aa_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Amber,
                    textAlign = TextAlign.Center,
                )
            }
            } else {
                ConnectivityTile(
                    label = stringResource(R.string.home_aa_server),
                    iconRes = R.drawable.ic_aa_server,
                    on = AndroidAutoServer.isRunning(),
                    onClick = { AndroidAutoServer.openSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val allReady = serverRunning && hotspotEnabled && bluetoothEnabled &&
                connection.link != CarLink.NONE
            if (!allReady) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        workflowHint(
                            displayState, serverRunning, hotspotEnabled, bluetoothEnabled,
                            connection, connectionMode, lanMode, wifiEnabled,
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Amber,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(16.dp))
            HomeActions(displayState)
            // Debug builds keep the log export on the home screen for testers.
            // Release builds tuck it away in Settings → About instead.
            if (BuildConfig.DEBUG) {
                SendLogsLink()
            }
        }
        } // end else landscape
    }
    if (showTurnOffServerPrompt) {
        // Non-popup reminder: button inline on Home
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(
    state: HomeState,
) {
    val context = LocalContext.current
    when (state) {
        HomeState.READY -> {
            // (toggles moved to always-visible ConnectivityToggles above)
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> {}
        HomeState.CONNECTED -> {} // Disconnect handled by tapping the status ring.
        HomeState.NEEDS_TAP -> {}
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
            DashLink(stringResource(R.string.home_try_again)) { retryLan(context) }
        }
    }

}

/** Always-visible connectivity toggles (hotspot / Bluetooth / Wi-Fi) as a compact 3-column row. */
@Composable
private fun ConnectivityToggles(
    hotspotEnabled: Boolean,
    bluetoothEnabled: Boolean,
    wifiEnabled: Boolean,
    lanMode: String = "hotspot",
    mockMode: Boolean = false,
    context: Context,
    onDismissTurnOffPrompt: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectivityTile(
                label = stringResource(R.string.home_aa_server),
                iconRes = R.drawable.ic_aa_server,
                on = if (mockMode) true else AndroidAutoServer.isRunning(),
                onClick = { AndroidAutoServer.openSettings(context); onDismissTurnOffPrompt() },
                warning = if (mockMode) false else (!AndroidAutoServer.isRunning()),
                modifier = Modifier.weight(1f),
            )
            ConnectivityTile(
                label = stringResource(R.string.tile_hotspot),
                iconRes = R.drawable.ic_hotspot,
                on = hotspotEnabled,
                onClick = { AppSettings.openHotspotSettings(context) },
                warning = !hotspotEnabled && lanMode == "hotspot",
                modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectivityTile(
                label = stringResource(R.string.tile_bluetooth),
                iconRes = R.drawable.ic_bluetooth,
                on = bluetoothEnabled,
                onClick = { AppSettings.openBluetoothSettings(context) },
                warning = !bluetoothEnabled,
                modifier = Modifier.weight(1f),
            )
            ConnectivityTile(
                label = stringResource(R.string.tile_wifi),
                iconRes = R.drawable.ic_wifi,
                on = wifiEnabled,
                onClick = { AppSettings.openWifiSettings(context) },
                warning = !wifiEnabled && lanMode == "wifi",
                modifier = Modifier.weight(1f),
            )
        }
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
    val onColor = Dash.Teal
    val offColor = Color(0xFF9A9388)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val color = if (on) onColor else offColor
    val bg = if (on) Dash.Teal.copy(alpha = 0.12f) else Dash.Tile
    Box(
        modifier
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.5.dp, color.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .clickable(onClick = {
                haptic.performHapticFeedback(
                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                )
                onClick()
            }),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(iconRes), contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                color = color,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
        // Status dot
        val baseColor = if (on) Color(0xFF22C55E) else Color(0xFFEF4444)
        val dotColor = if (warning) {
            val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "dot")
            val t = infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = androidx.compose.animation.core.tween(250),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
                ),
                label = "dotT",
            ).value
            androidx.compose.ui.graphics.lerp(baseColor, Color(0xFF000000), t)
        } else baseColor
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(dotColor),
        )
    }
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

