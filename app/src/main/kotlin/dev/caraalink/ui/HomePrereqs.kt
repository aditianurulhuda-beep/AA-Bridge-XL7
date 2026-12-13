package dev.caraalink.ui

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.wireless.LanNetworkMode

/** Prerequisite snapshot the home hint reasons about. */
data class HomePrereqs(
    val serverRunning: Boolean,
    val bluetoothEnabled: Boolean,
    val wireless: Boolean,
    val detectedMode: LanNetworkMode,
)

/** A prerequisite the guided home flow can send the user to system settings for. */
enum class PrereqStep { SERVER, NETWORK, BLUETOOTH }

/** What the guided prereq flow should do when home (re)enters RESUMED. */
sealed interface PrereqFlowDecision {
    /** Open the settings for [step] and wait for the user to come back. */
    data class Open(val step: PrereqStep) : PrereqFlowDecision

    /** End the flow on Home: every prereq is satisfied. */
    object Finish : PrereqFlowDecision

    /** End the flow with the hotspot hint: network detection gave up (see [prereqFlowDecision]). */
    object FinishWithHotspotHint : PrereqFlowDecision

    /**
     * End the flow on Home: the user backed out of the awaited settings
     * without satisfying that step. Reopening it would trap them in a loop
     * with no way back to Home except killing the app.
     */
    object Cancel : PrereqFlowDecision
}

/** First missing prereq in flow order (server, network, Bluetooth), or null when all hold. */
fun firstMissingPrereq(
    serverRunning: Boolean,
    modeReady: Boolean,
    bluetoothEnabled: Boolean,
): PrereqStep? = when {
    !serverRunning -> PrereqStep.SERVER
    !modeReady -> PrereqStep.NETWORK
    !bluetoothEnabled -> PrereqStep.BLUETOOTH
    else -> null
}

/**
 * Decide the guided flow for one RESUMED entry, from *fresh* prereq values.
 *
 * [awaitedStep] is the step whose settings the user was sent to, or null when
 * the flow was just started by tapping the ring. When the awaited step is
 * not yet satisfied, the flow ends instead of reopening the same settings:
 * the AA server step is the reported case — the user starts the server in
 * Gearhead, comes back, and must land on Home (advancing to the next missing
 * step) rather than being thrown back into Gearhead. NETWORK is the one
 * exception, kept from the old behaviour: hotspot detection is unreliable,
 * so an unsatisfied network step falls through to Bluetooth or the hint.
 */
fun prereqFlowDecision(
    awaitedStep: PrereqStep?,
    serverRunning: Boolean,
    modeReady: Boolean,
    bluetoothEnabled: Boolean,
): PrereqFlowDecision {
    val awaitedSatisfied = when (awaitedStep) {
        null -> true
        PrereqStep.SERVER -> serverRunning
        PrereqStep.NETWORK -> modeReady
        PrereqStep.BLUETOOTH -> bluetoothEnabled
    }
    if (!awaitedSatisfied) {
        return when (awaitedStep) {
            PrereqStep.NETWORK -> when {
                !serverRunning -> PrereqFlowDecision.Open(PrereqStep.SERVER)
                !bluetoothEnabled -> PrereqFlowDecision.Open(PrereqStep.BLUETOOTH)
                else -> PrereqFlowDecision.FinishWithHotspotHint
            }
            // SERVER / BLUETOOTH still missing after the visit: cancel, stay on Home.
            else -> PrereqFlowDecision.Cancel
        }
    }
    val missing = firstMissingPrereq(serverRunning, modeReady, bluetoothEnabled)
    return if (missing == null) PrereqFlowDecision.Finish else PrereqFlowDecision.Open(missing)
}

/**
 * "Ready" means three slightly different things at the three entry
 * points; these named variants preserve each one's historical semantics
 * in one place instead of three inline copies drifting apart:
 *
 * - [homePrereqsReady]: the guided Home flow. A cable (USB) run needs
 *   only the AA server; a wireless run also needs a LAN and Bluetooth.
 * - [qsTilePrereqsReady]: the QS tile may arm standby. Server +
 *   Bluetooth only -- the LAN is deliberately NOT required (arming
 *   standby before the hotspot is on is the point; the watcher fires
 *   when the network later matches). Deciding otherwise is a product
 *   call, not a refactor call.
 * - standby's network gate: `standbyNetworkReady(StandbyInputs)` next
 *   to `standbyDecision` in the service, because it shares that input
 *   snapshot (idle link, LAN present, same network as last success,
 *   Bluetooth on, attempt budget not spent; server/cooldown are the
 *   decision function's own remaining gates).
 */
fun homePrereqsReady(
    serverRunning: Boolean,
    modeReady: Boolean,
    bluetoothEnabled: Boolean,
    usbMode: Boolean,
): Boolean = if (usbMode) {
    serverRunning
} else {
    serverRunning && modeReady && bluetoothEnabled
}

fun qsTilePrereqsReady(serverRunning: Boolean, bluetoothEnabled: Boolean): Boolean =
    serverRunning && bluetoothEnabled

/** The single next action the driver should take, as a hint string. */
fun workflowHint(
    state: HomeState,
    prereqs: HomePrereqs,
    connection: ConnectionSnapshot,
): Int = when {
    !prereqs.serverRunning -> dev.aditixl7.R.string.hint_turn_on_aa_server
    prereqs.wireless && prereqs.detectedMode == LanNetworkMode.NONE -> dev.aditixl7.R.string.hint_turn_on_hotspot
    prereqs.wireless && !prereqs.bluetoothEnabled -> dev.aditixl7.R.string.hint_turn_on_bluetooth
    connection.link == CarLink.NONE -> dev.aditixl7.R.string.hint_connect_headunit
    else -> when (state) {
        HomeState.SEARCHING, HomeState.CONNECTING -> dev.aditixl7.R.string.hint_searching
        HomeState.NOT_FOUND -> dev.aditixl7.R.string.hint_not_found
        HomeState.WIFI_OFF -> dev.aditixl7.R.string.hint_wifi_off
        else -> dev.aditixl7.R.string.hint_ready
    }
}
