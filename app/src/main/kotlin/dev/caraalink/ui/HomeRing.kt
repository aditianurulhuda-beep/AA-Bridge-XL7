package dev.caraalink.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import android.content.res.Configuration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.flow.StateFlow

private const val SEARCH_TICK_MS = 1_000L

private const val SEARCH_STAGE_EARLY_END_SEC = 15L
private const val SEARCH_STAGE_MID_END_SEC = 45L
private const val SECONDS_PER_MINUTE = 60L


internal fun formatElapsed(sec: Long): String =
    "%d:%02d".format(java.util.Locale.ROOT, sec / SECONDS_PER_MINUTE, sec % SECONDS_PER_MINUTE)

/** Staged instruction shown while searching/connecting, by elapsed seconds. */
internal fun searchStageRes(elapsedSec: Long): Int = when {
    elapsedSec < SEARCH_STAGE_EARLY_END_SEC -> R.string.home_search_car_hint
    elapsedSec < SEARCH_STAGE_MID_END_SEC -> R.string.home_search_stage_mid
    else -> R.string.home_search_stage_late
}


private data class StateRingSpec(
    val mode: RingMode,
    val icon: Painter,
    val labelRes: Int,
    val clickable: Boolean,
)

/** The start/stop ring for [state]; tapping it reports through [onTap] (handled once by the parent). */
@Composable
private fun StateRing(
    state: HomeState,
    ready: Boolean,
    onTap: (HomeState) -> Unit,
    speedKmhFlow: StateFlow<Float>? = null,
) {
    val car = painterResource(R.drawable.ic_start_stop)
    val spec = when (state) {
        HomeState.READY -> StateRingSpec(
            RingMode.IDLE, car,
            if (ready) R.string.ring_ready else R.string.ring_ready_setup,
            clickable = true,
        )
        HomeState.SEARCHING -> StateRingSpec(RingMode.SEARCHING, car, R.string.ring_searching, clickable = true)
        HomeState.CONNECTING -> StateRingSpec(RingMode.CONNECTING, car, R.string.ring_connecting, clickable = true)
        HomeState.CONNECTED -> StateRingSpec(RingMode.FULL, car, R.string.ring_connected, clickable = true)
        HomeState.NOT_FOUND -> StateRingSpec(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Refresh),
            R.string.ring_not_found,
            clickable = true,
        )
        HomeState.WIFI_OFF -> StateRingSpec(
            RingMode.ALERT,
            rememberVectorPainter(Icons.Rounded.Warning),
            R.string.ring_wifi_off,
            clickable = false,
        )
    }

    if (state == HomeState.CONNECTED && speedKmhFlow != null) {
        SpeedometerRing(
            speedKmhFlow = speedKmhFlow,
            modifier = Modifier.testTag(UiTags.HOME_RING),
            onClick = { onTap(state) },
        )
    } else {
        StatusRing(
            spec.mode,
            spec.icon,
            stringResource(spec.labelRes),
            modifier = Modifier.testTag(UiTags.HOME_RING),
            onClick = if (spec.clickable) ({ onTap(state) }) else null,
        )
    }
}


/**
 * Elapsed seconds since the current SEARCHING/CONNECTING run began,
 * ticking once a second; resets when the state leaves searching.
 */
@Composable
private fun rememberSearchElapsedSec(state: HomeState): Long {
    var startMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableLongStateOf(0L) }
    val searching = state == HomeState.SEARCHING || state == HomeState.CONNECTING
    LaunchedEffect(state) {
        if (!searching) {
            startMs = 0L
            elapsedSec = 0L
        }
    }
    rememberPolling(SEARCH_TICK_MS, active = searching) {
        if (startMs == 0L) startMs = System.currentTimeMillis()
        elapsedSec = (System.currentTimeMillis() - startMs) / SEARCH_TICK_MS
    }
    return elapsedSec
}


/** Running elapsed timer plus the staged instruction while searching/connecting. */
@Composable
private fun SearchHint(state: HomeState, elapsedSec: Long) {
    if (state == HomeState.SEARCHING || state == HomeState.CONNECTING) {
        val stageRes = searchStageRes(elapsedSec)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.home_search_elapsed, formatElapsed(elapsedSec)),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(stageRes),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Muted,
            textAlign = TextAlign.Center,
        )
    }
}

/** Ring plus its title/body block, shared by portrait and landscape. */
@Suppress("LongParameterList")
@Composable
internal fun RingTitleBlock(
    state: HomeState,
    missingText: String?,
    hotspotHint: Boolean,
    title: String,
    onRingTap: (HomeState) -> Unit,
    hintRes: Int? = null,
    speedKmhFlow: StateFlow<Float>? = null,
) {
    val context = LocalContext.current
    val portrait = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    val searchElapsedSec = rememberSearchElapsedSec(state)
    StateRing(state, missingText == null, onRingTap, speedKmhFlow)
    Spacer(Modifier.height(if (portrait) 22.dp else 8.dp))
    Text(
        title,
        modifier = Modifier.testTag(UiTags.HOME_TITLE),
        style = if (portrait) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
        color = Dash.Text,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        stringResource(state.bodyRes()),
        style = if (portrait) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        color = Dash.Muted,
        textAlign = TextAlign.Center,
    )
    if (missingText != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            missingText,
            style = MaterialTheme.typography.bodySmall,
            color = Dash.Amber,
            textAlign = TextAlign.Center,
        )
    }
    if (hintRes != null) {
        Spacer(Modifier.height(6.dp))
        HomeHintText(hintRes)
    }
    SearchHint(state, searchElapsedSec)
    if (hotspotHint && !AppSettings.isLanReady(context)) {
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.home_hotspot_required_body),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Amber,
            textAlign = TextAlign.Center,
        )
    }
}
