package app.localchat.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.automations.Automation
import app.localchat.automations.Automations
import app.localchat.automations.AutomationsScreen
import app.localchat.connections.Connectors
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Trail
import app.localchat.core.models
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.files.what
import app.localchat.knowledge.Knowledge
import app.localchat.phone.PinButton
import app.localchat.projects.chats
import app.localchat.server.ModelPicker
import app.localchat.ui.ActionButton
import app.localchat.ui.DeleteItem
import app.localchat.ui.EmptyState
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Initial
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.LocalDevMode
import app.localchat.ui.MultiPick
import app.localchat.ui.Panel
import app.localchat.ui.Plate
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tabs
import app.localchat.ui.Tag
import app.localchat.ui.Tint
import app.localchat.ui.group
import app.localchat.ui.rememberRemote

/** What the Agents place shows. */
private enum class AgentTab(private val words: String) {
    AGENTS("Agents"), AUTOMATIONS("Automations"), RUNS("Runs");

    val label get() = tr(words)
}

/**
 * The saved agents, and what the server does by itself with them ([AutomationsScreen]). Agents are
 * listed, started blank or from a template, chatted with (tap one) or edited (its ⋮ menu).
 */
@Composable
fun AgentsScreen(vm: AppViewModel, automations: Boolean, dock: @Composable () -> Unit, go: (Page) -> Unit) {
    val http = vm.session.http
    val remote = rememberRemote { Agents.list(http) }
    val timed = LocalAccess.current.can("triggers")
    val plans = rememberRemote { if (timed) optional(emptyList()) { Automations.list(http) }.filter(Automation::on) else emptyList() }
    var tab by rememberSaveable { mutableStateOf(if (automations) AgentTab.AUTOMATIONS else AgentTab.AGENTS) }
    var starting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Agent?>(null) }
    val tabs: @Composable () -> Unit = {
        if (LocalAccess.current.can("triggers")) Tabs(tab.ordinal, *AgentTab.entries.map { it.label }.toTypedArray()) { tab = AgentTab.entries[it] }
    }
    if (tab != AgentTab.AGENTS && LocalAccess.current.can("triggers")) return AutomationsScreen(vm, runs = tab == AgentTab.RUNS, remote.data.orEmpty(), dock, tabs, go)
    Section(tr("Agents"), remote = remote, dock = dock, button = {
        ActionButton(tr("New agent"), Icons.Outlined.Add) { starting = true }
    }) {
        tabs()
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.SmartToy, tr("Agents are assistants with their own instructions, tools and knowledge. Make one with New agent."))
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty(), key = Agent::id) { agent ->
                AgentCard(
                    agent, plans.data.orEmpty().filter { it.agentId == agent.id }.map(Automation::summary),
                    onOpen = { vm.conversation.newChat(agent); go(Trail.HOME) }, onEdit = { go(Page(Place.AGENT, agent.id)) }, onDelete = { deleting = agent },
                )
            }
        }
    }
    deleting?.let { agent ->
        DeleteAgent(agent.name, onDismiss = { deleting = null }) { keepNotes ->
            deleting = null
            remote.act { Agents.delete(http, agent, keepNotes) }
        }
    }
    if (starting) {
        StartSheet(http, onBlank = { starting = false; go(Page(Place.AGENT, "")) }, onTemplate = { template ->
            starting = false
            remote.act { Agents.fromTemplate(http, template) }
        }, onDismiss = { starting = false })
    }
}

