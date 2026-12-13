package dev.caraalink.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Debug mock mode fakes only the head-unit link. Everything upstream of the
 * link — LAN detection behind the mode status, prerequisite gating and the
 * guided flow — must behave exactly as without mock mode. In Robolectric
 * there is no Wi-Fi/hotspot (detector says NONE) and no Bluetooth adapter,
 * so with the AA server running the prerequisites are genuinely missing:
 * mock mode must not paper over that. The positive seam (SEARCHING ->
 * CONNECTING -> CONNECTED timers/transitions starting from a ring tap) is
 * pinned at the pure layer in AppStateTest (`nextMockSessionState`) because
 * Robolectric has no Bluetooth/Wi-Fi-detector seam to satisfy the real
 * prerequisites deterministically to drive that tap here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeMockModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val env = FakeLinkEnvironment(running = true)

    @Before
    fun seedEnv() {
        FlowTestSeed.apply(app, env, setupComplete = true, carConnectedOnce = true)
        AppSettings.setMockMode(app, true)
        AppSettings.setConnectionModeOverride(app, AppSettings.ConnectionMode.WIRELESS)
    }

    @After
    fun clearState() {
        AppSettings.setMockMode(app, false)
        MockLinkSessionHolder.state = null
        MockLinkSessionHolder.sawServerRunning = false
        LinkEnvironmentTestOverride.current = null
    }

    @Test
    fun modeStatusShowsTheRealDetectionNotAFakedHotspot() {
        setHome()

        // Real detection in Robolectric is NONE; mock mode used to force
        // HOTSPOT here. The status must keep telling the truth.
        composeRule.onNodeWithTag(UiTags.HOME_MODE_STATUS).assertExists()
        composeRule.onNode(hasText("Connection mode: Not connected")).assertExists()
    }

    @Test
    fun ringTapWithMissingPrereqsArmsTheGuidedFlowInsteadOfMockSearching() {
        setHome()

        composeRule.onNodeWithTag(UiTags.HOME_RING).performClick()
        composeRule.waitForIdle()

        // The guided prerequisite flow ran for real: it opened the network
        // step's settings, and no mock search was started.
        val actions = drainStartedActions()
        assertTrue(
            "guided flow should open the network settings step, got $actions",
            actions.any { it in NETWORK_SETTINGS_ACTIONS },
        )
        composeRule.onNodeWithText(app.getString(R.string.home_searching_body)).assertDoesNotExist()
    }

    @Test
    fun serverHintStaysRealUnderMockWhenServerIsOff() {
        // The AA server is not faked: with it off, Home must still show the
        // real turn-on-server hint even though mock mode is on.
        env.running = false
        setHome()

        composeRule.onNodeWithText(app.getString(R.string.hint_turn_on_aa_server)).assertExists()
    }

    private fun setHome() {
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(onOpenSettings = {}, onPermissionsRevoked = {})
            }
        }
        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.waitForIdle()
    }

    private fun drainStartedActions(): List<String?> {
        val shadow = Shadows.shadowOf(app)
        val actions = mutableListOf<String?>()
        repeat(MAX_DRAIN) {
            val next = shadow.nextStartedActivity ?: return actions
            actions += next.action
        }
        return actions
    }

    private companion object {
        val NETWORK_SETTINGS_ACTIONS = setOf(
            android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY,
            "android.settings.TETHER_SETTINGS",
        )
        const val MAX_DRAIN = 8
    }
}
