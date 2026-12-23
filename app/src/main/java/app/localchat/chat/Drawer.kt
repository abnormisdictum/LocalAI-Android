package app.localchat.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.localchat.AppViewModel
import app.localchat.core.Branding
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.branding
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Takeout
import app.localchat.files.TakeoutStatus
import app.localchat.files.rememberTakeout
import app.localchat.projects.chats
import app.localchat.talk.TalkThreadActivity
import app.localchat.talk.TalkThreadList
import app.localchat.talk.talkThreads
import app.localchat.ui.AskText
import app.localchat.ui.BrandLogo
import app.localchat.ui.Confirm
import app.localchat.ui.DeleteItem
import app.localchat.ui.Dot
import app.localchat.ui.Item
import java.net.URI
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Side panel for conversations: a new chat, a search, a filter for agent and automated chats, the way to Projects,
 * the Talk assistant's threads in a folding list of their own, and past chats grouped by when they last
 * changed. Rows stay quiet: agent and browser chats carry a small mark, and a chat in a project names it.
 * The other places of the app are in the dock, so they are not repeated here.
 *
 * An opening drawer gives the focus to the first thing in it that takes it. That is the panel itself, not
 * the search, so the keyboard comes up only when the search is tapped. A closing one lets go of the focus,
 * or what is typed next would land in the hidden search.
 */
@Composable
fun ChatDrawer(vm: AppViewModel, visible: Boolean, onGo: (Page) -> Unit, onClose: () -> Unit) =
    ModalDrawerSheet(Modifier.focusable(), drawerContainerColor = MaterialTheme.colorScheme.background) { PastChats(vm, visible, onGo, onClose) }

/** The same, always beside the chat in a wide window. */
@Composable
fun ChatPanel(vm: AppViewModel, onGo: (Page) -> Unit) =
    PermanentDrawerSheet(Modifier.width(300.dp), drawerContainerColor = MaterialTheme.colorScheme.background) { PastChats(vm, visible = true, onGo, onClose = {}) }

@Composable
private fun ColumnScope.PastChats(vm: AppViewModel, visible: Boolean, onGo: (Page) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val search = rememberTextFieldState()
    var filter by rememberSaveable { mutableStateOf("") }
    val talks = remember { TalkThreadList(context) }
    val focus = LocalFocusManager.current
    val takeout = rememberTakeout(vm.session.http)
    LaunchedEffect(visible) { if (visible) talks.load() else focus.clearFocus() }
    val today = LocalDate.now()
    // Talk threads are the Talk assistant's, listed apart; the app's chats are everything else.
    val chats = vm.chatList.chats.filter { it !in talks }
    // A filter whose last chat is gone has no chip to turn it off, so it no longer counts.
    val shown = filter.takeIf { chats.any { chat -> if (it == AGENTS) chat.agentId.isNotEmpty() else chat.automated } }.orEmpty()
    val groups = chats
        .filter { it.title.contains(search.text, ignoreCase = true) && (shown != AGENTS || it.agentId.isNotEmpty()) && (shown != AUTOMATED || it.automated) }
        .groupBy { period(it.updated, today) }
    DrawerHeader(vm.session.branding, onSearch = { onGo(Page(Place.SEARCH, search.text.toString())); onClose() }) { vm.conversation.newChat(); onClose() }
    SearchField(search)
    TakeoutStatus(takeout)
    if (chats.any { it.agentId.isNotEmpty() || it.automated }) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = shown.isEmpty(), onClick = { filter = "" }, label = { Text(tr("All")) })
        if (chats.any { it.agentId.isNotEmpty() }) FilterChip(selected = shown == AGENTS, onClick = { filter = AGENTS }, label = { Text(tr("Agents")) })
        if (chats.any(Chat::automated)) FilterChip(selected = shown == AUTOMATED, onClick = { filter = AUTOMATED }, label = { Text(tr("Automated")) })
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        if (search.text.isNotBlank()) item(key = "search") {
            Item(tr("Search inside every chat"), Icons.Outlined.Search, tr("Find messages with “{}”", search.text), onClick = { onGo(Page(Place.SEARCH, search.text.toString())); onClose() })
        }
        if (search.text.isEmpty() && !vm.projects.off) item(key = "projects") {
            ProjectsRow(vm.projects.shown.size) { onGo(Page(Place.PROJECTS)); onClose() }
        }
        if (search.text.isEmpty()) talkThreads(talks) { thread -> context.startActivity(TalkThreadActivity.intent(context, thread.id)); onClose() }
        if (chats.isEmpty()) item { EmptyChats() }
        groups.forEach { (title, chats) ->
            item(key = "header $title") { GroupHeader(title) }
            items(chats, key = { it.id }) { chat ->
                ChatRow(
                    chat, vm, takeout, project = vm.projects.named(chat.projectId)?.name.orEmpty(), selected = chat.id == vm.conversation.current?.id, browsing = chat.id in vm.local.browsing,
                    working = vm.working(chat), unread = chat.id in vm.chatList.unread,
                    onOpen = { vm.open(chat); onClose() },
                )
            }
        }
    }
    Text(
        vm.session.branding.tagline.ifBlank { runCatching { URI(vm.session.config.baseUrl).host }.getOrNull() ?: vm.session.config.baseUrl },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
    )
}

