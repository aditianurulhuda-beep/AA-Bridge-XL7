package dev.caraalink.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.aditixl7.BuildConfig
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.activityInfoOrientation
import dev.caraalink.ui.theme.Dash
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.aditixl7.R
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.text.input.KeyboardType
import dev.caraalink.settings.CarProfiles
import dev.caraalink.update.UpdateChecker

/** Page with a back arrow and a title; Settings, Help and About share it. */
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    tag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .let { if (tag != null) it.testTag(tag) else it },
        ) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag(UiTags.BACK)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = Dash.Teal,
                    )
                }
                Spacer(Modifier.width(2.dp))
                Text(
                    title.uppercase(),
                    color = Dash.Teal,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp,
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
        }
    }
}

/** Sub-pages Settings can navigate to; the host activity owns the back stack. */
enum class SettingsDestination { HELP, ABOUT, DEV_TOOLS }

@Composable
fun SettingsScreen(
    activity: android.app.Activity,
    onBack: () -> Unit,
    onNavigateDestination: (SettingsDestination) -> Unit,
    onLanguageChange: (String) -> Unit,
) {
    val context = LocalContext.current
    // Bumped after a car profile loads: loading rewrites prefs underneath
    // these rows, so keying the content remounts them with fresh values
    // instead of stale remembered state.
    var prefsEpoch by remember { mutableIntStateOf(0) }
    SubScreen(stringResource(R.string.settings), onBack, tag = UiTags.SETTINGS_SCREEN) {
        key(prefsEpoch) {
            SectionHeader(stringResource(R.string.settings_section_language))
            LanguageRow(onLanguageChange)
            SectionHeader(stringResource(R.string.settings_section_connection))
            WirelessCarRow()
            ConnectionModeRow()
            AutoStartRow()
            AudioRouteRow()
            UiOrientationRow(activity)
            CarNameRow()
            SectionHeader(stringResource(R.string.settings_section_video))
            CarOrientationRow()
            VideoAdvancedSection()
            if (BuildConfig.DEBUG) {
                SectionHeader(stringResource(R.string.settings_section_tools))
                MockModeRow()
            }
            SectionHeader(stringResource(R.string.settings_section_about))
            DashGroup {
                SettingsRow(rememberVectorPainter(Icons.Rounded.Refresh), stringResource(R.string.settings_updates)) {
                    UpdateChecker.checkNow(context, manual = true)
                }
                SettingsRow(
                    painterResource(R.drawable.ic_help),
                    stringResource(R.string.help),
                    tag = UiTags.SETTINGS_HELP,
                    onClick = { onNavigateDestination(SettingsDestination.HELP) },
                )
                SettingsRow(
                    rememberVectorPainter(Icons.Rounded.Info),
                    stringResource(R.string.settings_about),
                    tag = UiTags.SETTINGS_ABOUT,
                    onClick = { onNavigateDestination(SettingsDestination.ABOUT) },
                )
                SettingsRow(painterResource(R.drawable.ic_tune), stringResource(R.string.pref_developer_tools_title)) {
                    onNavigateDestination(SettingsDestination.DEV_TOOLS)
                }
                CarProfilesRow(onProfileLoaded = { prefsEpoch++ })
            }
            Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
        }
    }
}


/** Toggle app language between Indonesian and English. */
@Composable
private fun LanguageRow(onLanguageChange: (String) -> Unit) {
    val context = LocalContext.current
    // Re-evaluate when the stored language preference changes so the button
    // visual states stay in sync after a user switch.
    var isEnglish by remember(AppSettings.appLanguage(context)) {
        mutableStateOf(AppSettings.effectiveLanguage(context) == "en")
    }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(R.string.language_label), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = {
                Text(stringResource(if (isEnglish) R.string.language_english else R.string.language_indonesian))
            },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            isEnglish = true
                            AppSettings.setAppLanguage(context, "en")
                            onLanguageChange("en")
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isEnglish) Dash.Teal.copy(alpha = 0.15f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            stringResource(R.string.language_short_en),
                            fontWeight = if (isEnglish) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            isEnglish = false
                            AppSettings.setAppLanguage(context, "id")
                            onLanguageChange("id")
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (!isEnglish) Dash.Teal.copy(alpha = 0.15f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            stringResource(R.string.language_short_id),
                            fontWeight = if (!isEnglish) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            },
        )
    }
}

