package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.localchat.Connector
import app.localchat.Connectors
import app.localchat.R
import app.localchat.ServerConfig

/** The MCP servers the server's chats and agents can use. */
@Composable
fun ConnectorsScreen(config: ServerConfig, onBack: () -> Unit) {
    val remote = rememberRemote { Connectors.list(config) }
    var editing by remember { mutableStateOf<Connector?>(null) }
    editing?.let { connector ->
        ConnectorEditor(config, connector, onDone = { editing = null; remote.reload() })
        return
    }
    Section("MCP connectors", onBack, remote, actions = {
        IconButton(onClick = { editing = Connector() }) { Icon(painterResource(R.drawable.ic_add), "New connector") }
    }) {
        if (remote.data?.isEmpty() == true) Text("No MCP connectors yet. Tap + to add one.", Modifier.padding(16.dp))
        LazyColumn {
            items(remote.data.orEmpty(), key = { it.id }) { connector ->
                Item(connector.name, connector.url.ifBlank { connector.command }, onClick = { editing = connector }, trailing = {
                    Switch(connector.enabled, onCheckedChange = { on -> remote.act { Connectors.save(config, connector.copy(enabled = on)) } })
                })
            }
        }
    }
}

/** One connector: an http address, or a command the server starts (with one argument per line). */
@Composable
private fun ConnectorEditor(config: ServerConfig, original: Connector, onDone: () -> Unit) {
    var connector by remember { mutableStateOf(original) }
    var result by remember { mutableStateOf("") }
    val remote = rememberRemote {}
    Section(original.name.ifBlank { "New connector" }, onDone, remote, actions = {
        if (original.id.isNotEmpty()) DeleteButton(original.name) { remote.act { Connectors.delete(config, original); onDone() } }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(connector.name, { connector = connector.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("http", "stdio").forEach { kind ->
                    FilterChip(connector.transport == kind, onClick = { connector = connector.copy(transport = kind) }, label = { Text(kind) })
                }
            }
            if (connector.transport == "http") {
                OutlinedTextField(connector.url, { connector = connector.copy(url = it) }, label = { Text("URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedTextField(connector.command, { connector = connector.copy(command = it) }, label = { Text("Command") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    connector.args.joinToString("\n"),
                    { connector = connector.copy(args = it.lines()) },
                    label = { Text("Arguments, one per line") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(connector.enabled, onCheckedChange = { connector = connector.copy(enabled = it) })
                Text("Enabled", Modifier.padding(start = 12.dp))
            }
            Button(
                onClick = { remote.act { Connectors.save(config, connector.copy(args = connector.args.filter(String::isNotBlank))); onDone() } },
                enabled = connector.name.isNotBlank() && !remote.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
            if (original.id.isNotEmpty()) {
                OutlinedButton(onClick = { remote.act { result = Connectors.test(config, original) } }, modifier = Modifier.fillMaxWidth()) { Text("Test connection") }
            }
            if (result.isNotEmpty()) Text(result)
        }
    }
}
