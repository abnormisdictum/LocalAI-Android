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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.agents.Agents
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Trail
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
import app.localchat.ui.CountBadge
import app.localchat.ui.DESTINATIONS
import app.localchat.ui.DeleteItem
import app.localchat.ui.Destination
import app.localchat.ui.Dot
import app.localchat.ui.Hint
import app.localchat.ui.Initial
import app.localchat.ui.LocalAccess
import java.time.LocalDate
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The app's side panel: a search over the titles and messages of every chat, the way to a new chat and to
 * each page of the app, the Talk assistant's threads in a folding list of their own, past chats with the
 * newest first, and at its foot who is signed in, to which server, and the settings.
 *
 * An opening panel gives the focus to the first thing in it that takes it. That is the panel itself, not
 * the search, so the keyboard comes up only when the search is tapped. A closing one lets go of the focus,
 * or what is typed next would land in the hidden search.
 */
@Composable
fun PanelOver(vm: AppViewModel, main: Place, visible: Boolean, onGo: (Page) -> Unit, onClose: () -> Unit) =
    ModalDrawerSheet(Modifier.padding(end = 40.dp).focusable(), drawerContainerColor = MaterialTheme.colorScheme.background) { // the page stays in sight beside it, to go back to
        Contents(vm, main, visible, onGo = { onGo(it); onClose() })
    }

/** The same, always beside the page in a wide window. */
@Composable
fun PanelBeside(vm: AppViewModel, main: Place, onGo: (Page) -> Unit) =
    PermanentDrawerSheet(Modifier.width(300.dp), drawerContainerColor = MaterialTheme.colorScheme.background) { Contents(vm, main, visible = true, onGo) }

@Composable
private fun ColumnScope.Contents(vm: AppViewModel, main: Place, visible: Boolean, onGo: (Page) -> Unit) {
    val context = LocalContext.current
    val search = rememberTextFieldState()
    var filter by rememberSaveable { mutableStateOf("") }
    val talks = remember { TalkThreadList(context) }
    val focus = LocalFocusManager.current
    val takeout = rememberTakeout(vm.session.http)
    LaunchedEffect(visible) {
        if (visible) return@LaunchedEffect talks.load()
        focus.clearFocus()
        search.clearText()
    }
    val today = LocalDate.now()
    val words = search.text.toString().trim()
    // Talk threads are the Talk assistant's, listed apart; the app's chats are everything else.
    val chats = vm.chatList.chats.filter { it !in talks }
    val filters = filters(chats, vm)
    // A filter whose last chat is gone can't be turned off any more, so it no longer counts.
    val shown = filters.find { it.key == filter }
    val agents by produceState(emptyMap<String, String>(), visible && chats.any { it.agentId.isNotEmpty() }) {
        if (visible && chats.any { it.agentId.isNotEmpty() }) runCatching { Agents.list(vm.session.http) }.onSuccess { list -> value = list.associate { it.id to it.name } }
    }
    val found = rememberFound(vm.session.http, words)
    val open = { chat: Chat, at: Long -> vm.open(chat, at); onGo(Trail.HOME) }
    val row = @Composable { chat: Chat ->
        ChatRow(chat, vm, takeout, shortly(chat.updated, today), agents[chat.agentId].orEmpty(), selected = main == Place.CHAT && chat.id == vm.conversation.current?.id) { open(chat, 0) }
    }
    SearchField(search)
    TakeoutStatus(takeout)
    LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        if (words.isNotEmpty()) {
            val named = chats.filter { it.title.contains(words, ignoreCase = true) }
            if (named.isNotEmpty()) item(key = "named") { Heading(tr("Chats")) }
            items(named, key = { it.id }) { row(it) }
            found(found) { open(it.chat, it.seq) }
            item(key = "files") { NavigationDrawerItem(label = { Text(tr("Search files and knowledge")) }, selected = false, onClick = { onGo(Page(Place.SEARCH, words, Scope.FILES.name)) }, icon = { Icon(Icons.Outlined.Folder, null) }) }
        } else {
            item(key = "new") { NewChat { vm.conversation.newChat(); onGo(Trail.HOME) } }
            items(DESTINATIONS, key = { it.place }) { if (it.place.opensFor(LocalAccess.current)) Place(it, it.place == main, vm.inbox.mail.count) { onGo(Page(it.place)) } }
            item(key = "end of places") { HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
            talkThreads(talks) { thread -> context.startActivity(TalkThreadActivity.intent(context, thread.id)) }
            item(key = "chats") { Heading(shown?.label ?: tr("Chats")) { if (filters.isNotEmpty()) FilterMenu(filters, shown) { filter = it } } }
            if (chats.isEmpty()) item { EmptyChats() }
            items(chats.filter { shown?.fits?.invoke(it) ?: true }, key = { it.id }) { row(it) }
        }
    }
    Foot(vm) { onGo(Page(Place.SETTINGS)) }
}

