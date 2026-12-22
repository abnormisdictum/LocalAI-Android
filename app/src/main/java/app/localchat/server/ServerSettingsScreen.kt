package app.localchat.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.core.all
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.EmptyState
import app.localchat.ui.Hint
import app.localchat.ui.LocalDevMode
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter

/** Icons of the setting groups, in the catalog's order. */
private val groupIcons = listOf(
    Icons.AutoMirrored.Outlined.Chat, Icons.Outlined.Memory, Icons.AutoMirrored.Outlined.MenuBook, Icons.Outlined.SystemUpdateAlt,
    Icons.Outlined.CleaningServices, Icons.Outlined.Security, Icons.Outlined.Hub, Icons.Outlined.BugReport, Icons.Outlined.MoreHoriz,
)

/** The server's settings in folding groups: everyday ones only, or all of them in developer mode. Save sends the changes at once. */
@Composable
fun ServerSettingsScreen(http: Http, onBack: () -> Unit) {
    val dev = LocalDevMode.current
    val remote = rememberRemote { ServerSettings.load(http) }
    var changed by rememberSaveable { mutableStateOf(emptyMap<String, Any>()) }
    val groups = SettingsCatalog.arrange(remote.data.orEmpty(), all = dev)
    Section(tr("Server settings"), onBack, remote, edited = changed.isNotEmpty(), button = {
        if (changed.isNotEmpty()) {
            ActionButton(tr("Save changes"), Icons.Outlined.Save) { remote.act { ServerSettings.save(http, typed(remote.data.orEmpty(), changed)); changed = emptyMap() } }
        }
    }) {
        if (remote.data != null && groups.isEmpty()) EmptyState(Icons.Outlined.Tune, tr("There is nothing to change here. Turn on Developer mode in Settings to see every setting."))
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!dev && groups.isNotEmpty()) item { Hint(tr("These are the settings most people need. Turn on Developer mode in Settings to see all of them.")) }
            itemsIndexed(groups, key = { _, (group, _) -> group.title }) { index, (group, settings) ->
                val count = settings.size.let { if (it == 1) tr("1 setting") else tr("{} settings", it) }
                Panel(group.title, groupIcons[SettingsCatalog.groups.indexOf(group)], count, startOpen = !dev || index == 0) {
                    settings.forEach { setting ->
                        SettingRow(setting, changed[setting.key] ?: setting.value, dev) { changed = changed + (setting.key to it) }
                    }
                }
            }
        }
    }
}

/** A switch for a yes/no setting, a field for anything else; developer mode adds the server's name for it. [value] is what it is set to here. */
@Composable
private fun SettingRow(setting: Setting, value: Any, dev: Boolean, onChange: (Any) -> Unit) {
    val key = setting.key
    val wrong = setting.value is Number && number(value.toString()) == null
    val help = listOf(SettingsCatalog.help(key), key.takeIf { dev }.orEmpty()).filter(String::isNotBlank).joinToString("\n")
    if (value is Boolean) {
        SwitchRow(SettingsCatalog.name(key), help, on = value, onSet = onChange)
    } else {
        OutlinedTextField(
            value.toString(),
            { onChange(it) },
            label = { Text(SettingsCatalog.name(key)) },
            isError = wrong,
            supportingText = (if (wrong) tr("Enter a number.") else help).takeIf { it.isNotBlank() }?.let { { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (setting.value is Number) KeyboardType.Decimal else KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun number(text: String): Number? = text.trim().let { it.toLongOrNull() ?: it.toDoubleOrNull()?.takeIf(Double::isFinite) }

/** Turns edited text back into numbers where the server had a number; nothing is saved while one of them isn't a number. */
private fun typed(original: List<Setting>, changed: Map<String, Any>): List<Setting> = original.mapNotNull { setting ->
    val edit = changed[setting.key] ?: return@mapNotNull null
    Setting(setting.key, if (setting.value is Number) checkNotNull(number(edit.toString())) { tr("“{}” needs a number. Nothing was saved yet.", SettingsCatalog.name(setting.key)) } else edit)
}
