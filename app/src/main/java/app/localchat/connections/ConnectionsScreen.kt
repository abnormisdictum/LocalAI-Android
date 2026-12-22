package app.localchat.connections

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.localchat.agents.Agents
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.files.what
import app.localchat.projects.ago
import app.localchat.ui.ActionButton
import app.localchat.ui.AskText
import app.localchat.ui.Buttons
import app.localchat.ui.DeleteButton
import app.localchat.ui.EmptyState
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.MultiPick
import app.localchat.ui.NoticeBanner
import app.localchat.ui.PanelRow
import app.localchat.ui.Picker
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import org.json.JSONArray
import org.json.JSONObject

/** What one load of the connections page gives; an area the server doesn't have, or the person may not use, is null or empty. */
private class Connected(val all: List<Connection>?, val kinds: ConnectionKinds, val agents: Map<String, String>, val writers: Int, val writersOf: String, val tools: List<Connector>)

/** Accounts agents use, chat apps people reach them in, and tool servers. */
@Composable
fun ConnectionsScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val access = LocalAccess.current
    val remote = rememberRemote {
        val all = if (access.can("connectors")) optional<List<Connection>?>(null) { Connections.list(http) } else null
        // People who wrote to a bot without being allowed yet: of the first bot that has some.
        val waiting = all.orEmpty().filter { it.on && !it.anyone }.firstNotNullOfOrNull { bot -> optional(0) { Connections.writers(http, bot.id).count { !it.allowed } }.takeIf { it > 0 }?.let { bot.id to it } }
        Connected(all, if (all == null) NO_KINDS else optional(NO_KINDS) { Connections.kinds(http) }, optional(emptyList()) { Agents.list(http) }.associate { it.id to it.name }, waiting?.second ?: 0, waiting?.first.orEmpty(), optional(emptyList()) { Connectors.list(http) })
    }
    val open = LocalUriHandler.current
    var editing by rememberSaveable { mutableStateOf<Connector?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    editing?.let { return ConnectorEditor(http, it, onDone = { editing = null; remote.reload() }) }
    val data = remote.data
    Section(tr("Connections"), onBack, remote, button = { ActionButton(tr("New connection"), Icons.Outlined.Add) { choosing = true } }) {
        val kinds = data?.kinds?.kinds.orEmpty()
        val (accounts, apps) = data?.all.orEmpty().partition { connection -> kinds.find { it.id == connection.kind }?.account ?: (connection.agent.isEmpty()) }
        if (data != null && data.all.isNullOrEmpty() && data.tools.isEmpty()) EmptyState(Icons.Outlined.Hub, tr("Nothing is connected yet. Connect a chat app to reach your agents from it, an account they may use, or a tool server."))
        else LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            fun rows(title: String, list: List<Connection>) {
                if (list.isEmpty()) return
                item(key = title) { ListHeader(title) }
                items(list, key = Connection::id) { each ->
                    Item(each.name, if (each in accounts) Icons.Outlined.AccountCircle else Icons.Outlined.Sms, each.detail(kinds.find { it.id == each.kind }, data?.agents.orEmpty()), onClick = { onOpen(Page(Place.CONNECTION, each.id)) }) {
                        if (each.login in SIGN_IN) http.webPage(WEB)?.let { TextButton(onClick = { open.openUri(it) }) { Text(tr("Sign in")) } } else Text(each.state, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            rows(tr("Accounts"), accounts)
            rows(tr("Chat apps"), apps)
            if (data != null && data.writers > 0) item(key = "writers") {
                NoticeBanner(if (data.writers == 1) tr("1 person wrote to a bot and isn't allowed yet.") else tr("{} people wrote to a bot. They are not allowed yet.", data.writers), tr("Review")) { onOpen(Page(Place.SENDERS, data.writersOf)) }
            }
            if (data?.tools?.isNotEmpty() == true) item(key = "tools") { ListHeader(tr("Tool servers")) }
            items(data?.tools.orEmpty(), key = { "tool " + it.id }) { server ->
                Item(server.name, if (server.transport == "http") Icons.Outlined.Language else Icons.Outlined.Terminal, server.url.ifBlank { server.command }, onClick = { editing = server }) {
                    if (server.login in SIGN_IN) http.webPage("/app/mcp-connectors")?.let { TextButton(onClick = { open.openUri(it) }) { Text(tr("Sign in")) } }
                    Switch(server.enabled, onCheckedChange = { on -> remote.act { Connectors.turn(http, server, on) } }, Modifier.semantics { contentDescription = tr("Use {}", server.name) })
                }
            }
            item(key = "how") { Hint(tr("“Sign in” opens LocalAI's web page, which leads to the service and back.")) }
        }
    }
    if (choosing) NewConnection(data?.kinds?.kinds.orEmpty(), onDismiss = { choosing = false }, onServer = { choosing = false; editing = Connector() }, onKind = { choosing = false; onOpen(Page(Place.CONNECTION, "", it.id)) })
}

/** Where LocalAI's web page has the connections. */
private const val WEB = "/app/chats/connectors"

/** The states of a sign-in that only signing in again mends. */
private val SIGN_IN = setOf("reconnect_needed", "not_connected")
private val NO_KINDS = ConnectionKinds(emptyList(), emptyList())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewConnection(kinds: List<ConnectionKind>, onDismiss: () -> Unit, onServer: () -> Unit, onKind: (ConnectionKind) -> Unit) = ModalBottomSheet(onDismissRequest = onDismiss) {
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Text(tr("New connection"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) }
        items(kinds, key = ConnectionKind::id) { Item(it.title, if (it.account) Icons.Outlined.AccountCircle else Icons.Outlined.Sms, it.about, onClick = { onKind(it) }) }
        item { Item(tr("Tool server"), Icons.Outlined.Extension, tr("An MCP server that gives chats and agents more tools."), onClick = onServer) }
        if (kinds.isEmpty()) item { Hint(tr("Chat apps and accounts appear here once an administrator adds their add-ons.")) }
    }
}

private class OneConnection(val connection: Connection?, val kinds: ConnectionKinds, val agents: Map<String, String>, val notices: Notices?)

/** One connection: how it is, its settings and rules. A page whose first name is empty makes a new one, of the kind in its second. */
@Composable
fun ConnectionScreen(http: Http, page: Page, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote {
        val connection = if (page.isNew) null else Connections.get(http, page.name)
        OneConnection(connection, Connections.kinds(http), Agents.list(http).associate { it.id to it.name }, connection?.let { optional(null) { Connections.notices(http, it.id) } })
    }
    val open = LocalUriHandler.current
    val data = remote.data
    val connection = data?.connection
    val kind = data?.kinds?.kinds?.find { it.id == (connection?.kind ?: page.names.getOrNull(1)) }
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    var agent by rememberSaveable { mutableStateOf<String?>(null) }
    var caps by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var notices by rememberSaveable { mutableStateOf<String?>(null) }
    val token = rememberTextFieldState()
    var tested by remember { mutableStateOf("") }
    val agentNow = agent ?: connection?.agent.orEmpty()
    fun save() = remote.finish {
        val title = (name ?: connection?.name.orEmpty()).trim().ifEmpty { kind?.title.orEmpty() }
        if (connection == null) onOpen(Page(Place.CONNECTION, Connections.create(http, kind!!, title, token.text.toString().trim(), agentNow).id))
        else {
            Connections.save(http, connection, buildMap { put("name", title); put("agent_id", agentNow); caps?.let { put("caps", JSONArray(it)) }; if (token.text.isNotBlank()) put("token", token.text.toString().trim()) })
            notices?.let { Connections.tellHere(http, connection.id, it) }
            onBack()
        }
    }
    Section(connection?.name ?: kind?.title ?: tr("Connection"), onBack, remote, edited = listOf(name, agent, caps, notices).any { it != null } || token.text.isNotEmpty(), actions = {
        connection?.let { DeleteButton(it.name) { remote.finish { Connections.delete(http, it.id); onBack() } } }
    }, button = { if (kind != null && (!kind.needsAgent || agentNow.isNotEmpty())) ActionButton(tr("Save"), Icons.Outlined.Save) { save() } }) {
        if (data == null) return@Section
        Stack {
            if (connection != null) Tray(kind?.title.orEmpty()) {
                SwitchRow(tr("On"), listOf(connection.state, data.agents[connection.agent]?.let { tr("answers as {}", it) }.orEmpty()).filter(String::isNotBlank).joinToString(" · "), Icons.Outlined.PowerSettingsNew, on = connection.on) { on -> remote.act { Connections.turn(http, connection.id, on) } }
                Buttons {
                    SideButton(tr("Test it"), Icons.Outlined.NetworkCheck, enabled = !remote.busy) { remote.act { tested = Connections.test(http, connection.id).let { if (it.isEmpty()) tr("It works.") else tr("It works: the service knows it as {}.", it) } } }
                    if (connection.login in SIGN_IN) http.webPage(WEB)?.let { SideButton(tr("Sign in"), Icons.AutoMirrored.Outlined.OpenInNew) { open.openUri(it) } }
                }
                if (tested.isNotEmpty() && remote.error == null) Hint(tested)
            } else if (kind == null) Hint(tr("The server doesn't offer this service (any more)."))
            if (kind != null) Tray(tr("Set up")) {
                if (connection == null && kind.setup.isNotBlank()) Hint(tr("You need: {}", kind.setup))
                Field(name ?: connection?.name.orEmpty(), { name = it }, tr("Name"), Icons.Outlined.Badge)
                if (!kind.account) Picker(tr("Who answers"), Icons.Outlined.SmartToy, agentNow, data.agents, gone = tr("Pick an agent")) { agent = it }
                if (!kind.signsIn) SecretField(token, if (connection?.hasToken == true) tr("Token (saved; type to replace it)") else tr("Token"), Icons.Outlined.Key, singleLine = true)
                else if (connection == null) Hint(tr("Save it first, then sign in on LocalAI's web page."))
            }
            if (connection != null && kind?.account == false) Tray(tr("Rules")) {
                PanelRow(tr("Who may write"), who(connection), Icons.Outlined.Group, onClick = { onOpen(Page(Place.SENDERS, connection.id)) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
                val may = data.kinds.capabilities.filter { it.name in kind.permissions || it.name in connection.caps }
                if (may.isNotEmpty()) MultiPick(tr("What they may do"), Icons.Outlined.Build, may.associate { it.name to it.title }, caps ?: connection.caps) { caps = it }
                if (may.any { it.sensitive && it.name in (caps ?: connection.caps) }) Hint(tr("Some of these are sensitive: only people you pair with can use them."))
                data.notices?.takeIf { it.choices.isNotEmpty() }?.let { all -> Picker(tr("Tell me here"), Icons.Outlined.Notifications, notices ?: all.now, all.choices.toMap(), gone = tr("Not set")) { notices = it } }
            }
        }
    }
}

private fun who(connection: Connection) = when {
    connection.anyone -> tr("Anyone who finds the bot")
    connection.allow.isEmpty() -> tr("Nobody yet")
    connection.allow.size == 1 -> tr("1 person or group")
    else -> tr("{} people or groups", connection.allow.size)
}

/** Who may write to one bot, how to pair someone, and who tried lately. */
@Composable
fun SendersScreen(http: Http, id: String, onBack: () -> Unit) {
    class Loaded(val connection: Connection, val kind: ConnectionKind?, val writers: List<Writer>, val attempts: List<Attempt>)
    val remote = rememberRemote {
        val kinds = optional(NO_KINDS) { Connections.kinds(http) }
        val connection = Connections.get(http, id)
        Loaded(connection, kinds.kinds.find { it.id == connection.kind }, Connections.writers(http, id), optional(emptyList()) { Connections.attempts(http, id, kinds.capabilities.associate { it.name to it.title }) })
    }
    var code by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    val copy = rememberCopy()
    val data = remote.data
    Section(tr("Who may write"), onBack, remote) {
        if (data == null) return@Section
        val connection = data.connection
        val names = data.writers.associate { it.id to it.name }
        Stack {
            if (connection.anyone) NoticeBanner(tr("Anyone who can message this bot may use its agent."), tr("Stop that")) { remote.act { Connections.save(http, connection, mapOf("accept_any" to false)) } }
            Tray(tr("Allowed")) {
                connection.paired.forEach { person ->
                    PanelRow(names[person.id] ?: person.id, listOf(if (person.me) tr("Paired · that is you") else tr("Paired"), ago(person.until).let { if (it.isEmpty()) "" else tr("ends {}", it) }).filter(String::isNotBlank).joinToString(" · "), Icons.Outlined.VerifiedUser) {
                        TextButton(onClick = { remote.act { Connections.setMe(http, id, person.id, !person.me) } }) { Text(if (person.me) tr("Not me") else tr("That's me")) }
                        DeleteButton(tr("the pairing of {}", names[person.id] ?: person.id)) { remote.act { Connections.unpair(http, id, person.id) } }
                    }
                }
                connection.allow.filter { who -> connection.paired.none { it.id == who } }.forEach { who ->
                    PanelRow(names[who] ?: who, if (connection.trust.text(who) == "act") tr("Everyone in it may act") else if (who in names) tr("May write, no sensitive actions") else tr("It answers there"), Icons.Outlined.Person) {
                        DeleteButton(names[who] ?: who) { remote.act { Connections.save(http, connection, mapOf("allow" to JSONArray(connection.allow - who), "allow_trust" to JSONObject(connection.trust.toString()).apply { remove(who) })) } }
                    }
                }
                if (connection.allow.isEmpty() && connection.paired.isEmpty()) Hint(tr("Nobody yet. The bot ignores everyone who isn't allowed."))
                TextButton(onClick = { adding = true }) { Text(tr("Allow by name or number")) }
            }
            Tray(tr("Pair a person")) {
                if (code.isNotEmpty()) Text(code, style = MaterialTheme.typography.headlineMedium)
                Hint(if (code.isEmpty()) tr("Pairing proves that an account is really theirs, which sensitive actions need.") else tr("Ask the person to send this code to the bot. It works once, for ten minutes."))
                Buttons {
                    if (code.isNotEmpty()) SideButton(tr("Copy"), Icons.Outlined.ContentCopy) { copy(code) }
                    SideButton(if (code.isEmpty()) tr("Make a code") else tr("New code"), Icons.Outlined.Pin, enabled = !remote.busy) { remote.act { code = Connections.pair(http, id) } }
                }
            }
            val waiting = data.writers.filterNot(Writer::allowed)
            if (waiting.isNotEmpty() || data.attempts.isNotEmpty()) Tray(tr("Lately")) {
                waiting.forEach { writer ->
                    PanelRow(tr("{} wrote to it", writer.name), listOf(tr("Not allowed yet"), writer.chat, ago(writer.last)).filter(String::isNotBlank).joinToString(" · "), Icons.Outlined.PersonOff) {
                        TextButton(onClick = { remote.act { Connections.allow(http, id, writer.id) } }) { Text(tr("Allow")) }
                    }
                }
                data.attempts.take(MOST).forEach { PanelRow(it.who, listOf(it.what, ago(it.at)).filter(String::isNotBlank).joinToString(" · "), Icons.Outlined.History) }
            }
        }
        if (adding) AskText(tr("Allow someone"), data.kind?.senderHint?.ifBlank { null } ?: tr("Name or number on the service"), Icons.Outlined.PersonAdd, action = tr("Allow"), onDismiss = { adding = false }, onDone = { who ->
            adding = false
            remote.act { Connections.save(http, connection, mapOf("allow" to JSONArray((connection.allow + who).distinct()))) }
        })
    }
}

/** How many of the latest attempts are shown. */
private const val MOST = 15
