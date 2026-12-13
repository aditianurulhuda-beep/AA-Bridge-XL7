package dev.caraalink

import android.content.Context
import android.content.Intent
import dev.aditixl7.R
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.LaunchSourceHolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * The trampoline's contract: created by the QS tile after its direct
 * foreground-service start was refused from the background (tile has already
 * recorded the tap and set `standbyEnabled=true`), it retries
 * ACTION_STANDBY_ON from this visible activity and finishes at once. The
 * retry must not repeat the tile's tap/pref writes, a stale delivery whose
 * standby was already turned back off must do nothing, and a refused retry
 * rolls the pref back and opens the app to the guided QS deep-link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandbyTrampolineActivityTest {

    private val app = RuntimeEnvironment.getApplication()
    private val defaultStarter = StandbyTrampolineActivity.startStandbyService
    private val defaultTileRefresh = StandbyTrampolineActivity.requestTileRefresh

    @Before
    fun setUp() {
        Shadows.shadowOf(app).clearStartedServices()
        // Clearing the metrics prefs pins "the trampoline records no tap" below.
        app.getSharedPreferences(ConnectionMetrics.PREFS, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        StandbyTrampolineActivity.startStandbyService = defaultStarter
        StandbyTrampolineActivity.requestTileRefresh = defaultTileRefresh
    }

    private fun pendingTaps(): Int =
        app.getSharedPreferences(ConnectionMetrics.PREFS, Context.MODE_PRIVATE)
            .getInt(ConnectionMetrics.KEY_PENDING_TAPS, 0)

    @Test
    fun createStartsStandbyServiceAndFinishesWithoutOpeningTheApp() {
        // The tile sets this before launching the trampoline.
        AppSettings.setStandbyEnabled(app, true)

        val activity = Robolectric.buildActivity(StandbyTrampolineActivity::class.java)
            .create()
            .get()

        val started = Shadows.shadowOf(app).allStartedServices
        assertEquals(1, started.size)
        assertEquals(UsbLinkForegroundService.ACTION_STANDBY_ON, started.single().action)
        assertEquals(
            UsbLinkForegroundService::class.java.name,
            started.single().component?.className,
        )
        assertTrue(activity.isFinishing)
        assertNull(Shadows.shadowOf(activity).peekNextStartedActivity())
        // Happy path leaves the tile's optimistic pref alone and records no tap.
        assertTrue(AppSettings.standbyEnabled(app))
        assertEquals(0, pendingTaps())
    }

    @Test
    fun createWithStandbyAlreadyOffDoesNothing() {
        // A second tap turned standby back off while this launch was queued;
        // the trampoline must not re-arm it.
        AppSettings.setStandbyEnabled(app, false)

        val activity = Robolectric.buildActivity(StandbyTrampolineActivity::class.java)
            .create()
            .get()

        assertTrue(Shadows.shadowOf(app).allStartedServices.isEmpty())
        assertNull(Shadows.shadowOf(activity).peekNextStartedActivity())
        assertTrue(activity.isFinishing)
        assertFalse(AppSettings.standbyEnabled(app))
    }

    @Test
    fun redeliveredIntentDoesNotStartTheServiceTwice() {
        AppSettings.setStandbyEnabled(app, true)
        val activity = Robolectric.buildActivity(StandbyTrampolineActivity::class.java)
            .create()
            .get()

        // onNewIntent is a protected lifecycle method; deliver it the way
        // the framework would, via reflection.
        val onNewIntent = StandbyTrampolineActivity::class.java
            .getDeclaredMethod("onNewIntent", Intent::class.java)
        onNewIntent.isAccessible = true
        onNewIntent.invoke(activity, qsStandbyTrampolineIntent(app))

        assertEquals(1, Shadows.shadowOf(app).allStartedServices.size)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun refusedRetryRollsBackAndOpensTheGuidedFlow() {
        AppSettings.setStandbyEnabled(app, true)
        StandbyTrampolineActivity.startStandbyService = { _, _ ->
            throw RuntimeException("simulated ForegroundServiceStartNotAllowedException")
        }
        val refreshedTiles = mutableListOf<String>()
        StandbyTrampolineActivity.requestTileRefresh = { _, tile ->
            refreshedTiles.add(tile.className)
        }

        val activity = Robolectric.buildActivity(StandbyTrampolineActivity::class.java)
            .create()
            .get()

        assertTrue(Shadows.shadowOf(app).allStartedServices.isEmpty())
        assertFalse(AppSettings.standbyEnabled(app))
        assertEquals(
            app.getString(R.string.qs_tile_standby_failed),
            ShadowToast.getTextOfLatestToast(),
        )
        assertEquals(listOf(QsLinkTileService::class.java.name), refreshedTiles)
        val opened = Shadows.shadowOf(activity).peekNextStartedActivity()
        assertEquals(MainActivity::class.java.name, opened?.component?.className)
        assertEquals(QS_TILE_ACTION_OPEN_APP, opened?.action)
        assertEquals(
            LaunchSourceHolder.SOURCE_QS_TILE,
            opened?.getStringExtra(LaunchSourceHolder.EXTRA_SOURCE),
        )
        assertEquals(
            LaunchSourceHolder.COMMAND_CONNECT,
            opened?.getStringExtra(LaunchSourceHolder.EXTRA_COMMAND),
        )
        assertTrue(activity.isFinishing)
    }
}
