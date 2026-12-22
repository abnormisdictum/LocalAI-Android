package app.localchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.inbox.Mail
import app.localchat.projects.chats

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
fun MoreScreen(mail: Mail, dock: @Composable () -> Unit, onOpen: (Page) -> Unit) = Places("More", dock) {
    ListHeader("For you")
    Entry(Place.INBOX, "Inbox", summary(mail), Icons.Outlined.Inbox, onOpen, mail.count)
    if (LocalDevMode.current) Entry(Place.CONNECTORS, "Tool connections", "MCP servers that give chats and agents more tools.", Icons.Outlined.Extension, onOpen)
    ListHeader("This phone and you")
    Entry(Place.SETTINGS, "App settings", "Connection, notifications, Talk and your account.", Icons.Outlined.Settings, onOpen)
    if (LocalAccess.current.admin) {
        ListHeader("Your server")
        Entry(Place.MODELS, "Models", "Load, install and remove models.", Icons.Outlined.Memory, onOpen)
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
