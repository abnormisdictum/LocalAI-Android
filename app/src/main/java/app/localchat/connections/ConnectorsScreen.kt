package app.localchat.connections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.files.what
import app.localchat.projects.chats
import app.localchat.ui.ActionButton
import app.localchat.ui.DeleteButton
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote

/** The MCP servers the server's chats and agents can use. */
@Composable
fun ConnectorsScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { Connectors.list(http) }
    var editing by rememberSaveable { mutableStateOf<Connector?>(null) }
    editing?.let { connector ->
        ConnectorEditor(http, connector, onDone = { editing = null; remote.reload() })
        return
    }
    Section("Tool connections", onBack, remote, button = {
        ActionButton("New connection", Icons.Outlined.Add) { editing = Connector() }
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Hub, "No tool connections yet. Add an MCP server to give chats and agents more tools.")
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty(), key = { it.id }) { connector ->
                Item(
                    connector.name,
                    if (connector.transport == "http") Icons.Outlined.Language else Icons.Outlined.Terminal,
                    connector.url.ifBlank { connector.command },
                    onClick = { editing = connector },
                    trailing = { Switch(connector.enabled, onCheckedChange = { on -> remote.act { Connectors.save(http, connector.copy(enabled = on)) } }, Modifier.semantics { contentDescription = "Use ${connector.name}" }) },
                )
            }
        }
    }
}

/** One connector: an http address, or a command the server starts (with one argument per line). */
@Composable
private fun ConnectorEditor(http: Http, original: Connector, onDone: () -> Unit) {
    var connector by rememberSaveable { mutableStateOf(original) }
    var test by remember { mutableStateOf<ConnectorTest?>(null) }
    val token = rememberTextFieldState()
    val headers = rememberTextFieldState()
    val env = rememberTextFieldState()
    val remote = rememberRemote {}
    val locked = connector.plugin.isNotEmpty()
    // A secret left empty keeps what the server has; a new connector sends what was typed.
    val secret = { state: androidx.compose.foundation.text.input.TextFieldState -> state.text.toString().takeIf { it.isNotBlank() || original.id.isEmpty() } }
    Section(original.name.ifBlank { "New connection" }, onDone, remote, edited = connector != original || listOf(token, headers, env).any { it.text.isNotEmpty() }, actions = {
        if (original.id.isNotEmpty() && !locked) DeleteButton(original.name) { remote.act { Connectors.delete(http, original); onDone() } }
    }, button = {
        if (!locked) {
            ActionButton("Save", Icons.Outlined.Save) {
                if (connector.name.isNotBlank()) remote.finish {
                    Connectors.save(http, connector.copy(args = connector.args.filter(String::isNotBlank)), ConnectorSecrets(secret(token), secret(headers), secret(env)))
                    onDone()
                }
            }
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
                SwitchRow("On", "Chats and agents can use it.", Icons.Outlined.PowerSettingsNew, on = connector.enabled, onSet = { connector = connector.copy(enabled = it) })
                SwitchRow("Only for agents", "Plain chats don't get its tools.", Icons.Outlined.SmartToy, on = connector.agentsOnly, onSet = { connector = connector.copy(agentsOnly = it) })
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
                    OutlinedButton(onClick = { remote.act { test = Connectors.test(http, original) } }, modifier = Modifier.fillMaxWidth()) {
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
