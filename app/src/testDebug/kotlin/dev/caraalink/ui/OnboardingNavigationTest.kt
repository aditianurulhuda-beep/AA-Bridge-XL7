package dev.caraalink.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.caraalink.MainActivity
import dev.caraalink.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * End-to-end user flow on the JVM (Robolectric): a fresh install lands on Setup,
 * the developer-mode step is confirmed, the detected server and the first car
 * connection finish onboarding, and the user can navigate Home -> Settings ->
 * Help and back.
 *
 * The outside world is faked through [LinkEnvironment], so no socket is opened on
 * port 5277 and no real head unit is involved. Assertions use [UiTags] instead of
 * English strings so the ID build stays testable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingNavigationTest {

    private val app = RuntimeEnvironment.getApplication()
    private val env = FakeLinkEnvironment(running = false)

    init {
        FlowTestSeed.apply(app, env, setupComplete = false, carConnectedOnce = false)
    }

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @After
    fun clearOverride() {
        LinkEnvironmentTestOverride.current = null
    }

    @Test
    fun `fresh install walks setup to home and into settings`() {
        rule.onNodeWithTag(UiTags.SETUP_SCREEN).assertExists()

        // Step 2 (developer mode): permissions are granted, so this card is active.
        rule.onNodeWithTag(UiTags.SETUP_DEV_DONE).performScrollTo().performClick()

        // Step 3: the server appears (fake), so setup moves to the car step.
        env.running = true
        rule.mainClock.advanceTimeBy(SETUP_POLL_MS + 500)
        rule.waitForIdle()
        assertTrue("developer mode must be remembered", AppSettings.devModeConfirmed(app))

        // Step 4: the car connects once (normally written by CarSession).
        AppSettings.setCarConnectedOnce(app)
        rule.mainClock.advanceTimeBy(SETUP_POLL_MS + 500)
        rule.waitForIdle()

        rule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        assertTrue("setup must be persisted once the car step completes", AppSettings.setupComplete(app))

        rule.onNodeWithTag(UiTags.HOME_SETTINGS).performClick()
        rule.onNodeWithTag(UiTags.SETTINGS_SCREEN).assertIsDisplayed()

        rule.onNodeWithTag(UiTags.SETTINGS_HELP).performScrollTo().performClick()
        rule.onNodeWithTag(UiTags.HELP_SCREEN).assertIsDisplayed()

        // Back from Help opened via Settings returns to Settings, not Home.
        rule.onNodeWithTag(UiTags.BACK).performClick()
        rule.onNodeWithTag(UiTags.SETTINGS_SCREEN).assertIsDisplayed()
    }

    private companion object {
        const val SETUP_POLL_MS = 2_000L
    }
}
