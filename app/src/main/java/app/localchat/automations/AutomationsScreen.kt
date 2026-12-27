package app.localchat.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.outlined.Checklist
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.core.content.edit
import app.localchat.AppViewModel
import app.localchat.agents.Agent
import app.localchat.agents.Agents
import app.localchat.chat.AskCard
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.files.Files
import app.localchat.files.what
import app.localchat.inbox.Ask
import app.localchat.inbox.News
import app.localchat.inbox.answer
import app.localchat.inbox.mail
import app.localchat.inbox.news
import app.localchat.inbox.proposedAutomations
import app.localchat.phone.PinButton
import app.localchat.ui.ActionButton
import app.localchat.ui.Confirm
import app.localchat.ui.DeleteButton
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalDevMode
import app.localchat.ui.NoticeBanner
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.SwitchRow
import app.localchat.ui.group
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow

/** The automations as listed: [all] of them, the ones models [proposed], and the latest [runs] when those are shown. */
private data class Automated(val all: List<Automation>, val proposed: List<Ask>, val runs: List<Pair<Automation, Run>>)

/**
 * What the server does by itself (mockup B3): the automations with a switch each, or with [runs] their
 * latest runs. News in the inbox means that one ran, so the page reads them again then. [tabs] leads
 * to the rest of the Agents place.
 */
