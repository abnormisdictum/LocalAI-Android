package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.ThumbsUpDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.localchat.connections.Addons
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.create.icon
import app.localchat.files.Entry
import app.localchat.inbox.Mail
import app.localchat.inbox.mail
import app.localchat.projects.chats
import app.localchat.server.Machine
import app.localchat.server.Room
import app.localchat.server.Updates
import kotlinx.coroutines.flow.filter

/** What your chats and agents work with: projects, files, knowledge, skills and what you think of their replies. */
@Composable
fun LibraryScreen(onOpen: (Page) -> Unit) = Places(tr("Library")) {
    Group {
        Entry(Place.PROJECTS, tr("Projects"), tr("Files, memory and tool choices that chats share."), Icons.Outlined.Layers, Tint.GREEN, onOpen)
        Entry(Place.FILES, tr("Files"), tr("Everything you and your chats keep on your server."), Icons.Outlined.Folder, Tint.GOLD, onOpen)
        Entry(Place.KNOWLEDGE, tr("Knowledge"), tr("Documents and web pages your chats can search."), Icons.AutoMirrored.Outlined.MenuBook, Tint.BLUE, onOpen)
        Entry(Place.SKILLS, tr("Skills"), tr("Instructions your chats and agents open when they fit."), Icons.Outlined.AutoStories, Tint.PLUM, onOpen)
        Entry(Place.RATINGS, tr("Ratings"), tr("Replies you rated, and what the model remembers from them."), Icons.Outlined.ThumbsUpDown, Tint.CLAY, onOpen)
    }
}

/** Every place that isn't in the side panel itself: what is for the person, this phone's settings, and the server's for administrators. */
@Composable
fun MoreScreen(http: Http, mail: Mail, onOpen: (Page) -> Unit) = Places(tr("More"), actions = {
    IconButton(onClick = { onOpen(Page(Place.SETTINGS)) }) { Icon(Icons.Outlined.Settings, tr("App settings")) }
}) {
    val access = LocalAccess.current
    val pinned = rememberRemote { if (access.can("addons")) optional(emptyList()) { Addons.pins(http).toSet().let { pins -> if (pins.isEmpty()) emptyList() else Addons.list(http).filter { it.id in pins } } } else emptyList() }
    // What needs an administrator shows on its row; a server that doesn't say leaves the rows as they are.
    val machine = rememberRemote { if (access.admin) optional(null) { Machine.of(http) } else null }.data
    val updates = rememberRemote { if (access.admin) optional(emptyList()) { Updates.list(http) }.count { it.ready } else 0 }.data ?: 0
    if (access.admin) Health(machine) { onOpen(Page(Place.OVERVIEW)) }
    ListHeader(tr("For you"))
    Group {
        Entry(Place.INBOX, tr("Inbox"), summary(mail), Icons.Outlined.Inbox, Tint.CLAY, onOpen, if (mail.count > 0) tr("{} new", mail.count) else "")
        Entry(Place.CONNECTIONS, tr("Connections"), tr("Accounts, chat apps and tool servers."), Icons.Outlined.Hub, Tint.BLUE, onOpen)
        Entry(Place.ADDONS, tr("Add-ons"), tr("More pages and tools for your chats."), Icons.Outlined.Extension, Tint.GOLD, onOpen)
        pinned.data.orEmpty().forEach { Item(it.title, Icons.Outlined.PushPin, it.shown, onClick = { onOpen(Page(Place.ADDON, it.id)) }) }
        Entry(Place.TRAIN, tr("Train a model"), tr("Teach one with your own examples."), Icons.Outlined.School, Tint.PLUM, onOpen)
        if (!access.admin) Entry(Place.USAGE, tr("Usage"), tr("How much you used."), Icons.Outlined.QueryStats, Tint.GOLD, onOpen)
    }
    if (access.admin) {
        ListHeader(tr("Your server"))
        Group {
            Entry(Place.UPDATES, tr("Updates"), tr("New versions, engines and storage."), Icons.Outlined.SystemUpdateAlt, Tint.GREEN, onOpen, if (updates > 0) tr("{} ready", updates) else "")
            Entry(Place.MODELS, tr("Models"), tr("Load, install and remove models."), Icons.Outlined.Memory, Tint.STONE, onOpen)
            Entry(Place.ROUTER, tr("Model router"), tr("Picks a model for each message."), Icons.AutoMirrored.Outlined.AltRoute, Tint.BLUE, onOpen)
            Entry(Place.PRIVACY, tr("Privacy filter"), tr("Hides private words before a model sees them."), Icons.Outlined.VisibilityOff, Tint.PLUM, onOpen)
            if (access.signedIn) Entry(Place.PEOPLE, tr("People"), tr("Accounts, invitations and what each may use."), Icons.Outlined.Group, Tint.CLAY, onOpen, machine?.newcomers?.size?.takeIf { it > 0 }?.let { tr("{} waiting", it) }.orEmpty())
            Entry(Place.USAGE, tr("Usage and activity"), tr("Tokens, requests and logs."), Icons.Outlined.QueryStats, Tint.GOLD, onOpen)
            Entry(Place.CLUSTER, tr("Cluster"), tr("Machines that work together, and paired devices."), Icons.Outlined.Lan, Tint.BLUE, onOpen)
            Entry(Place.SERVER_SETTINGS, tr("Server settings"), tr("Memory, updates, web access and more, for everyone."), Icons.Outlined.Tune, Tint.STONE, onOpen)
        }
    }
}

