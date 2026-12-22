package app.localchat.server

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.projects.Waiting
import app.localchat.projects.ago
import app.localchat.ui.Buttons
import app.localchat.ui.Figures
import app.localchat.ui.Hint
import app.localchat.ui.Meter
import app.localchat.ui.PanelRow
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.amount
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.job

/** What an administrator can ask a chat to do; the chat then has LocalAI's own tools for it. */
private val ERRANDS = listOf("Free some disk space", "Which models are never used?", "Why was the last request slow?")
private const val PACE_MS = 5_000L

/** Whether anything is wrong with the server: what waits for an administrator, how full it is, and how the last day went. */
@Composable
fun OverviewScreen(http: Http, onAsk: (String) -> Unit, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote { Machine.of(http) }
    WhileSeen(remote, { PACE_MS }) { if (remote.data != null && !remote.busy) remote.renew() }
    Section("Your server", onBack, remote) {
        val machine = remote.data ?: return@Section
        Stack {
            if (machine.waiting > 0) Tray(if (machine.waiting == 1) "1 thing needs you" else "${machine.waiting} things need you") { Waiting(http, machine, remote, onOpen) }
            Tray("This machine") {
                val memory = machine.memory
                if (memory.total > 0) Meter(if (machine.onGpu) "GPU memory" else "Memory", "${amount(memory.used)} of ${amount(memory.total)}", memory.part)
                machine.disk?.let { Meter("Models disk", "${amount(it.free)} free", it.part, if (it.part > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                machine.loaded.forEach { model ->
                    PanelRow(model, "Loaded", Icons.Outlined.Memory) { TextButton(onClick = { remote.act { Models.unload(http, model) } }) { Text("Unload") } }
                }
                if (machine.loaded.isEmpty()) Hint("No model is loaded. One loads when it is first used.")
            }
            machine.day?.let { day ->
                Tray("Last 24 hours") {
                    Figures("%,d".format(day.requests) to "requests", "%.1f%%".format(day.failedPart) to "failed", "%,d ms".format(day.slowest) to "slowest 5%")
                    TextButton(onClick = { onOpen(Page(Place.USAGE)) }) { Text("Usage and activity") }
                }
            }
            Tray("Manage by chatting") {
                Hint("Starts a chat that may look after your server. It asks before it changes anything.")
                Buttons { ERRANDS.forEach { errand -> AssistChip(onClick = { onAsk(errand) }, label = { Text(errand) }) } }
            }
        }
    }
}

@Composable
private fun Waiting(http: Http, machine: Machine, remote: Remote<Machine>, onOpen: (Page) -> Unit) {
    machine.newcomers.forEach { person ->
        PanelRow("${person.name} asked for an account", ago(person.since), Icons.Outlined.PersonAdd) {
            TextButton(onClick = { remote.act { People.let(http, person.id, true) } }) { Text("Approve") }
        }
    }
    machine.nodes.forEach { node ->
        PanelRow("${node.name} wants to join", node.address, Icons.Outlined.Dns) { TextButton(onClick = { remote.act { Cluster.approve(http, node.id) } }) { Text("Approve") } }
    }
    machine.failures.forEach { job ->
        PanelRow((if (job.removing) "Couldn't remove " else "Install failed: ") + job.name, job.error, Icons.Outlined.ErrorOutline) {
            Row {
                if (!job.removing) TextButton(onClick = { remote.act { Models.retry(http, job) } }) { Text("Retry") }
                IconButton(onClick = { remote.act { Models.end(http, job) } }) { Icon(Icons.Outlined.Close, "Dismiss ${job.name}") }
            }
        }
    }
    if (machine.newcomers.isNotEmpty()) TextButton(onClick = { onOpen(Page(Place.PEOPLE)) }) { Text("See people") }
}