/** One agent: its own colour, what it is for, and labels that say when it runs by itself ([plans]) and whose it is. Someone else's can't be changed. */
@Composable
private fun AgentCard(agent: Agent, plans: List<String>, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) = Plate(Modifier.fillMaxWidth().padding(vertical = 5.dp), onClick = onOpen) {
    Row(Modifier.padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = if (agent.shared) 14.dp else 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Initial(agent.name, agent.id)
        Column(Modifier.weight(1f)) {
            Text(agent.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(agent.description.ifBlank { agent.model }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val labels = plans.filter(String::isNotBlank).map { it to Tint.GREEN } + listOfNotNull(from(agent)?.let { it to Tint.STONE })
            if (labels.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { labels.forEach { (text, tint) -> Tag(text, tint) } }
        }
        if (!agent.shared) Box {
            var menu by remember { mutableStateOf(false) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("Options for {}", agent.name)) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem({ Text(tr("Settings")) }, { menu = false; onEdit() }, leadingIcon = { Icon(Icons.Outlined.Settings, null) })
                DeleteItem { menu = false; onDelete() }
            }
        }
    }
}

/** "From Alice", for an agent someone shared: it can be used, not changed. */
private fun from(agent: Agent) = if (!agent.shared) null else if (agent.sharedBy.isBlank()) tr("Shared with you") else tr("From {}", agent.sharedBy)

/** How to begin a new agent: blank, or one of the server's starters. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartSheet(http: Http, onBlank: () -> Unit, onTemplate: (AgentTemplate) -> Unit, onDismiss: () -> Unit) {
    val templates = rememberRemote { optional(emptyList()) { Agents.templates(http) } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 12.dp), contentPadding = ListPadding) {
            item { Text(tr("New agent"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) }
            item { Item(tr("Start from scratch"), Icons.Outlined.Add, tr("Write its instructions yourself."), onClick = onBlank) }
            item { Status(templates) }
            if (templates.data.orEmpty().isNotEmpty()) item { ListHeader(tr("Or start from a template")) }
            group(templates.data.orEmpty(), key = { it.id }) { template ->
                Item(template.name, Icons.Outlined.AutoAwesome, template.description, onClick = { onTemplate(template) })
            }
        }
    }
}

/** The ways an agent can use notes, in plain words. */
private val memoryChoices get() = listOf(
    "mine_and_own" to (tr("Your notes and its own") to tr("Reads what it knows about you and keeps its own notes.")),
    "own" to (tr("Its own notes only") to tr("Keeps notes for itself; doesn't read yours.")),
    "mine" to (tr("Your notes only") to tr("Reads and saves to your notes.")),
    "none" to (tr("No notes") to tr("Remembers nothing between chats.")),
)

/** When an agent may save a note. */
private val saveChoices get() = listOf(
    "" to (tr("As in my account") to tr("Follow your own memory setting.")),
    "always" to (tr("Ask me first") to tr("Every note waits for your OK.")),
    "auto" to (tr("Save and tell me") to tr("Saves at once and tells you, with an Undo.")),
    "never" to (tr("Never save") to tr("Reads notes but saves none.")),
)

/** The form of the agent that [page] names; a new one when it names none, in the project of its second name. */
@Composable
fun AgentPage(http: Http, page: Page, onBack: () -> Unit) {
    if (page.isNew) return AgentEditor(http, Agent(model = http.config.model, projectId = page.names.getOrElse(1) { "" }), onBack)
    val remote = rememberRemote { Agents.get(http, page.name) }
    remote.data?.let { AgentEditor(http, it, onBack) } ?: Section(tr("Agent"), onBack, remote) {}
}

/**
 * Every part of one agent, in folding groups, with the server's models, tools, collections and abilities
 * to pick from. A new agent given a project (from that project's page) is made in it.
 */
@Composable
private fun AgentEditor(http: Http, original: Agent, onDone: () -> Unit) {
    var agent by rememberSaveable { mutableStateOf(original) }
    var deleting by remember { mutableStateOf(false) }
    val access = LocalAccess.current
    val choices = rememberRemote {
        AgentChoices(
            http.models(),
            if (access.can("connectors")) optional(emptyMap()) { Connectors.list(http).associate { Connectors.ref(it) to it.name } } else emptyMap(),
            if (access.can("collections")) optional(emptyMap()) { Knowledge.collections(http).associateWith { it } } else emptyMap(),
            optional(emptyList()) { Agents.grants(http) },
        )
    }
    val data = choices.data ?: AgentChoices()
    Section(original.name.ifBlank { tr("New agent") }, onDone, choices, edited = agent != original, actions = {
        if (original.id.isNotEmpty()) PinButton(original.name, agent = original.id)
        if (original.id.isNotEmpty()) IconButton(onClick = { deleting = true }) { Icon(Icons.Outlined.Delete, tr("Delete {}", original.name)) }
    }, button = {
        ActionButton(tr("Save"), Icons.Outlined.Save) { if (agent.name.isNotBlank()) choices.finish { Agents.save(http, agent); onDone() } }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (agent.projectId.isNotEmpty()) Hint(tr("A project agent: it works only in its project's files and memory."))
            if (agent.extras.isNotEmpty()) Hint(tr("Also set on LocalAI's web page: {}. Saving here keeps them.", agent.extras))
            Panel(tr("About"), Icons.Outlined.Badge, tr("Name, description and instructions")) {
                Field(agent.name, { agent = agent.copy(name = it) }, tr("Name"), Icons.Outlined.Badge)
                Field(agent.description, { agent = agent.copy(description = it) }, tr("Description"), Icons.Outlined.Description)
                Field(agent.instructions, { agent = agent.copy(instructions = it) }, tr("Instructions"), Icons.AutoMirrored.Outlined.Notes, lines = 5)
                Hint(tr("Tell the agent who it is and how to work, in plain words."))
            }
            Panel(tr("Model"), Icons.Outlined.Memory, agent.model.ifBlank { tr("Not chosen") }, startOpen = original.id.isEmpty()) {
                ModelPicker(agent.model, data.models) { agent = agent.copy(model = it) }
            }
            if (data.tools.isNotEmpty() || data.collections.isNotEmpty() || LocalDevMode.current) {
                Panel(tr("Tools and knowledge"), Icons.Outlined.Build, tr("{} chosen", agent.mcpServers.size + agent.collections.size), startOpen = false) {
                    if (access.can("connectors")) MultiPick(tr("Tools"), Icons.Outlined.Extension, data.tools, agent.mcpServers) { agent = agent.copy(mcpServers = it) }
                    if (access.can("collections")) MultiPick(tr("Knowledge"), Icons.AutoMirrored.Outlined.MenuBook, data.collections, agent.collections) { agent = agent.copy(collections = it) }
                }
            }
            if (data.grants.isNotEmpty()) {
                Panel(tr("Abilities"), Icons.Outlined.AutoAwesome, tr("{} of {} on", agent.builtins.size, data.grants.size), startOpen = false) {
                    data.grants.forEach { grant -> GrantRow(grant, grant.name in agent.builtins) { on -> agent = agent.copy(builtins = if (on) agent.builtins + grant.name else agent.builtins - grant.name) } }
                }
            }
            Panel(tr("Memory"), Icons.Outlined.NoteAlt, memoryChoices.toMap()[agent.memory]?.first ?: tr("As before"), startOpen = false) {
                Text(tr("What it remembers"), style = MaterialTheme.typography.titleSmall)
                Choices(memoryChoices, agent.memory) { agent = agent.copy(memory = it) }
                if (agent.memory != "none") {
                    Text(tr("When it saves a note"), style = MaterialTheme.typography.titleSmall)
                    Choices(saveChoices, agent.memorySave) { agent = agent.copy(memorySave = it) }
                }
            }
        }
    }
    if (deleting) DeleteAgent(original.name, onDismiss = { deleting = false }) { keepNotes ->
        deleting = false
        choices.act { Agents.delete(http, original, keepNotes); onDone() }
    }
}

/** What the agent editor offers to pick from. */
private data class AgentChoices(
    val models: List<String> = emptyList(),
    val tools: Map<String, String> = emptyMap(),
    val collections: Map<String, String> = emptyMap(),
    val grants: List<Grant> = emptyList(),
)

/** One ability with what it allows; sensitive ones are marked. */
@Composable
private fun GrantRow(grant: Grant, on: Boolean, onChange: (Boolean) -> Unit) = SwitchRow(
    grant.title.ifBlank { grant.name },
    listOf(grant.description, tr("Lets it change or reach more; turn on with care.").takeIf { grant.sensitive }.orEmpty()).filter(String::isNotBlank).joinToString("\n"),
    if (grant.sensitive) Icons.Outlined.WarningAmber else null,
    on = on,
    onSet = onChange,
)

/** A list of radio choices, each with a line of explanation (or none). */
@Composable
fun <T> Choices(options: List<Pair<T, Pair<String, String>>>, selected: T, onSelect: (T) -> Unit) = Column {
    options.forEach { (value, text) ->
        ListItem(
            leadingContent = { RadioButton(selected == value, onClick = null) },
            supportingContent = text.second.takeIf(String::isNotEmpty)?.let { { Text(it) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.selectable(selected == value, role = Role.RadioButton) { onSelect(value) },
        ) { Text(text.first) }
    }
}

/** Asks before deleting an agent, and whether to keep the notes it saved. */
@Composable
private fun DeleteAgent(name: String, onDismiss: () -> Unit, onConfirm: (keepNotes: Boolean) -> Unit) {
    var keep by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Delete, null) },
        title = { Text(tr("Delete {}?", name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("This removes the agent from the server."))
                ListItem(
                    leadingContent = { Checkbox(keep, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.selectable(keep, role = Role.Checkbox) { keep = !keep },
                ) { Text(tr("Keep the notes it saved")) }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(keep) }) { Text(tr("Delete")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

