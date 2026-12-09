package dev.caraalink.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** EN/ID buttons must persist the choice and tell the host so strings can swap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguageSwitchTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `language buttons persist the choice and notify the host`() {
        val appContext = RuntimeEnvironment.getApplication()
        val changed = mutableListOf<String>()

        composeRule.setContent {
            AaBridgeTheme {
                SettingsScreen(onBack = {}, onHelp = {}, onAbout = {}, onLanguageChange = { changed += it })
            }
        }

        composeRule.onNodeWithText("ID").performClick()
        composeRule.onNodeWithText("EN").performClick()
        assertEquals(listOf("id", "en"), changed)
        assertEquals("en", AppSettings.appLanguage(appContext))
    }

    @Test
    fun `localized context carries the modern id tag, not legacy in`() {
        val localized = AppSettings.contextWithLanguage(RuntimeEnvironment.getApplication(), "id")
        assertTrue(localized.resources.configuration.locales.toLanguageTags().contains("id"))
    }
}
