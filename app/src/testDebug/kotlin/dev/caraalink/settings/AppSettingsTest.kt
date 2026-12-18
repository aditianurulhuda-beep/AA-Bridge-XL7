package dev.caraalink.settings

import android.provider.Settings
import dev.caraalink.wireless.RememberedCar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSettingsTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun resetPrefs() {
        prefs(app).edit().clear().apply()
    }

    @Test
    fun standbyDefaultsOffAndRoundTrips() {
        assertFalse(AppSettings.standbyEnabled(app))
        AppSettings.setStandbyEnabled(app, true)
        assertTrue(AppSettings.standbyEnabled(app))
        AppSettings.setStandbyEnabled(app, false)
        assertFalse(AppSettings.standbyEnabled(app))
    }

    @Test
    fun standbyCooldownAndSignaturePersist() {
        assertEquals(0L, AppSettings.standbyLastAttemptMs(app))
        assertEquals(0L, AppSettings.standbyLastServerDeadNotifMs(app))
        assertEquals("", AppSettings.lastSuccessNetworkSignature(app))
        AppSettings.setStandbyLastAttemptMs(app, 123_456L)
        AppSettings.setStandbyLastServerDeadNotifMs(app, 789L)
        AppSettings.setLastSuccessNetworkSignature(app, "HOTSPOT|192.168.43.1")
        assertEquals(123_456L, AppSettings.standbyLastAttemptMs(app))
        assertEquals(789L, AppSettings.standbyLastServerDeadNotifMs(app))
        assertEquals("HOTSPOT|192.168.43.1", AppSettings.lastSuccessNetworkSignature(app))
        assertEquals(0, AppSettings.standbyFailures(app))
        assertEquals("", AppSettings.standbyFailureSignature(app))
        AppSettings.setStandbyFailures(app, 2)
        AppSettings.setStandbyFailureSignature(app, "WIFI|192.168.1.1")
        assertEquals(2, AppSettings.standbyFailures(app))
        assertEquals("WIFI|192.168.1.1", AppSettings.standbyFailureSignature(app))
    }

    @Test
    fun setupFlagsRoundTrip() {
        assertFalse(AppSettings.setupComplete(app))
        assertFalse(AppSettings.devModeConfirmed(app))
        assertFalse(AppSettings.carConnectedOnce(app))
        AppSettings.setSetupComplete(app, true)
        AppSettings.setDevModeConfirmed(app, true)
        AppSettings.setCarConnectedOnce(app)
        assertTrue(AppSettings.setupComplete(app))
        assertTrue(AppSettings.devModeConfirmed(app))
        assertTrue(AppSettings.carConnectedOnce(app))
    }

    @Test
    fun carDisplayNameDefaultsToXl7AndRoundTrips() {
        assertEquals("Suzuki XL7", AppSettings.carDisplayName(app))
        AppSettings.setCarDisplayName(app, "My Car")
        assertEquals("My Car", AppSettings.carDisplayName(app))
    }

    @Test
    fun wirelessCarRoundTripsAndClears() {
        assertNull(AppSettings.wirelessCar(app))
        AppSettings.setWirelessCar(app, RememberedCar("Suzuki XL7", "02:00:00:00:00:01"))
        val car = AppSettings.wirelessCar(app)
        assertEquals("Suzuki XL7", car?.name)
        assertEquals("02:00:00:00:00:01", car?.address)
        AppSettings.setWirelessCar(app, null)
        assertNull(AppSettings.wirelessCar(app))
    }

    @Test
    fun connectionModeOverrideRoundTrips() {
        assertEquals(AppSettings.ConnectionMode.AUTO, AppSettings.connectionModeOverride(app))
        AppSettings.setConnectionModeOverride(app, AppSettings.ConnectionMode.WIRELESS)
        assertEquals(AppSettings.ConnectionMode.WIRELESS, AppSettings.connectionModeOverride(app))
        // Stored string stays byte-identical for installed users.
        assertEquals("wireless", prefs(app).getString(PreferenceKeys.CONNECTION_MODE_OVERRIDE, null))
        AppSettings.setConnectionModeOverride(app, AppSettings.ConnectionMode.USB)
        assertEquals("usb", prefs(app).getString(PreferenceKeys.CONNECTION_MODE_OVERRIDE, null))
    }

    @Test
    fun typedEnumSettingsKeepStoredStringsByteIdentical() {
        AppSettings.setCarOrientation(app, AppSettings.CarOrientation.LANDSCAPE)
        assertEquals("landscape", prefs(app).getString(PreferenceKeys.CAR_ORIENTATION, null))
        AppSettings.setAaFillMode(app, AppSettings.AaFillMode.FILL)
        assertEquals("fill", prefs(app).getString(PreferenceKeys.AA_FILL_MODE, null))
        AppSettings.setUiOrientation(app, AppSettings.UiOrientation.PORTRAIT)
        assertEquals("portrait", prefs(app).getString(PreferenceKeys.UI_ORIENTATION, null))
        assertEquals(AppSettings.UiOrientation.PORTRAIT, AppSettings.uiOrientation(app))
        assertEquals(
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            AppSettings.UiOrientation.PORTRAIT.activityInfoOrientation(),
        )
        assertEquals(
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            AppSettings.UiOrientation.AUTO.activityInfoOrientation(),
        )
        AppSettings.setResolutionMode(app, AppSettings.ResolutionMode.CUSTOM)
        assertEquals("custom", prefs(app).getString(PreferenceKeys.VIDEO_RESOLUTION_MODE, null))
    }

    @Test
    fun migratedVideoSettingsPersist() {
        AppSettings.setFrameRate(app, 30)
        AppSettings.setVideoBitrateKbps(app, 4_000_000)
        AppSettings.setManualVideoDpi(app, 213)
        AppSettings.setVideoDpiAuto(app, false)
        assertEquals(30, AppSettings.frameRate(app))
        assertEquals(4_000_000, AppSettings.videoBitrateKbps(app))
        assertEquals(213, AppSettings.manualVideoDpi(app))
        assertFalse(AppSettings.videoDpiAuto(app))
        assertEquals(213, AppSettings.videoDpi(app, 1280, 720))

        AppSettings.setResolutionMode(app, AppSettings.ResolutionMode.CUSTOM)
        AppSettings.setCustomResolution(app, 1920, 1080)
        assertEquals("CUSTOM", AppSettings.resolutionMode(app).name)
        assertEquals(1920 to 1080, AppSettings.customResolution(app))
    }

    @Test
    fun micGainDefaultsToOneAndRoundTrips() {
        assertEquals(1.0f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 2.5f)
        assertEquals(2.5f, AppSettings.aaMicGain(app), 0.0f)
    }

    @Test
    fun micGainClampsToRange() {
        AppSettings.setAaMicGain(app, 0.05f)
        assertEquals(0.1f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 0.0f)
        assertEquals(0.1f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, -3.0f)
        assertEquals(0.1f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 10.0f)
        assertEquals(5.0f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 5.1f)
        assertEquals(5.0f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 0.1f)
        assertEquals(0.1f, AppSettings.aaMicGain(app), 0.0f)
        AppSettings.setAaMicGain(app, 5.0f)
        assertEquals(5.0f, AppSettings.aaMicGain(app), 0.0f)
    }

    @Test
    fun wifiSettingsFallBackToFullScreenWhenPanelIsMissing() {
        AppSettings.openWifiSettings(app)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_WIFI_SETTINGS, started.action)
    }

    @Test
    fun hotspotSettingsFallBackToInternetPanelWhenTetherScreenIsMissing() {
        AppSettings.openHotspotSettings(app)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertEquals(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, started.action)
    }
}
