package dev.caraalink

import android.content.Intent
import android.content.pm.PackageManager
import android.service.quicksettings.TileService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Manifest contract of the Quick Settings tile, which pure JVM tests cannot
 * see and which has already broken once: the system only enumerates tile
 * services that *require* BIND_QUICK_SETTINGS_TILE, so a service without that
 * permission never shows up in the QS editor even though it binds fine when
 * added by component. ACTIVE_TILE must be a boolean true, otherwise
 * TileService.requestListeningState() is ignored and the tile only refreshes
 * when the panel is opened.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QsTileManifestTest {

    private val pm = RuntimeEnvironment.getApplication().packageManager

    private val tileService get() = pm
        .queryIntentServices(Intent(TileService.ACTION_QS_TILE), PackageManager.GET_META_DATA)
        .map { it.serviceInfo }
        .single { it.name == QsLinkTileService::class.java.name }

    @Test
    fun tileServiceIsListedByQuickSettings() {
        assertEquals(
            "android.permission.BIND_QUICK_SETTINGS_TILE",
            tileService.permission,
        )
    }

    @Test
    fun activeTileIsBooleanTrue() {
        assertTrue(tileService.metaData.getBoolean(TileService.META_DATA_ACTIVE_TILE, false))
    }

    @Test
    fun tileHasLabelAndIcon() {
        assertTrue(tileService.loadLabel(pm).isNotBlank())
        assertNotEquals(0, tileService.icon)
    }
}
