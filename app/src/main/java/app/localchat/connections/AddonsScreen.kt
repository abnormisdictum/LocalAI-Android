package app.localchat.connections

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.ui.Buttons
import app.localchat.ui.EmptyState
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.MainButton
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The person's add-ons; administrators also find new ones and see what has an update. Those two end on LocalAI's web page. */
@Composable
fun AddonsScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val admin = LocalAccess.current.admin
    val open = LocalUriHandler.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val remote = rememberRemote {
        val all = Addons.list(http)
        all to (all.find { it.id == Addons.CALENDAR && it.state == "running" }?.let { calendar -> optional(emptyList()) { Addons.events(http, calendar, days = 1) } } ?: emptyList())
    }
    Section(tr("Add-ons"), onBack, remote) {
        if (admin) PrimaryTabRow(tab, containerColor = MaterialTheme.colorScheme.background) {
            listOf(tr("Mine"), tr("Find"), tr("Updates")).forEachIndexed { at, title -> Tab(tab == at, onClick = { tab = at }, text = { Text(title) }) }
        }
        val mine = remote.data?.first.orEmpty()
        when (tab) {
            1 -> FindAddons(http, mine.map(Addon::id).toSet())
            2 -> AddonUpdates(http, mine)
            else -> LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (remote.data != null && mine.isEmpty()) item { Hint(tr("There are no add-ons you can use yet.")) }
                items(mine, key = Addon::id) { Item(it.title, icon(it.id), it.about, onClick = { onOpen(Page(Place.ADDON, it.id)) }) { Text(it.shown, style = MaterialTheme.typography.labelMedium) } }
                val events = remote.data?.second.orEmpty()
                if (events.isNotEmpty()) item {
                    Tray(tr("Next in your calendar")) {
                        events.take(5).forEach { EventRow(it) }
                        TextButton(onClick = { onOpen(Page(Place.ADDON, Addons.CALENDAR)) }) { Text(tr("Open")) }
                    }
                }
                if (admin) item { Hint(tr("Installing and updating add-ons is done on LocalAI's own web page.")) }
                if (admin) http.webPage("/app/addons?tab=browse")?.let { page -> item { TextButton(onClick = { open.openUri(page) }) { Text(tr("Install and update add-ons")) } } }
            }
        }
    }
}

private fun icon(id: String) = when (id) {
    Addons.CALENDAR -> Icons.Outlined.CalendarMonth
    "contacts" -> Icons.Outlined.Contacts
    "studio" -> Icons.Outlined.Image
    "sandbox" -> Icons.Outlined.Terminal
    else -> Icons.Outlined.Extension
}

@Composable
private fun EventRow(event: Event) = PanelRow(event.title, listOf(time(event), event.place).filter(String::isNotBlank).joinToString(" · "), Icons.Outlined.Event)

private fun time(event: Event): String {
    val at = Addons.moment(event.start) ?: return event.start
    val day = when (at.toLocalDate()) {
        LocalDate.now() -> tr("Today")
        LocalDate.now().plusDays(1) -> tr("Tomorrow")
        else -> DateTimeFormatter.ofPattern("EEE d MMM").format(at)
    }
    return if (event.allDay) day else "$day, ${DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(at)}"
}

@Composable
private fun FindAddons(http: Http, installed: Set<String>) {
    val open = LocalUriHandler.current
    var words by rememberSaveable { mutableStateOf("") }
    val found = rememberRemote { Addons.find(http, words.trim()) }
    LaunchedEffect(words) { if (found.data != null) { delay(TYPING_MS); found.reload() } }
    FilterField(words, { words = it }, tr("Search the libraries"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    Status(found)
    LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (found.data?.isEmpty() == true) item { Hint(tr("Nothing found.")) }
        items(found.data.orEmpty(), key = Offer::id) { offer ->
            Item(offer.title, icon(offer.id), listOf(offer.about, if (offer.needs.isEmpty()) "" else tr("Needs {}", offer.needs), if (offer.official) "" else tr("Not from LocalAI's own library")).filter(String::isNotBlank).joinToString("\n")) {
                if (offer.id in installed) Text(tr("Installed"), style = MaterialTheme.typography.labelMedium)
                else http.webPage(Http.query("/app/addons", "review" to offer.id))?.let { page -> TextButton(onClick = { open.openUri(page) }) { Text(tr("Install")) } }
            }
        }
        item { Hint(tr("Install opens LocalAI's web page, which shows what the add-on may do first.")) }
    }
}

/** How long to wait for the next letter before searching. */
private const val TYPING_MS = 400L

@Composable
private fun AddonUpdates(http: Http, mine: List<Addon>) {
    val open = LocalUriHandler.current
    val updates = rememberRemote {
        coroutineScope { mine.map { addon -> async { addon to optional("") { Addons.update(http, addon.id) } } }.awaitAll() }.filter { it.second.isNotEmpty() }
    }
    LaunchedEffect(mine.size) { if (updates.data != null) updates.reload() }
    Status(updates)
    LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (updates.data?.isEmpty() == true) item { Hint(tr("Every add-on is up to date.")) }
        items(updates.data.orEmpty(), key = { it.first.id }) { (addon, version) ->
            Item(addon.title, icon(addon.id), tr("{} to {}", addon.version, version)) { http.webPage(Http.path("/app/addons", addon.id))?.let { page -> TextButton(onClick = { open.openUri(page) }) { Text(tr("Update")) } } }
        }
        item { Hint(tr("Update opens LocalAI's web page, the only place it takes updates from.")) }
    }
}

