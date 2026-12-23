package app.localchat.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.models
import app.localchat.core.number
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.AskText
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalDevMode
import app.localchat.ui.MultiPick
import app.localchat.ui.OneOf
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Picker
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.amount
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter

/** The settings most people need, in this order. */
private val COMMON = listOf("context_size", "gpu_layers", "reasoning_effort", "parameters.temperature", "description")

/** One installed model: how it is, its settings, and what its engine wrote. */
@Composable
fun ModelScreen(http: Http, name: String, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val remote = rememberRemote { ModelDetails.of(http, name) to true }
    var changes by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    val options = rememberRemote { ModelDetails.options(http) }
    Section(name, onBack, remote, edited = changes.isNotEmpty(), actions = { DeleteButton(name) { remote.finish { Models.remove(http, name); onBack() } } }, button = {
        if (changes.isNotEmpty()) ActionButton(tr("Save changes"), Icons.Outlined.Save) {
            remote.act {
                val byPath = options.data.orEmpty().associateBy(Option::path)
                val values = changes.mapValues { (path, text) -> value(byPath.getValue(path), text) }
                ModelDetails.set(http, name, values)
                changes = emptyMap()
            }
        }
    }) {
        val details = (remote.data ?: return@Section).first ?: return@Section Hint(tr("This model is gone."))
        Tabs(tab, tr("Overview"), tr("Settings"), tr("Log")) { tab = it }
        when (tab) {
            0 -> Overview(http, details) { work -> remote.act { work() } }
            1 -> Settings(http, details, options, changes, { path, text -> changes = if (text == null) changes - path else changes + (path to text) }) { work -> remote.act { work() } }
            else -> Stack { ModelLog(http, name) }
        }
    }
}

/** What was typed as the setting's own kind; nothing is saved while one of them isn't that. */
private fun value(option: Option, text: String): Any = if (option.type == "bool") text == "true" else checkNotNull(ModelDetails.typed(option, text)) { tr("“{}” needs a number. Nothing was saved yet.", option.label) }

@Composable
private fun Overview(http: Http, details: ModelDetails, act: (suspend () -> Unit) -> Unit) = Stack {
    val model = details.model
    Tray {
        Text(if (model.disabled) tr("Off") else if (model.loaded) tr("Loaded") else tr("Not loaded"), style = MaterialTheme.typography.titleMedium)
        Hint((model.uses + model.backend).filter(String::isNotEmpty).joinToString(" · "))
        if (details.memory > 0) PanelRow(tr("Needs {} of memory", amount(details.memory)), if (details.fits) tr("Fits this machine") else tr("More than this machine has"), Icons.Outlined.Memory)
        if (!model.disabled) {
            if (model.loaded) SideButton(tr("Unload"), Icons.Outlined.Eject) { act { Models.unload(http, model.id) } }
            else SideButton(tr("Load now"), Icons.Outlined.PlayArrow) { act { Models.load(http, model.id) } }
        }
    }
    Tray {
        SwitchRow(tr("On"), tr("Off keeps its files, but nobody can use it."), Icons.Outlined.PowerSettingsNew, !model.disabled) { act { Models.setEnabled(http, model.id, it) } }
        SwitchRow(tr("Keep loaded"), tr("Never unload to make room"), Icons.Outlined.PushPin, model.pinned) { act { Models.setPinned(http, model.id, it) } }
        details.held?.let { held -> SwitchRow(tr("Hold this version"), tr("Skip updates"), Icons.Outlined.Lock, held) { act { ModelDetails.hold(http, model.id, it) } } }
    }
    Routing(http, details, act)
}

@Composable
private fun Routing(http: Http, details: ModelDetails, act: (suspend () -> Unit) -> Unit) = Tray(tr("Routing")) {
    val name = details.model.id
    var naming by rememberSaveable { mutableStateOf(false) }
    var backing by rememberSaveable { mutableStateOf(false) }
    val target = details.config.text("alias")
    if (target.isNotEmpty()) return@Tray Hint(tr("This is another name for {}.", target))
    details.chains.forEach { chain -> PanelRow(chain.name, tr("Uses {}", chain.targets.joinToString(" → ")), Icons.AutoMirrored.Outlined.AltRoute) { if (chain.active == name) Text(tr("In use"), style = MaterialTheme.typography.labelMedium) } }
    PanelRow(tr("If it fails"), tr("Make a model that uses this one, then another"), Icons.AutoMirrored.Outlined.AltRoute, onClick = { backing = true })
    PanelRow(tr("Other names"), details.names.joinToString(", ").ifEmpty { tr("None. Apps can ask for it by another name.") }, Icons.Outlined.Badge, onClick = { naming = true })
    if (naming) AskText(tr("Another name for {}", name), tr("Name"), Icons.Outlined.Badge, onDone = { naming = false; act { ModelDetails.call(http, name, it) } }, onDismiss = { naming = false }, action = tr("Add"))
    if (backing) BackUp(http, name, { backing = false }) { chain, targets -> backing = false; act { ModelDetails.chain(http, chain, targets) } }
}

