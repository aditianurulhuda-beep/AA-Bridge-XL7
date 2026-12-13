package dev.caraalink.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.connection.ConnectionPhase

enum class HomeState { READY, CONNECTED, SEARCHING, CONNECTING, NOT_FOUND, WIFI_OFF }

fun HomeState.bodyRes(): Int = when (this) {
    HomeState.READY -> dev.aditixl7.R.string.home_ready_body
    HomeState.CONNECTED -> dev.aditixl7.R.string.home_connected_body
    HomeState.SEARCHING -> dev.aditixl7.R.string.home_searching_body
    HomeState.CONNECTING -> dev.aditixl7.R.string.home_connecting_body
    HomeState.NOT_FOUND -> dev.aditixl7.R.string.home_not_found_body
    HomeState.WIFI_OFF -> dev.aditixl7.R.string.home_wifi_off_body
}

/** The server comes first: without it nothing works, car or not. */
fun homeState(
    serverRunning: Boolean,
    carConnected: Boolean,
    wireless: WirelessPhase = WirelessPhase.IDLE,
): HomeState = when {
    !serverRunning -> HomeState.READY
    carConnected -> HomeState.CONNECTED
    wireless == WirelessPhase.SEARCHING || wireless == WirelessPhase.RECONNECTING -> HomeState.SEARCHING
    wireless == WirelessPhase.CONNECTING -> HomeState.CONNECTING
    wireless == WirelessPhase.NOT_FOUND || wireless == WirelessPhase.FAILED -> HomeState.NOT_FOUND
    wireless == WirelessPhase.WIFI_OFF -> HomeState.WIFI_OFF
    else -> HomeState.READY
}

/**
 * The state Home shows. Only an active mock session ([mockSession]) replaces
 * the simulated head-unit link state; with none, the real [state] is shown
 * unchanged, including the WIFI_OFF -> READY allowance (LAN also works over
 * a phone hotspot, so WIFI_OFF must not hide the connect button). Mock mode
 * must never fake anything else: prerequisites, tiles and hints keep
 * reasoning about the real values.
 */
internal fun displayHomeState(state: HomeState, mockSession: HomeState?): HomeState =
    mockSession ?: if (state == HomeState.WIFI_OFF) HomeState.READY else state

/** Next mock step after its delay: SEARCHING -> CONNECTING -> CONNECTED, else null (no advance). */
internal fun nextMockSessionState(current: HomeState?): HomeState? = when (current) {
    HomeState.SEARCHING -> HomeState.CONNECTING
    HomeState.CONNECTING -> HomeState.CONNECTED
    else -> null
}

/**
 * True only on a falling edge: the server was seen running, now it is known
 * not to be. A null [isRunning] means the poll has not landed yet, so it
 * never ends a session.
 */
internal fun serverStoppedDuringSession(wasRunning: Boolean, isRunning: Boolean?): Boolean =
    wasRunning && isRunning == false

/**
 * Process-wide mock session, like the real link persisting in its service:
 * it survives navigating away from Home and back. Timers only run while
 * Home is composed; returning restarts the current step's delay.
 */
internal object MockLinkSessionHolder {
    var state: HomeState? by mutableStateOf(null)

    /**
     * Whether the server poll was observed true during the current session;
     * hoisted so it survives Home disposal like [state].
     */
    var sawServerRunning: Boolean = false
}

/** The car the last search was for, so Try again doesn't silently switch to the remembered one. */
fun carToRetry(snapshot: ConnectionSnapshot, remembered: RememberedCar?): RememberedCar? = snapshot.target ?: remembered

/** A recreated activity gets its old plug-in event again; a running cable session must not restart for it. */
fun isRepeatedAttach(redelivered: Boolean, snapshot: ConnectionSnapshot): Boolean =
    redelivered && snapshot.link == CarLink.CABLE

fun ConnectionPhase.isCarConnected(): Boolean =
    this == ConnectionPhase.ATTACHED || this == ConnectionPhase.STREAMING || this == ConnectionPhase.RECONNECTING

data class SetupProgress(
    val permissionsGranted: Boolean,
    val devModeConfirmed: Boolean,
    val serverRunning: Boolean,
    val carConnectedOnce: Boolean,
)

internal const val STEP_PERMISSIONS = 1
internal const val STEP_DEVELOPER_MODE = 2
internal const val STEP_SERVER = 3
internal const val STEP_CAR_CONNECTED = 4
internal const val STEP_DONE = 5

/** First unfinished step, 1..4, or 5 when all are done. A running server proves developer mode is on. */
fun SetupProgress.currentStep(): Int = when {
    !permissionsGranted -> STEP_PERMISSIONS
    !(devModeConfirmed || serverRunning) -> STEP_DEVELOPER_MODE
    !serverRunning -> STEP_SERVER
    !carConnectedOnce -> STEP_CAR_CONNECTED
    else -> STEP_DONE
}
