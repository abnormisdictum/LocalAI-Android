package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.localchat.Agent
import app.localchat.Agents
import app.localchat.Api
import app.localchat.AppViewModel
import app.localchat.Automation
import app.localchat.AutomationDraft
import app.localchat.Automations
import app.localchat.Files
import app.localchat.Flow
import app.localchat.Run
import app.localchat.Saved
import app.localchat.ServerConfig
import app.localchat.Start
import app.localchat.StepRun
import app.localchat.core.Http
import app.localchat.core.webPage
import app.localchat.inbox.Ask
import app.localchat.inbox.News
import app.localchat.inbox.answer
import app.localchat.inbox.proposedAutomations
import app.localchat.moment
import app.localchat.optional

/** The automations as listed: [all] of them, the ones models [proposed], and the latest [runs] when those are shown. */
private data class Automated(val all: List<Automation>, val proposed: List<Ask>, val runs: List<Pair<Automation, Run>>)

/**
 * What the server does by itself (mockup B3): the automations with a switch each, or with [runs] their
 * latest runs. News in the inbox means that one ran, so the page reads them again then. [tabs] leads
 * to the rest of the Agents place.
 */
@Composable
fun AutomationsScreen(vm: AppViewModel, runs: Boolean, agents: List<Agent>, dock: @Composable () -> Unit, tabs: @Composable () -> Unit) {
    val config = vm.session.config
    var open by rememberSaveable { mutableStateOf<Saved?>(null) }
    var steps by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var making by rememberSaveable { mutableStateOf(false) }
    val remote = key(runs) {
        rememberRemote {
            val all = Automations.list(config)
            Automated(all, optional(emptyList()) { Http(config).proposedAutomations() }, if (runs) Automations.recent(config, all) else emptyList())
        }
    }
    val place = key(runs) { rememberLazyListState() }
    LaunchedEffect(vm.inbox.mail.news) { if (remote.data != null) remote.reload() }
    if (making) return AutomationEditor(config, AutomationDraft(model = config.model), onSaved = { making = false; open = it }, onBack = { making = false })
    steps?.let { (key, run) ->
        val automation = remote.data?.all?.find { it.key == key }
        return FlowRunPage(config, run, automation?.name ?: "Run", automation?.flow, vm::openChat, onBack = { steps = null })
    }
    open?.let { return AutomationPage(vm, it, agents, onBack = { open = null; remote.reload() }) }
    val data = remote.data
    Section("Agents", remote = remote, dock = dock, button = { ActionButton("New automation", Icons.Outlined.Add) { making = true } }) {
        tabs()
        LazyColumn(state = place, contentPadding = ListPadding) {
            if (runs) {
                items(data?.runs.orEmpty(), key = { (_, run) -> run.id }) { (automation, run) ->
                    RunItem(run, automation.name) { if (run.steps) steps = automation.key to run.id else if (run.chat.isNotEmpty()) vm.openChat(run.chat) else open = Saved(automation.key) }
                }
                if (data?.runs?.isEmpty() == true) item { Nothing("Nothing has run yet. Each time an automation runs, it shows here with what came of it.") }
                return@LazyColumn
            }
            items(data?.proposed.orEmpty(), key = Ask::id) { ask ->
                Box(Modifier.padding(vertical = 4.dp)) {
                    val answer = { yes: Boolean -> remote.act { (if (yes) ask.yes else ask.no)?.let { Http(config).answer(it) } }; Unit }
                    AskCard(ask, "", onYes = { answer(true) }, onNo = { answer(false) }, onReply = {})
                }
            }
            items(data?.all.orEmpty(), key = Automation::key) { automation ->
                Item(automation.name, automation.icon, automation.line(agents), onClick = { open = Saved(automation.key) }, trailing = {
                    // Without a trigger there is nothing to turn on: only a hand starts it.
                    if (automation.start != Start.HAND) Switch(automation.on, onCheckedChange = { on -> remote.act { Automations.turn(config, automation, on) } }, Modifier.semantics { contentDescription = automation.name })
                })
            }
            if (data?.all?.isEmpty() == true) item { Nothing("Automations work while you don't: at a time, when a file arrives, or when a web call does.") }
            if (data != null) item { Item("Ask for one in your own words", Icons.Outlined.AutoAwesome, "Such as “Every Friday, summarise my notes”. The model proposes it, and you confirm.", onClick = vm::askForAutomation) }
        }
    }
}

@Composable
private fun Nothing(text: String) = Box(Modifier.padding(vertical = 48.dp)) { EmptyState(Icons.Outlined.Bolt, text) }

