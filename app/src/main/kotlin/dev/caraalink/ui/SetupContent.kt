package dev.caraalink.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import android.util.Log

@Composable
fun SetupContent(
    step: Int,
    context: Context,
    activity: Activity,
    onStepChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    var requested by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 24.dp)) {
        SetupTitleBlock()

        StepCard(
            1,
            state = permStepState(step),
            R.string.setup_perm_title,
            R.string.setup_perm_body,
        ) {
            GlowButton(stringResource(R.string.setup_perm_button), {
                Log.d("SetupScreen", "perm button tap: requested=$requested, activity=$activity")
                if (requested) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } else {
                    ActivityCompat.requestPermissions(activity, SETUP_PERMISSIONS, 0)
                    requested = true
                }
            })
        }
        if (step == 1) {
            Text(
                stringResource(R.string.setup_perm_required_to_skip),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        StepCard(
            2,
            state = serverStepState(step),
            R.string.setup_dev_title,
            if (step == STEP_SERVER) R.string.setup_server_waiting else R.string.setup_dev_body,
        ) {
            ServerStepContent(step = step, onOpenAa = { AndroidAutoServer.openSettings(context) }, onDevDone = {
                AppSettings.setDevModeConfirmed(context, true)
                onStepChange(STEP_SERVER)
            })
        }
        StepCard(
            CAR_CARD_NUMBER,
            state = carStepState(step),
            R.string.setup_car_title,
            R.string.setup_car_body,
        ) {
            // Intentionally real, outside the mock seam: mock is a Home post-setup aid;
            // Setup completion needs the real carConnectedOnce.
            TextButton(onClick = { startLan(context) }) { Text(stringResource(R.string.home_connect_wireless)) }
        }
        SetupFooter(step = step, context = context, onDone = onDone)
    }
}

@Composable
private fun SetupTitleBlock() {
    Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(R.string.setup_subtitle),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun SetupFooter(step: Int, context: Context, onDone: () -> Unit) {
    // Debug builds expose log export during setup; release hides it in About.
    if (BuildConfig.DEBUG) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SendLogsLink() }
    }
    Spacer(Modifier.height(12.dp))
    if (step > 1) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            DashLink(stringResource(R.string.setup_skip), {
                AppSettings.setSetupComplete(context, true)
                onDone()
            })
        }
    }
    Spacer(Modifier.height(24.dp))
}
