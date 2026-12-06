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

@Composable
fun WorkflowStepper(serverRunning: Boolean, connection: ConnectionSnapshot, hotspotEnabled: Boolean, bluetoothEnabled: Boolean) {
    val s1 = serverRunning
    val s2 = hotspotEnabled
    val s3 = bluetoothEnabled
    val s4 = connection.link != CarLink.NONE
    val s5 = connection.phase.isCarConnected()
    val active = when {
        !s1 -> 0
        !s2 -> 1
        !s3 -> 2
        !s4 -> 3
        !s5 -> 4
        else -> 5
    }

    val p1 by animateFloatAsState(if (s1) 1f else 0f, tween(600), label = "p1")
    val p2 by animateFloatAsState(if (s2) 1f else 0f, tween(600), label = "p2")
    val p3 by animateFloatAsState(if (s3) 1f else 0f, tween(600), label = "p3")
    val p4 by animateFloatAsState(if (s4) 1f else 0f, tween(600), label = "p4")

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        StageIcon(R.drawable.ic_aa_server, s1, active == 0)
        ProgressBar(p1)
        StageIcon(R.drawable.ic_hotspot, s2, active == 1)
        ProgressBar(p2)
        StageIcon(R.drawable.ic_bluetooth, s3, active == 2)
        ProgressBar(p3)
        StageIcon(R.drawable.ic_wifi, s4, active == 3)
        ProgressBar(p4)
        StageIcon(R.drawable.ic_car, s5, active == 4)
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
        androidx.compose.material3.Icon(painterResource(res), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ProgressBar(progress: Float) {
    Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF34444A))) {
        Box(Modifier.fillMaxWidth(progress).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (progress > 0.99f) Color(0xFF22C55E) else Dash.Teal))
    }
}

fun workflowHint(state: HomeState, serverRunning: Boolean, hotspotEnabled: Boolean, bluetoothEnabled: Boolean, connection: ConnectionSnapshot): Int = when {
    !serverRunning -> R.string.hint_turn_on_aa_server
    !hotspotEnabled -> R.string.hint_turn_on_hotspot
    !bluetoothEnabled -> R.string.hint_turn_on_bluetooth
    connection.link == CarLink.NONE -> R.string.hint_connect_headunit
    else -> when (state) {
        HomeState.SEARCHING, HomeState.CONNECTING -> R.string.hint_searching
        HomeState.NEEDS_TAP -> R.string.hint_needs_tap
        HomeState.NOT_FOUND -> R.string.hint_not_found
        HomeState.WIFI_OFF -> R.string.hint_wifi_off
        else -> R.string.hint_ready
    }
}