private val Automation.icon
    get() = when {
        start == Start.HAND -> Icons.Outlined.TouchApp
        flow != null -> Icons.Outlined.AccountTree
        start == Start.TIME -> Icons.Outlined.Schedule
        start == Start.FILE -> Icons.Outlined.FolderOpen
        start == Start.CALL -> Icons.Outlined.Link
        else -> Icons.Outlined.Bolt
    }

/** Its line in the list: what is wrong with it if anything is, when it runs, and who does the work. */
private fun Automation.line(agents: List<Agent>) = listOfNotNull(
    last?.takeIf { it.failed || it.status == "waiting" }?.let { "Last run: " + it.label.lowercase() } ?: "Needs attention".takeIf { broken },
    summary,
    flow?.let { count(it) } ?: worker(agents),
).filter(String::isNotBlank).joinToString(" · ")

private fun count(flow: Flow) = if (flow.steps.size == 1) "1 step" else "${flow.steps.size} steps"

private fun Automation.worker(agents: List<Agent>) = if (reminds) "Reminds you" else agents.find { it.id == agentId }?.name ?: model

/** One run: how it went, when, how long it took and why it failed. */
@Composable
private fun RunItem(run: Run, title: String, onClick: (() -> Unit)?) = Item(
    title,
    when {
        run.failed -> Icons.Outlined.ErrorOutline
        run.going -> Icons.Outlined.HourglassTop
        run.status == "skipped" -> Icons.Outlined.SkipNext
        run.status == "stopped" -> Icons.Outlined.StopCircle
        else -> Icons.Outlined.CheckCircle
    },
    listOf(moment(run.at), run.label.takeIf { it != title }.orEmpty(), run.length, run.file.takeIf(String::isNotEmpty)?.let(Files::name).orEmpty(), run.reason).filter(String::isNotBlank).joinToString(" · "),
    onClick = onClick,
)

/** One automation: whether it is on, what it does, when, where its answers go, and its runs. [opened] carries its secret when it was just made; [agents] name who does the work, and are read when not given. */
@Composable
fun AutomationPage(vm: AppViewModel, opened: Saved, agents: List<Agent>?, onBack: () -> Unit) {
    val config = vm.session.config
    val browser = LocalUriHandler.current
    var secret by rememberSaveable { mutableStateOf(opened.secret) }
    var editing by rememberSaveable { mutableStateOf<AutomationDraft?>(null) }
    var steps by rememberSaveable { mutableStateOf<String?>(null) }
    val named = agents ?: rememberRemote { optional(emptyList()) { Agents.list(config) } }.data.orEmpty()
    val remote = rememberRemote { Automations.find(config, opened.id)?.let { it to optional(emptyList()) { Automations.runs(config, it) } } to true }
    LaunchedEffect(vm.inbox.mail.news) { if (remote.data != null) remote.reload() }
    val automation = remote.data?.first?.first
    editing?.let { draft -> return AutomationEditor(config, draft, onSaved = { editing = null; remote.reload() }, onBack = { editing = null }) }
    steps?.let { run -> return FlowRunPage(config, run, automation?.name ?: "Run", automation?.flow, vm::openChat, onBack = { steps = null; remote.reload() }) }
    Section(automation?.name ?: "Automation", onBack, remote, actions = {
        if (automation != null) {
            IconButton(onClick = { remote.reload() }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            if (automation.id.isNotEmpty()) IconButton(onClick = { remote.act { editing = Automations.edit(config, automation) } }) { Icon(Icons.Outlined.Edit, "Edit ${automation.name}") }
            DeleteButton(automation.name) { remote.finish { Automations.delete(config, automation); onBack() } }
        }
    }, button = {
        if (automation != null) ActionButton("Run now", Icons.Outlined.PlayArrow) { remote.act { Automations.run(config, automation)?.let { steps = it.id } } }
    }) {
        if (remote.data != null && automation == null) return@Section EmptyState(Icons.Outlined.Bolt, "This automation is gone.")
        automation ?: return@Section
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            automation.flow?.problems?.takeIf(List<String>::isNotEmpty)?.let { item { ErrorBanner(it.joinToString("\n")) } }
            if (automation.start != Start.HAND) item {
                SwitchRow("On", if (automation.on) moment(automation.next).let { if (it.isEmpty()) "" else "Next: $it" } else "It doesn't start by itself.", on = automation.on) { on -> remote.act { Automations.turn(config, automation, on) } }
            }
            if (automation.address.isNotEmpty()) item { WebCall(config, automation, secret, onNew = { remote.act { secret = Automations.newSecret(config, automation.id) } }) }
            item {
                Panel("What it does", Icons.Outlined.AutoAwesome, automation.flow?.let(::count) ?: automation.worker(named)) {
                    if (automation.flow == null) SelectionContainer { Text(automation.prompt) }
                    automation.flow?.steps?.forEachIndexed { index, step -> PanelRow("${index + 1}. ${step.name}", step.kind.takeIf { it != step.name }.orEmpty()) }
                    if (automation.flow != null) webPage(config, automation)?.let { page ->
                        TextButton(onClick = { browser.openUri(page) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp)); Text("Change the steps on the web page") }
                    }
                }
            }
            item {
                Panel("How it runs", automation.icon, automation.summary, startOpen = false) {
                    if (automation.flow == null) PanelRow("Answers go to", (if (automation.place.inbox) "Your inbox" else automation.place.label) + " · " + automation.report.label.lowercase(), Icons.Outlined.Inbox)
                    if (automation.flow == null) PanelRow("On its own", if (automation.readOnly) "It only reads and answers." else "It may do more than read: see Edit.", Icons.Outlined.Shield)
                    else Hint("Each step says what it may do and where it sends things.")
                }
            }
            item { ListHeader("Runs") }
            val runs = remote.data?.first?.second.orEmpty()
            items(runs, key = Run::id) { run -> RunItem(run, run.label, onClick = { if (run.steps) steps = run.id else vm.openChat(run.chat) }.takeIf { run.steps || run.chat.isNotEmpty() }) }
            if (runs.isEmpty()) item { Hint("It hasn't run yet.") }
        }
    }
}

