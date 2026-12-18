package dev.caraalink.ui

import android.os.Looper
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.aditixl7.R
import dev.caraalink.MainActivity
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.RememberedCar
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Home reacts to the link state it is handed, not only to the initial snapshot:
 * searching -> connecting -> connected -> dropped. The trips through
 * [FakeLinkEnvironment] and a real `MainActivity`, so the polling, listener
 * wiring and ring/title rendering are all exercised without a head unit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WirelessFlowTest {

    private val app = RuntimeEnvironment.getApplication()
    private val env = FakeLinkEnvironment(running = true)
    private val car = RememberedCar("Suzuki XL7", "02:00:00:00:00:01")

    init {
        FlowTestSeed.apply(app, env, setupComplete = true, carConnectedOnce = true)
    }

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @After
    fun clearOverride() {
        LinkEnvironmentTestOverride.current = null
    }

    @Test
    fun `wireless states drive the ring and the title`() {
        rule.onNodeWithTag(UiTags.HOME_SCREEN).assertExists()
        rule.onNodeWithTag(UiTags.HOME_RING).assertExists()

        // Both searching and connecting label the ring "STOP", so assert the
        // state-specific body text instead of the ring label.
        emit(ConnectionSnapshot(wireless = WirelessPhase.SEARCHING, target = car))
        rule.onNodeWithText(rule.activity.getString(R.string.home_searching_body)).assertExists()

        emit(ConnectionSnapshot(wireless = WirelessPhase.CONNECTING, target = car))
        rule.onNodeWithText(rule.activity.getString(R.string.home_connecting_body)).assertExists()

        // The car connected and Android Auto is streaming.
        emit(
            ConnectionSnapshot(
                phase = ConnectionPhase.STREAMING,
                link = CarLink.WIRELESS,
                wireless = WirelessPhase.IDLE,
                target = car,
            ),
        )
        // Connected now switches to the dedicated homeConnected screen (four gauges).
        rule.onNodeWithTag(UiTags.HOME_CONNECTED_SCREEN).assertExists()
        rule.onNodeWithTag(UiTags.HOME_CONNECTED_CAR_NAME).assertTextEquals(AppSettings.carDisplayName(app))

        // The link dropped: show the retry state instead of silently going back to READY.
        emit(ConnectionSnapshot(wireless = WirelessPhase.NOT_FOUND, target = car))
        rule.onNodeWithText(rule.activity.getString(R.string.home_not_found_body)).assertExists()
        rule.onNodeWithTag(UiTags.HOME_TITLE)
            .assertTextEquals(rule.activity.getString(R.string.home_not_found_title))
    }

    /** Pushes a snapshot through the seam and lets the UI thread pick it up. */
    private fun emit(snapshot: ConnectionSnapshot) {
        env.emit(snapshot)
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }
}