/** Asks for the name of a model that answers with [first] or, when it fails, the next one picked. */
@Composable
private fun BackUp(http: Http, first: String, onDismiss: () -> Unit, onDone: (String, List<String>) -> Unit) {
    val models = rememberRemote { http.models() - first }
    var name by rememberSaveable { mutableStateOf("$first-safe") }
    var next by rememberSaveable { mutableStateOf(emptyList<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("If {} fails", first)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MultiPick(tr("Use, in the order you tap"), Icons.Outlined.Memory, models.data.orEmpty().associateWith { it }, next) { next = it }
                Field(name, { name = it }, tr("Name of the new model"), Icons.Outlined.Badge)
                Hint(tr("Pick the new model in a chat to be on the safe side."))
            }
        },
        confirmButton = { TextButton(onClick = { onDone(name.trim(), listOf(first) + next) }, enabled = name.isNotBlank() && next.isNotEmpty()) { Text(tr("Make it")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun Settings(http: Http, details: ModelDetails, options: Remote<List<Option>>, changes: Map<String, String>, onChange: (String, String?) -> Unit, act: (suspend () -> Unit) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    var words by rememberSaveable { mutableStateOf("") }
    val dev = LocalDevMode.current
    Status(options)
    val simple = options.data.orEmpty().filter(Option::simple)
    val row = @Composable { option: Option -> OptionRow(option, details.value(option), changes[option.path], dev) { onChange(option.path, it) } }
    LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OneOf(listOf(false to tr("Common settings"), true to tr("All")), all, { all = it }) }
        if (!all) items(COMMON.mapNotNull { path -> simple.find { it.path == path } }, key = Option::path) { row(it) }
        else {
            item { FilterField(words, { words = it }, tr("Find a setting")) }
            val shown = simple.filter { (dev || !it.advanced || words.isNotBlank()) && (words.isBlank() || words.trim() in it.label + it.about + it.path || it.label.contains(words.trim(), true)) }
            shown.groupBy(Option::section).forEach { (section, options) ->
                item(key = "section $section") { ListHeader(section) }
                items(options, key = Option::path) { row(it) }
            }
            if (dev) item { RawSettings(http, details.model.id, act) }
        }
    }
}

/** One setting: a switch, a choice or a field, with the server's explanation. [text] is what was changed here, not saved yet. */
@Composable
private fun OptionRow(option: Option, value: Any?, text: String?, dev: Boolean, onChange: (String?) -> Unit) {
    val now = text ?: ModelDetails.shown(value)
    val about = listOf(option.about, option.path.takeIf { dev }.orEmpty()).filter(String::isNotEmpty).joinToString("\n")
    val set = { next: String -> onChange(next.takeIf { it != ModelDetails.shown(value) }) }
    when {
        option.type == "bool" -> SwitchRow(option.label, about, on = now == "true") { set(it.toString()) }
        option.choices.isNotEmpty() -> Column { Picker(option.label, Icons.Outlined.Tune, now, option.choices + if (now in option.choices) emptyMap() else mapOf(now to now.ifEmpty { tr("Automatic") })) { set(it) }; Hint(about) }
        else -> OutlinedTextField(
            now, set,
            label = { Text(option.label) },
            placeholder = { Text(tr("Automatic")) },
            supportingText = { Text(about) },
            isError = now.isNotEmpty() && ModelDetails.typed(option, now) == null,
            keyboardOptions = KeyboardOptions(keyboardType = if (option.type == "int" || option.type == "float") KeyboardType.Decimal else KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The settings as LocalAI keeps them, for those who know them. */
@Composable
private fun RawSettings(http: Http, name: String, act: (suspend () -> Unit) -> Unit) {
    val raw = rememberRemote { ModelDetails.raw(http, name) }
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    Panel(tr("Raw settings (YAML)"), Icons.Outlined.Code, startOpen = false) {
        Status(raw)
        val now = text ?: raw.data ?: return@Panel
        OutlinedTextField(now, { text = it }, textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth())
        SideButton(tr("Save the raw settings"), Icons.Outlined.Save, enabled = now != raw.data) { act { ModelDetails.setRaw(http, name, now); text = null; raw.reload() } }
    }
}
