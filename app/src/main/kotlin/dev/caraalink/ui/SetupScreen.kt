package dev.caraalink.ui

import androidx.compose.ui.graphics.Color
import dev.caraalink.ui.theme.Dash
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val SETUP_PERMISSIONS = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.RECORD_AUDIO)
}.toTypedArray()

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

fun permissionsGranted(context: Context): Boolean {
    val hasLocation = context.granted(Manifest.permission.ACCESS_COARSE_LOCATION) ||
        context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
    return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        hasLocation &&
        context.granted(Manifest.permission.RECORD_AUDIO) &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.granted(Manifest.permission.BLUETOOTH_CONNECT))
}

private fun progress(context: Context, serverRunning: Boolean) = SetupProgress(
    permissionsGranted = permissionsGranted(context),
    devModeConfirmed = AppSettings.devModeConfirmed(context),
    serverRunning = serverRunning,
    carConnectedOnce = AppSettings.carConnectedOnce(context),
)

@Composable
fun SetupScreen(onDone: () -> Unit, activity: android.app.Activity) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(progress(context, serverRunning = false).currentStep()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Re-check everything while visible: permissions change in system settings, the server in Android Auto.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                step = progress(context, running).currentStep()
                if (step == 5) {
                    AppSettings.setSetupComplete(context, true)
                    onDone()
                    return@repeatOnLifecycle
                }
                delay(2_000)
            }
        }
    }
    // The resume after the dialog re-runs the check above; this only marks that we asked.

    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
            BrandBar()
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.setup_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))

                StepCard(1, step, R.string.setup_perm_title, R.string.setup_perm_body) {
                    GlowButton(stringResource(R.string.setup_perm_button), {
                        android.util.Log.d("SetupScreen", "perm button tap: requested=$requested, activity=$activity")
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
                StepCard(2, step, R.string.setup_dev_title, R.string.setup_dev_body) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DevGuideRow(Icons.Rounded.Settings, stringResource(R.string.setup_dev_guide_1))
                            DevGuideRow(Icons.Rounded.MoreVert, stringResource(R.string.setup_dev_guide_2))
                            DevGuideRow(Icons.Rounded.Done, stringResource(R.string.setup_dev_guide_3))
                        }
                        GlowButton(stringResource(R.string.open_aa), { AndroidAutoServer.openSettings(context) })
                        TextButton(onClick = {
                            AppSettings.setDevModeConfirmed(context, true)
                            step = 3
                        }) { Text(stringResource(R.string.setup_dev_done)) }
                    }
                }
                StepCard(4, step, R.string.setup_car_title, R.string.setup_car_body) {
                    TextButton(onClick = { startLan(context) }) { Text(stringResource(R.string.home_connect_wireless)) }
                }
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
        }
    }
}

/** One checklist row: ticked when [number] < [current], highlighted with its action when it is [current]. */
@Composable
private fun StepCard(number: Int, current: Int, title: Int, body: Int, action: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val done = number < current
    val active = number == current
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        ),
        border = if (active) BorderStroke(1.5.dp, colors.primary) else null,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(32.dp).background(
                    when {
                        done -> colors.primary
                        active -> colors.primaryContainer
                        else -> colors.surfaceVariant
                    },
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        number.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (done || active) colors.onSurface else colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (active && action != null) {
                    Spacer(Modifier.height(12.dp))
                    action()
                }
            }
        }
    }
}


@Composable
private fun DevGuideRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = Dash.Teal, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
