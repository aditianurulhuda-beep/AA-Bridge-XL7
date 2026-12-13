package dev.caraalink.ui

import androidx.compose.ui.test.onNodeWithTag
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Smoke test lapisan B: memuat setiap layar Compose (SETUP, HOME, SETTINGS, HELP, ABOUT,
 * CHANGELOG) di dalam [dev.caraalink.ui.theme.AaBridgeTheme] dan memastikan tidak ada crash saat komposisi.
 *
 * Dijalankan di JVM via Robolectric — tidak butuh emulator/perangkat.
 *
 * Catatan penting:
 *  - HomeScreen dan SetupScreen punya polling `while(true)` (lewat `rememberPolling`).
 *    Tes ini TIDAK BOLEH memanggil `advanceTimeBy()` / `advanceUntilIdle()` agar loop virtual-time
 *    tidak berjalan tak terhingga. Cukup `setContent` + assert node yang sudah ada.
 *  - [ComposeFlowTest] men-seed `FakeLinkEnvironment`, jadi tidak ada probing port 5277
 *    asli: hasil tes tidak bergantung pada port yang sedang bebas/terpakai.
 *  - Assertion memakai `UiTags` (bukan string Inggris) supaya locale ID/EN sama-sama lolos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmokeUITest : ComposeFlowTest() {

    @Test
    fun setupScreenRendersWithoutCrashing() {
        setThemedContent {
            SetupScreen(onDone = {}, activity = fakeActivity())
        }
        composeRule.onNodeWithTag(UiTags.SETUP_SCREEN).assertExists()
    }

    @Test
    fun homeScreenRendersWithoutCrashing() {
        setThemedContent {
            HomeScreen(onOpenSettings = {})
        }
        composeRule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        composeRule.onNodeWithTag(UiTags.HOME_RING).assertExists()
        composeRule.onNodeWithTag(UiTags.HOME_TILE_AA_SERVER).assertExists()
    }

    @Test
    fun settingsScreenRendersWithoutCrashing() {
        setThemedContent {
            SettingsScreen(
                activity = fakeActivity(),
                onBack = {}, onNavigateDestination = {}, onLanguageChange = {}
            )
        }
        composeRule.onNodeWithTag(UiTags.SETTINGS_SCREEN).assertExists()
        composeRule.onNodeWithTag(UiTags.BACK).assertExists()
    }

    @Test
    fun helpScreenRendersWithoutCrashing() {
        setThemedContent {
            HelpScreen(onBack = {}, onRunSetup = {})
        }
        composeRule.onNodeWithTag(UiTags.HELP_SCREEN).assertExists()
        composeRule.onNodeWithTag(UiTags.BACK).assertExists()
    }

    @Test
    fun aboutScreenRendersWithoutCrashing() {
        setThemedContent {
            AboutScreen(onBack = {}, onChangelog = {})
        }
        composeRule.onNodeWithTag(UiTags.ABOUT_SCREEN).assertExists()
        composeRule.onNodeWithTag(UiTags.BACK).assertExists()
    }

    @Test
    fun changelogScreenRendersWithoutCrashing() {
        setThemedContent {
            ChangelogScreen(onBack = {})
        }
        composeRule.onNodeWithTag(UiTags.CHANGELOG_SCREEN).assertExists()
        composeRule.onNodeWithTag(UiTags.BACK).assertExists()
    }
}
