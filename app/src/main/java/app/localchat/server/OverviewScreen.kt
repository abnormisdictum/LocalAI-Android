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
import app.localchat.core.tr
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
private val ERRANDS get() = listOf(tr("Free some disk space"), tr("Which models are never used?"), tr("Why was the last request slow?"))
private const val PACE_MS = 5_000L

/** Whether anything is wrong with the server: what waits for an administrator, how full it is, and how the last day went. */
@Composable
fun OverviewScreen(http: Http, onAsk: (String) -> Unit, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote { Machine.of(http) }
    WhileSeen(remote, { PACE_MS }) { if (remote.data != null && !remote.busy) remote.renew() }
    Section(tr("Your server"), onBack, remote) {
        val machine = remote.data ?: return@Section
        Stack {
            if (machine.waiting > 0) Tray(if (machine.waiting == 1) tr("1 thing needs you") else tr("{} things need you", machine.waiting)) { Waiting(http, machine, remote, onOpen) }
            Tray(tr("This machine")) {
                val memory = machine.memory
                if (memory.total > 0) Meter(if (machine.onGpu) tr("GPU memory") else tr("Memory"), tr("{} of {}", amount(memory.used), amount(memory.total)), memory.part)
                machine.disk?.let { Meter(tr("Models disk"), tr("{} free", amount(it.free)), it.part, if (it.part > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                machine.loaded.forEach { model ->
                    PanelRow(model, tr("Loaded"), Icons.Outlined.Memory) { TextButton(onClick = { remote.act { Models.unload(http, model) } }) { Text(tr("Unload")) } }
                }
                if (machine.loaded.isEmpty()) Hint(tr("No model is loaded. One loads when it is first used."))
            }
            machine.day?.let { day ->
                Tray(tr("Last 24 hours")) {
                    Figures("%,d".format(day.requests) to tr("requests"), "%.1f%%".format(day.failedPart) to tr("failed"), tr("%,d ms").format(day.slowest) to tr("slowest 5%"))
                    TextButton(onClick = { onOpen(Page(Place.USAGE)) }) { Text(tr("Usage and activity")) }
                }
            }
            Tray(tr("Manage by chatting")) {
                Hint(tr("Starts a chat that may look after your server. It asks before it changes anything."))
                Buttons { ERRANDS.forEach { errand -> AssistChip(onClick = { onAsk(errand) }, label = { Text(errand) }) } }
            }
        }
    }
}

@Composable
private fun Waiting(http: Http, machine: Machine, remote: Remote<Machine>, onOpen: (Page) -> Unit) {
    machine.newcomers.forEach { person ->
        PanelRow(tr("{} asked for an account", person.name), ago(person.since), Icons.Outlined.PersonAdd) {
            TextButton(onClick = { remote.act { People.let(http, person.id, true) } }) { Text(tr("Approve")) }
        }
    }
    machine.nodes.forEach { node ->
        PanelRow(tr("{} wants to join", node.name), node.address, Icons.Outlined.Dns) { TextButton(onClick = { remote.act { Cluster.approve(http, node.id) } }) { Text(tr("Approve")) } }
    }
    machine.failures.forEach { job ->
        PanelRow(if (job.removing) tr("Couldn't remove {}", job.name) else tr("Install failed: {}", job.name), job.error, Icons.Outlined.ErrorOutline) {
            Row {
                if (!job.removing) TextButton(onClick = { remote.act { Models.retry(http, job) } }) { Text(tr("Retry")) }
                IconButton(onClick = { remote.act { Models.end(http, job) } }) { Icon(Icons.Outlined.Close, tr("Dismiss {}", job.name)) }
            }
        }
    }
    if (machine.newcomers.isNotEmpty()) TextButton(onClick = { onOpen(Page(Place.PEOPLE)) }) { Text(tr("See people")) }
}