/** The filters of the side panel's chats, apart from all of them (""). */
private const val AGENTS = "agents"
private const val AUTOMATED = "automated"

/** The server's logo beside "Chats", the way to search inside them, and the button that starts a new chat. */
@Composable
private fun DrawerHeader(branding: Branding, onSearch: () -> Unit, onNew: () -> Unit) = Row(
    Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    BrandLogo(branding, 28.dp)
    Text(tr("Chats"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    IconButton(onClick = onSearch) { Icon(Icons.AutoMirrored.Outlined.ManageSearch, tr("Search inside every chat")) }
    FilledTonalIconButton(onClick = onNew, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(44.dp)) { Icon(Icons.Filled.Add, tr("New chat")) }
}

/** A quiet, filled search box. */
@Composable
private fun SearchField(state: TextFieldState) = BasicTextField(
    state,
    lineLimits = TextFieldLineLimits.SingleLine,
    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(48.dp).semantics { contentDescription = tr("Search chats") },
    decorator = { field -> SearchDecoration(state, field) },
)

/** The search box's look: a magnifier, a placeholder while empty, and a clear button once typed in. */
@Composable
private fun SearchDecoration(state: TextFieldState, field: @Composable () -> Unit) =
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (state.text.isEmpty()) Text(tr("Search chats"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            field()
        }
        if (state.text.isNotEmpty()) IconButton(onClick = { state.clearText() }) { Icon(Icons.Outlined.Close, tr("Clear search"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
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
private fun ChatRow(chat: Chat, vm: AppViewModel, takeout: Takeout, project: String, selected: Boolean, browsing: Boolean, working: Boolean, unread: Boolean, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val title = chat.title.ifBlank { tr("New chat") }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = tr("Chat options"))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (chat.agentId.isNotEmpty()) Icon(Icons.Outlined.SmartToy, tr("Agent chat"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            if (browsing) Icon(Icons.Outlined.Language, tr("Browser open"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                if (project.isNotEmpty()) ProjectLabel(project)
            }
            when {
                working -> Dot(MaterialTheme.colorScheme.onSurfaceVariant, pulsing = true, label = tr("Working"))
                unread -> Dot(NEW_REPLY, pulsing = false, label = tr("New reply"))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Rename")) }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) }, onClick = { menu = false; dialog = "rename" })
            DropdownMenuItem(text = { Text(tr("Duplicate")) }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; vm.duplicate(chat) })
            DropdownMenuItem(text = { Text(tr("Save to this phone")) }, leadingIcon = { Icon(Icons.Outlined.SaveAlt, null) }, onClick = { menu = false; takeout.save(Chats.parcel(chat)) })
            DeleteItem { menu = false; dialog = "delete" }
        }
    }
    val close = { dialog = "" }
    when (dialog) {
        "rename" -> AskText(tr("Rename chat"), tr("Name"), Icons.Outlined.DriveFileRenameOutline, initial = title, action = tr("Rename"), onDismiss = close, onDone = { close(); vm.rename(chat, it) }, suggest = { vm.chatList.suggestTitle(chat) })
        "delete" -> Confirm(tr("Delete \"{}\"?", title), tr("This removes the conversation from the server."), tr("Delete"), onConfirm = { close(); vm.delete(chat) }, onDismiss = close)
    }
}

/** The way to the Projects screen, with how many there are. */
@Composable
private fun ProjectsRow(count: Int, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    Text(tr("Projects"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    if (count > 0) Text("$count", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A small folder mark and a project's name, under a chat's title. */
@Composable
fun ProjectLabel(name: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Icon(Icons.Outlined.Folder, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The green of a finished reply not yet seen; it reads well on light and dark panels. */
private val NEW_REPLY = Color(0xFF2A8F46)

@Composable
private fun EmptyChats() = Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Icons.Outlined.Forum, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(tr("Your conversations will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
