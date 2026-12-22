package app.localchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.localchat.connections.Addons
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.create.icon
import app.localchat.files.Entry
import app.localchat.inbox.Mail
import app.localchat.inbox.mail
import app.localchat.projects.chats
import kotlinx.coroutines.flow.filter

/** What your chats and agents work with: projects, files, knowledge and skills. */
@Composable
fun LibraryScreen(dock: @Composable () -> Unit, onOpen: (Page) -> Unit) = Places("Library", dock) {
    Entry(Place.PROJECTS, "Projects", "Files, memory and tool choices that chats share.", Icons.Outlined.Layers, onOpen)
    Entry(Place.FILES, "Files", "Everything you and your chats keep on your server.", Icons.Outlined.Folder, onOpen)
    Entry(Place.KNOWLEDGE, "Knowledge", "Documents and web pages your chats can search.", Icons.AutoMirrored.Outlined.MenuBook, onOpen)
    Entry(Place.SKILLS, "Skills", "Instructions your chats and agents open when they fit.", Icons.Outlined.AutoStories, onOpen)
}

/** Every place that isn't in the dock itself: what is for the person, this phone's settings, and the server's for administrators. */
@Composable
fun MoreScreen(http: Http, mail: Mail, dock: @Composable () -> Unit, onOpen: (Page) -> Unit) = Places("More", dock) {
    val access = LocalAccess.current
    val pinned = rememberRemote { if (access.can("addons")) optional(emptyList()) { Addons.pins(http).toSet().let { pins -> if (pins.isEmpty()) emptyList() else Addons.list(http).filter { it.id in pins } } } else emptyList() }
    ListHeader("For you")
    Entry(Place.INBOX, "Inbox", summary(mail), Icons.Outlined.Inbox, onOpen, mail.count)
    Entry(Place.CONNECTIONS, "Connections", "Accounts, chat apps and tool servers.", Icons.Outlined.Hub, onOpen)
    Entry(Place.ADDONS, "Add-ons", "More pages and tools for your chats.", Icons.Outlined.Extension, onOpen)
    pinned.data.orEmpty().forEach { Item(it.title, Icons.Outlined.PushPin, it.shown, onClick = { onOpen(Page(Place.ADDON, it.id)) }) }
    Entry(Place.TRAIN, "Train a model", "Teach one with your own examples.", Icons.Outlined.School, onOpen)
    ListHeader("This phone and you")
    Entry(Place.SETTINGS, "App settings", "Connection, notifications, Talk and your account.", Icons.Outlined.Settings, onOpen)
    if (!access.admin) Entry(Place.USAGE, "Usage", "How much you used.", Icons.Outlined.QueryStats, onOpen)
    if (access.admin) {
        ListHeader("Your server")
        Entry(Place.OVERVIEW, "Your server", "Whether anything needs you, and how full it is.", Icons.Outlined.MonitorHeart, onOpen)
        Entry(Place.UPDATES, "Updates", "New versions, engines and storage.", Icons.Outlined.SystemUpdateAlt, onOpen)
        Entry(Place.MODELS, "Models", "Load, install and remove models.", Icons.Outlined.Memory, onOpen)
        Entry(Place.ROUTER, "Model router", "Picks a model for each message.", Icons.Outlined.AltRoute, onOpen)
        Entry(Place.PRIVACY, "Privacy filter", "Hides private words before a model sees them.", Icons.Outlined.VisibilityOff, onOpen)
        if (access.signedIn) Entry(Place.PEOPLE, "People", "Accounts, invitations and what each may use.", Icons.Outlined.Group, onOpen)
        Entry(Place.USAGE, "Usage and activity", "Tokens, requests and logs.", Icons.Outlined.QueryStats, onOpen)
        Entry(Place.CLUSTER, "Cluster", "Machines that work together, and paired devices.", Icons.Outlined.Lan, onOpen)
        Entry(Place.SERVER_SETTINGS, "Server settings", "Memory, updates, web access and more, for everyone.", Icons.Outlined.Tune, onOpen)
    }
}

private fun summary(mail: Mail) = when {
    mail.waiting == 1 -> "1 thing needs you"
    mail.waiting > 1 -> "${mail.waiting} things need you"
    mail.count > 0 -> "${mail.count} new"
    else -> "Nothing new"
}

@Composable
private fun Places(title: String, dock: @Composable () -> Unit, content: @Composable () -> Unit) = Section(title, dock = dock) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(ListPadding)) { content() }
}

/** One place, when the person may use it, with how many things in it are new. */
@Composable
private fun Entry(place: Place, title: String, detail: String, icon: ImageVector, onOpen: (Page) -> Unit, count: Int = 0) {
    if (place.opensFor(LocalAccess.current)) Item(title, icon, detail, onClick = { onOpen(Page(place)) }) {
        if (count > 0) CountBadge(count) else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

/** How many things are new, in the theme's alert colour. */
@Composable
fun CountBadge(count: Int) = Badge { Text(if (count > 99) "99+" else "$count") }
