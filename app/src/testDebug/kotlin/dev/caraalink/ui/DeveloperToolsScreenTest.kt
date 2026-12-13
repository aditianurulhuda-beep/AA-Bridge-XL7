package dev.caraalink.ui

import android.app.Activity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.caraalink.diagnostics.ConnectionHistory
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.TransportKind
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeveloperToolsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun resetMetrics() {
        app.getSharedPreferences("connection_metrics", android.content.Context.MODE_PRIVATE)
            .edit().clear().apply()
        ConnectionHistory.clear(app)
    }

    @Test
    fun developerToolsScreenShowsActionsAndMetrics() {
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.HOTSPOT, viaStandby = true)
        ConnectionMetrics.recordStreaming(app)

        composeRule.setContent {
            AaBridgeTheme {
                DeveloperToolsScreen(onBack = {})
            }
        }

        composeRule.onNodeWithTag(UiTags.DEV_TOOLS_SCREEN).assertExists()
        composeRule.onNodeWithText("Export latest log").assertExists()
        composeRule.onNodeWithText("Clear logs").assertExists()
        composeRule.onNodeWithText("Car Preview").performScrollTo().assertExists()
        composeRule.onNodeWithText("Connection diagnostics").performScrollTo().assertExists()
        composeRule.onNodeWithText("Connection history").performScrollTo().assertExists()
        composeRule.onNodeWithText("hotspot: 1 attempts, 100% first-try, avg 0 s to stream, avg 0.0 taps")
            .performScrollTo()
            .assertExists()
        composeRule.onNodeWithText("Standby auto-connects: 1").performScrollTo().assertExists()
    }

    @Test
    fun actionsStartTheirActivitiesAndHistoryDialogOpens() {
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        DiagnosticLogger(app, "app").log("seed line for export")

        composeRule.setContent {
            AaBridgeTheme {
                DeveloperToolsScreen(onBack = {})
            }
        }

        // Export: latest log exists. Under Robolectric the FileProvider root
        // for external-files does not resolve, so the chooser may be
        // replaced by the failure toast — either way the click must not
        // crash and later actions must still work.
        composeRule.onNodeWithText("Export latest log").performClick()
        composeRule.waitForIdle()
        // Drain whatever the export produced (chooser on device, nothing
        // under Robolectric's FileProvider roots) so later assertions see
        // only their own intents.
        repeat(MAX_DRAINED_INTENTS) {
            shadowApp.nextStartedActivity ?: return@repeat
        }

        // Car Preview opens the preview activity in a new task.
        composeRule.onNodeWithText("Car Preview").performScrollTo().performClick()
        assertEquals(
            "dev.caraalink.aa.AaPreviewActivity",
            shadowApp.nextStartedActivity?.component?.className,
        )

        // Connection diagnostics opens its activity.
        composeRule.onNodeWithText("Connection diagnostics").performScrollTo().performClick()
        assertEquals(
            "dev.caraalink.diagnostics.ConnectionDiagnosticsActivity",
            shadowApp.nextStartedActivity?.component?.className,
        )

        // History dialog shows the empty state and dismisses.
        composeRule.onNodeWithText("Connection history").performScrollTo().performClick()
        composeRule.onNodeWithText("No history yet.").assertExists()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("No history yet.").assertDoesNotExist()
    }

    @Test
    fun settingsDeveloperToolsRowInvokesCallback() {
        val destinations = mutableListOf<SettingsDestination>()
        composeRule.setContent {
            AaBridgeTheme {
                SettingsScreen(
                    activity = Robolectric.buildActivity(Activity::class.java).create().get(),
                    onBack = {},
                    onNavigateDestination = { destinations += it },
                    onLanguageChange = {},
                )
            }
        }

        composeRule.onNodeWithText("Developer tools").performScrollTo().performClick()

        assertEquals(listOf(SettingsDestination.DEV_TOOLS), destinations)
    }

    private companion object {
        const val MAX_DRAINED_INTENTS = 8
    }
}