/** Where [automation] is changed on LocalAI's own web page. */
private fun webPage(config: ServerConfig, automation: Automation) =
    webPage(config, if (automation.id.isNotEmpty()) Api.path("/app/automations", automation.id) else Api.path("/app/automations/workflows", automation.key))

/** What a service needs to start the automation: the address, and the secret, which the server shows only when it is made. */
@Composable
private fun WebCall(config: ServerConfig, automation: Automation, secret: String, onNew: () -> Unit) {
    val copy = rememberCopy()
    var asking by remember { mutableStateOf(false) }
    val address = Api.endpoint(config.baseUrl, automation.address).toString()
    Panel("The web call", Icons.Outlined.Link, "Give these to the service that calls") {
        PanelRow("Address", address) { IconButton(onClick = { copy(address) }) { Icon(Icons.Outlined.ContentCopy, "Copy the address") } }
        if (secret.isEmpty()) PanelRow("Secret", "Shown once, when it is made.", Icons.Outlined.Key) { TextButton(onClick = { asking = true }) { Text("Make a new one") } }
        else {
            PanelRow("Secret", secret) { IconButton(onClick = { copy(secret) }) { Icon(Icons.Outlined.ContentCopy, "Copy the secret") } }
            Hint("Copy it now: it isn't shown again.")
        }
        Hint("GitHub signs its calls with the secret. Anything else can send it in the header “Authorization: Bearer” followed by the secret. The caller must be able to reach your server.")
    }
    if (asking) Confirm("Make a new secret?", "The old one stops working at once: give the new one to the service that calls.", "Make it", onConfirm = { asking = false; onNew() }, onDismiss = { asking = false })
}

/** A run of the steps of [flow], followed live until it ends: how each step went, why one failed, and the chat of one that asked an agent. */
@Composable
private fun FlowRunPage(config: ServerConfig, id: String, title: String, flow: Flow?, onChat: (String) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote { Automations.flowRunSteps(config, id) }
    var live by remember { mutableStateOf<Pair<Run, List<StepRun>>?>(null) }
    val going = remote.data?.first?.going == true
    LaunchedEffect(going) { if (going) Automations.follow(config, id).collect { live = it } }
    val (run, steps) = live ?: remote.data ?: (null to emptyList())
    Section(title, onBack, remote, button = {
        if (run?.going == true) ActionButton("Stop", Icons.Outlined.StopCircle) { remote.act { Automations.stop(config, run) } }
    }) {
        run ?: return@Section
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { ListHeader(listOf(run.label, moment(run.at), run.length).filter(String::isNotBlank).joinToString(" · ")) }
            if (run.reason.isNotBlank()) item { ErrorBanner(run.reason) }
            if (run.status == "waiting") item { NoticeBanner("A step waits for your answer. It is in your inbox.") }
            itemsIndexed(steps) { _, step ->
                Column {
                    RunItem(step.run, flow?.steps?.find { it.id == step.step }?.name ?: step.step, onClick = { onChat(step.run.chat) }.takeIf { step.run.chat.isNotEmpty() })
                    if (LocalDevMode.current && step.output.isNotEmpty()) SelectionContainer(Modifier.padding(horizontal = 16.dp)) { Hint(step.output.take(4000)) }
                }
            }
        }
    }
}
