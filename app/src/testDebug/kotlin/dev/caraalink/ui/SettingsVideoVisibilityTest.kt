package dev.caraalink.ui

import android.app.Activity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Settings > Video: Auto resolution hides the custom inputs (width, height,
 * frame rate, bitrate), and auto-detect DPI hides the manual DPI input.
 * Switching back to Custom / turning auto-detect off shows them again with
 * their stored values intact, and the mode/toggle changes are persisted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsVideoVisibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent() {
        composeRule.setContent {
            AaBridgeTheme {
                SettingsScreen(
                    activity = Robolectric.buildActivity(Activity::class.java).create().get(),
                    onBack = {}, onNavigateDestination = {}, onLanguageChange = {}
                )
            }
        }
    }

    /** Seeds the mode/toggle plus non-default values that must survive hiding. */
    private fun seed(resolutionMode: AppSettings.ResolutionMode, dpiAuto: Boolean) {
        val appContext = RuntimeEnvironment.getApplication()
        AppSettings.setResolutionMode(appContext, resolutionMode)
        AppSettings.setVideoDpiAuto(appContext, dpiAuto)
        AppSettings.setCustomResolution(appContext, 1920, 720)
        AppSettings.setFrameRate(appContext, 60)
        AppSettings.setVideoBitrateKbps(appContext, 8000)
        AppSettings.setManualVideoDpi(appContext, 213)
    }

    private fun assertCustomInputsShown() {
        composeRule.onNodeWithText("Custom width (px)").assertExists()
        composeRule.onNodeWithText("1920").assertExists()
        composeRule.onNodeWithText("Custom height (px)").assertExists()
        composeRule.onNodeWithText("720").assertExists()
        composeRule.onNodeWithText("Target frame rate").assertExists()
        composeRule.onNodeWithText("60").assertExists()
        composeRule.onNodeWithText("Video bitrate (kbps)").assertExists()
        composeRule.onNodeWithText("8000").assertExists()
    }

    private fun assertCustomInputsHidden() {
        composeRule.onNodeWithText("Custom width (px)").assertDoesNotExist()
        composeRule.onNodeWithText("Custom height (px)").assertDoesNotExist()
        composeRule.onNodeWithText("Target frame rate").assertDoesNotExist()
        composeRule.onNodeWithText("Video bitrate (kbps)").assertDoesNotExist()
    }

    @Test
    fun `auto resolution and auto dpi hide the manual inputs`() {
        seed(resolutionMode = AppSettings.ResolutionMode.AUTO, dpiAuto = true)
        setContent()

        composeRule.onNodeWithText("Resolution").assertExists()
        composeRule.onNodeWithText("Auto-detect DPI").assertExists()
        assertCustomInputsHidden()
        composeRule.onNodeWithText("Manual DPI").assertDoesNotExist()
    }

    @Test
    fun `custom resolution and manual dpi show the manual inputs with stored values`() {
        seed(resolutionMode = AppSettings.ResolutionMode.CUSTOM, dpiAuto = false)
        setContent()

        assertCustomInputsShown()
        composeRule.onNodeWithText("Manual DPI").assertExists()
        composeRule.onNodeWithText("213").assertExists()
    }

    @Test
    fun `switching mode and dpi toggle persist, preserve values, and work both ways`() {
        val appContext = RuntimeEnvironment.getApplication()
        seed(resolutionMode = AppSettings.ResolutionMode.AUTO, dpiAuto = true)
        setContent()
        assertCustomInputsHidden()

        // Auto -> Custom: inputs reappear with the values seeded above, and
        // the new mode is persisted (not just mirrored in UI state).
        composeRule.onNodeWithText("Resolution").performScrollTo()
        composeRule.onNodeWithText("Resolution").performClick()
        composeRule.onNodeWithText("Custom").performScrollTo()
        composeRule.onNodeWithText("Custom").performClick()
        assertCustomInputsShown()
        assertEquals(AppSettings.ResolutionMode.CUSTOM, AppSettings.resolutionMode(appContext))
        composeRule.onNodeWithText("Manual DPI").assertDoesNotExist()

        // Auto-detect DPI off -> Manual DPI appears (stored value), persisted.
        composeRule.onNodeWithText("Auto-detect DPI").performScrollTo()
        composeRule.onNode(hasAnyAncestor(hasText("Auto-detect DPI")) and isToggleable())
            .performClick()
        composeRule.onNodeWithText("Manual DPI").assertExists()
        composeRule.onNodeWithText("213").assertExists()
        assertFalse(AppSettings.videoDpiAuto(appContext))

        // Auto-detect DPI back on -> Manual DPI hidden again, persisted.
        composeRule.onNode(hasAnyAncestor(hasText("Auto-detect DPI")) and isToggleable())
            .performClick()
        composeRule.onNodeWithText("Manual DPI").assertDoesNotExist()
        assertTrue(AppSettings.videoDpiAuto(appContext))

        // Custom -> Auto: inputs hidden again, persisted, values untouched.
        composeRule.onNodeWithText("Resolution").performScrollTo()
        composeRule.onNodeWithText("Resolution").performClick()
        composeRule.onNodeWithText("Auto").performScrollTo()
        composeRule.onNodeWithText("Auto").performClick()
        assertCustomInputsHidden()
        assertEquals(AppSettings.ResolutionMode.AUTO, AppSettings.resolutionMode(appContext))
        assertEquals(1920 to 720, AppSettings.customResolution(appContext))
        assertEquals(60, AppSettings.frameRate(appContext))
        assertEquals(8000, AppSettings.videoBitrateKbps(appContext))
        assertEquals(213, AppSettings.manualVideoDpi(appContext))
    }
}