@Composable
fun AutomationsScreen(vm: AppViewModel, runs: Boolean, agents: List<Agent>, tabs: @Composable () -> Unit, go: (Page) -> Unit) {
    val http = vm.session.http
    val remote = key(runs) {
        rememberRemote {
            val all = Automations.list(http)
            Automated(all, optional(emptyList()) { http.proposedAutomations() }, if (runs) Automations.recent(http, all) else emptyList())
        }
    }
    val place = key(runs) { rememberLazyListState() }
    LaunchedEffect(vm.inbox.mail.news) { if (remote.data != null) remote.reload() }
    val data = remote.data
    Section(tr("Agents"), remote = remote, button = { ActionButton(tr("New automation"), Icons.Outlined.Add) { go(Page(Place.AUTOMATION, "")) } }) {
        tabs()
        LazyColumn(state = place, contentPadding = ListPadding) {
            if (runs) {
                group(data?.runs.orEmpty(), key = { (_, run) -> run.id }) { (automation, run) ->
                    RunItem(run, automation.name) { if (run.steps) go(Page(Place.RUN, run.id, automation.key)) else if (run.chat.isNotEmpty()) vm.openChat(run.chat) else go(Page(Place.AUTOMATION, automation.key)) }
                }
                if (data?.runs?.isEmpty() == true) item { Nothing(tr("Nothing has run yet. Each time an automation runs, it shows here with what came of it.")) }
                return@LazyColumn
            }
            items(data?.proposed.orEmpty(), key = Ask::id) { ask ->
                Box(Modifier.padding(vertical = 4.dp)) {
                    val answer = { yes: Boolean -> remote.act { (if (yes) ask.yes else ask.no)?.let { http.answer(it) } }; Unit }
                    AskCard(ask, "", onYes = { answer(true) }, onNo = { answer(false) }, onReply = {})
                }
            }
            group(data?.all.orEmpty(), key = Automation::key) { automation ->
                Item(automation.name, automation.icon, automation.line(agents), onClick = { go(Page(Place.AUTOMATION, automation.key)) }, trailing = {
                    // Without a trigger there is nothing to turn on: only a hand starts it.
                    if (automation.start != Start.HAND) Switch(automation.on, onCheckedChange = { on -> remote.act { Automations.turn(http, automation, on) } }, Modifier.semantics { contentDescription = automation.name })
                })
            }
            if (data?.all?.isEmpty() == true) item { Nothing(tr("Automations work while you don't: at a time, when a file arrives, or when a web call does.")) }
            if (data != null) item { Item(tr("Ask for one in your own words"), Icons.Outlined.AutoAwesome, tr("Such as “Every Friday, summarise my notes”. The model proposes it, and you confirm."), onClick = vm::askForAutomation) }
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
    last?.takeIf { it.failed || it.status == "waiting" }?.let { tr("Last run: {}", it.label.lowercase()) } ?: tr("Needs attention").takeIf { broken },
    summary,
    flow?.let { count(it) } ?: worker(agents),
).filter(String::isNotBlank).joinToString(" · ")

private fun count(flow: Flow) = if (flow.steps.size == 1) tr("1 step") else tr("{} steps", flow.steps.size)

private fun Automation.worker(agents: List<Agent>) = if (reminds) tr("Reminds you") else agents.find { it.id == agentId }?.name ?: model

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

/**
 * The automation that [page] names: whether it is on, what it does, when, where its answers go, and its
 * runs. Without a name it is the form of a new one, for the agent of its second name.
 */
@Composable
fun AutomationPage(vm: AppViewModel, page: Page, go: (Page) -> Unit, onBack: () -> Unit) {
    val http = vm.session.http
    if (page.isNew) {
        val agent = page.names.getOrElse(1) { "" }
        return AutomationEditor(http, AutomationDraft(agentId = agent, model = if (agent.isEmpty()) http.config.model else ""), onSaved = { vm.made = it; go(Page(Place.AUTOMATION, it.id)) }, onBack = onBack)
    }
    val browser = LocalUriHandler.current
    var secret by remember { mutableStateOf(vm.made?.takeIf { it.id == page.name }?.secret.orEmpty()) }
    DisposableEffect(Unit) { onDispose { if (vm.made?.id == page.name) vm.made = null } }
    var editing by rememberSaveable { mutableStateOf<AutomationDraft?>(null) }
    var changing by rememberSaveable { mutableStateOf(false) }
    val named = rememberRemote { optional(emptyList()) { Agents.list(http) } }.data.orEmpty()
    val callers = rememberCallers(http)
    val remote = rememberRemote { Automations.find(http, page.name)?.let { it to optional(emptyList()) { Automations.runs(http, it) } } to true }
    LaunchedEffect(vm.inbox.mail.news) { if (remote.data != null) remote.reload() }
    val automation = remote.data?.first?.first
    editing?.let { draft -> return AutomationEditor(http, draft, onSaved = { editing = null; remote.reload() }, onBack = { editing = null }) }
    val steps = remember(automation) { automation?.let(Automations::steps) }
    if (changing && automation != null && steps != null) return StepsEditor(http, automation, steps, onSaved = { changing = false; remote.reload() }, onBack = { changing = false })
    Section(automation?.name ?: tr("Automation"), onBack, remote, actions = {
        if (automation != null) {
            PinButton(automation.name, page)
            IconButton(onClick = { remote.reload() }) { Icon(Icons.Outlined.Refresh, tr("Refresh")) }
            if (automation.id.isNotEmpty()) IconButton(onClick = { remote.act { editing = Automations.edit(http, automation).copy(talks = automation.id in callers) } }) { Icon(Icons.Outlined.Edit, tr("Edit {}", automation.name)) }
            DeleteButton(automation.name) { remote.finish { Automations.delete(http, automation); callers.set(automation.id, false); onBack() } }
        }
    }, button = {
        if (automation != null) ActionButton(tr("Run now"), Icons.Outlined.PlayArrow) { remote.act { Automations.run(http, automation)?.let { go(Page(Place.RUN, it.id, automation.key)) } } }
    }) {
        if (remote.data != null && automation == null) return@Section EmptyState(Icons.Outlined.Bolt, tr("This automation is gone."))
        automation ?: return@Section
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            automation.flow?.problems?.takeIf(List<String>::isNotEmpty)?.let { item { ErrorBanner(it.joinToString("\n")) } }
            if (automation.start != Start.HAND) item {
                SwitchRow(tr("On"), if (automation.on) moment(automation.next).let { if (it.isEmpty()) "" else tr("Next: {}", it) } else tr("It doesn't start by itself."), on = automation.on) { on -> remote.act { Automations.turn(http, automation, on) } }
            }
            if (automation.canTalk) item { Column { TalkSwitch(automation.id in callers) { callers.set(automation.id, it) } } }
            if (automation.address.isNotEmpty()) item { WebCall(http, automation, secret, onNew = { remote.act { secret = Automations.newSecret(http, automation.id) } }) }
            item {
                Panel(tr("What it does"), Icons.Outlined.AutoAwesome, automation.flow?.let(::count) ?: automation.worker(named)) {
                    if (automation.flow == null) SelectionContainer { Text(automation.prompt) }
                    automation.flow?.steps?.forEachIndexed { index, step -> PanelRow("${index + 1}. ${step.name}", step.kind.takeIf { it != step.name }.orEmpty()) }
                    if (steps != null) SideButton(if (automation.flow == null) tr("Add a step") else tr("Change the steps"), Icons.Outlined.Checklist) { changing = true }
                    else if (automation.flow != null) webPage(http, automation)?.let { page ->
                        TextButton(onClick = { browser.openUri(page) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp)); Text(tr("Change the steps on the web page")) }
                    }
                }
            }
            item {
                Panel(tr("How it runs"), automation.icon, automation.summary, startOpen = false) {
                    if (automation.flow == null) PanelRow(tr("Answers go to"), (if (automation.place.inbox) tr("Your inbox") else automation.place.label) + " · " + automation.report.label.lowercase(), Icons.Outlined.Inbox)
                    if (automation.flow == null) PanelRow(tr("On its own"), if (automation.readOnly) tr("It only reads and answers.") else tr("It may do more than read: see Edit."), Icons.Outlined.Shield)
                    else Hint(tr("Each step says what it may do and where it sends things."))
                }
            }
            item { ListHeader(tr("Runs")) }
            val runs = remote.data?.first?.second.orEmpty()
            item { Group(runs) { run -> RunItem(run, run.label, onClick = { if (run.steps) go(Page(Place.RUN, run.id, automation.key)) else vm.openChat(run.chat) }.takeIf { run.steps || run.chat.isNotEmpty() }) } }
            if (runs.isEmpty()) item { Hint(tr("It hasn't run yet.")) }
        }
    }
}

