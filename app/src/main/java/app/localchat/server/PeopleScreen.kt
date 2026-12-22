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
import app.localchat.core.tr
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
    Section(tr("People"), onBack, remote, button = { ActionButton(tr("Invite someone"), Icons.Outlined.PersonAdd) { onOpen(Page(Place.INVITE)) } }) {
        Tabs(tab, tr("People {}", people.size), tr("Invites {}", invites.size)) { tab = it }
        LazyColumn(contentPadding = ListPadding) {
            if (tab == 0) {
                items(people.sortedByDescending(Person::waits), key = Person::id) { person ->
                    Item(person.name, Icons.Outlined.Person, listOf(about(person), tr("that is you").takeIf { person.id == me.data }.orEmpty()).filter(String::isNotEmpty).joinToString(" · "), onClick = { onOpen(Page(Place.PERSON, person.id)) }) {
                        if (person.waits) TextButton(onClick = { remote.act { People.let(http, person.id, true) } }) { Text(tr("Approve")) }
                        else Text(if (person.off) tr("Off") else if (person.admin) tr("Admin") else "", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item { Item(tr("Your API keys"), Icons.Outlined.Key, tr("For other apps and scripts that use LocalAI as you."), onClick = { onOpen(Page(Place.API_KEYS)) }) }
                item { Hint(tr("Sharing folders and add-on data stays on the web page: LocalAI refuses it from apps.")) }
            } else {
                if (invites.isEmpty() && remote.data != null) item { Hint(tr("No invitation is open.")) }
                items(invites, key = Invite::id) { InviteItem(it) { remote.act { People.cancel(http, it) } } }
            }
        }
    }
}

private fun about(person: Person) = when {
    person.waits -> tr("Asked for an account {}", ago(person.since))
    person.off -> tr("Paused")
    person.admin -> tr("Administrator")
    person.seen.isEmpty() -> tr("Never here yet")
    else -> tr("Active {}", ago(person.seen))
}

@Composable
private fun InviteItem(invite: Invite, onCancel: () -> Unit) = Item("${invite.start}…", Icons.Outlined.Mail, tr("Works until {}", moment(invite.until))) { TextButton(onClick = onCancel) { Text(tr("Cancel")) } }

/** One person: whether they may come in, and what they may use. Each change counts at once. */
@Composable
fun PersonScreen(http: Http, id: String, onBack: () -> Unit) {
    val remote = rememberRemote { People.list(http).find { it.id == id } to People.offers(http) }
    val (person, offers) = remote.data ?: (null to null)
    val change = { work: suspend () -> Unit -> remote.act { work() }; Unit }
    Section(person?.name ?: tr("Person"), onBack, remote, actions = {
        if (person != null && !person.waits) DeleteButton(person.name) { remote.finish { People.remove(http, id); onBack() } }
    }) {
        if (remote.data != null && person == null) Hint(tr("This account is gone."))
        if (person == null || offers == null) return@Section
        Stack {
            Hint(listOf(person.email, about(person)).filter(String::isNotEmpty).joinToString(" · "))
            if (person.waits) Buttons {
                MainButton(tr("Approve"), Icons.Outlined.Check) { change { People.let(http, id, true) } }
                SideButton(tr("Refuse"), Icons.Outlined.Close) { remote.finish { People.remove(http, id); onBack() } }
            } else Tray {
                SwitchRow(tr("May sign in"), tr("Off pauses the account; nothing is deleted."), Icons.Outlined.Person, !person.off) { change { People.let(http, id, it) } }
                SwitchRow(tr("Administrator"), tr("May change this server"), Icons.Outlined.AdminPanelSettings, person.admin) { change { People.setAdmin(http, id, it) } }
            }
            if (person.admin) return@Stack Hint(tr("An administrator may use everything."))
            offers.features.forEachIndexed { at, (title, features) ->
                Panel(tr("May use: {}", title.lowercase()), Icons.Outlined.Tune, tr("{} of {}", features.count { person.may[it.key] == true }, features.size), startOpen = at == 0) {
                    features.forEach { feature ->
                        SwitchRow(feature.label, "", on = person.may[feature.key] == true) { on -> change { People.setFeatures(http, id, person.set + (feature.key to on)) } }
                    }
                }
            }
            Choosing(tr("Models"), tr("All models"), person.models, offers.models.associateWith { it }) { change { People.setModels(http, id, it) } }
            if (offers.addons.isNotEmpty()) Choosing(tr("Add-ons"), tr("All add-ons"), person.addons, offers.addons) { change { People.setAddons(http, id, it) } }
            Limits(person.limits, offers.models, onDrop = { change { People.unlimit(http, id, it) } }) { model, tokens, window -> change { People.limit(http, id, model, tokens, window) } }
        }
    }
}

/** All of a kind, or only chosen ones. */
@Composable
private fun Choosing(title: String, all: String, allowed: Allowed, options: Map<String, String>, onChange: (Allowed) -> Unit) = Tray(title) {
    OneOf(listOf(false to all, true to tr("Chosen ones")), allowed.limited, onPick = { onChange(allowed.copy(limited = it)) })
    if (allowed.limited) MultiPick(tr("{} of {} allowed", allowed.chosen.size, options.size), Icons.Outlined.Add, options, allowed.chosen) { onChange(Allowed(true, it)) }
}

/** The windows a limit can have, by the server's name for them. */
private val WINDOWS get() = listOf("1h" to tr("each hour"), "1d" to tr("each day"), "7d" to tr("each week"), "30d" to tr("each month"))

@Composable
private fun Limits(limits: List<Limit>, models: List<String>, onDrop: (Limit) -> Unit, onAdd: (String, Long, String) -> Unit) = Tray(tr("Limits")) {
    var adding by rememberSaveable { mutableStateOf(false) }
    limits.forEach { limit ->
        val every = WINDOWS.toMap()[limit.window] ?: tr("in {}", limit.window)
        val used = listOfNotNull(limit.tokens?.let { tr("{} of {} tokens", short(limit.usedTokens), short(it)) }, limit.requests?.let { tr("{} of {} requests", limit.usedRequests, it) }).joinToString(", ")
        PanelRow(limit.model.ifEmpty { tr("All models") }, "$used $every") { IconButton(onClick = { onDrop(limit) }) { Icon(Icons.Outlined.Close, tr("Remove this limit")) } }
    }
    if (!adding) return@Tray TextButton(onClick = { adding = true }) { Text(tr("Add a limit")) }
    var model by rememberSaveable { mutableStateOf("") }
    var thousands by rememberSaveable { mutableStateOf<Int?>(200) }
    var window by rememberSaveable { mutableStateOf("1d") }
    Picker(tr("For"), Icons.Outlined.Memory, model, mapOf("" to tr("All models")) + models.associateWith { it }) { model = it }
    NumberField(tr("Thousand tokens"), thousands) { thousands = it }
    OneOf(WINDOWS, window, onPick = { window = it })
    MainButton(tr("Add this limit"), Icons.Outlined.Add, enabled = (thousands ?: 0) > 0) { adding = false; onAdd(model, (thousands ?: 0) * 1000L, window) }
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
    Section(tr("Invite someone"), onBack, remote) {
        Stack {
            Tray {
                Field(email, { email = it }, tr("E-mail (optional)"), Icons.Outlined.Mail)
                Hint(tr("With an address, your server also mails the invitation, if it can send mail."))
                Choice(tr("Works for"), listOf(1 to tr("1 day"), 7 to tr("7 days"), 30 to tr("30 days")), days, { days = it })
                MainButton(tr("Make an invitation"), Icons.Outlined.PersonAdd, enabled = !remote.busy) { remote.act { link = People.invite(http, email, days) } }
            }
            if (link.isNotEmpty()) Tray(tr("Send this link")) {
                SelectionContainer { Text(link) }
                Buttons {
                    MainButton(tr("Share"), Icons.Outlined.Share) { share(link) }
                    SideButton(tr("Copy"), Icons.Outlined.ContentCopy) { copy(link) }
                }
                Hint(tr("Shown only now. Whoever has the link can make one account."))
            }
            if (remote.data.orEmpty().isNotEmpty()) ListHeader(tr("Invitations"))
            remote.data.orEmpty().forEach { InviteItem(it) { remote.act { People.cancel(http, it) } } }
        }
    }
}