/** Debug-only mock mode toggle. */
@Composable
private fun MockModeRow() {
    val context = LocalContext.current
    var on by rememberPrefState { AppSettings.mockMode(context) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(R.string.settings_mock_mode), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = {
                Text(stringResource(if (on) R.string.settings_mock_mode_on else R.string.settings_mock_mode_off))
            },
            trailingContent = {
                Switch(checked = on, onCheckedChange = { v ->
                    on = v
                    AppSettings.setMockMode(context, v)
                })
            },
        )
    }
}


/** The remembered car, with Forget; hidden when there is none. */
@Composable
private fun WirelessCarRow() {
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

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        color = Dash.Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** A dashboard tile holding a few rows. */
@Composable
fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape),
        content = content,
    )
}

@Composable
fun SettingsRow(
    icon: Painter,
    label: String,
    supporting: String? = null,
    tag: String? = null,
    onClick: () -> Unit,
) {
    // Each label reads in its own script's direction (the support row is Arabic on every phone) but
    // stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge.merge(own)) },
        supportingContent = supporting?.let {
            {
                Text(
                    it,
                    color = Dash.Muted,
                    style = LocalTextStyle.current.merge(own),
                )
            }
        },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .clickable(onClick = onClick)
            .let { if (tag != null) it.testTag(tag) else it },
    )
}

/** Remembers a preference-backed value in one call.
 *
 * Replaces the repeated `remember { mutableStateOf(AppSettings…) }` at every row.
 */
@Composable
internal fun <T> rememberPrefState(get: () -> T): MutableState<T> =
    remember { mutableStateOf(get()) }

/** One dropdown option: the value it selects and its label. */
private data class EnumOption<T>(val value: T, val labelRes: Int)

/**
 * The one dropdown-row pattern: a [DashGroup] row showing [summary] for the
 * current [value], expanding to a radio list of [options]. Selecting calls
 * [onSelect] (which persists) and collapses the list.
 */
@Composable
private fun <T> EnumSettingRow(
    titleRes: Int,
    value: T,
    options: List<EnumOption<T>>,
    summary: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = {
                Text(
                    summary(value),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { show = true }),
        )
        if (show) {
            Column(Modifier.widthIn(240.dp)) {
                options.forEach { option ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(stringResource(option.labelRes), style = MaterialTheme.typography.bodyMedium)
                        },
                        leadingContent = { RadioDot(value == option.value) },
                        modifier = Modifier.clickable(onClick = {
                            onSelect(option.value)
                            show = false
                        }),
                    )
                }
            }
        }
    }
}

/** Override connection mode: Auto (default), USB, or Wireless. */
@Composable
private fun ConnectionModeRow() {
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
private fun CarNameRow() {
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
private fun CarOrientationRow() {
    val context = LocalContext.current
    var mode by rememberPrefState { AppSettings.carOrientation(context) }
    EnumSettingRow(
        titleRes = R.string.settings_car_screen_shape,
        value = mode,
        options = listOf(
            EnumOption(AppSettings.CarOrientation.AUTO, R.string.settings_car_screen_shape_auto),
            EnumOption(AppSettings.CarOrientation.LANDSCAPE, R.string.settings_car_screen_shape_landscape),
            EnumOption(AppSettings.CarOrientation.PORTRAIT, R.string.settings_car_screen_shape_portrait),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    AppSettings.CarOrientation.AUTO -> R.string.settings_car_screen_shape_auto_desc
                    AppSettings.CarOrientation.LANDSCAPE -> R.string.settings_car_screen_shape_landscape_desc
                    AppSettings.CarOrientation.PORTRAIT -> R.string.settings_car_screen_shape_portrait_desc
                },
            )
        },
        onSelect = { v ->
            mode = v
            AppSettings.setCarOrientation(context, v)
            notifyVideoChanged(context)
        },
    )
}


