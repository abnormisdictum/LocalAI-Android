package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.localchat.Agent
import app.localchat.Agents
import app.localchat.Connectors
import app.localchat.Knowledge
import app.localchat.Models
import app.localchat.R
import app.localchat.ServerConfig

/** The saved agents: list them, edit one, or start a chat with one. */
@Composable
fun AgentsScreen(config: ServerConfig, onBack: () -> Unit, onChat: (Agent) -> Unit) {
    val remote = rememberRemote { Agents.list(config) }
    var editing by remember { mutableStateOf<Agent?>(null) }
    editing?.let { agent ->
        AgentEditor(config, agent, onDone = { editing = null; remote.reload() })
        return
    }
    Section("Agents", onBack, remote, actions = {
        IconButton(onClick = { editing = Agent(model = config.model) }) { Icon(painterResource(R.drawable.ic_add), "New agent") }
    }) {
        if (remote.data?.isEmpty() == true) Text("No agents yet. Tap + to make one.", Modifier.padding(16.dp))
        LazyColumn {
            items(remote.data.orEmpty(), key = { it.id }) { agent ->
                Item(agent.name, agent.description, onClick = { editing = agent }, trailing = {
                    TextButton(onClick = { onChat(agent) }) { Text("Chat") }
                })
            }
        }
    }
}

/** Every field of one agent, with the server's models, MCP connectors and collections to pick from. */
@Composable
private fun AgentEditor(config: ServerConfig, original: Agent, onDone: () -> Unit) {
    var agent by remember { mutableStateOf(original) }
    val choices = rememberRemote { Triple(Models.installed(config), Connectors.list(config).associate { Connectors.ref(it) to it.name }, Knowledge.collections(config).associateWith { it }) }
    val (models, servers, collections) = choices.data ?: Triple(emptyList(), emptyMap(), emptyMap())
    Section(original.name.ifBlank { "New agent" }, onDone, choices, actions = {
        if (original.id.isNotEmpty()) DeleteButton(original.name) { choices.act { Agents.delete(config, original); onDone() } }
    }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(agent.name, { agent = agent.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(agent.description, { agent = agent.copy(description = it) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(agent.instructions, { agent = agent.copy(instructions = it) }, label = { Text("Instructions") }, minLines = 5, modifier = Modifier.fillMaxWidth())
            ModelPicker(agent.model, models) { agent = agent.copy(model = it) }
            MultiPick("MCP connectors", servers, agent.mcpServers) { agent = agent.copy(mcpServers = it) }
            MultiPick("Knowledge", collections, agent.collections) { agent = agent.copy(collections = it) }
            Button(
                onClick = { choices.act { Agents.save(config, agent); onDone() } },
                enabled = agent.name.isNotBlank() && !choices.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
