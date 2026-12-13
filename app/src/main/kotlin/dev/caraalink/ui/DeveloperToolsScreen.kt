package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.aa.AaPreviewActivity
import dev.caraalink.diagnostics.ConnectionDiagnosticsActivity
import dev.caraalink.diagnostics.ConnectionHistory
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.TransportKind
import dev.caraalink.ui.theme.Dash
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MS_PER_SECOND = 1_000L
private const val TAG_DEV_TOOLS = "DeveloperTools"

/**
 * Developer tools as a Compose screen (migrated from the legacy tools
 * activity): log export/clear, the on-phone car preview, connection
 * diagnostics/history, and the roadmap connection metrics. The preview and
 * diagnostics activities stay separate screens; this page is the
 * settings-surface entry that used to launch them.
 */
@Composable
fun DeveloperToolsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var showHistory by remember { mutableStateOf(false) }
    SubScreen(
        stringResource(R.string.pref_developer_tools_title),
        onBack,
        tag = UiTags.DEV_TOOLS_SCREEN,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            DevToolsLogsGroup(context)
            DevToolsLinksGroup(context) { showHistory = true }
            SectionHeader(stringResource(R.string.dev_tools_metrics))
            DevToolsMetricsGroup(context)
        }
    }
    if (showHistory) {
        ConnectionHistoryDialog(onDismiss = { showHistory = false })
    }
}

@Composable
private fun DevToolsLogsGroup(context: Context) {
    DashGroup {
        SettingsRow(
            painterResource(R.drawable.ic_tune),
            stringResource(R.string.dev_tools_export_logs),
        ) {
            val logger = DiagnosticLogger(context, "app")
            val file = logger.latestLogFile()
            if (!file.exists() || file.length() == 0L) {
                Toast.makeText(context, R.string.dev_tools_no_logs, Toast.LENGTH_LONG).show()
            } else {
                Log.i(TAG_DEV_TOOLS, "exportLatestLog: sharing ${file.name} (${file.length()} bytes)")
                runCatching {
                    context.startActivity(
                        Intent.createChooser(
                            logger.shareFileIntent(file),
                            context.getString(R.string.dev_tools_share_logs),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.onFailure {
                    Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show()
                }
            }
        }
        SettingsRow(
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.dev_tools_clear_logs),
        ) {
            DiagnosticLogger.clearAll(context)
            Toast.makeText(context, R.string.dev_tools_logs_cleared, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun DevToolsLinksGroup(context: Context, onHistory: () -> Unit) {
    DashGroup {
        SettingsRow(
            painterResource(R.drawable.ic_car),
            stringResource(R.string.dev_tools_car_preview),
            supporting = stringResource(R.string.dev_tools_car_preview_desc),
        ) {
            context.startActivity(
                Intent(context, AaPreviewActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        SettingsRow(
            rememberVectorPainter(Icons.Rounded.Info),
            stringResource(R.string.dev_tools_connection_diagnostics),
        ) {
            context.startActivity(
                Intent(context, ConnectionDiagnosticsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        SettingsRow(
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.dev_tools_connection_history),
        ) { onHistory() }
    }
}

@Composable
private fun DevToolsMetricsGroup(context: Context) {
    DashGroup {
        TransportKind.entries.forEach { kind ->
            val summary = ConnectionMetrics.summary(context, kind)
            Text(
                stringResource(
                    R.string.dev_tools_metrics_line,
                    kind.name.lowercase(Locale.ROOT),
                    summary.attempts,
                    summary.firstAttemptSuccessPercent,
                    summary.avgTimeToStreamingMs / MS_PER_SECOND,
                    summary.avgTapsToConnected,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.Text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        Text(
            stringResource(
                R.string.dev_tools_metrics_standby,
                ConnectionMetrics.standbySuccesses(context),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = Dash.Text,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ConnectionHistoryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(ConnectionHistory.all(context)) }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dev_tools_connection_history)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (entries.isEmpty()) {
                    Text(stringResource(R.string.dev_tools_history_empty))
                } else {
                    entries.forEach { entry ->
                        val line = "${dateFormat.format(Date(entry.timestamp))}  ${entry.mode}  " +
                            "${entry.durationMs / MS_PER_SECOND}s"
                        Text(
                            line,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    ConnectionHistory.clear(context)
                    entries = emptyList()
                    onDismiss()
                },
            ) { Text(stringResource(R.string.dev_tools_history_clear)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
