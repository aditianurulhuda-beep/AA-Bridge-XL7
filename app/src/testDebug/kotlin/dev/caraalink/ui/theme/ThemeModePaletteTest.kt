package dev.caraalink.ui.theme

import androidx.compose.ui.graphics.Color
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
        assertEquals(SavannaIvory.Background, renderedBackground())
    }

    @Test
    fun darkModeInstallsNightPalette() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.DARK)
        assertEquals(GoogleMapsNight.Background, renderedBackground())
    }

    @Test
    fun systemModeFollowsSystemNightSetting() {
        // Robolectric's default configuration is day, so SYSTEM resolves to light.
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.SYSTEM)
        assertEquals(SavannaIvory.Background, renderedBackground())
    }

    @Test
    fun switchingModeWhileComposedRepaintsWithoutRestart() {
        AppSettings.setThemeMode(context, AppSettings.ThemeMode.LIGHT)
        var background: Color? = null
        composeRule.setContent {
            AaBridgeTheme { background = Dash.Background }
        }
        assertEquals(SavannaIvory.Background, background)

        composeRule.runOnIdle { AppSettings.setThemeMode(context, AppSettings.ThemeMode.DARK) }
        composeRule.waitForIdle()

        assertEquals(GoogleMapsNight.Background, background)
    }

    /** Composes the theme and returns the palette background screens would paint. */
    private fun renderedBackground(): Color? {
        var background: Color? = null
        composeRule.setContent {
            AaBridgeTheme { background = Dash.Background }
        }
        composeRule.waitForIdle()
        return background
    }
}
