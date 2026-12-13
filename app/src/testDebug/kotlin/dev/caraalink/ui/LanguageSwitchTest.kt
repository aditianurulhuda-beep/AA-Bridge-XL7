package dev.caraalink.ui

import android.app.Activity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
                SettingsScreen(
                    activity = Robolectric.buildActivity(Activity::class.java).create().get(),
                    onBack = {}, onNavigateDestination = {}, onLanguageChange = { changed += it }
                )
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

    @Test
    fun `localized context carries the en tag`() {
        val localized = AppSettings.contextWithLanguage(RuntimeEnvironment.getApplication(), "en")
        assertTrue(localized.resources.configuration.locales.toLanguageTags().contains("en"))
    }

    /**
     * Regression test for the v1.4.1 language-switch bug.
     *
     * Switching the app language must produce a *different* localized Context for each language.
     * MainActivity feeds that Context to Compose via LocalContext; the
     * remember(languageState.value) fix ensures a language change rebuilds it (the buggy
     * remember(languageState) keyed on the stable MutableState reference and never rebuilt it,
     * leaving the UI pinned on the original language).
     */
    @Test
    fun `localized contexts for id and en differ`() {
        val appContext = RuntimeEnvironment.getApplication()
        val idContext = AppSettings.contextWithLanguage(appContext, "id")
        val enContext = AppSettings.contextWithLanguage(appContext, "en")

        val idTags = idContext.resources.configuration.locales.toLanguageTags()
        val enTags = enContext.resources.configuration.locales.toLanguageTags()

        assertTrue("id context should carry the id locale", idTags.contains("id"))
        assertTrue("en context should carry the en locale", enTags.contains("en"))
        assertNotEquals("id and en localized contexts must differ", idTags, enTags)
    }
}
