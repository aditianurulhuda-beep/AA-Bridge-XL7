package dev.caraalink.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Home: connection mode is passive information; connectivity tiles stay clickable controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeModeTilesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun seed() {
        val app = RuntimeEnvironment.getApplication()
        AppSettings.setConnectionModeOverride(app, AppSettings.ConnectionMode.WIRELESS)
        AppSettings.setWirelessCar(app, null)
        AppSettings.setChangelogLastSeenVersion(app, dev.aditixl7.BuildConfig.VERSION_NAME)
    }

    private fun setContent() {
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(onOpenSettings = {}, onPermissionsRevoked = {})
            }
        }
    }

    @Test
    fun `connection mode status is text with no click action`() {
        seed()
        setContent()

        // The status row is present (tag survives locale changes) but carries
        // no click semantics -- it is information, not a button.
        composeRule.onNodeWithTag(UiTags.HOME_MODE_STATUS).assertExists()
        composeRule.onNode(hasText("Connection mode: Not connected") and hasClickAction())
            .assertDoesNotExist()
    }

    @Test
    fun `connectivity tile click target is clickable and responds to taps`() {
        seed()
        setContent()

        // Target the clickable circle itself, not its text label sibling.
        composeRule.onNodeWithTag(UiTags.HOME_TILE_AA_SERVER)
            .assert(hasClickAction())
            .performClick()
    }
}
