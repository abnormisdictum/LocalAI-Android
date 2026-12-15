package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Notes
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
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.localchat.Agent
import app.localchat.AgentTemplate
import app.localchat.Agents
import app.localchat.Connectors
import app.localchat.Grant
import app.localchat.Knowledge
import app.localchat.Models
import app.localchat.ServerConfig

/** The saved agents: list them, start one blank or from a template, edit one, or chat with one. */
@Composable
fun AgentsScreen(config: ServerConfig, dock: @Composable () -> Unit, onChat: (Agent) -> Unit) {
    val remote = rememberRemote { Agents.list(config) }
    var editing by remember { mutableStateOf<Agent?>(null) }
    var starting by remember { mutableStateOf(false) }
    editing?.let { agent ->
        AgentEditor(config, agent, onDone = { editing = null; remote.reload() })
        return
    }
    Section("Agents", remote = remote, dock = dock, button = {
        ExtendedFloatingActionButton(onClick = { starting = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New agent") })
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.SmartToy, "Agents are assistants with their own instructions, tools and knowledge. Make one with New agent.")
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty(), key = { it.id }) { agent ->
                Item(agent.name, Icons.Outlined.SmartToy, agent.description.ifBlank { agent.model }, onClick = { editing = agent }, trailing = {
                    FilledTonalIconButton(onClick = { onChat(agent) }) { Icon(Icons.AutoMirrored.Outlined.Chat, "Chat with ${agent.name}") }
                })
            }
        }
    }
    if (starting) {
        StartSheet(config, onBlank = { starting = false; editing = Agent(model = config.model) }, onTemplate = { template ->
            starting = false
            remote.act { Agents.fromTemplate(config, template) }
        }, onDismiss = { starting = false })
    }
}

/** How to begin a new agent: blank, or one of the server's starters. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartSheet(config: ServerConfig, onBlank: () -> Unit, onTemplate: (AgentTemplate) -> Unit, onDismiss: () -> Unit) {
    val templates = rememberRemote { runCatching { Agents.templates(config) }.getOrDefault(emptyList()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 12.dp), contentPadding = ListPadding) {
            item { Text("New agent", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) }
            item { Item("Start from scratch", Icons.Outlined.Add, "Write its instructions yourself.", onClick = onBlank) }
            if (templates.data.orEmpty().isNotEmpty()) item { ListHeader("Or start from a template") }
            items(templates.data.orEmpty(), key = { it.id }) { template ->
                Item(template.name, Icons.Outlined.AutoAwesome, template.description, onClick = { onTemplate(template) })
            }
        }
    }
}

/** The ways an agent can use notes, in plain words. */
private val memoryChoices = listOf(
    "mine_and_own" to ("Your notes and its own" to "Reads what it knows about you and keeps its own notes."),
    "own" to ("Its own notes only" to "Keeps notes for itself; doesn't read yours."),
    "mine" to ("Your notes only" to "Reads and saves to your notes."),
    "none" to ("No notes" to "Remembers nothing between chats."),
)

/** When an agent may save a note. */
private val saveChoices = listOf(
    "" to ("As in my account" to "Follow your own memory setting."),
    "always" to ("Ask me first" to "Every note waits for your OK."),
    "auto" to ("Save and tell me" to "Saves at once and tells you, with an Undo."),
    "never" to ("Never save" to "Reads notes but saves none."),
)

