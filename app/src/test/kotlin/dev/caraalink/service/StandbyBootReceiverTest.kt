package dev.caraalink.service

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyBootReceiverTest {

    @Test
    fun bootCompletedWithStandbyOnPostsTheReminder() {
        assertTrue(shouldPostStandbyResume(Intent.ACTION_BOOT_COMPLETED, standbyEnabled = true))
    }

    @Test
    fun bootCompletedWithStandbyOffDoesNotPost() {
        assertFalse(shouldPostStandbyResume(Intent.ACTION_BOOT_COMPLETED, standbyEnabled = false))
    }

    @Test
    fun otherBroadcastsNeverPost() {
        assertFalse(shouldPostStandbyResume(Intent.ACTION_TIME_TICK, standbyEnabled = true))
        assertFalse(shouldPostStandbyResume(Intent.ACTION_MY_PACKAGE_REPLACED, standbyEnabled = true))
        assertFalse(shouldPostStandbyResume(null, standbyEnabled = true))
    }
}
