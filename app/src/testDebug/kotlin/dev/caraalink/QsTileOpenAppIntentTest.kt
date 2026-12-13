package dev.caraalink

import android.content.Intent
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.ui.LaunchSourceHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The tile's OPEN_APP intent. Tapping the tile with prerequisites missing once
 * crashed the app with "Calling startActivity() from outside of an Activity
 * context requires the FLAG_ACTIVITY_NEW_TASK flag": a TileService is a
 * Service, so the flag is mandatory and cannot be dropped again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QsTileOpenAppIntentTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun openAppIntentCarriesTheNewTaskFlag() {
        assertTrue(qsTileOpenAppIntent(app).flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun openAppIntentOpensMainActivityWithTheQsDeepLink() {
        val intent = qsTileOpenAppIntent(app)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(
            LaunchSourceHolder.SOURCE_QS_TILE,
            intent.getStringExtra(LaunchSourceHolder.EXTRA_SOURCE),
        )
        assertEquals(
            LaunchSourceHolder.COMMAND_CONNECT,
            intent.getStringExtra(LaunchSourceHolder.EXTRA_COMMAND),
        )
    }

    @Test
    fun openAppPendingIntentHasItsOwnIdentity() {
        // PendingIntent equality ignores extras, so sharing the FGS / retry /
        // boot open-app identity (request codes 41-44) would hand back an
        // earlier record without this deep-link.
        val shadow = Shadows.shadowOf(qsTileOpenAppPendingIntent(app))
        assertEquals(QS_TILE_REQUEST_OPEN_APP, shadow.requestCode)
        assertEquals(QS_TILE_ACTION_OPEN_APP, shadow.savedIntent.action)
        // Must not collide with the FGS / retry / boot open-app identities.
        assertNotEquals(UsbLinkForegroundService.REQUEST_OPEN_APP, shadow.requestCode)
        assertNotEquals(
            UsbLinkForegroundService.ACTION_OPEN_APP,
            shadow.savedIntent.action,
        )
        assertEquals(
            LaunchSourceHolder.COMMAND_CONNECT,
            shadow.savedIntent.getStringExtra(LaunchSourceHolder.EXTRA_COMMAND),
        )
    }
}
