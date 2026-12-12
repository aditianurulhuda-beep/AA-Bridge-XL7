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

/** Once the car session reaches a connected phase, auto-close (for quick launches). */
@Composable
fun AutoCloseOnConnect(activity: Activity) {
    var connected by remember {
        mutableStateOf(ConnectionStateHolder.snapshot.phase.isCarConnected())
    }
    DisposableEffect(Unit) {
        val listener: (ConnectionSnapshot) -> Unit = { s ->
            if (s.phase.isCarConnected()) connected = true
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
