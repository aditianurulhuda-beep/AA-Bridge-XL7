package dev.caraalink.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
        AppSettings.setConnectionModeOverride(app, "wireless")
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
    fun `connection mode status is text, not a toggle or button`() {
        seed()
        setContent()

        composeRule.onNodeWithText("Connection mode: Not connected").assertExists()
        composeRule.onNode(hasText("Connection mode: Not connected") and isToggleable()).assertDoesNotExist()
    }

    @Test
    fun `connectivity tiles still respond to taps`() {
        seed()
        setContent()

        // The AA Server tile is a real control; tapping must not crash.
        composeRule.onNodeWithText("AA Server").performClick()
        composeRule.onNodeWithText("AA Server").assertExists()
    }
}