/** Where [automation] is changed on LocalAI's own web page. */
private fun webPage(http: Http, automation: Automation) =
    Page(if (automation.id.isNotEmpty()) Place.AUTOMATION else Place.WORKFLOW, automation.key).web?.let(http::webPage)

/** What a service needs to start the automation: the address, and the secret, which the server shows only when it is made. */
@Composable
private fun WebCall(http: Http, automation: Automation, secret: String, onNew: () -> Unit) {
    val copy = rememberCopy()
    var asking by remember { mutableStateOf(false) }
    val address = http.url(automation.address).toString()
    Panel(tr("The web call"), Icons.Outlined.Link, tr("Give these to the service that calls")) {
        PanelRow(tr("Address"), address) { IconButton(onClick = { copy(address) }) { Icon(Icons.Outlined.ContentCopy, tr("Copy the address")) } }
        if (secret.isEmpty()) PanelRow(tr("Secret"), tr("Shown once, when it is made."), Icons.Outlined.Key) { TextButton(onClick = { asking = true }) { Text(tr("Make a new one")) } }
        else {
            PanelRow(tr("Secret"), secret) { IconButton(onClick = { copy(secret) }) { Icon(Icons.Outlined.ContentCopy, tr("Copy the secret")) } }
            Hint(tr("Copy it now: it isn't shown again."))
        }
        Hint(tr("GitHub signs its calls with the secret. Anything else can send it in the header “Authorization: Bearer” followed by the secret. The caller must be able to reach your server."))
    }
    if (asking) Confirm(tr("Make a new secret?"), tr("The old one stops working at once: give the new one to the service that calls."), tr("Make it"), onConfirm = { asking = false; onNew() }, onDismiss = { asking = false })
}

/** The run that [page] names, of the automation of its second name, followed live until it ends: how each step went, why one failed, and the chat of one that asked an agent. */
@Composable
fun RunPage(vm: AppViewModel, page: Page, onBack: () -> Unit) {
    val http = vm.session.http
    val id = page.name
    val remote = rememberRemote { Automations.flowRunSteps(http, id) }
    val automation = rememberRemote { optional(null) { Automations.find(http, page.names.getOrElse(1) { "" }) } }.data
    var live by remember { mutableStateOf<Pair<Run, List<StepRun>>?>(null) }
    val going = remote.data?.first?.going == true
    LaunchedEffect(going) { if (going) Automations.follow(http, id).collect { live = it } }
    val (run, steps) = live ?: remote.data ?: (null to emptyList())
    Section(automation?.name ?: tr("Run"), onBack, remote, button = {
        if (run?.going == true) ActionButton(tr("Stop"), Icons.Outlined.StopCircle) { remote.act { Automations.stop(http, run) } }
    }) {
        run ?: return@Section
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { ListHeader(listOf(run.label, moment(run.at), run.length).filter(String::isNotBlank).joinToString(" · ")) }
            if (run.reason.isNotBlank()) item { ErrorBanner(run.reason) }
            if (run.status == "waiting") item { NoticeBanner(tr("A step waits for your answer. It is in your inbox.")) }
            itemsIndexed(steps) { _, step ->
                Column {
                    RunItem(step.run, automation?.flow?.steps?.find { it.id == step.step }?.name ?: step.step, onClick = { vm.openChat(step.run.chat) }.takeIf { step.run.chat.isNotEmpty() })
                    if (LocalDevMode.current && step.output.isNotEmpty()) SelectionContainer(Modifier.padding(horizontal = 16.dp)) { Hint(step.output.take(4000)) }
                }
            }
        }
    }
}
