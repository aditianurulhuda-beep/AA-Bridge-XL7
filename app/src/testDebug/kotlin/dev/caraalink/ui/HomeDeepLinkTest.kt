package dev.caraalink.ui

import android.os.SystemClock
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.ui.theme.AaBridgeTheme
import dev.caraalink.wireless.RememberedCar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
 * The CONNECT deep-link (QS fallback / retry notification) arriving at Home:
 * with prerequisites missing it arms the guided flow (which opens the first
 * missing step's settings) and is consumed exactly once, after validation;
 * while a search is already running it is dropped without starting anything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeDeepLinkTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val env = FakeLinkEnvironment(running = true)

    @Before
    fun seedEnv() {
        FlowTestSeed.apply(app, env, setupComplete = true, carConnectedOnce = true)
    }

    @After
    fun clearOverride() {
        LinkEnvironmentTestOverride.current = null
    }

    @Test
    fun missingPrereqsArmGuidedFlowAndConsumeOnce() {
        // No Wi-Fi/hotspot in Robolectric: detector says NONE, so the fresh
        // validation cannot connect; the flow must open the network step.
        var consumed = 0
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(
                    onOpenSettings = {},
                    connectRequested = true,
                    connectRequestedAtMs = SystemClock.elapsedRealtime(),
                    onConnectConsumed = { consumed++ },
                )
            }
        }

        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.waitForIdle()
        assertEquals(1, consumed)
        val actions = drainStartedActions()
        assertTrue(
            "guided flow should open the network settings step, got $actions",
            actions.any { it in NETWORK_SETTINGS_ACTIONS },
        )
    }

    /**
     * Regression pin for the consume-after-validation fix: with a genuinely
     * suspending server check, consuming first would cancel this effect at
     * the suspension point and the flow would never arm.
     */
    @Test
    fun delayedServerCheckStillArmsTheFlow() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowEnv = FakeLinkEnvironment(running = true, serverGate = gate)
        LinkEnvironmentTestOverride.current = slowEnv
        var consumed = 0
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(
                    onOpenSettings = {},
                    connectRequested = true,
                    connectRequestedAtMs = SystemClock.elapsedRealtime(),
                    onConnectConsumed = { consumed++ },
                )
            }
        }

        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.waitForIdle()
        // Validation is still suspended at the gate: nothing consumed yet.
        // (Consume-first code would already have flipped the effect key and
        // cancelled this coroutine — the command would be lost here.)
        assertEquals(0, consumed)

        gate.complete(Unit)
        composeRule.waitForIdle()

        assertEquals(1, consumed)
        val actions = drainStartedActions()
        assertTrue(actions.any { it in NETWORK_SETTINGS_ACTIONS })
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

    @Test
    fun searchingStateDropsTheCommandWithoutStartingAnything() {
        env.emit(
            ConnectionSnapshot(
                wireless = WirelessPhase.SEARCHING,
                target = RememberedCar("Suzuki XL7", "02:00:00:00:00:01"),
            ),
        )
        var consumed = 0
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(
                    onOpenSettings = {},
                    connectRequested = true,
                    connectRequestedAtMs = SystemClock.elapsedRealtime(),
                    onConnectConsumed = { consumed++ },
                )
            }
        }

        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.waitForIdle()
        assertEquals(1, consumed)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun noRequestIsANoOp() {
        var consumed = 0
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(
                    onOpenSettings = {},
                    connectRequested = false,
                    onConnectConsumed = { consumed++ },
                )
            }
        }

        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.waitForIdle()
        assertEquals(0, consumed)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    private companion object {
        val NETWORK_SETTINGS_ACTIONS = setOf(
            android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY,
            "android.settings.TETHER_SETTINGS",
        )
        const val MAX_DRAIN = 8
    }
}
