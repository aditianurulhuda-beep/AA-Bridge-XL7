package dev.caraalink.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.update.ChangelogRepository

@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val notes = ChangelogRepository.loadAll(context)
    SubScreen(stringResource(R.string.changelog_title), onBack) {
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            items(notes) { note ->
                Column(Modifier.padding(vertical = 12.dp)) {
                    Text(
                        note.version + (note.date?.let { "  •  $it" } ?: ""),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    note.notes.split("\n").forEach { line ->
                        if (line.isNotBlank()) {
                            Text(line, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
            if (notes.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.changelog_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}