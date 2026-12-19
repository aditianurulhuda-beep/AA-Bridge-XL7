package dev.caraalink.ui

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Guided-flow "open the missing prerequisite's settings" routing.
 *
 * The context here is the application context (same as a background service
 * caller), so every started intent must carry FLAG_ACTIVITY_NEW_TASK --
 * startActivity() from a non-Activity context throws without it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenPrereqSettingsTest {

    private val app = RuntimeEnvironment.getApplication()
    private val shadowApp = Shadows.shadowOf(app)

    @Before
    fun clearStartedActivities() {
        shadowApp.clearNextStartedActivities()
    }

    private fun registerResolvable(intent: Intent, packageName: String, className: String) {
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = className
            }
        }
        @Suppress("DEPRECATION")
        Shadows.shadowOf(app.packageManager).addResolveInfoForIntent(intent, resolveInfo)
    }

    private fun assertNewTaskFlag(intent: Intent) {
        assertTrue(
            "startActivity from a non-Activity context requires FLAG_ACTIVITY_NEW_TASK",
            intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0,
        )
    }

    @Test
    fun serverStepReturnsFalseWhenSettingsCannotBeStarted() {
        // The explicit DefaultSettingsActivity candidate resolves without a
        // PackageManager lookup, so "can't open" surfaces when startActivity
        // itself fails (e.g. gearhead not installed). openSettings must swallow
        // that and report false instead of crashing the guided flow.
        val failingContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("Android Auto settings missing")
            }
        }

        assertFalse(openPrereqSettings(PrereqStep.SERVER, failingContext))
        assertNull(shadowApp.nextStartedActivity)
    }

    @Test
    fun serverStepOpensResolvableAndroidAutoSettings() {
        val gearheadPackage = "com.google.android.projection.gearhead"
        registerResolvable(
            Intent("$gearheadPackage.SETTINGS").setPackage(gearheadPackage),
            gearheadPackage,
            "$gearheadPackage.Settings",
        )

        assertTrue(openPrereqSettings(PrereqStep.SERVER, app))

        val started = shadowApp.nextStartedActivity
        assertNotNull(started)
        assertEquals("$gearheadPackage.SETTINGS", started.action)
        assertEquals(gearheadPackage, started.`package`)
        assertNewTaskFlag(started)
    }

    @Test
    fun networkStepOpensTetherSettingsWhenResolvable() {
        registerResolvable(
            Intent("android.settings.TETHER_SETTINGS"),
            "com.android.settings",
            "com.android.settings.TetherSettings",
        )

        assertTrue(openPrereqSettings(PrereqStep.NETWORK, app))

        val started = shadowApp.nextStartedActivity
        assertNotNull(started)
        assertEquals("android.settings.TETHER_SETTINGS", started.action)
        assertNewTaskFlag(started)
    }

    @Test
    fun networkStepFallsBackToInternetPanelWhenTetherScreenIsMissing() {
        assertTrue(openPrereqSettings(PrereqStep.NETWORK, app))

        val started = shadowApp.nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, started.action)
        assertNewTaskFlag(started)
    }

    @Test
    fun bluetoothStepOpensBluetoothSettings() {
        assertTrue(openPrereqSettings(PrereqStep.BLUETOOTH, app))

        val started = shadowApp.nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, started.action)
        assertNewTaskFlag(started)
    }
}
