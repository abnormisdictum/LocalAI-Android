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
import app.localchat.inbox.Mail

/** What your chats and agents work with: projects, files, knowledge and skills. */
@Composable
fun LibraryScreen(dock: @Composable () -> Unit, onOpen: (String) -> Unit) = Places("Library", dock) {
    Place(Screens.PROJECTS, "Projects", "Files, memory and tool choices that chats share.", Icons.Outlined.Layers, onOpen)
    Place(Screens.FILES, "Files", "Everything you and your chats keep on your server.", Icons.Outlined.Folder, onOpen)
    Place(Screens.KNOWLEDGE, "Knowledge", "Documents and web pages your chats can search.", Icons.AutoMirrored.Outlined.MenuBook, onOpen)
    Place(Screens.SKILLS, "Skills", "Instructions your chats and agents open when they fit.", Icons.Outlined.AutoStories, onOpen)
}

/** Every place that isn't in the dock itself: what is for the person, this phone's settings, and the server's for administrators. */
@Composable
fun MoreScreen(mail: Mail, dock: @Composable () -> Unit, onOpen: (String) -> Unit) = Places("More", dock) {
    ListHeader("For you")
    Place(Screens.INBOX, "Inbox", summary(mail), Icons.Outlined.Inbox, onOpen, mail.count)
    if (LocalDevMode.current) Place(Screens.CONNECTORS, "Tool connections", "MCP servers that give chats and agents more tools.", Icons.Outlined.Extension, onOpen)
    ListHeader("This phone and you")
    Place(Screens.SETTINGS, "App settings", "Connection, notifications, Talk and your account.", Icons.Outlined.Settings, onOpen)
    if (LocalAccess.current.admin) {
        ListHeader("Your server")
        Place(Screens.MODELS, "Models", "Load, install and remove models.", Icons.Outlined.Memory, onOpen)
        Place(Screens.SERVER_SETTINGS, "Server settings", "Memory, updates, web access and more, for everyone.", Icons.Outlined.Tune, onOpen)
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
private fun Place(screen: String, title: String, detail: String, icon: ImageVector, onOpen: (String) -> Unit, count: Int = 0) {
    if (LocalAccess.current.shows(screen)) Item(title, icon, detail, onClick = { onOpen(screen) }) {
        if (count > 0) CountBadge(count) else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

/** How many things are new, in the theme's alert colour. */
@Composable
fun CountBadge(count: Int) = Badge { Text(if (count > 99) "99+" else "$count") }
