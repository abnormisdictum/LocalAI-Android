package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.localchat.Agent
import app.localchat.Agents
import app.localchat.Connectors
import app.localchat.Knowledge
import app.localchat.Models
import app.localchat.ServerConfig

/** The saved agents: list them, edit one, or start a chat with one. */
@Composable
fun AgentsScreen(config: ServerConfig, dock: @Composable () -> Unit, onChat: (Agent) -> Unit) {
    val remote = rememberRemote { Agents.list(config) }
    var editing by remember { mutableStateOf<Agent?>(null) }
    editing?.let { agent ->
        AgentEditor(config, agent, onDone = { editing = null; remote.reload() })
        return
    }
    Section("Agents", remote = remote, dock = dock, button = {
        ExtendedFloatingActionButton(
            onClick = { editing = Agent(model = config.model) },
            icon = { Icon(Icons.Outlined.Add, null) },
            text = { Text("New agent") },
        )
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
}

/** Every field of one agent, with the server's models, MCP connectors and collections to pick from. */
@Composable
private fun AgentEditor(config: ServerConfig, original: Agent, onDone: () -> Unit) {
    var agent by remember { mutableStateOf(original) }
    val access = LocalAccess.current
    val choices = rememberRemote {
        Triple(
            Models.installed(config),
            if (access.can("connectors")) Connectors.list(config).associate { Connectors.ref(it) to it.name } else emptyMap(),
            if (access.can("collections")) Knowledge.collections(config).associateWith { it } else emptyMap(),
        )
    }
    val (models, servers, collections) = choices.data ?: Triple(emptyList(), emptyMap(), emptyMap())
    Section(original.name.ifBlank { "New agent" }, onDone, choices, actions = {
        if (original.id.isNotEmpty()) DeleteButton(original.name) { choices.act { Agents.delete(config, original); onDone() } }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            FormGroup("About") {
                Field(agent.name, { agent = agent.copy(name = it) }, "Name", Icons.Outlined.Badge)
                Field(agent.description, { agent = agent.copy(description = it) }, "Description", Icons.Outlined.Description)
                Field(agent.instructions, { agent = agent.copy(instructions = it) }, "Instructions", Icons.AutoMirrored.Outlined.Notes, lines = 5)
                Hint("Tell the agent who it is and how to work, in plain words.")
            }
            FormGroup("Model") { ModelPicker(agent.model, models) { agent = agent.copy(model = it) } }
            FormGroup("Tools and knowledge") {
                if (access.can("connectors") && (LocalDevMode.current || servers.isNotEmpty())) MultiPick("Tools", Icons.Outlined.Extension, servers, agent.mcpServers) { agent = agent.copy(mcpServers = it) }
                if (access.can("collections")) MultiPick("Knowledge", Icons.AutoMirrored.Outlined.MenuBook, collections, agent.collections) { agent = agent.copy(collections = it) }
            }
            Button(
                onClick = { choices.act { Agents.save(config, agent); onDone() } },
                enabled = agent.name.isNotBlank() && !choices.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Save, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text("Save agent")
            }
        }
    }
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
