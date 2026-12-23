package app.localchat.routing

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.all
import app.localchat.core.models
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.Field
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.MainButton
import app.localchat.ui.OneOf
import app.localchat.ui.PanelRow
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

private class Routing(val routers: List<Router>, val choices: List<Choice>, val models: List<String>)

/** The models that pick a model for each message: what goes where, a place to try it, and what they chose lately. */
@Composable
fun RouterScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { Routing(Routers.list(http), Routers.choices(http), http.models()) }
    var editing by remember { mutableStateOf<Router?>(null) }
    var fresh by rememberSaveable { mutableStateOf(false) }
    Section(tr("Model router"), onBack, remote, edited = editing != null, button = {
        if (editing == null && remote.data != null) ActionButton(tr("New router"), Icons.Outlined.Add) { fresh = true; editing = Router("smart", listOf(Way("", "", "")), "") }
    }) {
        val data = remote.data ?: return@Section
        val now = editing
        Stack {
            if (now != null) return@Stack RouterForm(now, fresh, data.models - data.routers.map(Router::name).toSet(), !remote.busy, { editing = it }) { remote.act { Routers.save(http, now, fresh); editing = null; fresh = false } }
            if (data.routers.isEmpty()) Hint(tr("A router is a model of its own that hands each message to the one that suits it: a small one for short questions, a larger one for code. Pick it in a chat like any other."))
            data.routers.forEach { router ->
                Tray(router.name) {
                    Hint(tr("Picks a model for each message"))
                    router.ways.forEach { PanelRow(it.label, it.about) { Text(it.model) } }
                    if (router.otherwise.isNotEmpty()) PanelRow(tr("Everything else"), "") { Text(router.otherwise) }
                    TextButton(onClick = { remote.act { editing = router.copy(judge = Routers.judge(http, router.name)); fresh = false } }) { Text(tr("Edit")) }
                }
            }
            if (data.routers.isNotEmpty()) Trying(http, data.routers.map(Router::name))
            if (data.choices.isNotEmpty()) ListHeader(tr("Last choices"))
            Group(data.choices) { Item(it.model, Icons.AutoMirrored.Outlined.AltRoute, listOf(about(it), moment(it.at)).filter(String::isNotEmpty).joinToString(" · ")) }
        }
    }
}

private fun about(choice: Choice) = listOf(
    choice.label.ifEmpty { tr("Everything else") }, if (choice.remembered) tr("remembered") else if (choice.label.isNotEmpty() && choice.sure in 0.0..1.0) tr("%.0f%% sure").format(choice.sure * 100) else "", if (choice.at.isEmpty()) tr("{} ms", choice.millis) else "",
).filter(String::isNotEmpty).joinToString(" · ")

@Composable
private fun Trying(http: Http, routers: List<String>) = Tray(tr("Try it")) {
    var router by rememberSaveable { mutableStateOf(routers.first()) }
    var message by rememberSaveable { mutableStateOf("") }
    var choice by remember { mutableStateOf<Choice?>(null) }
    val remote = rememberRemote {}
    Status(remote)
    if (routers.size > 1) OneOf(routers.map { it to it }, router, { router = it; choice = null })
    Field(message, { message = it; choice = null }, tr("Message"), Icons.Outlined.Edit)
    SideButton(tr("Which model?"), Icons.AutoMirrored.Outlined.AltRoute, enabled = message.isNotBlank() && !remote.busy) { remote.act { choice = Routers.ask(http, router, message) } }
    choice?.let { PanelRow(it.model.ifEmpty { tr("None") }, about(it), Icons.Outlined.Memory) }
}

@Composable
private fun RouterForm(router: Router, fresh: Boolean, models: List<String>, free: Boolean, onChange: (Router) -> Unit, onSave: () -> Unit) {
    val options = models.associateWith { it }
    if (fresh) Field(router.name, { onChange(router.copy(name = it.trim())) }, tr("Name"), Icons.Outlined.Badge)
    router.ways.forEachIndexed { at, way ->
        val set = { next: Way -> onChange(router.copy(ways = router.ways.toMutableList().also { it[at] = next })) }
        Tray(tr("Choice {}", at + 1)) {
            Field(way.label, { set(way.copy(label = it)) }, tr("Kind, such as Code"), Icons.AutoMirrored.Outlined.Label)
            Field(way.about, { set(way.copy(about = it)) }, tr("What belongs to it"), Icons.Outlined.Description, lines = 2)
            Picker(tr("Goes to"), Icons.Outlined.Memory, way.model, options, gone = way.model.ifEmpty { tr("Pick a model") }) { set(way.copy(model = it)) }
            if (router.ways.size > 1) TextButton(onClick = { onChange(router.copy(ways = router.ways - way)) }) { Text(tr("Remove")) }
        }
    }
    TextButton(onClick = { onChange(router.copy(ways = router.ways + Way("", "", ""))) }) { Text(tr("Add a choice")) }
    Picker(tr("Everything else goes to"), Icons.Outlined.Memory, router.otherwise, options, gone = router.otherwise.ifEmpty { tr("Pick a model") }) { onChange(router.copy(otherwise = it)) }
    Picker(tr("Told apart by"), Icons.Outlined.Psychology, router.judge, options, gone = router.judge.ifEmpty { tr("Pick a small, quick model") }) { onChange(router.copy(judge = it)) }
    val whole = router.name.isNotEmpty() && router.otherwise.isNotEmpty() && router.judge.isNotEmpty() && router.ways.all { it.label.isNotBlank() && it.about.isNotBlank() && it.model.isNotEmpty() }
    MainButton(tr("Save"), Icons.Outlined.Save, enabled = free && whole, onClick = onSave)
}
