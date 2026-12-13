package dev.caraalink.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import kotlinx.coroutines.delay

/** Auto-close only once connected and the launch came from a quick-launch source. */
internal fun shouldAutoClose(connected: Boolean, eligible: Boolean): Boolean = connected && eligible

/** True only on the not-connected → connected edge — the one transition per launch that may close. */
internal fun isConnectTransition(wasConnected: Boolean, nowConnected: Boolean): Boolean =
    nowConnected && !wasConnected

/**
 * Once the car session reaches a connected phase, auto-close (for quick launches).
 * Fires on the transition into connected only: an already-connected snapshot at
 * composition (manual reopen, recreate) never closes the app.
 */
@Composable
fun AutoCloseOnConnect(activity: Activity) {
    var wasConnected by remember {
        mutableStateOf(ConnectionStateHolder.snapshot.phase.isCarConnected())
    }
    var connected by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val listener: (ConnectionSnapshot) -> Unit = { s ->
            val nowConnected = s.phase.isCarConnected()
            if (isConnectTransition(wasConnected, nowConnected)) connected = true
            wasConnected = nowConnected
        }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    LaunchedEffect(connected) {
        if (shouldAutoClose(connected, LaunchSourceHolder.isAutoCloseEligible())) {
            delay(AUTO_CLOSE_DELAY_MS)
            activity.moveTaskToBack(true)
        }
    }
}

internal const val AUTO_CLOSE_DELAY_MS = 1_000L
