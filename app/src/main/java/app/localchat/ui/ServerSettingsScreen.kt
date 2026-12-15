package app.localchat.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.ServerConfig
import app.localchat.ServerSettings
import app.localchat.Setting

/** The server's runtime settings. Changes are kept here until Save sends them all at once. */
@Composable
fun ServerSettingsScreen(config: ServerConfig, onBack: () -> Unit) {
    val remote = rememberRemote { ServerSettings.load(config) }
    var changed by remember { mutableStateOf(emptyMap<String, Any>()) }
    Section("Server settings", onBack, remote, actions = {
        TextButton(
            onClick = { remote.act { ServerSettings.save(config, typed(remote.data.orEmpty(), changed)); changed = emptyMap() } },
            enabled = changed.isNotEmpty() && !remote.busy,
        ) {
            Icon(Icons.Outlined.Save, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
            Text("Save")
        }
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Tune, "This server shares no settings.")
        LazyColumn {
            items(remote.data.orEmpty(), key = { it.key }) { setting ->
                val value = changed[setting.key] ?: setting.value
                SettingRow(setting.key, value) { changed = changed + (setting.key to it) }
            }
        }
    }
}

/** A switch for a yes/no setting, a text field for anything else. */
@Composable
private fun SettingRow(key: String, value: Any, onChange: (Any) -> Unit) {
    val label = key.replace('_', ' ').replaceFirstChar(Char::uppercase)
    if (value is Boolean) {
        Item(label, Icons.Outlined.ToggleOn, trailing = { Switch(value, onCheckedChange = onChange) })
    } else {
        OutlinedTextField(
            value.toString(),
            { onChange(it) },
            label = { Text(label) },
            leadingIcon = { Icon(if (value is Number) Icons.Outlined.Numbers else Icons.Outlined.TextFields, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/** Turns edited text back into numbers where the server had a number; text that is not a number is left out. */
private fun typed(original: List<Setting>, changed: Map<String, Any>): List<Setting> = original.mapNotNull { setting ->
    val edit = changed[setting.key] ?: return@mapNotNull null
    val value = if (setting.value is Number) edit.toString().let { it.toLongOrNull() ?: it.toDoubleOrNull() } else edit
    value?.let { Setting(setting.key, it) }
}
