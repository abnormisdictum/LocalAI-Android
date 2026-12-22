package app.localchat.connections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.create.icon
import app.localchat.files.what
import app.localchat.projects.chats
import app.localchat.ui.ActionButton
import app.localchat.ui.DeleteButton
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter

/** One connector: an http address, or a command the server starts (with one argument per line). */
@Composable
internal fun ConnectorEditor(http: Http, original: Connector, onDone: () -> Unit) {
    var connector by rememberSaveable { mutableStateOf(original) }
    var test by remember { mutableStateOf<ConnectorTest?>(null) }
    val token = rememberTextFieldState()
    val headers = rememberTextFieldState()
    val env = rememberTextFieldState()
    val remote = rememberRemote {}
    val locked = connector.plugin.isNotEmpty()
    // A secret left empty keeps what the server has; a new connector sends what was typed.
    val secret = { state: androidx.compose.foundation.text.input.TextFieldState -> state.text.toString().takeIf { it.isNotBlank() || original.id.isEmpty() } }
    Section(original.name.ifBlank { tr("New tool server") }, onDone, remote, edited = connector != original || listOf(token, headers, env).any { it.text.isNotEmpty() }, actions = {
        if (original.id.isNotEmpty() && !locked) DeleteButton(original.name) { remote.act { Connectors.delete(http, original); onDone() } }
    }, button = {
        if (!locked) {
            ActionButton(tr("Save"), Icons.Outlined.Save) {
                if (connector.name.isNotBlank()) remote.finish {
                    Connectors.save(http, connector.copy(args = connector.args.filter(String::isNotBlank)), ConnectorSecrets(secret(token), secret(headers), secret(env)))
                    onDone()
                }
            }
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (locked) Hint(tr("A plugin set up this connection, so it can't be changed here."))
            Panel(tr("Connection"), Icons.Outlined.Hub, if (connector.transport == "http") tr("Web address") else tr("Command on the server")) {
                Field(connector.name, { connector = connector.copy(name = it) }, tr("Name"), Icons.Outlined.Badge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("http" to Icons.Outlined.Language, "stdio" to Icons.Outlined.Terminal).forEachIndexed { index, (kind, icon) ->
                        SegmentedButton(
                            selected = connector.transport == kind,
                            onClick = { connector = connector.copy(transport = kind) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            icon = { Icon(icon, null, Modifier.padding(end = 4.dp)) },
                        ) { Text(if (kind == "http") tr("Web address") else tr("Command")) }
                    }
                }
                if (connector.transport == "http") {
                    Field(connector.url, { connector = connector.copy(url = it) }, "URL", Icons.Outlined.Link)
                } else {
                    Field(connector.command, { connector = connector.copy(command = it) }, tr("Command"), Icons.Outlined.Terminal)
                    Field(connector.args.joinToString("\n"), { connector = connector.copy(args = it.lines()) }, tr("Arguments, one per line"), Icons.AutoMirrored.Outlined.ViewList, lines = 3)
                }
                SwitchRow(tr("On"), tr("Chats and agents can use it."), Icons.Outlined.PowerSettingsNew, on = connector.enabled, onSet = { connector = connector.copy(enabled = it) })
                SwitchRow(tr("Only for agents"), tr("Plain chats don't get its tools."), Icons.Outlined.SmartToy, on = connector.agentsOnly, onSet = { connector = connector.copy(agentsOnly = it) })
            }
            Panel(tr("Sign-in and secrets"), Icons.Outlined.Key, tr("Sent to the server only; never shown again"), startOpen = original.id.isEmpty()) {
                if (connector.transport == "http") {
                    SecretField(token, if (original.hasToken) tr("Token (saved; type to replace)") else tr("Token"), Icons.Outlined.Key, singleLine = true)
                    SecretField(headers, if (original.hasHeaders) tr("Headers (saved; type to replace)") else tr("Headers, one \"Name: value\" per line"), Icons.Outlined.Shield, singleLine = false)
                } else {
                    SecretField(env, if (original.hasEnv) tr("Environment (saved; type to replace)") else tr("Environment, one NAME=value per line"), Icons.Outlined.Key, singleLine = false)
                }
                Hint(tr("Leave a field empty to keep what the server already has."))
            }
            if (original.id.isNotEmpty()) {
                Panel(tr("Test"), Icons.Outlined.NetworkCheck, test?.let { if (it.ok) tr("Works · {} tools", it.tools.size) else tr("Failed") } ?: tr("Check that it connects")) {
                    OutlinedButton(onClick = { remote.act { test = Connectors.test(http, original) } }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.NetworkCheck, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                        Text(tr("Test connection"))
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
