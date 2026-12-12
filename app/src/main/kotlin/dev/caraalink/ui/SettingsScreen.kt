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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.aditixl7.BuildConfig
import dev.caraalink.settings.AppSettings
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
import dev.caraalink.diagnostics.DeveloperToolsActivity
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

@Composable
fun SettingsScreen(
    activity: android.app.Activity,
    onBack: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onLanguageChange: (String) -> Unit,
) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.settings), onBack, tag = UiTags.SETTINGS_SCREEN) {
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
                onClick = onHelp,
            )
            SettingsRow(
                rememberVectorPainter(Icons.Rounded.Info),
                stringResource(R.string.settings_about),
                tag = UiTags.SETTINGS_ABOUT,
                onClick = onAbout,
            )
            SettingsRow(painterResource(R.drawable.ic_tune), stringResource(R.string.pref_developer_tools_title)) {
                // LocalContext is a language-wrapped ConfigurationContext (not an
                // Activity), so unwrap to the Activity or startActivity crashes
                // with "requires FLAG_ACTIVITY_NEW_TASK".
                val hostActivity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                    .filterIsInstance<android.app.Activity>().firstOrNull()
                val intent = Intent(context, DeveloperToolsActivity::class.java)
                if (hostActivity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                (hostActivity ?: context).startActivity(intent)
            }
            CarProfilesRow()
        }
        Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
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
    var on by remember { mutableStateOf(AppSettings.mockMode(context)) }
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
    var car by remember { mutableStateOf(AppSettings.wirelessCar(context)) }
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
private fun SectionHeader(text: String) {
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
private fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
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
private fun SettingsRow(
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

/** Override connection mode: Auto (default), USB, or Wireless. */
@Composable
private fun ConnectionModeRow() {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(dev.caraalink.settings.AppSettings.connectionModeOverride(context)) }
    var showDialog by remember { mutableStateOf(false) }
    val descRes = if (mode == "auto") R.string.settings_connection_mode_auto_desc
    else if (mode == "usb") R.string.settings_connection_mode_usb_desc
    else R.string.settings_connection_mode_wireless_desc
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_connection_mode),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(stringResource(descRes),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { showDialog = true }),
        )
        if (showDialog) {
            Column(Modifier.widthIn(240.dp)) {
                listOf(
                    "auto" to R.string.settings_connection_mode_auto,
                    "usb" to R.string.settings_connection_mode_usb,
                    "wireless" to R.string.settings_connection_mode_wireless,
                ).forEach { (v, labelRes) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(stringResource(labelRes),
                            style = MaterialTheme.typography.bodyMedium) },
                        leadingContent = { RadioDot(mode == v) },
                        modifier = Modifier.clickable(onClick = {
                            mode = v
                            dev.caraalink.settings.AppSettings.setConnectionModeOverride(context, v)
                            showDialog = false
                        }),
                    )
                }
            }
        }
    }
}


