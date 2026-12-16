package dev.caraalink.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.settings.CarProfiles

/** Car profiles: load / delete / save, migrated from the legacy settings screen. */
@Composable
internal fun CarProfilesRow(onProfileLoaded: () -> Unit) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    DashGroup {
        SettingsRow(
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.car_profiles_title),
        ) { show = true }
    }
    if (show) {
        var profiles by remember { mutableStateOf(CarProfiles.listProfiles(context)) }
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(stringResource(R.string.car_profiles_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    profiles.forEach { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                CarProfiles.loadProfile(context, name)
                                onProfileLoaded()
                                val msg = context.getString(R.string.profile_loaded, name)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                show = false
                            }) { Text(stringResource(R.string.profile_load)) }
                            TextButton(onClick = {
                                CarProfiles.deleteProfile(context, name)
                                profiles = CarProfiles.listProfiles(context)
                                val msg = context.getString(R.string.profile_deleted, name)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }) { Text(stringResource(R.string.profile_delete)) }
                        }
                    }
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profile_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        CarProfiles.saveProfile(context, newName.trim())
                        profiles = CarProfiles.listProfiles(context)
                        newName = ""
                    }
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { show = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
