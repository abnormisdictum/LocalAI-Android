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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.Connector
import app.localchat.Connectors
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
    Section("Tool connections", onBack, remote, button = {
        ExtendedFloatingActionButton(onClick = { editing = Connector() }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New connection") })
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Hub, "No tool connections yet. Add an MCP server to give chats and agents more tools.")
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty(), key = { it.id }) { connector ->
                Item(
                    connector.name,
                    if (connector.transport == "http") Icons.Outlined.Language else Icons.Outlined.Terminal,
                    connector.url.ifBlank { connector.command },
                    onClick = { editing = connector },
                    trailing = { Switch(connector.enabled, onCheckedChange = { on -> remote.act { Connectors.save(config, connector.copy(enabled = on)) } }) },
                )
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
    Section(original.name.ifBlank { "New connection" }, onDone, remote, actions = {
        if (original.id.isNotEmpty()) DeleteButton(original.name) { remote.act { Connectors.delete(config, original); onDone() } }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            FormGroup("Connection") {
                Field(connector.name, { connector = connector.copy(name = it) }, "Name", Icons.Outlined.Badge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("http" to Icons.Outlined.Language, "stdio" to Icons.Outlined.Terminal).forEachIndexed { index, (kind, icon) ->
                        SegmentedButton(
                            selected = connector.transport == kind,
                            onClick = { connector = connector.copy(transport = kind) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            icon = { Icon(icon, null, Modifier.padding(end = 4.dp)) },
                        ) { Text(if (kind == "http") "Web address" else "Command") }
                    }
                }
                if (connector.transport == "http") {
                    Field(connector.url, { connector = connector.copy(url = it) }, "URL", Icons.Outlined.Link)
                } else {
                    Field(connector.command, { connector = connector.copy(command = it) }, "Command", Icons.Outlined.Terminal)
                    Field(connector.args.joinToString("\n"), { connector = connector.copy(args = it.lines()) }, "Arguments, one per line", Icons.AutoMirrored.Outlined.ViewList, lines = 3)
                }
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.PowerSettingsNew, null) },
                    trailingContent = { Switch(connector.enabled, onCheckedChange = { connector = connector.copy(enabled = it) }) },
                ) { Text("Enabled") }
            }
            Button(
                onClick = { remote.act { Connectors.save(config, connector.copy(args = connector.args.filter(String::isNotBlank))); onDone() } },
                enabled = connector.name.isNotBlank() && !remote.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Save, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text("Save connection")
            }
            if (original.id.isNotEmpty()) {
                OutlinedButton(onClick = { remote.act { result = Connectors.test(config, original) } }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.NetworkCheck, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                    Text("Test connection")
                }
            }
            if (result.isNotEmpty()) Text(result, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
