package dev.caraalink.ui

import android.content.Intent
import android.hardware.usb.UsbManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchSourceTest {

    @Test
    fun usbAttachFreshLaunchIsCar() {
        assertEquals(LaunchSource.CAR_USB, LaunchSourceHolder.resolve(UsbManager.ACTION_USB_ACCESSORY_ATTACHED, fromHistory = false, sourceExtra = null))
    }

    @Test
    fun usbAttachFromHistoryIsManual() {
        assertEquals(LaunchSource.MANUAL, LaunchSourceHolder.resolve(UsbManager.ACTION_USB_ACCESSORY_ATTACHED, fromHistory = true, sourceExtra = null))
    }

    @Test
    fun tileAndNotificationExtrasResolve() {
        assertEquals(LaunchSource.QS_TILE, LaunchSourceHolder.resolve(Intent.ACTION_MAIN, fromHistory = false, sourceExtra = LaunchSourceHolder.SOURCE_QS_TILE))
        assertEquals(LaunchSource.NOTIFICATION_RETRY, LaunchSourceHolder.resolve(null, fromHistory = false, sourceExtra = LaunchSourceHolder.SOURCE_NOTIFICATION_RETRY))
    }

    @Test
    fun plainLauncherIntentIsManualAndNotAutoClose() {
        assertEquals(LaunchSource.MANUAL, LaunchSourceHolder.resolve(Intent.ACTION_MAIN, fromHistory = false, sourceExtra = null))
        LaunchSourceHolder.current = LaunchSource.MANUAL
        assertFalse(LaunchSourceHolder.isAutoCloseEligible())
        LaunchSourceHolder.current = LaunchSource.CAR_USB
        assertTrue(LaunchSourceHolder.isAutoCloseEligible())
    }
}