/** What the list of chats can be narrowed to: its [key] keeps the choice, [fits] says which chats belong. */
private class Filter(val key: String, val label: String, val icon: ImageVector, val fits: (Chat) -> Boolean)

/** The filters that would show anything: agents' chats, automated ones, and each project's. */
private fun filters(chats: List<Chat>, vm: AppViewModel) = (
    listOf(
        Filter("agents", tr("Agents"), Icons.Outlined.SmartToy) { it.agentId.isNotEmpty() },
        Filter("automated", tr("Automated"), Icons.Outlined.Bolt, Chat::automated),
    ) + chats.map(Chat::projectId).distinct().mapNotNull(vm.projects::named).map { project -> Filter("project ${project.id}", project.name, Icons.Outlined.Folder) { it.projectId == project.id } }
    ).filter { chats.any(it.fits) }

/** The button beside "Chats" that narrows the list, with [chosen] marked. */
@Composable
private fun FilterMenu(filters: List<Filter>, chosen: Filter?, onChoose: (String) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun choice(key: String, label: String, icon: ImageVector) = DropdownMenuItem(
        text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(icon, null) },
        trailingIcon = { if (key == chosen?.key.orEmpty()) Icon(Icons.Outlined.Check, tr("Chosen")) }, onClick = { open = false; onChoose(key) },
    )
    IconButton(onClick = { open = true }) { Icon(Icons.Outlined.FilterList, tr("Choose which chats to show"), tint = if (chosen == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary) }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        choice("", tr("All chats"), Icons.Outlined.Forum)
        filters.forEach { choice(it.key, it.label, it.icon) }
    }
}

/** What the server found in the messages of every chat; [hits] is null while it looks. */
private class Found(val hits: List<ChatHit>?, val note: String = "")

/** Looks for [words] in every message, once typing rests. */
@Composable
private fun rememberFound(http: Http, words: String): Found = produceState(Found(null), words) {
    value = Found(null)
    if (words.isEmpty()) return@produceState
    delay(REST_MS)
    value = try {
        // A chat that only its title fits is among the titles already.
        ChatSearch.find(http, words).let { found -> Found(found.hits.filter { it.seq > 0 }, if (found.incomplete) tr("The server is still reading older chats, so some may be missing.") else "") }
    } catch (left: CancellationException) {
        throw left
    } catch (failure: Exception) {
        Found(emptyList(), Errors.plain(failure))
    }
}.value

