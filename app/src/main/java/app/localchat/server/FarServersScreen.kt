package app.localchat.server

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.localchat.core.Http
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.ListHeader
import app.localchat.ui.MainButton
import app.localchat.ui.MultiPick
import app.localchat.ui.OneOf
import app.localchat.ui.PanelRow
import app.localchat.ui.Remote
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter

private val KINDS get() = listOf("localai" to "LocalAI", "openai" to tr("OpenAI-like"), "anthropic" to "Anthropic", INVITE to tr("Invite"))
private const val INVITE = "invite"

/** Other servers whose models are used here, and a way to add one. */
@Composable
fun FarServersScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { FarServers.list(http) }
    Section(tr("Other servers"), onBack, remote) {
        Stack {
            if (remote.data.orEmpty().isNotEmpty()) ListHeader(tr("Added"))
            remote.data.orEmpty().forEach { ServerCard(it) { work -> remote.act { work(http) } } }
            if (remote.data != null) NewServer(http, remote)
            Hint(tr("Your server talks to it, this app does not. The key stays on your server."))
        }
    }
}

@Composable
private fun ServerCard(server: FarServer, act: (suspend (Http) -> Unit) -> Unit) = Tray {
    val count = server.entries.size
    PanelRow(server.name, listOf(KINDS.toMap()[server.kind] ?: server.kind, if (count == 1) tr("1 model") else tr("{} models used here", count)).joinToString(" · "), Icons.Outlined.Dns) { Text(server.shown, style = MaterialTheme.typography.labelMedium) }
    if (server.error.isNotEmpty()) Hint(server.error)
    if (server.fresh.isNotEmpty()) MultiPick(tr("New there"), Icons.Outlined.Add, server.fresh.associate { it.id to it.id }, emptyList()) { picked -> act { FarServers.adopt(it, server, server.fresh.filter { model -> model.id in picked }) } }
    Row {
        TextButton(onClick = { act { FarServers.refresh(it, server) } }) { Text(tr("Ask again")) }
        DeleteButton(server.name) { act { FarServers.remove(it, server) } }
    }
}

@Composable
private fun NewServer(http: Http, remote: Remote<List<FarServer>>) = Tray(tr("Add a server")) {
    var kind by rememberSaveable { mutableStateOf("localai") }
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val key = rememberTextFieldState()
    var offered by remember { mutableStateOf<List<FarModel>?>(null) }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val clear = { offered = null; url = ""; name = ""; key.clearText() }
    OneOf(KINDS, kind, { kind = it; offered = null })
    Field(name, { name = it }, tr("Name"), Icons.Outlined.Badge)
    if (kind == INVITE) {
        Field(url, { url = it }, tr("The other server's invitation"), Icons.Outlined.Link)
        return@Tray MainButton(tr("Join"), Icons.Outlined.Add, enabled = !remote.busy && url.isNotBlank() && name.isNotBlank()) { remote.act { FarServers.join(http, name.trim(), url.trim()); clear() } }
    }
    if (kind != "anthropic") Field(url, { url = it; offered = null }, tr("Address"), Icons.Outlined.Link)
    SecretField(key, tr("API key"), Icons.Outlined.Key, singleLine = true)
    SideButton(tr("Test and list models"), Icons.Outlined.Search, enabled = !remote.busy) {
        remote.act { offered = null; offered = FarServers.test(http, kind, url, key.text.toString()); picked = emptyList() }
    }
    val models = offered ?: return@Tray
    MultiPick(tr("Its models"), Icons.Outlined.Add, models.associate { it.id to it.id }, picked) { picked = it }
    if (picked.isNotEmpty()) MainButton(if (picked.size == 1) tr("Add 1 model") else tr("Add {} models", picked.size), Icons.Outlined.Add, enabled = !remote.busy) {
        remote.act { FarServers.add(http, kind, name.trim().ifEmpty { KINDS.toMap().getValue(kind) }, url, key.text.toString(), models.filter { it.id in picked }); clear() }
    }
}
