package app.localchat.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.localchat.Branding
import app.localchat.Chat
import app.localchat.ChatViewModel
import app.localchat.period
import java.net.URI
import java.time.LocalDate

/**
 * Side panel for conversations: a new chat, a search, a filter for agent chats, and past chats grouped
 * by when they last changed. Rows stay quiet: only agent and browser chats carry a small mark.
 * The other places of the app are in the dock, so they are not repeated here.
 */
@Composable
fun ChatDrawer(vm: ChatViewModel, onClose: () -> Unit) =
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        var filter by rememberSaveable { mutableStateOf("") }
        var agentsOnly by rememberSaveable { mutableStateOf(false) }
        val today = LocalDate.now()
        val groups = vm.chats
            .filter { it.title.contains(filter, ignoreCase = true) && (!agentsOnly || it.agentId.isNotEmpty()) }
            .groupBy { period(it.updated, today) }
        DrawerHeader(vm.branding) { vm.newChat(); onClose() }
        SearchField(filter) { filter = it }
        if (vm.chats.any { it.agentId.isNotEmpty() }) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !agentsOnly, onClick = { agentsOnly = false }, label = { Text("All") })
            FilterChip(selected = agentsOnly, onClick = { agentsOnly = true }, label = { Text("Agents") })
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (vm.chats.isEmpty()) item { EmptyChats() }
            groups.forEach { (title, chats) ->
                item(key = "header $title") { GroupHeader(title) }
                items(chats, key = { it.id }) { chat ->
                    ChatRow(
                        chat, vm, selected = chat.id == vm.current?.id, browsing = chat.id in vm.browserChats,
                        status = when { vm.working(chat) -> Status.WORKING; chat.id in vm.unread -> Status.DONE; else -> Status.NONE },
                        onOpen = { vm.open(chat); onClose() },
                    )
                }
            }
        }
        Text(
            vm.branding.tagline.ifBlank { runCatching { URI(vm.config.baseUrl).host }.getOrNull() ?: vm.config.baseUrl },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        )
    }

/** The server's logo beside "Chats", and the button that starts a new chat. */
@Composable
private fun DrawerHeader(branding: Branding, onNew: () -> Unit) = Row(
    Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    BrandLogo(branding, 28.dp)
    Text("Chats", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    FilledTonalIconButton(onClick = onNew, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(44.dp)) { Icon(Icons.Filled.Add, "New chat") }
}

/** A quiet, filled search box. */
@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) = BasicTextField(
    value, onChange,
    singleLine = true,
    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(44.dp).semantics { contentDescription = "Search chats" },
) { field ->
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search chats", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            field()
        }
        if (value.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear search", Modifier.size(18.dp).clickable { onChange("") }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A small heading over a group of chats. */
@Composable
private fun GroupHeader(title: String) = Text(
    title.uppercase(),
    style = MaterialTheme.typography.labelSmall,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.8.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
)

/** One past chat: tap to open it, hold for rename, duplicate and delete. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Chat, vm: ChatViewModel, selected: Boolean, browsing: Boolean, status: Status, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val title = chat.title.ifBlank { "New chat" }
    Box {
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Chat options")
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (chat.agentId.isNotEmpty()) Icon(Icons.Outlined.SmartToy, "Agent chat", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            if (browsing) Icon(Icons.Outlined.Language, "Browser open", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            StatusDot(status)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(14.dp)) {
            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) }, onClick = { menu = false; dialog = "rename" })
            DropdownMenuItem(text = { Text("Duplicate") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; vm.duplicate(chat) })
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; dialog = "delete" },
            )
        }
    }
    val close = { dialog = "" }
    when (dialog) {
        "rename" -> AskText("Rename chat", "Name", Icons.Outlined.DriveFileRenameOutline, initial = title, action = "Rename", onDismiss = close, onDone = { close(); vm.rename(chat, it) }, suggest = { vm.suggestTitle(chat) })
        "delete" -> Confirm("Delete \"$title\"?", "This removes the conversation from the server.", "Delete", onConfirm = { close(); vm.delete(chat) }, onDismiss = close)
    }
}

/** What a chat's dot says: its model is working, or a reply came in that the person has not seen. */
private enum class Status { NONE, WORKING, DONE }

/** A grey dot that blinks while the model works, or a green one for a finished reply not yet seen. */
@Composable
private fun StatusDot(status: Status) {
    if (status == Status.NONE) return
    val blink = if (status == Status.WORKING) {
        rememberInfiniteTransition(label = "working").animateFloat(1f, 0.25f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "blink").value
    } else 1f
    Box(
        Modifier.size(8.dp).alpha(blink).clip(CircleShape)
            .background(if (status == Status.WORKING) MaterialTheme.colorScheme.onSurfaceVariant else NEW_REPLY)
            .semantics { contentDescription = if (status == Status.WORKING) "Working" else "New reply" },
    )
}

/** The green of a finished reply; it reads well on both light and dark panels. */
private val NEW_REPLY = Color(0xFF34A853)

@Composable
private fun EmptyChats() = Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Icons.Outlined.Forum, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Your conversations will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
