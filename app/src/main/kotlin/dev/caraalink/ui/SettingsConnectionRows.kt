package dev.caraalink.ui

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.activityInfoOrientation
import dev.caraalink.ui.theme.Dash

private const val MIC_GAIN_STEP = 0.1f

/** The remembered car, with Forget; hidden when there is none. */
@Composable
internal fun WirelessCarRow() {
    val context = LocalContext.current
    var car by rememberPrefState { AppSettings.wirelessCar(context) }
    val name = car?.name ?: return
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(R.string.settings_wireless_car), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = { Text(name) },
            leadingContent = {
                Icon(
                    painterResource(R.drawable.ic_car),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            trailingContent = {
                TextButton(onClick = {
                    AppSettings.setWirelessCar(context, null)
                    car = null
                }) { Text(stringResource(R.string.settings_forget), fontWeight = FontWeight.Bold) }
            },
        )
    }
}

/** Override connection mode: Auto (default), USB, or Wireless. */
@Composable
internal fun ConnectionModeRow() {
    val context = LocalContext.current
    var mode by rememberPrefState { AppSettings.connectionModeOverride(context) }
    EnumSettingRow(
        titleRes = R.string.settings_connection_mode,
        value = mode,
        options = listOf(
            EnumOption(AppSettings.ConnectionMode.AUTO, R.string.settings_connection_mode_auto),
            EnumOption(AppSettings.ConnectionMode.USB, R.string.settings_connection_mode_usb),
            EnumOption(AppSettings.ConnectionMode.WIRELESS, R.string.settings_connection_mode_wireless),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    AppSettings.ConnectionMode.AUTO -> R.string.settings_connection_mode_auto_desc
                    AppSettings.ConnectionMode.USB -> R.string.settings_connection_mode_usb_desc
                    AppSettings.ConnectionMode.WIRELESS -> R.string.settings_connection_mode_wireless_desc
                },
            )
        },
        onSelect = { v ->
            mode = v
            AppSettings.setConnectionModeOverride(context, v)
        },
    )
}

@Composable
internal fun CarNameRow() {
    val context = LocalContext.current
    var name by rememberPrefState { AppSettings.carDisplayName(context) }
    DashGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.settings_car_name),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            val focusManager = LocalFocusManager.current
            OutlinedTextField(
                value = name,
                onValueChange = { v ->
                    if (v.length <= 10) {
                        name = v
                        AppSettings.setCarDisplayName(context, v)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.settings_car_name_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
            )
        }
    }
}

@Composable
internal fun AutoStartRow() {
    val context = LocalContext.current
    var on by rememberPrefState { AppSettings.autoStartOnHeadUnit(context) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(R.string.settings_auto_start_head_unit), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = { Text(stringResource(R.string.settings_auto_start_head_unit_desc)) },
            trailingContent = {
                Switch(checked = on, onCheckedChange = { v ->
                    on = v
                    AppSettings.setAutoStartOnHeadUnit(context, v)
                })
            },
        )
    }
}

@Composable
internal fun AudioRouteRow() {
    val context = LocalContext.current
    var route by rememberPrefState { AppSettings.aaAudioRoute(context) }
    EnumSettingRow(
        titleRes = R.string.settings_audio_route,
        value = route,
        options = listOf(
            EnumOption(AppSettings.AaAudioRoute.BT_PREFERRED, R.string.settings_audio_route_bt_preferred),
            EnumOption(AppSettings.AaAudioRoute.DEVICE_ONLY, R.string.settings_audio_route_device_only),
            EnumOption(AppSettings.AaAudioRoute.PHONE_DIRECT, R.string.settings_audio_route_phone_direct),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    AppSettings.AaAudioRoute.BT_PREFERRED -> R.string.settings_audio_route_bt_preferred
                    AppSettings.AaAudioRoute.DEVICE_ONLY -> R.string.settings_audio_route_device_only
                    AppSettings.AaAudioRoute.PHONE_DIRECT -> R.string.settings_audio_route_phone_direct
                },
            )
        },
        onSelect = { v ->
            route = v
            AppSettings.setAaAudioRoute(context, v)
        },
    )
}

/** Microphone gain slider: 0.1x – 5.0x (default 1.0x). */
@Composable
internal fun MicGainRow() {
    val context = LocalContext.current
    var gain by rememberPrefState { AppSettings.aaMicGain(context) }
    DashGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.settings_mic_gain),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "%.1fx".format(gain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                modifier = Modifier.fillMaxWidth(),
                value = gain,
                onValueChange = { v ->
                    gain = v
                    AppSettings.setAaMicGain(context, v)
                },
                valueRange = AppSettings.AA_MIC_GAIN_MIN..AppSettings.AA_MIC_GAIN_MAX,
                steps = ((AppSettings.AA_MIC_GAIN_MAX - AppSettings.AA_MIC_GAIN_MIN) / MIC_GAIN_STEP).toInt(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                ),
            )
            Text(
                stringResource(R.string.settings_mic_gain_summary),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
            )
        }
    }
}

@Composable
internal fun UiOrientationRow(activity: Activity) {
    val context = LocalContext.current
    var value by rememberPrefState { AppSettings.uiOrientation(context) }
    // Applied on select -- which also closes the dropdown, the moment the
    // old dialog-close effect applied it. The Activity is passed directly:
    // LocalContext here is a wrapped context whose chain may not reach it.
    EnumSettingRow(
        titleRes = R.string.settings_ui_orientation,
        value = value,
        options = listOf(
            EnumOption(AppSettings.UiOrientation.AUTO, R.string.settings_ui_orientation_auto),
            EnumOption(AppSettings.UiOrientation.LANDSCAPE, R.string.settings_ui_orientation_landscape),
            EnumOption(AppSettings.UiOrientation.PORTRAIT, R.string.settings_ui_orientation_portrait),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    AppSettings.UiOrientation.AUTO -> R.string.settings_ui_orientation_auto
                    AppSettings.UiOrientation.LANDSCAPE -> R.string.settings_ui_orientation_landscape
                    AppSettings.UiOrientation.PORTRAIT -> R.string.settings_ui_orientation_portrait
                },
            )
        },
        onSelect = { v ->
            value = v
            AppSettings.setUiOrientation(context, v)
            applyUiOrientation(activity, v)
        },
    )
}

/** Apply the chosen app orientation immediately (global, no restart). */
private fun applyUiOrientation(activity: Activity, value: AppSettings.UiOrientation) {
    activity.requestedOrientation = value.activityInfoOrientation()
}
