package dev.caraalink.service

import dev.caraalink.QS_TILE_ACTION_OPEN_APP
import dev.caraalink.QS_TILE_ACTION_STANDBY_TRAMPOLINE
import dev.caraalink.QS_TILE_REQUEST_OPEN_APP
import dev.caraalink.QS_TILE_REQUEST_STANDBY_TRAMPOLINE
import dev.caraalink.ui.LaunchSourceHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The open-app PendingIntents (FGS, retry notification, boot reminder) and
 * the FGS stop-service PendingIntent must keep distinct identities:
 * PendingIntent equality ignores extras, so sharing requestCode/action
 * would let the system hand back an earlier PendingIntent without the
 * retry deep-link extras.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PendingIntentIdentityTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun retryIntentCarriesDeepLinkExtras() {
        val shadow = Shadows.shadowOf(UsbLinkForegroundService.retryConnectPendingIntent(app))
        val saved = shadow.savedIntent
        assertEquals(UsbLinkForegroundService.ACTION_RETRY_CONNECT, saved.action)
        assertEquals(
            LaunchSourceHolder.SOURCE_NOTIFICATION_RETRY,
            saved.getStringExtra(LaunchSourceHolder.EXTRA_SOURCE),
        )
        assertEquals(
            LaunchSourceHolder.COMMAND_CONNECT,
            saved.getStringExtra(LaunchSourceHolder.EXTRA_COMMAND),
        )
        assertEquals(UsbLinkForegroundService.REQUEST_RETRY_CONNECT, shadow.requestCode)
    }

    @Test
    fun fgsOpenIntentHasNoExtrasAndOwnIdentity() {
        val shadow = Shadows.shadowOf(UsbLinkForegroundService.openAppPendingIntent(app))
        val saved = shadow.savedIntent
        assertEquals(UsbLinkForegroundService.ACTION_OPEN_APP, saved.action)
        assertNull(saved.getStringExtra(LaunchSourceHolder.EXTRA_COMMAND))
        assertNull(saved.getStringExtra(LaunchSourceHolder.EXTRA_SOURCE))
        assertEquals(UsbLinkForegroundService.REQUEST_OPEN_APP, shadow.requestCode)
    }

    @Test
    fun stopIntentHasOwnIdentityAndAction() {
        val shadow = Shadows.shadowOf(UsbLinkForegroundService.stopServicePendingIntent(app))
        assertEquals(UsbLinkForegroundService.ACTION_STOP, shadow.savedIntent.action)
        assertEquals(UsbLinkForegroundService.REQUEST_STOP, shadow.requestCode)
    }

    @Test
    fun bootReminderIntentHasOwnIdentity() {
        val shadow = Shadows.shadowOf(standbyResumePendingIntent(app))
        assertEquals(ACTION_STANDBY_RESUME, shadow.savedIntent.action)
        assertEquals(REQUEST_STANDBY_RESUME, shadow.requestCode)
    }

    @Test
    fun allIntentsArePairwiseDistinct() {
        val actions = listOf(
            UsbLinkForegroundService.ACTION_OPEN_APP,
            UsbLinkForegroundService.ACTION_RETRY_CONNECT,
            UsbLinkForegroundService.ACTION_STOP,
            ACTION_STANDBY_RESUME,
            QS_TILE_ACTION_OPEN_APP,
            QS_TILE_ACTION_STANDBY_TRAMPOLINE,
        )
        val codes = listOf(
            UsbLinkForegroundService.REQUEST_OPEN_APP,
            UsbLinkForegroundService.REQUEST_RETRY_CONNECT,
            UsbLinkForegroundService.REQUEST_STOP,
            REQUEST_STANDBY_RESUME,
            QS_TILE_REQUEST_OPEN_APP,
            QS_TILE_REQUEST_STANDBY_TRAMPOLINE,
        )
        assertEquals(actions.size, actions.toSet().size)
        assertEquals(codes.size, codes.toSet().size)
        assertNotEquals(
            UsbLinkForegroundService.REQUEST_OPEN_APP,
            UsbLinkForegroundService.REQUEST_RETRY_CONNECT,
        )
    }
}
