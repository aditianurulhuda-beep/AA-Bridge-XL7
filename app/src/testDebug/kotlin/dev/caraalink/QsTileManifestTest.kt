package dev.caraalink

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.service.quicksettings.TileService
import dev.aditixl7.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Manifest contract of the Quick Settings tile, which pure JVM tests cannot
 * see and which has already broken twice on device: the system only lists tile
 * services that *require* BIND_QUICK_SETTINGS_TILE (without it the tile is
 * invisible in the QS editor but still binds when added by component), and
 * ACTIVE_TILE declared as anything but a boolean true makes
 * TileService.requestListeningState() a no-op, so the tile only refreshed
 * while the panel was open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QsTileManifestTest {

    private val pm = RuntimeEnvironment.getApplication().packageManager

    private fun tileService(): ServiceInfo {
        // GET_META_DATA, otherwise ServiceInfo.metaData stays null here.
        val matches = pm.queryIntentServices(
            Intent(TileService.ACTION_QS_TILE),
            PackageManager.GET_META_DATA,
        ).map { it.serviceInfo }
            .filter { it.name == QsLinkTileService::class.java.name }
        assertEquals("expected exactly one QS tile service (QsLinkTileService) in the manifest", 1, matches.size)
        return matches.first()
    }

    @Test
    fun tileServiceIsListedByQuickSettings() {
        assertEquals(
            "android.permission.BIND_QUICK_SETTINGS_TILE",
            tileService().permission,
        )
    }

    @Test
    fun tileIsExportedForTheSystemTileHost() {
        // The QS host binds across uids; the signature-level
        // BIND_QUICK_SETTINGS_TILE permission above is the actual restriction.
        assertTrue(tileService().exported)
    }

    @Test
    fun activeTileIsBooleanTrue() {
        assertTrue(tileService().metaData.getBoolean(TileService.META_DATA_ACTIVE_TILE, false))
    }

    private fun trampolineActivity(): ActivityInfo =
        pm.getActivityInfo(
            ComponentName(pmContext(), StandbyTrampolineActivity::class.java),
            PackageManager.GET_META_DATA,
        )

    private fun pmContext() = RuntimeEnvironment.getApplication()

    @Test
    fun trampolineIsNotExportedAndStaysOutOfHistory() {
        // It must only ever be launched by the tile via startActivityAndCollapse,
        // and finishing it must not leave a task or a Recents entry behind.
        val info = trampolineActivity()
        assertTrue(info.exported.not())
        assertTrue(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertTrue(info.flags and ActivityInfo.FLAG_NO_HISTORY != 0)
    }

    @Test
    fun trampolineHasItsOwnTaskAndInvisibleTheme() {
        // taskAffinity="" keeps it out of MainActivity's task, so finishing
        // the trampoline cannot surface the app the QS tap meant to avoid.
        // The translucent theme keeps the visible-activity moment invisible.
        val info = trampolineActivity()
        // Robolectric's manifest parser reports taskAffinity="" as null (the
        // device parser keeps ""); both differ from the default affinity,
        // which is the application package name and would fail this.
        assertTrue(info.taskAffinity.isNullOrEmpty())
        // singleTop is load-bearing: a re-delivered intent must land in
        // onNewIntent (where the isFinishing guard dedups it), not stack a
        // second trampoline instance in its own task.
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
        assertEquals(android.R.style.Theme_Translucent_NoTitleBar, info.themeResource)
    }

    @Test
    fun tileDeclaresItsOwnLabelAndIcon() {
        // labelRes, not loadLabel: loadLabel falls back to the application
        // label, so it would pass even without an android:label here.
        assertEquals(R.string.app_name, tileService().labelRes)
        // The manifest pins the tile icon to the filled chevron silhouette
        // (SystemUI can tint it), not to a 0/absent icon.
        assertEquals(R.drawable.ic_qs_logo, tileService().icon)
    }
}