@Composable
private fun CarNameRow() {
    val context = LocalContext.current
    var name by remember { mutableStateOf(AppSettings.carDisplayName(context)) }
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
    var mode by remember { mutableStateOf(
        when (AppSettings.carOrientation(context)) {
            AppSettings.CarOrientation.LANDSCAPE -> "landscape"
            AppSettings.CarOrientation.PORTRAIT -> "portrait"
            else -> "auto"
        }
    ) }
    var showDialog by remember { mutableStateOf(false) }
    val descRes = if (mode == "auto") R.string.settings_car_screen_shape_auto_desc
    else if (mode == "landscape") R.string.settings_car_screen_shape_landscape_desc
    else R.string.settings_car_screen_shape_portrait_desc
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_car_screen_shape),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(stringResource(descRes),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { showDialog = true }),
        )
        if (showDialog) {
            Column(Modifier.widthIn(240.dp)) {
                listOf(
                    "auto" to R.string.settings_car_screen_shape_auto,
                    "landscape" to R.string.settings_car_screen_shape_landscape,
                    "portrait" to R.string.settings_car_screen_shape_portrait,
                ).forEach { (v, labelRes) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(stringResource(labelRes),
                            style = MaterialTheme.typography.bodyMedium) },
                        leadingContent = { RadioDot(mode == v) },
                        modifier = Modifier.clickable(onClick = {
                            mode = v
                            AppSettings.setCarOrientation(context, v)
                            showDialog = false
                            notifyVideoChanged(context)
                        }),
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoStartRow() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(AppSettings.autoStartOnHeadUnit(context)) }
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
    var route by remember { mutableStateOf(AppSettings.aaAudioRoute(context)) }
    val summaryRes = if (route == AppSettings.AaAudioRoute.BT_PREFERRED) R.string.settings_audio_route_bt_preferred
    else if (route == AppSettings.AaAudioRoute.DEVICE_ONLY) R.string.settings_audio_route_device_only
    else R.string.settings_audio_route_phone_direct
    var showDialog by remember { mutableStateOf(false) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_audio_route),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(stringResource(summaryRes),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = {
                Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted)
            },
            modifier = Modifier.clickable(onClick = { showDialog = true }),
        )
        if (showDialog) {
            Column(Modifier.widthIn(240.dp)) {
            AudioRouteOption(
                route = AppSettings.AaAudioRoute.BT_PREFERRED,
                current = route,
                labelRes = R.string.settings_audio_route_bt_preferred,
                onSelect = { route = it; AppSettings.setAaAudioRoute(context, it); showDialog = false },
            )
            AudioRouteOption(
                route = AppSettings.AaAudioRoute.DEVICE_ONLY,
                current = route,
                labelRes = R.string.settings_audio_route_device_only,
                onSelect = { route = it; AppSettings.setAaAudioRoute(context, it); showDialog = false },
            )
            AudioRouteOption(
                route = AppSettings.AaAudioRoute.PHONE_DIRECT,
                current = route,
                labelRes = R.string.settings_audio_route_phone_direct,
                onSelect = { route = it; AppSettings.setAaAudioRoute(context, it); showDialog = false },
            )
        }
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val color = if (selected) Dash.Success else Dash.Muted
    androidx.compose.foundation.layout.Box(
        Modifier.size(14.dp)
            .background(if (selected) color else Color.Transparent, CircleShape)
            .border(1.5.dp, color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            androidx.compose.foundation.layout.Box(Modifier.size(6.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun AudioRouteOption(
    route: AppSettings.AaAudioRoute,
    current: AppSettings.AaAudioRoute,
    labelRes: Int,
    onSelect: (AppSettings.AaAudioRoute) -> Unit,
) {
    val selected = route == current
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        headlineContent = { Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium) },
        leadingContent = { RadioDot(selected) },
        modifier = Modifier.clickable(onClick = { onSelect(route) }),
    )
}

@Composable
private fun UiOrientationRow(activity: android.app.Activity) {
    val context = LocalContext.current
    var value by remember { mutableStateOf(AppSettings.uiOrientation(context)) }
    var showDialog by remember { mutableStateOf(false) }
    fun label(v: String): Int =
        if (v == "landscape") R.string.settings_ui_orientation_landscape
        else if (v == "portrait") R.string.settings_ui_orientation_portrait
        else R.string.settings_ui_orientation_auto
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_ui_orientation),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(stringResource(label(value)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = {
                Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted)
            },
            modifier = Modifier.clickable(onClick = { showDialog = true }),
        )
        if (showDialog) {
            Column(Modifier.widthIn(240.dp)) {
            UiOrientationOption(value = "auto", current = value,
                labelRes = R.string.settings_ui_orientation_auto) {
                value = it; AppSettings.setUiOrientation(context, it); showDialog = false
            }
            UiOrientationOption(value = "landscape", current = value,
                labelRes = R.string.settings_ui_orientation_landscape) {
                value = it; AppSettings.setUiOrientation(context, it); showDialog = false
            }
            UiOrientationOption(value = "portrait", current = value,
                labelRes = R.string.settings_ui_orientation_portrait) {
                value = it; AppSettings.setUiOrientation(context, it); showDialog = false
            }
        }
        }

        // Terapkan orientasi segera setelah dialog tutup, tanpa perlu relaunch.
        // Activity di-pass langsung dari MainActivity: LocalContext di sini adalah
        // context ber-wrapper yang rantainya tidak selalu mencapai Activity.
        LaunchedEffect(showDialog) {
            if (!showDialog) {
                applyUiOrientation(activity, value)
            }
        }
    }
}

@Composable
private fun UiOrientationOption(
    value: String,
    current: String,
    labelRes: Int,
    onSelect: (String) -> Unit,
) {
    val selected = value == current
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        headlineContent = { Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium) },
        leadingContent = { RadioDot(selected) },
        modifier = Modifier.clickable(onClick = { onSelect(value) }),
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
private fun AdvancedSwitchRow(titleRes: Int, initial: Boolean, onSet: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge) },
            trailingContent = {
                Switch(checked = on, onCheckedChange = { v -> on = v; onSet(v) })
            },
        )
    }
}

