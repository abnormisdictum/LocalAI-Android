package app.localchat.server

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import app.localchat.automations.moment
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.all
import app.localchat.core.models
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.projects.ago
import app.localchat.ui.ActionButton
import app.localchat.ui.Buttons
import app.localchat.ui.Choice
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.MainButton
import app.localchat.ui.MultiPick
import app.localchat.ui.NumberField
import app.localchat.ui.OneOf
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote
import app.localchat.ui.rememberShare
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter

/** Everyone with an account here, and the invitations that are open. */
@Composable
fun PeopleScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val remote = rememberRemote { People.list(http) to People.invites(http) }
    val me = rememberRemote { optional("") { http.get("/api/auth/status").optJSONObject("user")?.text("id").orEmpty() } }
    val (people, invites) = remote.data ?: (emptyList<Person>() to emptyList())
    Section("People", onBack, remote, button = { ActionButton("Invite someone", Icons.Outlined.PersonAdd) { onOpen(Page(Place.INVITE)) } }) {
        Tabs(tab, "People ${people.size}", "Invites ${invites.size}") { tab = it }
        LazyColumn(contentPadding = ListPadding) {
            if (tab == 0) {
                items(people.sortedByDescending(Person::waits), key = Person::id) { person ->
                    Item(person.name, Icons.Outlined.Person, listOf(about(person), "that is you".takeIf { person.id == me.data }.orEmpty()).filter(String::isNotEmpty).joinToString(" · "), onClick = { onOpen(Page(Place.PERSON, person.id)) }) {
                        if (person.waits) TextButton(onClick = { remote.act { People.let(http, person.id, true) } }) { Text("Approve") }
                        else Text(if (person.off) "Off" else if (person.admin) "Admin" else "", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item { Item("Your API keys", Icons.Outlined.Key, "For other apps and scripts that use LocalAI as you.", onClick = { onOpen(Page(Place.API_KEYS)) }) }
                item { Hint("Sharing folders and add-on data stays on the web page: LocalAI refuses it from apps.") }
            } else {
                if (invites.isEmpty() && remote.data != null) item { Hint("No invitation is open.") }
                items(invites, key = Invite::id) { InviteItem(it) { remote.act { People.cancel(http, it) } } }
            }
        }
    }
}

private fun about(person: Person) = when {
    person.waits -> "Asked for an account " + ago(person.since)
    person.off -> "Paused"
    person.admin -> "Administrator"
    person.seen.isEmpty() -> "Never here yet"
    else -> "Active " + ago(person.seen)
}

@Composable
private fun InviteItem(invite: Invite, onCancel: () -> Unit) = Item("${invite.start}…", Icons.Outlined.Mail, "Works until " + moment(invite.until)) { TextButton(onClick = onCancel) { Text("Cancel") } }

/** One person: whether they may come in, and what they may use. Each change counts at once. */
@Composable
fun PersonScreen(http: Http, id: String, onBack: () -> Unit) {
    val remote = rememberRemote { People.list(http).find { it.id == id } to People.offers(http) }
    val (person, offers) = remote.data ?: (null to null)
    val change = { work: suspend () -> Unit -> remote.act { work() }; Unit }
    Section(person?.name ?: "Person", onBack, remote, actions = {
        if (person != null && !person.waits) DeleteButton(person.name) { remote.finish { People.remove(http, id); onBack() } }
    }) {
        if (remote.data != null && person == null) Hint("This account is gone.")
        if (person == null || offers == null) return@Section
        Stack {
            Hint(listOf(person.email, about(person)).filter(String::isNotEmpty).joinToString(" · "))
            if (person.waits) Buttons {
                MainButton("Approve", Icons.Outlined.Check) { change { People.let(http, id, true) } }
                SideButton("Refuse", Icons.Outlined.Close) { remote.finish { People.remove(http, id); onBack() } }
            } else Tray {
                SwitchRow("May sign in", "Off pauses the account; nothing is deleted.", Icons.Outlined.Person, !person.off) { change { People.let(http, id, it) } }
                SwitchRow("Administrator", "May change this server", Icons.Outlined.AdminPanelSettings, person.admin) { change { People.setAdmin(http, id, it) } }
            }
            if (person.admin) return@Stack Hint("An administrator may use everything.")
            offers.features.forEachIndexed { at, (title, features) ->
                Panel("May use: ${title.lowercase()}", Icons.Outlined.Tune, "${features.count { person.may[it.key] == true }} of ${features.size}", startOpen = at == 0) {
                    features.forEach { feature ->
                        SwitchRow(feature.label, "", on = person.may[feature.key] == true) { on -> change { People.setFeatures(http, id, person.set + (feature.key to on)) } }
                    }
                }
            }
            Choosing("Models", "All models", person.models, offers.models.associateWith { it }) { change { People.setModels(http, id, it) } }
            if (offers.addons.isNotEmpty()) Choosing("Add-ons", "All add-ons", person.addons, offers.addons) { change { People.setAddons(http, id, it) } }
            Limits(person.limits, offers.models, onDrop = { change { People.unlimit(http, id, it) } }) { model, tokens, window -> change { People.limit(http, id, model, tokens, window) } }
        }
    }
}

/** All of a kind, or only chosen ones. */
@Composable
private fun Choosing(title: String, all: String, allowed: Allowed, options: Map<String, String>, onChange: (Allowed) -> Unit) = Tray(title) {
    OneOf(listOf(false to all, true to "Chosen ones"), allowed.limited, onPick = { onChange(allowed.copy(limited = it)) })
    if (allowed.limited) MultiPick("${allowed.chosen.size} of ${options.size} allowed", Icons.Outlined.Add, options, allowed.chosen) { onChange(Allowed(true, it)) }
}

/** The windows a limit can have, by the server's name for them. */
private val WINDOWS = listOf("1h" to "each hour", "1d" to "each day", "7d" to "each week", "30d" to "each month")

@Composable
private fun Limits(limits: List<Limit>, models: List<String>, onDrop: (Limit) -> Unit, onAdd: (String, Long, String) -> Unit) = Tray("Limits") {
    var adding by rememberSaveable { mutableStateOf(false) }
    limits.forEach { limit ->
        val every = WINDOWS.toMap()[limit.window] ?: "in ${limit.window}"
        val used = listOfNotNull(limit.tokens?.let { "${short(limit.usedTokens)} of ${short(it)} tokens" }, limit.requests?.let { "${limit.usedRequests} of $it requests" }).joinToString(", ")
        PanelRow(limit.model.ifEmpty { "All models" }, "$used $every") { IconButton(onClick = { onDrop(limit) }) { Icon(Icons.Outlined.Close, "Remove this limit") } }
    }
    if (!adding) return@Tray TextButton(onClick = { adding = true }) { Text("Add a limit") }
    var model by rememberSaveable { mutableStateOf("") }
    var thousands by rememberSaveable { mutableStateOf<Int?>(200) }
    var window by rememberSaveable { mutableStateOf("1d") }
    Picker("For", Icons.Outlined.Memory, model, mapOf("" to "All models") + models.associateWith { it }) { model = it }
    NumberField("Thousand tokens", thousands) { thousands = it }
    OneOf(WINDOWS, window, onPick = { window = it })
    MainButton("Add this limit", Icons.Outlined.Add, enabled = (thousands ?: 0) > 0) { adding = false; onAdd(model, (thousands ?: 0) * 1000L, window) }
}

/** Makes an invitation, whose link is shown this once. */
@Composable
fun InviteScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { People.invites(http) }
    var email by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableIntStateOf(7) }
    var link by rememberSaveable { mutableStateOf("") }
    val share = rememberShare()
    val copy = rememberCopy()
    Section("Invite someone", onBack, remote) {
        Stack {
            Tray {
                Field(email, { email = it }, "E-mail (optional)", Icons.Outlined.Mail)
                Hint("With an address, your server also mails the invitation, if it can send mail.")
                Choice("Works for", listOf(1 to "1 day", 7 to "7 days", 30 to "30 days"), days, { days = it })
                MainButton("Make an invitation", Icons.Outlined.PersonAdd, enabled = !remote.busy) { remote.act { link = People.invite(http, email, days) } }
            }
            if (link.isNotEmpty()) Tray("Send this link") {
                SelectionContainer { Text(link) }
                Buttons {
                    MainButton("Share", Icons.Outlined.Share) { share(link) }
                    SideButton("Copy", Icons.Outlined.ContentCopy) { copy(link) }
                }
                Hint("Shown only now. Whoever has the link can make one account.")
            }
            if (remote.data.orEmpty().isNotEmpty()) ListHeader("Invitations")
            remote.data.orEmpty().forEach { InviteItem(it) { remote.act { People.cancel(http, it) } } }
        }
    }
}