/** Every part of one agent, in folding groups, with the server's models, tools, collections and abilities to pick from. */
@Composable
private fun AgentEditor(config: ServerConfig, original: Agent, onDone: () -> Unit) {
    var agent by remember { mutableStateOf(original) }
    var deleting by remember { mutableStateOf(false) }
    val access = LocalAccess.current
    val choices = rememberRemote {
        AgentChoices(
            Models.installed(config),
            if (access.can("connectors")) Connectors.list(config).associate { Connectors.ref(it) to it.name } else emptyMap(),
            if (access.can("collections")) Knowledge.collections(config).associateWith { it } else emptyMap(),
            runCatching { Agents.grants(config) }.getOrDefault(emptyList()),
        )
    }
    val data = choices.data ?: AgentChoices()
    Section(original.name.ifBlank { "New agent" }, onDone, choices, actions = {
        if (original.id.isNotEmpty()) IconButton(onClick = { deleting = true }) { Icon(Icons.Outlined.Delete, "Delete ${original.name}") }
    }, button = {
        ExtendedFloatingActionButton(
            onClick = { if (agent.name.isNotBlank() && !choices.busy) choices.act { Agents.save(config, agent); onDone() } },
            icon = { Icon(Icons.Outlined.Save, null) },
            text = { Text("Save") },
        )
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel("About", Icons.Outlined.Badge, "Name, description and instructions") {
                Field(agent.name, { agent = agent.copy(name = it) }, "Name", Icons.Outlined.Badge)
                Field(agent.description, { agent = agent.copy(description = it) }, "Description", Icons.Outlined.Description)
                Field(agent.instructions, { agent = agent.copy(instructions = it) }, "Instructions", Icons.AutoMirrored.Outlined.Notes, lines = 5)
                Hint("Tell the agent who it is and how to work, in plain words.")
            }
            Panel("Model", Icons.Outlined.Memory, agent.model.ifBlank { "Not chosen" }, startOpen = original.id.isEmpty()) {
                ModelPicker(agent.model, data.models) { agent = agent.copy(model = it) }
            }
            if (data.tools.isNotEmpty() || data.collections.isNotEmpty() || LocalDevMode.current) {
                Panel("Tools and knowledge", Icons.Outlined.Build, "${agent.mcpServers.size + agent.collections.size} chosen", startOpen = false) {
                    if (access.can("connectors")) MultiPick("Tools", Icons.Outlined.Extension, data.tools, agent.mcpServers) { agent = agent.copy(mcpServers = it) }
                    if (access.can("collections")) MultiPick("Knowledge", Icons.AutoMirrored.Outlined.MenuBook, data.collections, agent.collections) { agent = agent.copy(collections = it) }
                }
            }
            if (data.grants.isNotEmpty()) {
                Panel("Abilities", Icons.Outlined.AutoAwesome, "${agent.builtins.size} of ${data.grants.size} on", startOpen = false) {
                    data.grants.forEach { grant -> GrantRow(grant, grant.name in agent.builtins) { on -> agent = agent.copy(builtins = if (on) agent.builtins + grant.name else agent.builtins - grant.name) } }
                }
            }
            Panel("Memory", Icons.Outlined.NoteAlt, memoryChoices.toMap()[agent.memory]?.first ?: "As before", startOpen = false) {
                Text("What it remembers", style = MaterialTheme.typography.titleSmall)
                Choices(memoryChoices, agent.memory) { agent = agent.copy(memory = it) }
                if (agent.memory != "none") {
                    Text("When it saves a note", style = MaterialTheme.typography.titleSmall)
                    Choices(saveChoices, agent.memorySave) { agent = agent.copy(memorySave = it) }
                }
            }
        }
    }
    if (deleting) DeleteAgent(original.name, onDismiss = { deleting = false }) { keepNotes ->
        deleting = false
        choices.act { Agents.delete(config, original, keepNotes); onDone() }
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
private fun GrantRow(grant: Grant, on: Boolean, onChange: (Boolean) -> Unit) = PanelRow(
    grant.title.ifBlank { grant.name },
    listOf(grant.description, "Lets it change or reach more; turn on with care.".takeIf { grant.sensitive }.orEmpty()).filter(String::isNotBlank).joinToString("\n"),
    if (grant.sensitive) Icons.Outlined.WarningAmber else null,
    trailing = { Switch(on, onCheckedChange = onChange) },
)

/** A list of radio choices, each with a line of explanation. */
@Composable
private fun Choices(options: List<Pair<String, Pair<String, String>>>, selected: String, onSelect: (String) -> Unit) = Column {
    options.forEach { (value, text) ->
        ListItem(
            leadingContent = { RadioButton(selected == value, onClick = null) },
            supportingContent = { Text(text.second) },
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
        title = { Text("Delete $name?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This removes the agent from the server.")
                ListItem(
                    leadingContent = { Checkbox(keep, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.selectable(keep, role = Role.Checkbox) { keep = !keep },
                ) { Text("Keep the notes it saved") }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(keep) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A form field with an icon; [lines] above one makes it a multi-line field. */
@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, icon: ImageVector, lines: Int = 1) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    leadingIcon = { Icon(icon, null) },
    singleLine = lines == 1,
    minLines = lines,
    modifier = Modifier.fillMaxWidth(),
)
