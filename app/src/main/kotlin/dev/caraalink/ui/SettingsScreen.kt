package dev.caraalink.ui

import android.app.Activity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.update.UpdateChecker

@Composable
fun SettingsScreen(
    activity: Activity,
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
            SectionHeader(stringResource(R.string.settings_section_appearance))
            ThemeModeRow()
            SectionHeader(stringResource(R.string.settings_section_connection))
            WirelessCarRow()
            ConnectionModeRow()
            AutoStartRow()
            AudioRouteRow()
            MicGainRow()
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
                if (BuildConfig.DEBUG) {
                    SettingsRow(
                        painterResource(R.drawable.ic_tune),
                        stringResource(R.string.pref_developer_tools_title),
                    ) {
                        onNavigateDestination(SettingsDestination.DEV_TOOLS)
                    }
                }
                CarProfilesRow(onProfileLoaded = { prefsEpoch++ })
            }
            Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
        }
    }
}
