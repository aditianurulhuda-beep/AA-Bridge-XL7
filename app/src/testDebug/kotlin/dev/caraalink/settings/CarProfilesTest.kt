package dev.caraalink.settings

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarProfilesTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        app.getSharedPreferences("car_profiles", Context.MODE_PRIVATE).edit().clear().apply()
        prefs(app).edit().clear().apply()
    }

    @Test
    fun blankProfileNameIsIgnored() {
        CarProfiles.saveProfile(app, "   ")
        assertTrue(CarProfiles.listProfiles(app).isEmpty())
    }

    @Test
    fun saveLoadDeleteRoundTrip() {
        AppSettings.setCarOrientation(app, AppSettings.CarOrientation.LANDSCAPE)
        AppSettings.setFrameRate(app, 30)
        AppSettings.setVideoDpiAuto(app, false)
        CarProfiles.saveProfile(app, "XL7")
        CarProfiles.saveProfile(app, "Avanza")
        assertEquals(listOf("Avanza", "XL7"), CarProfiles.listProfiles(app))

        AppSettings.setCarOrientation(app, AppSettings.CarOrientation.PORTRAIT)
        AppSettings.setFrameRate(app, 24)
        AppSettings.setVideoDpiAuto(app, true)

        assertTrue(CarProfiles.loadProfile(app, "XL7"))
        assertEquals("LANDSCAPE", AppSettings.carOrientation(app).name)
        assertEquals(30, AppSettings.frameRate(app))
        assertFalse(AppSettings.videoDpiAuto(app))

        CarProfiles.deleteProfile(app, "XL7")
        assertEquals(listOf("Avanza"), CarProfiles.listProfiles(app))
    }

    @Test
    fun loadingAMissingProfileReturnsFalse() {
        assertFalse(CarProfiles.loadProfile(app, "missing"))
    }
}
