package dev.caraalink.ui

import android.content.Context
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aditixl7.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.wireless.LanNetworkMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

// Small dashboard buttons: same bezel/disc language as the main status ring
// (DashParts), scaled down; the label sits under the circle like a telltale.
private val TILE_DIAMETER = 56.dp
private val TILE_BORDER_WIDTH = 1.5.dp
private val TILE_ICON_SIZE = 22.dp
private val TILE_LABEL_GAP = 4.dp
private const val TILE_BORDER_ALPHA = 0.7f
private const val TILE_MODE_FILL_ALPHA = 0.25f
private const val ICON_STATUS_PULSE_HALF_MS = 600


/** Everything [ModeAndTiles] renders, grouped so the composable stays small. */
internal data class ModeTilesUi(
    val wireless: Boolean,
    val mode: LanNetworkMode,
    val connectivity: ConnectivityState,
    val showTurnOffPrompt: Boolean,
    val onDismissTurnOffPrompt: () -> Unit,
    val onRetry: () -> Unit,
)

/** Snapshot of the radio states shown by the tiles. */
internal data class ConnectivityState(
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
            color = if (mode == LanNetworkMode.NONE) Dash.muted else ModeBlue,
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
            color = Dash.amber,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Connectivity tiles plus the detected-mode status (wireless), or the lone AA server tile (USB). */
@Composable
internal fun ModeAndTiles(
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
                color = Dash.amber,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(12.dp))
        ModeStatusBox(ui.mode)
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ConnectivityTile(
                spec = ConnectivityTileSpec(
                    label = stringResource(R.string.home_aa_server),
                    iconRes = R.drawable.ic_aa_server,
                    on = ui.connectivity.server,
                    warning = !ui.connectivity.server,
                ),
                onClick = { AndroidAutoServer.openSettings(context) },
            )
        }
    }
}


private data class ConnectivityTileSpec(
    val label: String,
    val iconRes: Int,
    val on: Boolean,
    val warning: Boolean = false,
    val modeActive: Boolean = false,
)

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
            spec = ConnectivityTileSpec(
                label = stringResource(R.string.home_aa_server),
                iconRes = R.drawable.ic_aa_server,
                on = state.server,
                warning = !state.server,
                modeActive = false,
            ),
            onClick = { AndroidAutoServer.openSettings(context); onDismissTurnOffPrompt() },
            modifier = Modifier.testTag(UiTags.HOME_TILE_AA_SERVER),
        )
        ConnectivityTile(
            spec = ConnectivityTileSpec(
                label = stringResource(R.string.tile_hotspot),
                iconRes = R.drawable.ic_hotspot,
                on = state.hotspot,
                warning = !state.hotspot && mode != LanNetworkMode.WIFI,
                modeActive = mode == LanNetworkMode.HOTSPOT && state.hotspot,
            ),
            onClick = { AppSettings.openHotspotSettings(context) },
        )
        ConnectivityTile(
            spec = ConnectivityTileSpec(
                label = stringResource(R.string.tile_bluetooth),
                iconRes = R.drawable.ic_bluetooth,
                on = state.bluetooth,
                warning = !state.bluetooth,
                modeActive = false,
            ),
            onClick = { AppSettings.openBluetoothSettings(context) },
        )
        ConnectivityTile(
            spec = ConnectivityTileSpec(
                label = stringResource(R.string.tile_wifi),
                iconRes = R.drawable.ic_wifi,
                on = state.wifi,
                warning = !state.wifi && mode != LanNetworkMode.HOTSPOT,
                modeActive = mode == LanNetworkMode.WIFI && state.wifi,
            ),
            onClick = { AppSettings.openWifiSettings(context) },
        )
    }
}

@Suppress("MagicNumber")
private val ModeBlue = Color(0xFF2196F3)

@Composable
private fun ConnectivityTile(
    spec: ConnectivityTileSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = spec.label
    val iconRes = spec.iconRes
    val on = spec.on
    val warning = spec.warning
    val modeActive = spec.modeActive
    val color = if (on) Dash.teal else Dash.tileOff
    val ringColor = if (modeActive) ModeBlue else color.copy(alpha = TILE_BORDER_ALPHA)
    // Translucent so the tile gradient keeps working in both palettes.
    val fillColor = if (modeActive) ModeBlue.copy(alpha = TILE_MODE_FILL_ALPHA) else Dash.tile
    val haptic = LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(TILE_DIAMETER)
                // Circular, echoing the main ring's layered bezel/disc shape
                // at a smaller scale (palette follows the dashboard theme).
                .background(Brush.radialGradient(listOf(Dash.tileBorder, fillColor)), CircleShape)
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
    val alertColor = Dash.alert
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
        lerp(alertColor, Dash.amber, pulse)
    } else if (on) Dash.success else alertColor
}
