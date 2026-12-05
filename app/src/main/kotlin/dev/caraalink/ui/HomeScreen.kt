package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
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
    context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
}

/** Start wireless only after the user has released the old XL7 session:
 *  (1) toggle hotspot off/on, (2) disconnect/reconnect Wi-Fi on the head unit. */
fun startWirelessAfterRelease(context: Context) {
    context.startForegroundService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_WIRELESS),
    )
}

@Composable
fun HomeScreen(onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    val state = homeState(serverRunning, carConnected, connection.wireless)
    // LAN mode works over a phone hotspot: the phone doesn't need to be
    // connected to any Wi-Fi network, it can be the access point itself.
    // Don't let WIFI_OFF hide the LAN button.
    val displayState = if (state == HomeState.WIFI_OFF) HomeState.READY else state
    val searchName = stringResource(R.string.nearby_your_car)
    // Poll hotspot status so the "turn on hotspot" hint can appear/disappear.
    var hotspotEnabled by remember { mutableStateOf(AppSettings.isHotspotEnabled(context)) }
    var bluetoothEnabled by remember { mutableStateOf(AppSettings.isBluetoothEnabled(context)) }
    var wifiEnabled by remember { mutableStateOf(AppSettings.isWifiEnabled(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            hotspotEnabled = AppSettings.isHotspotEnabled(context)
            bluetoothEnabled = AppSettings.isBluetoothEnabled(context)
            wifiEnabled = AppSettings.isWifiEnabled(context)
            delay(5_000)
        }
    }
    val carName = connection.carName ?: searchName ?: stringResource(R.string.state_connected)
    val alert = displayState == HomeState.NEEDS_TAP || displayState == HomeState.NOT_FOUND || displayState == HomeState.WIFI_OFF

    // Dialog state: hotspot/Wi-Fi required before starting LAN, and reconnect after a drop.
    var showHotspotRequired by remember { mutableStateOf(false) }
    var showReconnect by remember { mutableStateOf(false) }

    // Show reconnect dialog only when the hotspot/Wi-Fi is actually up; otherwise
    // the "turn on hotspot" action stays reachable instead of being covered.
    if (displayState == HomeState.NOT_FOUND && connection.wireless == WirelessPhase.FAILED && hotspotEnabled) {
        showReconnect = true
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
    // Auto-dismiss dialogs once the link is (re)connected.
    if (displayState == HomeState.CONNECTED) {
        showReconnect = false
        showHotspotRequired = false
        needsHotspotRestart = false
    }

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
        // Auto-connect flow will be wired here in a later pass.
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(20.dp))
            val car = painterResource(R.drawable.ic_car)
            val warning = rememberVectorPainter(Icons.Rounded.Warning)
            when (displayState) {
                HomeState.READY -> StatusRing(RingMode.IDLE, car, stringResource(R.string.ring_ready), onClick = {
                    if (AppSettings.isLanReady(context)) startLan(context) else showHotspotRequired = true
                })
                HomeState.SEARCHING -> StatusRing(RingMode.SPIN, car, stringResource(R.string.ring_searching))
                HomeState.CONNECTING -> StatusRing(RingMode.SPIN, car, stringResource(R.string.ring_connecting))
                HomeState.CONNECTED -> StatusRing(RingMode.FULL, car, stringResource(R.string.ring_connected))
                HomeState.NEEDS_TAP -> StatusRing(RingMode.ALERT, painterResource(R.drawable.ic_touch_app), stringResource(R.string.ring_needs_tap))
                HomeState.NOT_FOUND -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_not_found))
                HomeState.WIFI_OFF -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_wifi_off))
            }
            Spacer(Modifier.height(22.dp))
            val title = when (displayState) {
                HomeState.READY -> stringResource(R.string.home_ready_title)
                HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
                HomeState.CONNECTED -> "Suzuki XL7"
                HomeState.SEARCHING, HomeState.CONNECTING -> searchName ?: stringResource(R.string.nearby_your_car)
                HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
                    stringResource(R.string.home_failed_title, searchName ?: "")
                } else {
                    stringResource(R.string.home_not_found_title)
                }
                HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
            }
            val body = when (displayState) {
                HomeState.READY -> R.string.home_ready_body
                HomeState.NEEDS_TAP -> R.string.home_needs_tap_body
                HomeState.CONNECTED -> R.string.home_connected_body
                HomeState.SEARCHING -> R.string.home_searching_body
                HomeState.CONNECTING -> R.string.home_connecting_body
                HomeState.NOT_FOUND -> R.string.home_not_found_body
                HomeState.WIFI_OFF -> R.string.home_wifi_off_body
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, color = Dash.Muted, textAlign = TextAlign.Center)
            if (displayState == HomeState.NEEDS_TAP) {
                Spacer(Modifier.height(20.dp))
                MenuHint(stringResource(R.string.menu_start_server))
            }

            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally)) {
                Telltale(painterResource(R.drawable.ic_server), stringResource(R.string.tile_server), if (serverRunning) Lamp.ON else Lamp.ALERT)
                val cable = carConnected && connection.link == CarLink.CABLE
                Telltale(
                    painterResource(if (cable) R.drawable.ic_usb else R.drawable.ic_wifi),
                    stringResource(
                        when {
                            !carConnected -> R.string.tile_link
                            cable -> R.string.link_cable_short
                            else -> R.string.link_wireless_short
                        },
                    ),
                    when {
                        carConnected -> Lamp.ON
                        displayState == HomeState.WIFI_OFF -> Lamp.ALERT
                        else -> Lamp.OFF
                    },
                )
                Telltale(painterResource(R.drawable.ic_car), stringResource(R.string.tile_car), if (carConnected) Lamp.ON else Lamp.OFF)
            }
            Spacer(Modifier.height(16.dp))
            HomeActions(
                displayState, connection, hotspotEnabled, bluetoothEnabled, wifiEnabled, needsHotspotRestart,
                showHotspotRequired, { showHotspotRequired = it },
                showReconnect, { showReconnect = it },
            )
            // Debug builds keep the log export on the home screen for testers.
            // Release builds tuck it away in Settings → About instead.
            if (BuildConfig.DEBUG) {
                SendLogsLink()
            }
        }
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(
    state: HomeState,
    connection: ConnectionSnapshot,
    hotspotEnabled: Boolean,
    bluetoothEnabled: Boolean,
    wifiEnabled: Boolean,
    needsHotspotRestart: Boolean,
    showHotspotRequired: Boolean,
    onShowHotspotRequired: (Boolean) -> Unit,
    showReconnect: Boolean,
    onShowReconnect: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        HomeState.READY -> {
            // "Connect without a cable" opens the LAN/hotspot link — the only
            // wireless mode this fork supports (XL7 head units have no Wi-Fi Direct).
            // Require that Wi-Fi or the phone hotspot is on before starting LAN.
            GlowButton(stringResource(R.string.home_connect_wireless), {
                if (AppSettings.isLanReady(context)) {
                    startLan(context)
                } else {
                    onShowHotspotRequired(true)
                }
            })
            if (!hotspotEnabled) {
                Spacer(Modifier.height(4.dp))
                GlowButton(stringResource(R.string.home_turn_on_hotspot), {
                    AppSettings.openHotspotSettings(context)
                })
            } else {
                Spacer(Modifier.height(4.dp))
                GlowButton(stringResource(R.string.home_turn_off_hotspot), {
                    AppSettings.openHotspotSettings(context)
                })
            }
            Spacer(Modifier.height(4.dp))
            if (!bluetoothEnabled) {
                GlowButton(stringResource(R.string.home_turn_on_bluetooth), {
                    AppSettings.openBluetoothSettings(context)
                })
            } else {
                GlowButton(stringResource(R.string.home_turn_off_bluetooth), {
                    AppSettings.openBluetoothSettings(context)
                })
            }
            Spacer(Modifier.height(4.dp))
            if (!wifiEnabled) {
                GlowButton(stringResource(R.string.home_turn_on_wifi), {
                    AppSettings.openWifiSettings(context)
                })
            } else {
                GlowButton(stringResource(R.string.home_turn_off_wifi), {
                    AppSettings.openWifiSettings(context)
                })
            }
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> {
            // Primary button morphs into a spinner while searching/connecting.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Dash.Teal.copy(alpha = 0.07f))
                    .border(BorderStroke(1.5.dp, Dash.Teal.copy(alpha = 0.85f)), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Dash.Teal,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (state == HomeState.SEARCHING) stringResource(R.string.ring_searching) else stringResource(R.string.ring_connecting),
                        color = Dash.Teal, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
        HomeState.CONNECTED -> if (connection.link == CarLink.WIRELESS) {
            GlowButton(stringResource(R.string.home_disconnect), { stopLink(context) })
        }
        HomeState.NEEDS_TAP -> AmberButton(stringResource(R.string.open_aa), { AndroidAutoServer.openSettings(context) })
        HomeState.NOT_FOUND -> {
            if (needsHotspotRestart) {
                GlowButton(stringResource(R.string.home_turn_on_hotspot), {
                    AppSettings.openHotspotSettings(context)
                })
                Spacer(Modifier.height(4.dp))
                DashLink(stringResource(R.string.home_headunit_wifi_restarted)) { retryLan(context) }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.home_still_failing_hint), style = MaterialTheme.typography.bodySmall, color = Dash.Muted, textAlign = TextAlign.Center)
            } else {
                GlowButton(stringResource(R.string.home_try_again), {
                    if (AppSettings.isLanReady(context)) {
                        retryLan(context)
                    } else {
                        onShowHotspotRequired(true)
                    }
                })
            }
        }
        HomeState.WIFI_OFF -> {
            AmberButton(stringResource(R.string.home_wifi_settings), { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) })
            Spacer(Modifier.height(4.dp))
            DashLink(stringResource(R.string.home_try_again)) { retryLan(context) }
        }
    }

    // Dialogs overlay on the home screen.
    if (showHotspotRequired) {
        AlertDialog(
            onDismissRequest = { onShowHotspotRequired(false) },
            title = { Text(stringResource(R.string.home_hotspot_required_title)) },
            text = { Text(stringResource(R.string.home_hotspot_required_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onShowHotspotRequired(false)
                        AppSettings.openHotspotSettings(context)
                    }
                ) {
                    Text(stringResource(R.string.home_open_hotspot))
                }
            },
            dismissButton = {
                TextButton(onClick = { onShowHotspotRequired(false) }) {
                    Text(stringResource(R.string.home_try_again))
                }
            }
        )
    }
    if (showReconnect) {
        AlertDialog(
            onDismissRequest = { onShowReconnect(false) },
            title = { Text(stringResource(R.string.home_reconnect_title)) },
            text = { Text(stringResource(R.string.home_reconnect_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onShowReconnect(false)
                        if (AppSettings.isLanReady(context)) {
                            retryLan(context)
                        } else {
                            onShowHotspotRequired(true)
                        }
                    }
                ) {
                    Text(stringResource(R.string.home_reconnect))
                }
            },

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
                .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}

/** A device with the remembered car's name, one tap away. */
@Composable
private fun SuggestionTile(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Dash.Tile)
            .border(1.dp, Dash.Teal.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Teal)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.home_found_nearby, name), color = Dash.Text, style = MaterialTheme.typography.bodyLarge)
    }
}