private fun summary(mail: Mail) = when {
    mail.waiting > 0 -> needs(mail.waiting)
    mail.count > 0 -> tr("{} new", mail.count)
    else -> tr("Nothing new")
}

private fun needs(things: Int) = if (things == 1) tr("1 thing needs you") else tr("{} things need you", things)

/** Whether the server is well and how full it is, as far as [machine] is known; the way to the rest about it. */
@Composable
private fun Health(machine: Machine?, onOpen: () -> Unit) = Plate(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = MaterialTheme.colorScheme.primaryContainer, onClick = onOpen) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (machine == null) Icons.Outlined.MonitorHeart else if (machine.waiting > 0) Icons.Outlined.PriorityHigh else Icons.Outlined.CheckCircle, null)
            Column(Modifier.weight(1f)) {
                Text(tr("Your server"), style = MaterialTheme.typography.titleMedium)
                if (machine != null) Text(if (machine.waiting > 0) needs(machine.waiting) else tr("Everything is fine"), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
        if (machine != null) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (machine.memory.total > 0) Fill(if (machine.onGpu) tr("GPU memory") else tr("Memory"), machine.memory)
            machine.disk?.let { Fill(tr("Models disk"), it) }
        }
    }
}

/** How full [room] is: its name, a bar and what is left. */
@Composable
private fun RowScope.Fill(name: String, room: Room) = Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(name, style = MaterialTheme.typography.labelLarge)
    LinearProgressIndicator({ room.part.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), LocalContentColor.current, LocalContentColor.current.copy(alpha = 0.25f))
    Text(tr("{} free", amount(room.free)), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Places(title: String, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) = Section(title, actions = actions) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(ListPadding)) { content() }
}

/** One place, when the person may use it, with a [tag] that says what is new in it. */
@Composable
private fun Entry(place: Place, title: String, detail: String, icon: ImageVector, tint: Tint, onOpen: (Page) -> Unit, tag: String = "") {
    if (place.opensFor(LocalAccess.current)) Item(title, icon, detail, tint = tint, onClick = { onOpen(Page(place)) }) {
        if (tag.isNotEmpty()) Tag(tag, tint) else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

/** How many things are new, in the theme's alert colour. The number grows with the phone's text only as far as the badge has room. */
@Composable
fun CountBadge(count: Int) = LocalDensity.current.let { density ->
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) { Badge { Text(if (count > 99) "99+" else "$count") } }
}
