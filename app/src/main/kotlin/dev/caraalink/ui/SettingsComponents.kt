package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.caraalink.ui.theme.Dash

@Composable
fun SettingsRow(
    icon: Painter,
    label: String,
    supporting: String? = null,
    tag: String? = null,
    onClick: () -> Unit,
) {
    // Each label reads in its own script's direction (the support row is Arabic on every phone) but
    // stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge.merge(own)) },
        supportingContent = supporting?.let {
            {
                Text(
                    it,
                    color = Dash.Muted,
                    style = LocalTextStyle.current.merge(own),
                )
            }
        },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .clickable(onClick = onClick)
            .let { if (tag != null) it.testTag(tag) else it },
    )
}

/** Remembers a preference-backed value in one call.
 *
 * Replaces the repeated `remember { mutableStateOf(AppSettings…) }` at every row.
 */
@Composable
internal fun <T> rememberPrefState(get: () -> T): MutableState<T> =
    remember { mutableStateOf(get()) }

/** One dropdown option: the value it selects and its label. */
internal data class EnumOption<T>(val value: T, val labelRes: Int)

/**
 * The one dropdown-row pattern: a [DashGroup] row showing [summary] for the
 * current [value], expanding to a radio list of [options]. Selecting calls
 * [onSelect] (which persists) and collapses the list.
 */
@Composable
internal fun <T> EnumSettingRow(
    titleRes: Int,
    value: T,
    options: List<EnumOption<T>>,
    summary: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            },
            supportingContent = {
                Text(
                    summary(value),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingContent = { Text("▼", style = MaterialTheme.typography.bodySmall, color = Dash.Muted) },
            modifier = Modifier.clickable(onClick = { show = !show }),
        )
        if (show) {
            Column(Modifier.widthIn(240.dp)) {
                options.forEach { option ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(stringResource(option.labelRes), style = MaterialTheme.typography.bodyMedium)
                        },
                        leadingContent = { RadioDot(value == option.value) },
                        modifier = Modifier.clickable(onClick = {
                            onSelect(option.value)
                            show = false
                        }),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RadioDot(selected: Boolean) {
    val color = if (selected) Dash.Success else Dash.Muted
    Box(
        Modifier.size(14.dp)
            .background(if (selected) color else Color.Transparent, CircleShape)
            .border(1.5.dp, color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
        }
    }
}

@Composable
internal fun AdvancedSwitchRow(titleRes: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge) },
            trailingContent = {
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            },
        )
    }
}

@Composable
internal fun AdvancedNumberRow(titleRes: Int, value: Int, onSave: (Int) -> Unit) {
    // Draft text stays local (typing must not snap back) but re-syncs when
    // the saved value changes underneath (mode switch, profile load).
    var text by remember(value) { mutableStateOf(value.toString()) }
    val focusManager = LocalFocusManager.current
    DashGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { v -> text = v },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Number),
                keyboardActions = KeyboardActions(onDone = {
                    text.toIntOrNull()?.let(onSave)
                    focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