private fun LazyListScope.found(found: Found, onOpen: (ChatHit) -> Unit) {
    item(key = "in messages") { Heading(tr("In messages")) }
    if (found.hits == null) item(key = "looking") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) }
    items(found.hits.orEmpty(), key = { "hit ${it.chat.id}" }) { hit ->
        Column(Modifier.fillMaxWidth().clip(ROW).clickable { onOpen(hit) }.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(hit.chat.title.ifBlank { tr("Untitled chat") }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                When(shortly(hit.at.ifBlank { hit.chat.updated }, LocalDate.now()))
            }
            Text(marked(hit), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (found.hits?.isEmpty() == true || found.note.isNotEmpty()) item(key = "note") { Hint(found.note.ifEmpty { tr("No message has these words.") }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
}

/** The shape of everything that can be tapped in the list. */
private val ROW = RoundedCornerShape(14.dp)

/** Starts a new chat; it stands out, as what the panel is opened for most. */
@Composable
private fun NewChat(onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().padding(bottom = 4.dp).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp),
    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
) {
    Icon(Icons.Outlined.EditNote, null)
    Text(tr("New chat"), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
}

/** One page of the app. The inbox is behind More, so the number of [news] stands there. */
@Composable
private fun Place(to: Destination, selected: Boolean, news: Int, onClick: () -> Unit) {
    val touch = LocalHapticFeedback.current
    NavigationDrawerItem(
        label = { Text(to.label) }, selected = selected, onClick = { touch.performHapticFeedback(HapticFeedbackType.SegmentTick); onClick() },
        icon = { Icon(to.icon, null) }, badge = { if (to.place == Place.MORE && news > 0) CountBadge(news) }, modifier = Modifier.height(48.dp),
    )
}

/** Who is signed in (or the server's own name and logo), the server and whether it answered last, and the way to the settings. */
@Composable
private fun Foot(vm: AppViewModel, onSettings: () -> Unit) {
    val name = vm.session.access.name
    val reached = vm.chatList.reached
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = tr("Settings"), onClick = onSettings).padding(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (name.isEmpty()) BrandLogo(vm.session.branding, 40.dp) else Initial(name, name, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(name.ifEmpty { vm.session.branding.name }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dot(if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, pulsing = false)
                Text((if (reached) tr("Connected") else tr("Not connected")) + " · " + vm.session.config.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.Outlined.Settings, tr("Settings"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A quiet, filled search box. */
@Composable
private fun SearchField(state: TextFieldState) = BasicTextField(
    state,
    lineLimits = TextFieldLineLimits.SingleLine,
    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp).fillMaxWidth().height(48.dp).semantics { contentDescription = tr("Search chats and messages") },
    decorator = { field -> SearchDecoration(state, field) },
)

/** The search box's look: a magnifier, a placeholder while empty, and a clear button once typed in. */
@Composable
private fun SearchDecoration(state: TextFieldState, field: @Composable () -> Unit) =
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (state.text.isEmpty()) Text(tr("Search chats and messages"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            field()
        }
        if (state.text.isNotEmpty()) IconButton(onClick = { state.clearText() }) { Icon(Icons.Outlined.Close, tr("Clear search"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

/** A small heading in the list, with an [action] at its end. */
@Composable
private fun Heading(title: String, action: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    action()
}

/** When something was last said, at the end of its row. */
@Composable
private fun When(time: String) = Text(time, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** One past chat: tap to open it, hold for rename, duplicate and delete. An [agent]'s chat carries its letter; a reply not yet seen is bold, with a dot. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Chat, vm: AppViewModel, takeout: Takeout, time: String, agent: String, selected: Boolean, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val title = chat.title.ifBlank { tr("New chat") }
    val unread = chat.id in vm.chatList.unread
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(ROW)
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = tr("Chat options"))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                chat.agentId.isEmpty() -> Unit
                agent.isEmpty() -> Icon(Icons.Outlined.SmartToy, tr("Agent chat"), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                else -> Box(Modifier.semantics { contentDescription = agent }) { Initial(agent, chat.agentId, 24.dp) }
            }
            if (chat.id in vm.local.browsing) Icon(Icons.Outlined.Language, tr("Browser open"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = if (unread) FontWeight.SemiBold else null)
            when {
                vm.working(chat) -> Dot(MaterialTheme.colorScheme.onSurfaceVariant, pulsing = true, label = tr("Working"))
                unread -> Dot(MaterialTheme.colorScheme.primary, pulsing = false, label = tr("New reply"))
            }
            When(time)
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

/** A small folder mark and a project's name, under a chat's title. */
@Composable
fun ProjectLabel(name: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Icon(Icons.Outlined.Folder, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun EmptyChats() = Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Icons.Outlined.Forum, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(tr("Your conversations will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