/** Auto-detect DPI toggle; fully controlled so the parent can hide Manual DPI. */
@Composable
private fun DpiAutoRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(R.string.pref_dpi_auto_title), style = MaterialTheme.typography.bodyLarge)
            },
            trailingContent = {
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            },
        )
    }
}

@Composable
private fun AdvancedNumberRow(titleRes: Int, initial: Int, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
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

/** Resolution mode picker (auto/custom), reconnecting on change. */
@Composable
private fun ResolutionModeRow(mode: String, onModeChange: (String) -> Unit) {
    var showMode by remember { mutableStateOf(false) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.pref_video_resolution_title),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(stringResource(R.string.pref_summary_mode, mode),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { showMode = !showMode }),
        )
        if (showMode) {
            Column(Modifier.widthIn(240.dp)) {
                listOf(
                    "auto" to R.string.pref_resolution_auto,
                    "custom" to R.string.pref_resolution_custom,
                ).forEach { (v, labelRes) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                        },
                        leadingContent = { RadioDot(mode == v) },
                        modifier = Modifier.clickable(onClick = {
                            onModeChange(v)
                            showMode = false
                        }),
                    )
                }
            }
        }
    }
}

/**
 * Inputs shown only in Custom resolution mode: custom width/height plus
 * frame rate and bitrate. Width/height are ignored in Auto, but frame rate
 * (AaServiceDiscovery) and bitrate (CarSession fallback) are read regardless
 * of mode -- they are grouped here because Auto hides every non-Auto video
 * input, per product request. Hiding never clears the stored values.
 */
@Composable
private fun CustomResolutionRows() {
    val context = LocalContext.current
    val custom = AppSettings.customResolution(context)
    AdvancedNumberRow(R.string.pref_custom_width_title, custom?.first ?: 0) { w ->
        // Re-read prefs: saving a row does not recompose, so the captured
        // `custom` would still hold the previous width/height pair.
        val current = AppSettings.customResolution(context)
        AppSettings.setCustomResolution(context, w, current?.second ?: 0)
        notifyVideoChanged(context)
    }
    AdvancedNumberRow(R.string.pref_custom_height_title, custom?.second ?: 0) { h ->
        val current = AppSettings.customResolution(context)
        AppSettings.setCustomResolution(context, current?.first ?: 0, h)
        notifyVideoChanged(context)
    }
    AdvancedNumberRow(R.string.pref_frame_rate_title, AppSettings.frameRate(context)) {
        AppSettings.setFrameRate(context, it)
        notifyVideoChanged(context)
    }
    AdvancedNumberRow(R.string.pref_bitrate_title, AppSettings.videoBitrateKbps(context)) {
        AppSettings.setVideoBitrateKbps(context, it)
        notifyVideoChanged(context)
    }
}

