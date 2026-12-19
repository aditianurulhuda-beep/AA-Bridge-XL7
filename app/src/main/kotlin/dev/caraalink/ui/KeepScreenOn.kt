package dev.caraalink.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.caraalink.connection.ConnectionPhase

/** Keep the display awake only while a car session is connected. */
internal fun shouldKeepScreenOn(phase: ConnectionPhase): Boolean = phase.isCarConnected()

/**
 * Sets the window's keep-screen-on flag while [enabled] and the activity is
 * started, and clears it on disconnect, ON_STOP (activity leaves) or dispose.
 */
@Composable
internal fun KeepScreenOnEffect(enabled: Boolean) {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle, enabled) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> view.keepScreenOn = enabled
                Lifecycle.Event.ON_STOP -> view.keepScreenOn = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.keepScreenOn = enabled && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose {
            lifecycle.removeObserver(observer)
            view.keepScreenOn = false
        }
    }
}
