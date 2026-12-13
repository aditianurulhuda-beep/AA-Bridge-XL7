package dev.caraalink

import dev.caraalink.service.UsbLinkForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The trampoline's happy path: created by the QS tile after its direct
 * foreground-service start was refused from the background, it must retry
 * ACTION_STANDBY_ON from this visible activity, finish immediately, and not
 * open MainActivity (that deep-link is only the failure fallback).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandbyTrampolineActivityTest {

    @Test
    fun createStartsStandbyServiceAndFinishesWithoutOpeningTheApp() {
        val activity = Robolectric.buildActivity(StandbyTrampolineActivity::class.java)
            .create()
            .get()

        val started = Shadows.shadowOf(RuntimeEnvironment.getApplication()).allStartedServices
        assertEquals(1, started.size)
        assertEquals(UsbLinkForegroundService.ACTION_STANDBY_ON, started.single().action)
        assertEquals(
            UsbLinkForegroundService::class.java.name,
            started.single().component?.className,
        )
        assertTrue(activity.isFinishing)
        assertNull(Shadows.shadowOf(activity).peekNextStartedActivity())
    }
}
