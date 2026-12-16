package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.ServerConfig
import app.localchat.ServerSettings
import app.localchat.Setting
import app.localchat.SettingsCatalog

/** Icons of the setting groups, in the catalog's order. */
private val groupIcons = listOf(
    Icons.AutoMirrored.Outlined.Chat, Icons.Outlined.Memory, Icons.AutoMirrored.Outlined.MenuBook, Icons.Outlined.SystemUpdateAlt,
    Icons.Outlined.CleaningServices, Icons.Outlined.Security, Icons.Outlined.Hub, Icons.Outlined.BugReport, Icons.Outlined.MoreHoriz,
)

/** The server's settings in folding groups: everyday ones only, or all of them in developer mode. Save sends the changes at once. */
@Composable
fun ServerSettingsScreen(config: ServerConfig, onBack: () -> Unit) {
    val dev = LocalDevMode.current
    val remote = rememberRemote { ServerSettings.load(config) }
    var changed by remember { mutableStateOf(emptyMap<String, Any>()) }
    val groups = SettingsCatalog.arrange(remote.data.orEmpty(), all = dev)
    Section("Server settings", onBack, remote, button = {
        if (changed.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { remote.act { ServerSettings.save(config, typed(remote.data.orEmpty(), changed)); changed = emptyMap() } },
                icon = { Icon(Icons.Outlined.Save, null) },
                text = { Text("Save changes") },
            )
        }
    }) {
        if (remote.data != null && groups.isEmpty()) EmptyState(Icons.Outlined.Tune, "There is nothing to change here. Turn on Developer mode in Settings to see every setting.")
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!dev && groups.isNotEmpty()) item { Hint("These are the settings most people need. Turn on Developer mode in Settings to see all of them.") }
            itemsIndexed(groups, key = { _, (group, _) -> group.title }) { index, (group, settings) ->
                val count = settings.size.let { if (it == 1) "1 setting" else "$it settings" }
                Panel(group.title, groupIcons[SettingsCatalog.groups.indexOf(group)], count, startOpen = !dev || index == 0) {
                    settings.forEach { setting ->
                        SettingRow(setting.key, changed[setting.key] ?: setting.value, dev) { changed = changed + (setting.key to it) }
                    }
                }
            }
        }
    }
}

/** A switch for a yes/no setting, a field for anything else; developer mode adds the server's name for it. */
@Composable
private fun SettingRow(key: String, value: Any, dev: Boolean, onChange: (Any) -> Unit) {
    val help = listOf(SettingsCatalog.help(key), key.takeIf { dev }.orEmpty()).filter(String::isNotBlank).joinToString("\n")
    if (value is Boolean) {
        PanelRow(SettingsCatalog.name(key), help, trailing = { Switch(value, onCheckedChange = onChange) })
    } else {
        OutlinedTextField(
            value.toString(),
            { onChange(it) },
            label = { Text(SettingsCatalog.name(key)) },
            supportingText = help.takeIf { it.isNotBlank() }?.let { { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (value is Number) KeyboardType.Decimal else KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Turns edited text back into numbers where the server had a number; text that is not a number is left out. */
private fun typed(original: List<Setting>, changed: Map<String, Any>): List<Setting> = original.mapNotNull { setting ->
    val edit = changed[setting.key] ?: return@mapNotNull null
    val value = if (setting.value is Number) edit.toString().let { it.toLongOrNull() ?: it.toDoubleOrNull() } else edit
    value?.let { Setting(setting.key, it) }
}