/** Video/advanced settings migrated from the legacy preference screen. */
@Composable
private fun VideoAdvancedSection() {
    val context = LocalContext.current
    var resolutionMode by remember {
        mutableStateOf(AppSettings.resolutionMode(context).name.lowercase())
    }
    var dpiAuto by remember { mutableStateOf(AppSettings.videoDpiAuto(context)) }
    ResolutionModeRow(mode = resolutionMode, onModeChange = { v ->
        if (v != resolutionMode) {
            resolutionMode = v
            AppSettings.setResolutionMode(context, v)
            notifyVideoChanged(context)
        }
    })
    // In Auto mode the custom inputs are hidden instead of showing controls
    // that don't belong to the selected mode. Every value stays stored in
    // prefs and reappears unchanged when Custom is selected again.
    if (resolutionMode == "custom") {
        CustomResolutionRows()
    }
    DpiAutoRow(checked = dpiAuto, onCheckedChange = { v ->
        dpiAuto = v
        AppSettings.setVideoDpiAuto(context, v)
        notifyVideoChanged(context)
    })
    // Manual DPI is only used when auto-detect is off; hide it while auto is on.
    if (!dpiAuto) {
        AdvancedNumberRow(R.string.pref_dpi_manual_title, AppSettings.manualVideoDpi(context)) {
            AppSettings.setManualVideoDpi(context, it)
            notifyVideoChanged(context)
        }
    }
    AdvancedSwitchRow(R.string.pref_auto_crop_title, AppSettings.aaAutoCrop(context)) {
        AppSettings.setAaAutoCrop(context, it)
        notifyVideoChanged(context)
    }
    AdvancedSwitchRow(R.string.pref_downscale_title, AppSettings.videoDownscale720p(context)) {
        AppSettings.setVideoDownscale720p(context, it)
        notifyVideoChanged(context)
    }
    FillModeRow()
    AdvancedSwitchRow(R.string.pref_update_auto_title, AppSettings.updateAutoCheck(context)) {
        AppSettings.setUpdateAutoCheck(context, it)
    }
    AdvancedSwitchRow(R.string.pref_debug_overlay_title, AppSettings.debugOverlay(context)) {
        AppSettings.setDebugOverlay(context, it)
    }
    AdvancedSwitchRow(R.string.pref_crash_log_title, AppSettings.autoSaveCrashLog(context)) {
        AppSettings.setAutoSaveCrashLog(context, it)
    }
}

@Composable
private fun FillModeRow() {
    val context = LocalContext.current
    var mode by remember {
        mutableStateOf(AppSettings.aaFillMode(context).name.lowercase())
    }
    var show by remember { mutableStateOf(false) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.pref_fill_mode_title),
                style = MaterialTheme.typography.bodyLarge) },
            supportingContent = { Text(mode, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { show = !show }),
        )
        if (show) {
            Column(Modifier.widthIn(240.dp)) {
                listOf(
                    "fit" to R.string.pref_fill_fit,
                    "fill" to R.string.pref_fill_fill,
                ).forEach { (v, labelRes) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(stringResource(labelRes),
                            style = MaterialTheme.typography.bodyMedium) },
                        leadingContent = { RadioDot(mode == v) },
                        modifier = Modifier.clickable(onClick = {
                            mode = v
                            AppSettings.setAaFillMode(context, v)
                            show = false
                            notifyVideoChanged(context)
                        }),
                    )
                }
            }
        }
    }
}

/** Car profiles: load / delete / save, migrated from the legacy settings screen. */
@Composable
private fun CarProfilesRow() {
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
private fun applyUiOrientation(activity: android.app.Activity, value: String) {
    activity.requestedOrientation = when (value) {
        "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
