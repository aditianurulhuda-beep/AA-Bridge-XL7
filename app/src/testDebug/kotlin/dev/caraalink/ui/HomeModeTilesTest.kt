package dev.caraalink.ui

import android.content.ComponentName
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Home: connection mode is passive information; connectivity tiles stay clickable controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeModeTilesTest : ComposeFlowTest() {

    private fun seed() {
        val app = RuntimeEnvironment.getApplication()
        FlowTestSeed.apply(app, fakeEnv, setupComplete = true, carConnectedOnce = true)
        AppSettings.setConnectionModeOverride(app, AppSettings.ConnectionMode.WIRELESS)
        AppSettings.setWirelessCar(app, null)
    }

    private fun setContent() {
        setThemedContent {
            HomeScreen(onOpenSettings = {}, onPermissionsRevoked = {})
        }
    }

    @Test
    fun `connection mode status is text with no click action`() {
        seed()
        setContent()

        // The status row is present (tag survives locale changes) but carries
        // no click semantics -- it is information, not a button.
        composeRule.onNodeWithTag(UiTags.HOME_MODE_STATUS)
            .assertExists()
            .assert(hasNoClickAction())
    }

    @Test
    fun `connectivity tiles render above the connection mode status`() {
        seed()
        setContent()
        composeRule.waitForIdle()

        // Unclipped bounds: the controls column may be measured within a
        // scrolling parent, and clipped bounds could make this vacuous.
        val tilesBottom = composeRule.onNodeWithTag(UiTags.HOME_TILES_ROW)
            .getUnclippedBoundsInRoot().bottom
        val statusTop = composeRule.onNodeWithTag(UiTags.HOME_MODE_STATUS)
            .getUnclippedBoundsInRoot().top

        // The 4-button toggle row comes first on Home; the passive connection
        // mode status sits below the whole row, never above or beside it.
        assertTrue(
            "connection mode status must sit below the tiles row " +
                "(status top=$statusTop, row bottom=$tilesBottom)",
            statusTop >= tilesBottom,
        )
    }

    @Test
    fun `connectivity tile click opens the AA server settings`() {
        seed()
        // Make Gearhead's settings activity resolvable so openSettings()
        // actually starts it (effect assertion, not just no-crash).
        Shadows.shadowOf(RuntimeEnvironment.getApplication().packageManager)
            .addActivityIfNotPresent(
                ComponentName(
                    "com.google.android.projection.gearhead",
                    "com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity",
                ),
            )
        setContent()

        // Target the clickable circle itself, not its text label sibling.
        composeRule.onNodeWithTag(UiTags.HOME_TILE_AA_SERVER)
            .assert(hasClickAction())
            .performClick()

        val started = Shadows.shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(
            "com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity",
            started?.component?.className,
        )
    }
}