private class OneAddon(val addon: Addon?, val pinned: Boolean, val events: List<Event>, val reminders: String, val choices: List<AddonChoice>)

/** One add-on: how it is, and what it has for the person. The calendar shows what is next. */
@Composable
fun AddonScreen(http: Http, id: String, onBack: () -> Unit) {
    val open = LocalUriHandler.current
    val remote = rememberRemote {
        val addon = Addons.list(http).find { it.id == id }
        val running = addon?.takeIf { it.state == "running" }
        OneAddon(
            addon, optional(false) { id in Addons.pins(http) },
            running?.takeIf { it.id == Addons.CALENDAR }?.let { optional(emptyList()) { Addons.events(http, it) } }.orEmpty(),
            running?.let { optional("") { Addons.reminders(http, id) } }.orEmpty(), optional(emptyList()) { Addons.choices(http, id) },
        )
    }
    val data = remote.data
    val addon = data?.addon
    LaunchedEffect(addon?.shown) { if (addon?.doing?.isNotEmpty() == true || addon?.state == "starting") { delay(LOOK_AGAIN_MS); remote.reload() } }
    Section(addon?.title ?: tr("Add-on"), onBack, remote) {
        if (data == null) return@Section
        if (addon == null) {
            EmptyState(Icons.Outlined.Extension, tr("This add-on isn't on the server, or you may not use it."))
            return@Section
        }
        Stack {
            Tray(addon.shown) {
                if (addon.about.isNotBlank()) Text(addon.about, style = MaterialTheme.typography.bodyMedium)
                Buttons {
                    if (addon.page.isNotEmpty()) http.webPage(addon.page)?.let { page -> MainButton(tr("Open"), Icons.AutoMirrored.Outlined.OpenInNew) { open.openUri(page) } }
                    if (addon.canStop) SideButton(tr("Stop"), Icons.Outlined.Stop, enabled = !remote.busy) { remote.act { Addons.turn(http, addon, false) } }
                    if (addon.canStart) SideButton(tr("Start"), Icons.Outlined.PlayArrow, enabled = !remote.busy) { remote.act { Addons.turn(http, addon, true) } }
                }
                SwitchRow(tr("Show in More"), tr("Keeps it at hand, here and on the web page"), Icons.Outlined.PushPin, on = data.pinned) { on -> remote.act { Addons.pin(http, id, on) } }
            }
            if (addon.id == Addons.CALENDAR && addon.state == "running") Tray(tr("Next")) {
                if (data.events.isEmpty()) Hint(tr("Nothing in the coming week."))
                data.events.forEach { EventRow(it) }
            }
            if (data.reminders.isNotEmpty()) Tray(tr("Reminders")) { PanelRow(tr("Remind me"), data.reminders, Icons.Outlined.Notifications) }
            if (data.choices.isNotEmpty()) Tray(tr("My settings")) { data.choices.forEach { PanelRow(it.name, it.value) } }
            http.webPage(Http.path("/app/addons", addon.id))?.let { page ->
                Tray { PanelRow(tr("Change settings, reminders and updates"), tr("On LocalAI's web page, the only place it takes them from"), Icons.AutoMirrored.Outlined.OpenInNew, onClick = { open.openUri(page) }) }
            }
        }
    }
}

/** How soon to look again at an add-on that is starting or stopping. */
private const val LOOK_AGAIN_MS = 2_000L
