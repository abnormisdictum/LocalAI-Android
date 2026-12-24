package app.localchat.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.ChatBubbleOutline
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import app.localchat.projects.ProjectPicker
import app.localchat.projects.chats
import app.localchat.talk.TalkThreadActivity
import app.localchat.talk.TalkThreadList
import app.localchat.talk.talkThreads
import app.localchat.ui.AskText
import app.localchat.ui.BrandLogo
import app.localchat.ui.Bubble
import app.localchat.ui.Confirm
import app.localchat.ui.CountBadge
import app.localchat.ui.DESTINATIONS
import app.localchat.ui.Destination
import app.localchat.ui.Dot
import app.localchat.ui.Hint
import app.localchat.ui.Initial
import app.localchat.ui.LocalAccess
import app.localchat.ui.Tile
import app.localchat.ui.Tint
import app.localchat.ui.bubbleRoom
import app.localchat.ui.news
import app.localchat.ui.ownTint
import java.time.LocalDate
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The app's side panel: a search over the titles and messages of every chat, the way to a new chat and to
 * each page of the app, the Talk assistant's threads in a folding list of their own, past chats by
 * day with the newest first, and at its foot who is signed in, to which server, and the settings.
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
private fun Contents(vm: AppViewModel, main: Place, visible: Boolean, onGo: (Page) -> Unit) {
    val held = remember { Held() }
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
    val row = @Composable { chat: Chat, headed: Boolean ->
        ChatRow(chat, vm, takeout, held, shortly(chat.updated, today, headed), agents[chat.agentId].orEmpty(), selected = main == Place.CHAT && chat.id == vm.conversation.current?.id) { open(chat, 0) }
    }
    Column(Modifier.fillMaxSize().dimAround(held)) {
        SearchField(search)
        TakeoutStatus(takeout)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (words.isNotEmpty()) {
                val named = chats.filter { it.title.contains(words, ignoreCase = true) }
                if (named.isNotEmpty()) item(key = "named") { Heading(tr("Chats")) }
                items(named, key = { it.id }) { row(it, false) }
                found(found) { open(it.chat, it.seq) }
                item(key = "files") { NavigationDrawerItem(label = { Text(tr("Search files and knowledge")) }, selected = false, onClick = { onGo(Page(Place.SEARCH, words, Scope.FILES.name)) }, icon = { Icon(Icons.Outlined.Folder, null) }) }
            } else {
                item(key = "new") { NewChat { vm.conversation.newChat(); onGo(Trail.HOME) } }
                items(DESTINATIONS, key = { it.place }) { if (it.place.opensFor(LocalAccess.current)) Place(it, it.place == main, vm.inbox.mail.count) { onGo(Page(it.place)) } }
                item(key = "end of places") { HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
                talkThreads(talks) { thread -> context.startActivity(TalkThreadActivity.intent(context, thread.id)) }
                item(key = "chats") { Heading(shown?.label ?: tr("Chats")) { if (filters.isNotEmpty()) FilterMenu(filters, shown) { filter = it } } }
                if (chats.isEmpty()) item { EmptyChats() }
                chats.filter { shown?.fits?.invoke(it) ?: true }.groupBy { period(it.updated, today) }.forEach { (day, those) ->
                    if (day != tr("Today")) item(key = "day $day") { Heading(day) }
                    items(those, key = { it.id }) { row(it, true) }
                }
            }
        }
        Foot(vm) { onGo(Page(Place.SETTINGS)) }
    }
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
private val ROW_CORNER = 16.dp
private val ROW = RoundedCornerShape(ROW_CORNER)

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
private fun When(time: String, colour: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(time, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = colour)

/** The chat whose bubble is open, if any, and where its row is in the window. */
private class Held {
    var id by mutableStateOf<String?>(null)
    var bounds by mutableStateOf(Rect.Zero)
}

/** Darkens everything but the row of the [held] chat. */
@Composable
private fun Modifier.dimAround(held: Held): Modifier {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val dim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithContent {
        drawContent()
        if (held.id != null) {
            val row = Path().apply { addRoundRect(RoundRect(held.bounds.translate(-origin), CornerRadius(ROW_CORNER.toPx()))) }
            // Drawn past its own edges too, up to the sheet's, which reach under the bars.
            clipPath(row, ClipOp.Difference) { drawRect(dim, -Offset(size.width, size.height), size * 3f) }
        }
    }
}

/**
 * One past chat, with a picture and what it belongs to: its [agent], its project, or else its model.
 * A dot at its left is grey while the model thinks and blue when there is a message not seen yet; the
 * line under the title then says so. A tap opens the chat, holding it opens the bubble with what can be done.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Chat, vm: AppViewModel, takeout: Takeout, held: Held, time: String, agent: String, selected: Boolean, onOpen: () -> Unit) {
    var dialog by remember { mutableStateOf("") }
    val title = chat.title.ifBlank { tr("New chat") }
    val working = vm.working(chat)
    val unread = !working && chat.id in vm.chatList.unread
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val news = MaterialTheme.colorScheme.news
    val project = vm.projects.named(chat.projectId)
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (held.id == chat.id) Modifier.onGloballyPositioned { held.bounds = it.boundsInRoot() } else Modifier).clip(ROW)
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { held.id = chat.id }, onLongClickLabel = tr("Chat options"))
                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(9.dp)) { if (working || unread) Dot(if (working) quiet else news, pulsing = working, size = 9.dp) }
            when {
                agent.isNotEmpty() -> Initial(agent, chat.agentId, PICTURE)
                chat.agentId.isNotEmpty() -> Picture(Icons.Outlined.SmartToy, ownTint(chat.agentId))
                project != null -> Picture(Icons.Outlined.Folder, ownTint(project.id))
                else -> Picture(Icons.Outlined.ChatBubbleOutline, Tint.STONE)
            }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = if (unread) FontWeight.Bold else null)
                    if (chat.id in vm.local.browsing) Icon(Icons.Outlined.Language, tr("Browser open"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    When(time, if (unread) news else quiet)
                }
                Text(
                    when {
                        working -> tr("Thinking…")
                        unread -> tr("New message")
                        else -> listOfNotNull(agent.ifEmpty { null }, project?.name).joinToString(" · ").ifEmpty { if (chat.agentId.isEmpty()) vm.chatList.modelOf(chat) else tr("Agent chat") }
                    },
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = if (unread) news else quiet,
                )
            }
        }
        if (held.id == chat.id) {
            val close = { held.id = null }
            DisposableEffect(Unit) { onDispose { if (held.id == chat.id) close() } } // the chat can go while its bubble is open
            Bubble(close, at = 42.dp) {
                Actions(
                    listOfNotNull(
                        Action(tr("Rename"), Icons.Outlined.DriveFileRenameOutline) { dialog = "rename" },
                        Action(tr("Move"), Icons.Outlined.Folder, enabled = !working) { dialog = "move" }.takeUnless { vm.projects.off },
                        Action(tr("Duplicate"), Icons.Outlined.ContentCopy) { vm.duplicate(chat) },
                        Action(tr("Save"), Icons.Outlined.SaveAlt) { takeout.save(Chats.parcel(chat)) },
                        Action(tr("Delete"), Icons.Outlined.Delete, alert = true) { dialog = "delete" },
                    ),
                ) { close(); it.run() }
            }
        }
    }
    val close = { dialog = "" }
    when (dialog) {
        "rename" -> AskText(tr("Rename chat"), tr("Name"), Icons.Outlined.DriveFileRenameOutline, initial = title, action = tr("Rename"), onDismiss = close, onDone = { close(); vm.rename(chat, it) }, suggest = { vm.chatList.suggestTitle(chat) })
        "move" -> ProjectPicker(tr("Move this chat to"), vm.projects.usable, chat.projectId, tr("No project"), onDismiss = close, onPick = { close(); vm.move(chat, it?.id.orEmpty()) })
        "delete" -> Confirm(tr("Delete \"{}\"?", title), tr("This removes the conversation from the server."), tr("Delete"), onConfirm = { close(); vm.delete(chat) }, onDismiss = close)
    }
}

/** The size of the picture at the start of a chat's row. */
private val PICTURE = 38.dp

@Composable
private fun Picture(icon: ImageVector, tint: Tint) = Tile(tint, PICTURE) { Icon(icon, null, Modifier.size(20.dp), tint = it) }

/** Something that can be done with a chat; [alert] marks the one that can't be undone. */
private class Action(val label: String, val icon: ImageVector, val enabled: Boolean = true, val alert: Boolean = false, val run: () -> Unit)

/** [actions] as buttons in one row where all their names fit, and otherwise three or two to a row. */
@Composable
private fun Actions(actions: List<Action>, onPick: (Action) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val room = bubbleRoom - 12.dp
    val widths = with(LocalDensity.current) { actions.map { (measurer.measure(it.label, style).size.width.toDp() + 12.dp).coerceAtLeast(48.dp) } }
    val fits = widths.fold(0.dp, Dp::plus) <= room
    val columns = if (fits) actions.size else if (widths.max() * 3 <= room) 3 else 2
    FlowRow(Modifier.padding(6.dp).widthIn(max = room), maxItemsInEachRow = columns) {
        actions.forEachIndexed { index, action ->
            val colour = if (action.alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.width(if (fits) widths[index] else room / columns - 1.dp).heightIn(min = 60.dp).clip(ROW).alpha(if (action.enabled) 1f else 0.38f)
                    .clickable(action.enabled, role = Role.Button) { onPick(action) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(action.icon, null, Modifier.size(22.dp), tint = colour)
                Text(action.label, color = colour, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
