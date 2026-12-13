package dev.caraalink.ui

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What's New popup: both buttons fire exactly their callback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WhatsNewDialogTest : ComposeFlowTest() {

    @Test
    fun `ok button marks seen and dismisses`() {
        val events = mutableListOf<String>()
        setThemedContent {
            WhatsNewDialog(
                notes = "Release notes body",
                onSeen = { events += "seen" },
                onViewAll = { events += "all" },
            )
        }

        composeRule.onNodeWithText("Release notes body").assertExists()
        composeRule.onNodeWithText("OK").performClick()
        assertEquals(listOf("seen"), events)
    }

    @Test
    fun `view all button fires its own callback`() {
        val events = mutableListOf<String>()
        setThemedContent {
            WhatsNewDialog(
                notes = "Release notes body",
                onSeen = { events += "seen" },
                onViewAll = { events += "all" },
            )
        }

        composeRule.onNodeWithText("View all").performClick()
        assertEquals(listOf("all"), events)
    }
}
