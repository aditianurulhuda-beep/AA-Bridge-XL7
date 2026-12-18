package dev.caraalink.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.AppSettings.ThemeMode
import dev.caraalink.ui.theme.Dash

/** Toggle app language between Indonesian and English. */
@Composable
internal fun LanguageRow(onLanguageChange: (String) -> Unit) {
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
                            containerColor = if (isEnglish) Dash.teal.copy(alpha = 0.15f) else Color.Transparent,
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
                            containerColor = if (!isEnglish) Dash.teal.copy(alpha = 0.15f) else Color.Transparent,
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

/** Theme mode: System / Light / Dark. */
@Composable
internal fun ThemeModeRow() {
    val context = LocalContext.current
    var mode by rememberPrefState { AppSettings.themeMode(context) }
    EnumSettingRow(
        titleRes = R.string.settings_theme_mode,
        value = mode,
        options = listOf(
            EnumOption(ThemeMode.SYSTEM, R.string.settings_theme_mode_system),
            EnumOption(ThemeMode.LIGHT, R.string.settings_theme_mode_light),
            EnumOption(ThemeMode.DARK, R.string.settings_theme_mode_dark),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    ThemeMode.SYSTEM -> R.string.settings_theme_mode_system_desc
                    ThemeMode.LIGHT -> R.string.settings_theme_mode_light_desc
                    ThemeMode.DARK -> R.string.settings_theme_mode_dark_desc
                },
            )
        },
        onSelect = { v ->
            mode = v
            AppSettings.setThemeMode(context, v)
        },
    )
}

/** Debug-only mock mode toggle. */
@Composable
internal fun MockModeRow() {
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
