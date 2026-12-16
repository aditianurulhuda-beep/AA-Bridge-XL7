package dev.caraalink.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The amber workflow hint, shared by both orientations' controls column. */
@Composable
internal fun HomeHintText(hintRes: Int) {
    Text(
        stringResource(hintRes),
        style = MaterialTheme.typography.bodySmall,
        color = Dash.Amber,
        textAlign = TextAlign.Center,
    )
}


/**
 * Mode/tiles + hint + actions + log link, shared by portrait and
 * landscape. Only the hint/actions order and portrait spacers differ:
 * landscape (SpaceEvenly column) has always shown actions above the
 * hint, portrait hint above actions.
 */
@Composable
internal fun HomeControls(
    ui: ModeTilesUi,
    state: HomeState,
    hintRes: Int?,
    portrait: Boolean,
) {
    ModeAndTiles(ui)
    if (portrait) {
        if (hintRes != null) {
            Spacer(Modifier.height(8.dp))
            HomeHintText(hintRes)
        }
        Spacer(Modifier.height(16.dp))
        HomeActions(state, ui.onRetry)
    } else {
        HomeActions(state, ui.onRetry)
        if (hintRes != null) {
            HomeHintText(hintRes)
        }
    }
    // Debug builds keep the log export on the home screen for testers.
    // Release builds tuck it away in Settings, About instead.
    if (BuildConfig.DEBUG) {
        SendLogsLink()
    }
}

/** The wordmark on screens without the settings gear. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
        Wordmark()
    }
}


/** The main and secondary actions; each state offers its own next step. */
@Composable
internal fun HomeActions(
    state: HomeState,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        // READY/SEARCHING/CONNECTING render nothing here (the toggles are
        // always-visible above); CONNECTED disconnects via the ring tap.
        HomeState.READY, HomeState.SEARCHING, HomeState.CONNECTING, HomeState.CONNECTED -> Unit
        HomeState.NOT_FOUND -> {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.home_still_failing_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
            )
        }
        HomeState.WIFI_OFF -> {
            AmberButton(
                stringResource(R.string.home_wifi_settings),
                {
                    context.startActivity(
                        Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )
            Spacer(Modifier.height(4.dp))
            DashLink(stringResource(R.string.home_try_again), onRetry)
        }
    }

}


/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink(ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(4.dp))
    DashLink(stringResource(R.string.home_send_logs)) {
        scope.launch {
            runCatching { withContext(ioDispatcher) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess {
                    context.startActivity(
                        Intent.createChooser(it, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}
