package dev.caraalink.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.aditixl7.R

/**
 * The once-per-version What's New popup. Non-dismissible by design: the
 * driver must pick OK (mark seen) or View all (mark seen + open the full
 * changelog), so [onSeen]/[onViewAll] are the only exits and the caller
 * marks the version seen on both paths.
 */
@Composable
fun WhatsNewDialog(notes: String, onSeen: () -> Unit, onViewAll: () -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.changelog_whats_new_title)) },
        text = { Text(notes) },
        confirmButton = {
            TextButton(onClick = onSeen) {
                Text(stringResource(R.string.changelog_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onViewAll) {
                Text(stringResource(R.string.changelog_view_all))
            }
        },
    )
}
