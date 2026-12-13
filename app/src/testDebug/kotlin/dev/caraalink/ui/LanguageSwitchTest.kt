package dev.caraalink.ui

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** EN/ID buttons must persist the choice and tell the host so strings can swap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguageSwitchTest : ComposeFlowTest() {

    @Test
    fun `language buttons persist the choice and notify the host`() {
        val appContext = RuntimeEnvironment.getApplication()
        val changed = mutableListOf<String>()

        setThemedContent {
            SettingsScreen(
                activity = fakeActivity(),
                onBack = {}, onNavigateDestination = {}, onLanguageChange = { changed += it }
            )
        }

        composeRule.onNodeWithText("ID").performClick()
        composeRule.onNodeWithText("EN").performClick()
        assertEquals(listOf("id", "en"), changed)
        assertEquals("en", AppSettings.appLanguage(appContext))
    }

    /**
     * Regression test for the v1.4.1 language-switch bug: switching the app
     * language must produce a *different* localized Context per language
     * (MainActivity feeds it to Compose via LocalContext), with the exact
     * modern BCP-47 tags -- "id", never the legacy "in".
     */
    @Test
    fun `localized contexts carry exact modern tags and differ`() {
        val appContext = RuntimeEnvironment.getApplication()
        val idTags = AppSettings.contextWithLanguage(appContext, "id")
            .resources.configuration.locales.toLanguageTags()
        val enTags = AppSettings.contextWithLanguage(appContext, "en")
            .resources.configuration.locales.toLanguageTags()

        assertEquals("id", idTags)
        assertEquals("en", enTags)
        assertNotEquals("id and en localized contexts must differ", idTags, enTags)
    }
}
