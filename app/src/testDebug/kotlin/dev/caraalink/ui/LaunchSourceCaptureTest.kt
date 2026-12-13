package dev.caraalink.ui

import android.content.Intent
import dev.caraalink.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchSourceCaptureTest {

    @After
    fun clearPending() {
        LaunchSourceHolder.pendingCommand = null
        LaunchSourceHolder.current = LaunchSource.MANUAL
    }

    private fun notificationIntent() = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).apply {
        putExtra(LaunchSourceHolder.EXTRA_SOURCE, LaunchSourceHolder.SOURCE_NOTIFICATION_RETRY)
        putExtra(LaunchSourceHolder.EXTRA_COMMAND, LaunchSourceHolder.COMMAND_CONNECT)
    }

    @Test
    fun freshCaptureArmsTheCommandAndConsumeIsOneShot() {
        LaunchSourceHolder.capture(notificationIntent())
        assertEquals(LaunchSource.NOTIFICATION_RETRY, LaunchSourceHolder.current)
        assertTrue(LaunchSourceHolder.consumeCommand(LaunchSourceHolder.COMMAND_CONNECT))
        assertFalse(LaunchSourceHolder.consumeCommand(LaunchSourceHolder.COMMAND_CONNECT))
    }

    @Test
    fun recreateCaptureDoesNotReplayTheCommand() {
        // Language-switch recreate replays the original intent in onCreate.
        LaunchSourceHolder.capture(notificationIntent(), isRecreate = true)
        assertFalse(LaunchSourceHolder.consumeCommand(LaunchSourceHolder.COMMAND_CONNECT))
    }

    @Test
    fun recentsRelaunchIsManualAndDropsTheCommand() {
        val intent = notificationIntent().apply {
            addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        }
        LaunchSourceHolder.capture(intent)
        assertEquals(LaunchSource.MANUAL, LaunchSourceHolder.current)
        assertFalse(LaunchSourceHolder.consumeCommand(LaunchSourceHolder.COMMAND_CONNECT))
    }
}
