package dev.caraalink.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.ui.theme.Dash

data class WorkflowStage(val iconRes: Int, val done: Boolean)

@Composable
fun WorkflowStepper(
    serverRunning: Boolean,
    connection: ConnectionSnapshot,
    hotspotEnabled: Boolean,
    bluetoothEnabled: Boolean,
    connectionMode: String = "wireless",
    lanMode: String = "hotspot",
    wifiEnabled: Boolean = false,
) {
    val wireless = connectionMode == "wireless"
    val networkEnabled = if (lanMode == "wifi") wifiEnabled else hotspotEnabled
    val networkIcon = if (lanMode == "wifi") R.drawable.ic_wifi else R.drawable.ic_hotspot

    val stages = mutableListOf<WorkflowStage>()
    stages.add(WorkflowStage(R.drawable.ic_aa_server, serverRunning))
    if (wireless) {
        stages.add(WorkflowStage(networkIcon, networkEnabled))
        stages.add(WorkflowStage(R.drawable.ic_bluetooth, bluetoothEnabled))
    }
    stages.add(WorkflowStage(R.drawable.ic_car, connection.link != CarLink.NONE))
    stages.add(WorkflowStage(R.drawable.ic_car, connection.phase.isCarConnected()))

    val active = stages.indexOfFirst { !it.done }.let { if (it == -1) stages.size else it }

    val progresses = stages.dropLast(1).mapIndexed { i, _ ->
        animateFloatAsState(if (stages[i].done) 1f else 0f, tween(600), label = "p$i")
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stages.forEachIndexed { index, stage ->
            StageIcon(stage.iconRes, stage.done, active == index)
            if (index < stages.size - 1) {
                ProgressBar(progresses[index].value)
            }
        }
    }
}

@Composable
private fun StageIcon(res: Int, done: Boolean, active: Boolean) {
    val color = when {
        done -> Dash.Teal
        active -> Dash.Amber
        else -> Color(0xFF34444A)
    }
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(
            painterResource(res),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ProgressBar(progress: Float) {
    Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF34444A))) {
        Box(
            Modifier.fillMaxWidth(progress).height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(if (progress > 0.99f) Color(0xFF22C55E) else Dash.Teal),
        )
    }
}

fun workflowHint(
    state: HomeState,
    serverRunning: Boolean,
    hotspotEnabled: Boolean,
    bluetoothEnabled: Boolean,
    connection: ConnectionSnapshot,
    connectionMode: String = "wireless",
    lanMode: String = "hotspot",
    wifiEnabled: Boolean = false,
): Int = when {
    !serverRunning -> R.string.hint_turn_on_aa_server
    connectionMode == "wireless" &&
        !(if (lanMode == "wifi") wifiEnabled else hotspotEnabled) -> R.string.hint_turn_on_hotspot
    connectionMode == "wireless" && !bluetoothEnabled -> R.string.hint_turn_on_bluetooth
    connection.link == CarLink.NONE -> R.string.hint_connect_headunit
    else -> when (state) {
        HomeState.SEARCHING, HomeState.CONNECTING -> R.string.hint_searching
        HomeState.NEEDS_TAP -> R.string.hint_needs_tap
        HomeState.NOT_FOUND -> R.string.hint_not_found
        HomeState.WIFI_OFF -> R.string.hint_wifi_off
        else -> R.string.hint_ready
    }
}
