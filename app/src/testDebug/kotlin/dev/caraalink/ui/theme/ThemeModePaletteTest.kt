package dev.caraalink.ui.theme

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The theme mode must decide the dashboard palette, not just the Material
 * colour scheme: screens paint their backgrounds/cards from [Dash], so a mode
 * change has to swap the palette while the UI is composed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeModePaletteTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun lightModeInstallsIvoryPalette() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.LIGHT)
        assertEquals(SavannaIvory.background, renderedBackground())
    }

    @Test
    fun darkModeInstallsNightPalette() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.DARK)
        assertEquals(GoogleMapsNight.background, renderedBackground())
    }

    @Test
    fun systemModeFollowsSystemNightSetting() {
        // Robolectric's default configuration is day, so SYSTEM resolves to light.
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.SYSTEM)
        assertEquals(SavannaIvory.background, renderedBackground())
    }

    @Test
    @Config(qualifiers = "+night")
    fun systemModeFollowsNightConfiguration() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.SYSTEM)
        assertEquals(GoogleMapsNight.background, renderedBackground())
    }

    @Test
    fun switchingModeWhileComposedRepaintsWithoutRestart() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.LIGHT)
        var background: Color? = null
        composeRule.setContent {
            AaBridgeTheme { background = Dash.background }
        }
        assertEquals(SavannaIvory.background, background)

        composeRule.runOnIdle { AppSettings.setThemeMode(context, AppSettings.ThemeMode.DARK) }
        composeRule.waitForIdle()

        assertEquals(GoogleMapsNight.background, background)
    }

    /**
     * The activity declares `uiMode` in `configChanges`, so a system day/night
     * flip calls `onConfigurationChanged` instead of recreating it. The theme
     * reads `LocalConfiguration`, which Compose updates on that callback: this
     * drives the configuration change the same way and expects a repaint.
     */
    @Test
    fun systemModeRepaintsWhenSystemTurnsToNight() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.SYSTEM)
        val dayConfig = Configuration(context.resources.configuration)
        val nightConfig = Configuration(dayConfig).apply {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or Configuration.UI_MODE_NIGHT_YES
        }
        val configuration = mutableStateOf(dayConfig)
        var background: Color? = null
        composeRule.setContent {
            CompositionLocalProvider(LocalConfiguration provides configuration.value) {
                AaBridgeTheme { background = Dash.background }
            }
        }
        assertEquals(SavannaIvory.background, background)

        composeRule.runOnIdle { configuration.value = nightConfig }
        composeRule.waitForIdle()

        assertEquals(GoogleMapsNight.background, background)
    }

    /** Composes the theme and returns the palette background screens would paint. */
    private fun renderedBackground(): Color? {
        var background: Color? = null
        composeRule.setContent {
            AaBridgeTheme { background = Dash.background }
        }
        composeRule.waitForIdle()
        return background
    }
}
