package app.localchat.server

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.number
import app.localchat.core.tr
import app.localchat.ui.Figures
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.Meter
import app.localchat.ui.OneOf
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter

private const val PACE_MS = 5_000L

/** How much was used, by model; administrators also see everyone's, the latest requests and what the engines wrote. */
@Composable
fun UsageScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val admin = LocalAccess.current.admin
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Section(if (admin) tr("Usage and activity") else tr("Usage"), onBack) {
        if (admin) Tabs(tab, tr("Usage"), tr("Requests"), tr("Logs")) { tab = it }
        when (tab) {
            1 -> Requests(http, onOpen)
            2 -> Logs(http)
            else -> Used(http, admin)
        }
    }
}

@Composable
private fun Used(http: Http, admin: Boolean) {
    var period by rememberSaveable { mutableStateOf("week") }
    var user by rememberSaveable { mutableStateOf("") }
    val remote = key(period) { rememberRemote { Activity.usage(http, period, admin) } }
    Status(remote)
    Stack {
        OneOf(listOf("day" to tr("Day"), "week" to tr("Week"), "month" to tr("Month")), period, { period = it })
        val all = remote.data ?: return@Stack
        if (all.people.size > 1) Picker(tr("Used by"), Icons.Outlined.Person, user, mapOf("" to tr("Everyone")) + all.people, gone = tr("Everyone")) { user = it }
        val usage = all.of(user.takeIf { it in all.people }.orEmpty())
        Tray(when (period) { "day" -> tr("Today"); "week" -> tr("This week"); else -> tr("This month") }) {
            Figures(short(usage.tokens) to tr("tokens"), "%,d".format(usage.requests) to tr("requests"), short(if (usage.requests > 0) usage.tokens / usage.requests else 0) to tr("tokens each"))
        }
        if (usage.models.isNotEmpty()) Tray(tr("By model")) {
            val most = usage.models.first().second.coerceAtLeast(1)
            usage.models.forEach { (model, tokens) -> Meter(model, short(tokens), tokens.toFloat() / most) }
        }
    }
}

/** A number in a few signs, such as "412 k" or "1.3 M". */
fun short(number: Long): String = when {
    number < 1_000 -> number.toString()
    number < 1_000_000 -> if (number < 10_000) "%.1f k".format(number / 1e3) else "${number / 1_000} k"
    else -> "%.1f M".format(number / 1e6)
}

@Composable
private fun Requests(http: Http, onOpen: (Page) -> Unit) {
    var failed by rememberSaveable { mutableStateOf(false) }
    val remote = rememberRemote { Activity.requests(http) }
    WhileSeen(remote, { PACE_MS }) { if (remote.data != null) remote.renew() }
    Status(remote)
    LazyColumn(contentPadding = ListPadding) {
        item { OneOf(listOf(false to tr("All"), true to tr("Failed")), failed, { failed = it }) }
        if (remote.data?.isEmpty() == true) item { Hint(tr("Nothing yet. Requests are kept only while tracing is on, in the server settings under Diagnostics.")) }
        items(remote.data.orEmpty().filter { !failed || it.failed }, key = Request::id) { request ->
            Item(request.title, if (request.failed) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle, about(request), onClick = { onOpen(Page(Place.REQUEST, request.id)) })
        }
    }
}

private fun about(request: Request) = listOf(
    moment(request.at), request.who, if (request.failed) request.error.ifEmpty { tr("Failed ({})", request.status) } else tr("%,d ms").format(request.millis),
).filter(String::isNotEmpty).joinToString(" · ")

/** One request: how it went, and what was sent and answered as far as the server kept it. */
@Composable
fun RequestScreen(http: Http, id: String, onBack: () -> Unit) {
    val remote = rememberRemote { Activity.request(http, id) }
    Section(remote.data?.request?.title ?: tr("Request"), onBack, remote) {
        val (request, asked, answered) = remote.data ?: return@Section
        Stack {
            Hint(about(request))
            Hint("${request.method} ${request.path}")
            listOf(tr("Sent") to asked, tr("Answered") to answered).forEach { (title, text) -> if (text.isNotEmpty()) Tray(title) { Log(text) } }
        }
    }
}

@Composable
private fun Logs(http: Http) {
    val remote = rememberRemote { Activity.logs(http) }
    var model by rememberSaveable { mutableStateOf("") }
    Status(remote)
    Stack {
        val models = remote.data ?: return@Stack
        if (models.isEmpty()) return@Stack Hint(tr("No engine has written anything yet. Logs are kept only while this is on in the server settings under Diagnostics."))
        val shown = model.ifEmpty { models.first() }
        Picker(tr("Model"), Icons.Outlined.Memory, shown, models.associateWith { it }, gone = shown) { model = it }
        key(shown) { ModelLog(http, shown) }
    }
}

/** What the engine of [model] wrote last, read again while it is looked at. */
@Composable
fun ModelLog(http: Http, model: String) {
    val remote = rememberRemote { Activity.log(http, model) }
    val copy = rememberCopy()
    WhileSeen(remote, { PACE_MS }) { if (remote.data != null) remote.renew() }
    Status(remote)
    val text = remote.data ?: return
    if (text.isEmpty()) return Hint(tr("Its engine has written nothing yet."))
    TextButton(onClick = { copy(text) }) { Text(tr("Copy")) }
    Tray { Log(text) }
}

/** Technical text as it is, which can be picked and scrolled sideways. */
@Composable
fun Log(text: String) = SelectionContainer {
    Text(text, Modifier.horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}
