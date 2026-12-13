package dev.caraalink

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Characterization of the pre-refactor back behaviour: Help/About/
 * DeveloperTools reachable from Settings return there (keeping the
 * flag); everything else -- Changelog included -- goes Home and
 * clears it.
 */
class BackDestinationTest {

    @Test
    fun settingsSubPagesReturnToSettingsWhenFromSettings() {
        for (screen in listOf(Screen.HELP, Screen.ABOUT, Screen.DEV_TOOLS)) {
            assertEquals(
                "fromSettings=true, screen=$screen",
                Screen.SETTINGS to true,
                backDestination(fromSettings = true, screen = screen),
            )
        }
    }

    @Test
    fun settingsSubPagesGoHomeWhenNotFromSettings() {
        for (screen in listOf(Screen.HELP, Screen.ABOUT, Screen.DEV_TOOLS)) {
            assertEquals(
                "fromSettings=false, screen=$screen",
                Screen.HOME to false,
                backDestination(fromSettings = false, screen = screen),
            )
        }
    }

    @Test
    fun changelogAlwaysGoesHomeAndClearsTheFlag() {
        // Reached from About (which sets fromSettings), but was never a
        // Settings sub-page in the old when: Back lands on Home.
        assertEquals(Screen.HOME to false, backDestination(fromSettings = true, screen = Screen.CHANGELOG))
        assertEquals(Screen.HOME to false, backDestination(fromSettings = false, screen = Screen.CHANGELOG))
    }

    @Test
    fun topLevelScreensGoHome() {
        for (screen in listOf(Screen.SETUP, Screen.HOME, Screen.SETTINGS)) {
            assertEquals(
                "fromSettings=true, screen=$screen",
                Screen.HOME to false,
                backDestination(fromSettings = true, screen = screen),
            )
            assertEquals(
                "fromSettings=false, screen=$screen",
                Screen.HOME to false,
                backDestination(fromSettings = false, screen = screen),
            )
        }
    }
}