@Composable
private fun AutoStartRow() {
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
private fun AudioRouteRow() {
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


@Composable
private fun RadioDot(selected: Boolean) {
    val color = if (selected) Dash.Success else Dash.Muted
    Box(
        Modifier.size(14.dp)
            .background(if (selected) color else Color.Transparent, CircleShape)
            .border(1.5.dp, color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
        }
    }
}




@Composable
private fun UiOrientationRow(activity: android.app.Activity) {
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


/** Reconnects a running AA session after a video change, like the legacy screen did. */
private fun notifyVideoChanged(context: android.content.Context) {
    val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
    if (reconnect != null) {
        Toast.makeText(context, context.getString(R.string.reconnecting_aa), Toast.LENGTH_SHORT).show()
        reconnect()
    }
}

@Composable
private fun AdvancedSwitchRow(titleRes: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge) },
            trailingContent = {
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            },
        )
    }
}


/** Auto-detect DPI toggle; fully controlled so the parent can hide Manual DPI. */
@Composable
private fun DpiAutoRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    AdvancedSwitchRow(R.string.pref_dpi_auto_title, checked, onCheckedChange)
}


@Composable
private fun AdvancedNumberRow(titleRes: Int, value: Int, onSave: (Int) -> Unit) {
    // Draft text stays local (typing must not snap back) but re-syncs when
    // the saved value changes underneath (mode switch, profile load).
    var text by remember(value) { mutableStateOf(value.toString()) }
    val focusManager = LocalFocusManager.current
    DashGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { v -> text = v },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Number),
                keyboardActions = KeyboardActions(onDone = {
                    text.toIntOrNull()?.let(onSave)
                    focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}








/** Video/advanced settings migrated from the legacy preference screen. */
@Composable
private fun VideoAdvancedSection() {
    ResolutionSection()
    DpiSection()
    AdvancedTogglesSection()
}

/** Resolution mode plus the custom inputs it gates; owns their pref state. */
@Composable
private fun ResolutionSection() {
    val context = LocalContext.current
    var resolutionMode by rememberPrefState { AppSettings.resolutionMode(context) }
    var customWidth by rememberPrefState { AppSettings.customResolution(context)?.first ?: 0 }
    var customHeight by rememberPrefState { AppSettings.customResolution(context)?.second ?: 0 }
    var frameRate by rememberPrefState { AppSettings.frameRate(context) }
    var bitrate by rememberPrefState { AppSettings.videoBitrateKbps(context) }

    EnumSettingRow(
        titleRes = R.string.pref_video_resolution_title,
        value = resolutionMode,
        options = listOf(
            EnumOption(AppSettings.ResolutionMode.AUTO, R.string.pref_resolution_auto),
            EnumOption(AppSettings.ResolutionMode.CUSTOM, R.string.pref_resolution_custom),
        ),
        summary = { v -> stringResource(R.string.pref_summary_mode, v.name.lowercase()) },
        onSelect = { v ->
            if (v != resolutionMode) {
                resolutionMode = v
                AppSettings.setResolutionMode(context, v)
                notifyVideoChanged(context)
            }
        },
    )
    // In Auto mode the custom inputs are hidden instead of showing controls
    // that don't belong to the selected mode. Every value stays stored in
    // prefs and reappears unchanged when Custom is selected again. Frame
    // rate and bitrate are read regardless of mode (see AaServiceDiscovery
    // and CarSession's fallback) -- grouped here per product request.
    if (resolutionMode == AppSettings.ResolutionMode.CUSTOM) {
        AdvancedNumberRow(R.string.pref_custom_width_title, customWidth) { w ->
            customWidth = w
            AppSettings.setCustomResolution(context, w, customHeight)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_custom_height_title, customHeight) { h ->
            customHeight = h
            AppSettings.setCustomResolution(context, customWidth, h)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_frame_rate_title, frameRate) { v ->
            frameRate = v
            AppSettings.setFrameRate(context, v)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_bitrate_title, bitrate) { v ->
            bitrate = v
            AppSettings.setVideoBitrateKbps(context, v)
            notifyVideoChanged(context)
        }
    }
}

/** Auto/manual DPI; owns their pref state so Manual DPI can hide while auto is on. */
@Composable
private fun DpiSection() {
    val context = LocalContext.current
    var dpiAuto by rememberPrefState { AppSettings.videoDpiAuto(context) }
    var manualDpi by rememberPrefState { AppSettings.manualVideoDpi(context) }

    DpiAutoRow(checked = dpiAuto, onCheckedChange = { v ->
        dpiAuto = v
        AppSettings.setVideoDpiAuto(context, v)
        notifyVideoChanged(context)
    })
    // Manual DPI is only used when auto-detect is off; hide it while auto is on.
    if (!dpiAuto) {
        AdvancedNumberRow(R.string.pref_dpi_manual_title, manualDpi) { v ->
            manualDpi = v
            AppSettings.setManualVideoDpi(context, v)
            notifyVideoChanged(context)
        }
    }
}

/** Fill mode plus the advanced on/off toggles; owns their pref state. */
@Composable
private fun AdvancedTogglesSection() {
    val context = LocalContext.current
    var autoCrop by rememberPrefState { AppSettings.aaAutoCrop(context) }
    var downscale by rememberPrefState { AppSettings.videoDownscale720p(context) }
    var fillMode by rememberPrefState { AppSettings.aaFillMode(context) }
    var updateAutoCheck by rememberPrefState { AppSettings.updateAutoCheck(context) }
    var debugOverlay by rememberPrefState { AppSettings.debugOverlay(context) }
    var autoSaveCrashLog by rememberPrefState { AppSettings.autoSaveCrashLog(context) }

    AdvancedSwitchRow(R.string.pref_auto_crop_title, autoCrop) { v ->
        autoCrop = v
        AppSettings.setAaAutoCrop(context, v)
        notifyVideoChanged(context)
    }
    AdvancedSwitchRow(R.string.pref_downscale_title, downscale) { v ->
        downscale = v
        AppSettings.setVideoDownscale720p(context, v)
        notifyVideoChanged(context)
    }
    EnumSettingRow(
        titleRes = R.string.pref_fill_mode_title,
        value = fillMode,
        options = listOf(
            EnumOption(AppSettings.AaFillMode.FIT, R.string.pref_fill_fit),
            EnumOption(AppSettings.AaFillMode.FILL, R.string.pref_fill_fill),
        ),
        summary = { v -> v.name.lowercase() },
        onSelect = { v ->
            fillMode = v
            AppSettings.setAaFillMode(context, v)
            notifyVideoChanged(context)
        },
    )
    AdvancedSwitchRow(R.string.pref_update_auto_title, updateAutoCheck) { v ->
        updateAutoCheck = v
        AppSettings.setUpdateAutoCheck(context, v)
    }
    AdvancedSwitchRow(R.string.pref_debug_overlay_title, debugOverlay) { v ->
        debugOverlay = v
        AppSettings.setDebugOverlay(context, v)
    }
    AdvancedSwitchRow(R.string.pref_crash_log_title, autoSaveCrashLog) { v ->
        autoSaveCrashLog = v
        AppSettings.setAutoSaveCrashLog(context, v)
    }
}


/** Car profiles: load / delete / save, migrated from the legacy settings screen. */
@Composable
private fun CarProfilesRow(onProfileLoaded: () -> Unit) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    DashGroup {
        SettingsRow(
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.car_profiles_title),
        ) { show = true }
    }
    if (show) {
        var profiles by remember { mutableStateOf(CarProfiles.listProfiles(context)) }
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(stringResource(R.string.car_profiles_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    profiles.forEach { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                CarProfiles.loadProfile(context, name)
                                onProfileLoaded()
                                val msg = context.getString(R.string.profile_loaded, name)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                show = false
                            }) { Text(stringResource(R.string.profile_load)) }
                            TextButton(onClick = {
                                CarProfiles.deleteProfile(context, name)
                                profiles = CarProfiles.listProfiles(context)
                                val msg = context.getString(R.string.profile_deleted, name)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }) { Text(stringResource(R.string.profile_delete)) }
                        }
                    }
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profile_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        CarProfiles.saveProfile(context, newName.trim())
                        profiles = CarProfiles.listProfiles(context)
                        newName = ""
                    }
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { show = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Apply the chosen app orientation immediately (global, no restart). */
private fun applyUiOrientation(activity: android.app.Activity, value: AppSettings.UiOrientation) {
    activity.requestedOrientation = value.activityInfoOrientation()
}
