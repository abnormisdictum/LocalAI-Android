package app.localchat.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.Chat
import app.localchat.ChatViewModel
import app.localchat.period
import java.net.URI
import java.time.LocalDate

/**
 * Side panel for conversations: a new chat, a search, and past chats grouped by when they last changed.
 * The other places of the app are in the dock, so they are not repeated here.
 */
@Composable
fun ChatDrawer(vm: ChatViewModel, onClose: () -> Unit, onOpen: (String) -> Unit) =
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        var filter by rememberSaveable { mutableStateOf("") }
        var folded by rememberSaveable { mutableStateOf(emptySet<String>()) }
        val today = LocalDate.now()
        val groups = vm.chats.filter { it.title.contains(filter, ignoreCase = true) }.groupBy { period(it.updated, today) }
        DrawerHeader(vm.config.baseUrl)
        FilledTonalButton(onClick = { vm.newChat(); onClose() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp)) {
            Icon(Icons.Outlined.EditNote, null)
            Text("New chat", Modifier.padding(start = 8.dp))
        }
        if (vm.chats.size > 5) Box(Modifier.padding(horizontal = 16.dp)) { FilterField(filter, { filter = it }, "Search chats") }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (vm.chats.isEmpty()) item { EmptyChats() }
            groups.forEach { (title, chats) ->
                val open = title !in folded
                item(key = "header $title") { GroupHeader(title, chats.size, open) { folded = if (open) folded + title else folded - title } }
                if (open) items(chats, key = { it.id }) { chat -> ChatRow(chat, chat.id == vm.current?.id, onOpen = { vm.open(chat); onClose() }, onDelete = { vm.delete(chat) }) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationDrawerItem(
            label = { Text("Settings") },
            icon = { Icon(Icons.Outlined.Settings, null) },
            selected = false,
            onClick = { onClose(); onOpen(Screens.SETTINGS) },
            modifier = Modifier.padding(12.dp),
        )
    }

/** The app's mark and name, with the server it is connected to. */
@Composable
private fun DrawerHeader(baseUrl: String) = Row(
    Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
        Icon(Icons.Outlined.AutoAwesome, null, Modifier.padding(10.dp).size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
    Column {
        Text("LocalAI", style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
        Text(
            runCatching { URI(baseUrl).host }.getOrNull() ?: baseUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A group's heading, which folds its chats away when tapped. */
@Composable
private fun GroupHeader(title: String, count: Int, open: Boolean, onToggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 12.dp).clip(CircleShape).clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
    if (!open) Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
    Icon(Icons.Filled.ExpandMore, if (open) "Fold $title" else "Unfold $title", Modifier.size(20.dp).rotate(if (open) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One past chat: tap to open it, hold for its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Chat, selected: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val title = chat.title.ifBlank { "New conversation" }
    Box {
        Surface(
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            modifier = Modifier.fillMaxWidth().clip(CircleShape).combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Chat options"),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.AutoMirrored.Outlined.Chat, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; asking = true })
        }
    }
    if (asking) Confirm("Delete \"$title\"?", "This removes the conversation from the server.", "Delete", onConfirm = { asking = false; onDelete() }, onDismiss = { asking = false })
}

@Composable
private fun EmptyChats() = Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Icons.Outlined.Forum, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Your conversations will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
