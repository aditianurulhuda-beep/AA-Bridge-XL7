package dev.caraalink.ui

import android.app.Activity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.caraalink.ui.theme.AaBridgeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Smoke test lapisan B: memuat setiap layar Compose (SETUP, HOME, SETTINGS, HELP, ABOUT,
 * CHANGELOG) di dalam [AaBridgeTheme] dan memastikan tidak ada crash saat komposisi.
 *
 * Dijalankan di JVM via Robolectric — tidak butuh emulator/perangkat. Terdapat di
 * `app/src/test/` sehingga CI yang sudah ada (`testDebugUnitTest`) otomatis mengambilnya.
 *
 * Catatan penting:
 *  - HomeScreen dan SetupScreen punya `LaunchedEffect` dengan `while(true)` + `delay()`.
 *    Tes ini TIDAK BOLEH memanggil `advanceTimeBy()` / `advanceUntilIdle()` agar loop virtual-time
 *    tidak berjalan tak terhingga. Cukup `setContent` + assert node yang sudah ada.
 *  - `AndroidAutoServer.isRunning()` membuka ServerSocket di port 5277; `runCatching` menangani
 *    BindException jika port sudah terpakai, jadi tidak crash baik port bebas maupun padat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmokeUITest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun setupScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                SetupScreen(
                    onDone = {},
                    activity = Robolectric.buildActivity(Activity::class.java).create().get()
                )
            }
        }
        composeRule.onNodeWithText("Let's set it up").assertExists()
    }

    @Test
    fun homeScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                HomeScreen(onOpenSettings = {})
            }
        }
        // "AA Server" selalu hadir di ConnectivityTile, terlepas dari state server.
        composeRule.onNodeWithText("AA Server").assertExists()
    }

    @Test
    fun settingsScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                SettingsScreen(
                    activity = Robolectric.buildActivity(Activity::class.java).create().get(),
                    onBack = {}, onNavigateDestination = {}, onLanguageChange = {}
                )
            }
        }
        // SubScreen uppercases judul: "Settings" -> "SETTINGS"
        composeRule.onNodeWithText("SETTINGS").assertExists()
    }

    @Test
    fun helpScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                HelpScreen(onBack = {}, onRunSetup = {})
            }
        }
        composeRule.onNodeWithText("HELP").assertExists()
    }

    @Test
    fun aboutScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                AboutScreen(onBack = {}, onChangelog = {})
            }
        }
        composeRule.onNodeWithText("ABOUT").assertExists()
        composeRule.onNodeWithText("AA XL7").assertExists()
    }

    @Test
    fun changelogScreenRendersWithoutCrashing() {
        composeRule.setContent {
            AaBridgeTheme {
                ChangelogScreen(onBack = {})
            }
        }
        composeRule.onNodeWithText("CHANGELOG").assertExists()
    }
}
