package app.localchat.server

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.start
import app.localchat.inbox.news
import app.localchat.talk.Engines
import app.localchat.ui.Confirm
import app.localchat.ui.DeleteButton
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.MainButton
import app.localchat.ui.PanelRow
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.amount
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

private const val BUSY_MS = 2_000L
private const val IDLE_MS = 15_000L

private class News(val updates: List<Update>, val runs: List<Run>)

/** New versions to install, the engines there are, and what can be cleaned up. */
@Composable
fun UpdatesScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val remote = rememberRemote { News(Updates.list(http), Updates.runs(http)) }
    WhileSeen(remote, { if (remote.data?.runs.orEmpty().any(Run::going)) BUSY_MS else IDLE_MS }) { if (remote.data != null) remote.renew() }
    Section("Updates", onBack, remote, actions = {
        IconButton(onClick = { remote.act { Updates.list(http, check = true) } }) { Icon(Icons.Outlined.Refresh, "Look for updates now") }
    }) {
        val count = remote.data?.updates.orEmpty().size
        Tabs(tab, if (count > 0) "Updates $count" else "Updates", "Engines", "Storage") { tab = it }
        when (tab) {
            1 -> Engines(http)
            2 -> Storage(http)
            else -> remote.data?.let { New(http, it, remote, onOpen) }
        }
    }
}

@Composable
private fun New(http: Http, news: News, remote: Remote<News>, onOpen: (Page) -> Unit) {
    var left by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var asking by remember { mutableStateOf<String?>(null) }
    val going = news.runs.any(Run::going)
    val picked = news.updates.filter { it.ready && it.key !in left }.map(Update::key)
    Stack {
        if (news.updates.isEmpty()) Hint("Engines and models are up to date.")
        news.updates.forEach { update ->
            val on = update.key in picked
            val set = { left = if (on) left + update.key else left - update.key }
            Item(update.name, if (update.model) Icons.Outlined.Memory else Icons.Outlined.Settings, update.detail, onClick = set.takeIf { update.ready }) {
                if (update.ready) Checkbox(on, onCheckedChange = { set() }, Modifier.semantics { contentDescription = "Update ${update.name}" })
            }
        }
        if (picked.isNotEmpty()) MainButton(if (picked.size == 1) "Update 1 item" else "Update ${picked.size} items", Icons.Outlined.SystemUpdateAlt, enabled = !going && !remote.busy) {
            remote.act { asking = Updates.risks(http, picked) }
        }
        Item("Add-ons", Icons.Outlined.Extension, "Their updates open the web page.", onClick = { onOpen(Page(Place.ADDONS)) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
        news.runs.firstOrNull()?.let { run ->
            Tray(if (run.going) "Running now" else "Last update") {
                run.steps.forEach { step ->
                    PanelRow(step.name, step.shown) {
                        if (step.going && step.cancellable) TextButton(onClick = { remote.act { Updates.stop(http, run, step) } }) { Text("Cancel") }
                    }
                }
                if (!run.going && run.steps.any { it.phase == "failed" }) SideButton("Try the failed ones again", Icons.Outlined.Refresh) { remote.act { Updates.retry(http, run) } }
            }
        }
    }
    asking?.let { risks ->
        Confirm("Install ${if (picked.size == 1) "this update" else "${picked.size} updates"}?", "$risks Your server does the work; you can close the app.".trim(), "Update", onConfirm = { asking = null; remote.act { Updates.start(http, picked) } }, onDismiss = { asking = null })
    }
}

@Composable
private fun Engines(http: Http) {
    val remote = rememberRemote { Updates.engines(http) }
    Status(remote)
    LazyColumn(contentPadding = ListPadding) {
        if (remote.data != null) item { Hint("Engines run the models. One is installed by itself when a model needs it.") }
        items(remote.data.orEmpty(), key = Engine::name) { engine ->
            Item(engine.name, Icons.Outlined.Settings, if (engine.builtIn) "Part of LocalAI" else engine.about) {
                if (!engine.builtIn) DeleteButton(engine.name) { remote.act { Updates.remove(http, engine.name) } }
            }
        }
    }
}

@Composable
private fun Storage(http: Http) {
    val remote = rememberRemote { Updates.storage(http) }
    var plan by remember { mutableStateOf<Cleaning?>(null) }
    Status(remote)
    Stack {
        if (remote.data != null) ListHeader("Free up space")
        remote.data.orEmpty().forEach { heap ->
            Item(heap.title, Icons.Outlined.CleaningServices, "${amount(heap.bytes)}, " + if (heap.count == 1) "1 item" else "${heap.count} items") {
                TextButton(onClick = { remote.act { plan = Updates.clean(http, heap) } }) { Text("Preview") }
            }
        }
        plan?.let { found ->
            Tray(found.heap.title) {
                if (found.count == 0) Hint("There is nothing to delete: everything is in use, or within the limits set in the server settings.")
                else {
                    Text("${found.count} would be deleted, which frees ${amount(found.bytes)}.")
                    found.names.take(20).forEach { Hint(it) }
                    if (found.heap.on) DeleteThem(found) { remote.act { Updates.clean(http, found.heap, now = true); plan = null } }
                    else Hint("Switch this cleanup on in the server settings to be able to run it.")
                }
            }
        }
    }
}

@Composable
private fun DeleteThem(found: Cleaning, onDone: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    MainButton("Delete them", Icons.Outlined.Delete) { asking = true }
    if (asking) Confirm("Delete ${found.count} items?", "They are gone for good.", "Delete", onConfirm = { asking = false; onDone() }, onDismiss = { asking = false })
}
