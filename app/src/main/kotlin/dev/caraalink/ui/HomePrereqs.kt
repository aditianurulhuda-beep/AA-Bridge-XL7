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
