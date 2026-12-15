package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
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
import app.localchat.ConnectorSecrets
import app.localchat.ConnectorTest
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
    var test by remember { mutableStateOf<ConnectorTest?>(null) }
    val token = rememberTextFieldState()
    val headers = rememberTextFieldState()
    val env = rememberTextFieldState()
    val remote = rememberRemote {}
    val locked = connector.plugin.isNotEmpty()
    // A secret left empty keeps what the server has; a new connector sends what was typed.
    val secret = { state: androidx.compose.foundation.text.input.TextFieldState -> state.text.toString().takeIf { it.isNotBlank() || original.id.isEmpty() } }
    Section(original.name.ifBlank { "New connection" }, onDone, remote, actions = {
        if (original.id.isNotEmpty() && !locked) DeleteButton(original.name) { remote.act { Connectors.delete(config, original); onDone() } }
    }, button = {
        if (!locked) {
            ExtendedFloatingActionButton(
                onClick = {
                    if (connector.name.isNotBlank() && !remote.busy) remote.act {
                        Connectors.save(config, connector.copy(args = connector.args.filter(String::isNotBlank)), ConnectorSecrets(secret(token), secret(headers), secret(env)))
                        onDone()
                    }
                },
                icon = { Icon(Icons.Outlined.Save, null) },
                text = { Text("Save") },
            )
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (locked) Hint("A plugin set up this connection, so it can't be changed here.")
            Panel("Connection", Icons.Outlined.Hub, if (connector.transport == "http") "Web address" else "Command on the server") {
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
                PanelRow("On", "Chats and agents can use it.", Icons.Outlined.PowerSettingsNew, trailing = { Switch(connector.enabled, onCheckedChange = { connector = connector.copy(enabled = it) }) })
                PanelRow("Only for agents", "Plain chats don't get its tools.", Icons.Outlined.SmartToy, trailing = { Switch(connector.agentsOnly, onCheckedChange = { connector = connector.copy(agentsOnly = it) }) })
            }
            Panel("Sign-in and secrets", Icons.Outlined.Key, "Sent to the server only; never shown again", startOpen = original.id.isEmpty()) {
                if (connector.transport == "http") {
                    SecretField(token, if (original.hasToken) "Token (saved; type to replace)" else "Token", Icons.Outlined.Key, singleLine = true)
                    SecretField(headers, if (original.hasHeaders) "Headers (saved; type to replace)" else "Headers, one \"Name: value\" per line", Icons.Outlined.Shield, singleLine = false)
                } else {
                    SecretField(env, if (original.hasEnv) "Environment (saved; type to replace)" else "Environment, one NAME=value per line", Icons.Outlined.Key, singleLine = false)
                }
                Hint("Leave a field empty to keep what the server already has.")
            }
            if (original.id.isNotEmpty()) {
                Panel("Test", Icons.Outlined.NetworkCheck, test?.let { if (it.ok) "Works · ${it.tools.size} tools" else "Failed" } ?: "Check that it connects") {
                    OutlinedButton(onClick = { remote.act { test = Connectors.test(config, original) } }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.NetworkCheck, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                        Text("Test connection")
                    }
                    test?.let { result ->
                        if (result.error.isNotBlank()) ErrorBanner(result.error)
                        result.tools.forEach { (name, about) -> PanelRow(name, about, Icons.Outlined.Build) }
                    }
                }
            }
        }
    }
}
