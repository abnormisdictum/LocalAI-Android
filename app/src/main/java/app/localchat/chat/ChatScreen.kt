package app.localchat.chat

import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ElevatedAssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.inbox.Ask
import app.localchat.projects.ProjectPicker
import app.localchat.projects.ago
import app.localchat.server.ModelPicker
import app.localchat.settings.Reading
import app.localchat.talk.TalkThreadList
import app.localchat.ui.AskText
import app.localchat.ui.BrandLogo
import app.localchat.ui.Dock
import app.localchat.ui.FoldedDock
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.PAGE_WIDTH
import app.localchat.ui.hasPanel
import app.localchat.ui.hasRail
import app.localchat.ui.toggle
import java.time.LocalTime
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.launch

/**
 * The conversation. On a fresh chat the dock shows under the box while the keyboard is down; once
 * the chat has started it folds into a button beside the box, leaving the room to the messages. While
 * the keyboard is up in a started chat, that button, the title and the buttons under replies make way.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: AppViewModel, onGo: (Page) -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val started = vm.conversation.lines.isNotEmpty()
    val writing = started && WindowInsets.isImeVisible
    val title = titleThatHides(writing)
    var dockOpen by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val lines = vm.lines
    val busy = vm.conversation.busy
    val asks = vm.conversation.asks
    val goal = vm.conversation.now?.goal
    var tools by remember { mutableStateOf(false) }
    // The voice and the microphone belong to the chat on screen.
    DisposableEffect(vm.conversation.current?.id) { onDispose { vm.readAloud.stop(); vm.dictation.finish() } }
    val typing = Commands.looksLike(vm.draft.text) && vm.canAttach
    LaunchedEffect(typing, vm.conversation.current?.id) { if (typing) vm.feedback.report { vm.commands.load() } }
    // Everything before the last message of yours stays as it is while a reply is written, so it isn't grouped again.
    val tags = vm.session.thinkTags
    val last = lines.indexOfLast { it.role == "user" }.coerceAtLeast(0)
    val before = lines.take(last)
    val past = remember(before, tags) { Replies.group(before, tags) }
    val rows = remember(lines, past, asks, busy) { rows(past + Replies.group(lines.drop(last), tags, live = busy), asks, busy) }
    WithChats(vm, drawer, onGo) {
        Scaffold(
            modifier = Modifier.nestedScroll(title.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    TopAppBar(
                        title = { ChatTitle(vm, onGo) },
                        navigationIcon = {
                            if (!hasPanel) IconButton(onClick = { scope.launch { drawer.open() } }) {
                                Icon(Icons.Filled.Menu, tr("Chats"))
                            }
                        },
                        actions = {
                            Waiting(rows) { at -> scope.launch { list.animateScrollToItem(at) } }
                            ChatStatus(vm)
                            if (vm.conversation.current == null && vm.conversation.agent != null) IconButton(onClick = { vm.conversation.newChat() }) { Icon(Icons.Outlined.EditNote, tr("New chat")) }
                            ChatMenu(vm)
                        },
                        colors = MaterialTheme.colorScheme.background.let { TopAppBarDefaults.topAppBarColors(containerColor = it, scrolledContainerColor = it) },
                        scrollBehavior = title,
                    )
                    if (started) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    goal?.let { GoalBar(it, vm.conversation) }
                }
            },
            bottomBar = {
                Column(Modifier.pageBelow(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).fillMaxWidth().wrapContentWidth().widthIn(max = PAGE_WIDTH)) {
                    WaitingMessages(vm.conversation)
                    if (typing) Commands.rows(vm.draft.text, vm.commands.names).takeIf { it.isNotEmpty() }?.let { found -> CommandList(found) { vm.draft.write(it.insert) } }
                    Composer(
                        draft = vm.draft,
                        busy = vm.conversation.busy,
                        writing = writing,
                        canSend = vm.session.config.model.isNotBlank() && !vm.conversation.compacting && vm.conversation.accepts,
                        reply = vm.conversation.replying,
                        onReply = { vm.conversation.replying = it },
                        canAttach = vm.canAttach,
                        error = vm.feedback.error,
                        notice = vm.feedback.notice,
                        dictation = vm.dictation,
                        onTools = { tools = true },
                        onSend = vm::send,
                        onStop = vm::stop,
                        onLive = { vm.live { onGo(Page(Place.LIVE, it)) } }.takeIf { vm.canAttach },
                        trailing = { if (started && !hasRail && !writing) FoldedDock(Place.CHAT, vm.inbox.mail.count, dockOpen, { dockOpen = it }, onGo) },
                    )
                    if (!started && !hasRail && !WindowInsets.isImeVisible) Dock(Place.CHAT, vm.inbox.mail.count, onGo)
                }
            },
        ) { padding ->
            if (started) Reading { BoxWithConstraints { Messages(vm, rows, list, padding, buttons = !writing, side = ((maxWidth - PAGE_WIDTH) / 2).coerceAtLeast(0.dp) + 16.dp) } } else Greeting(vm, Modifier.padding(padding), onTools = { tools = true }, onChat = vm::open)
        }
        if (tools) ToolsSheet(vm) { tools = false }
        if (dockOpen && started) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)))
    }
}

/**
 * How the title behaves: it slides away when [writing] starts and is back when it ends. In between,
 * pulling the messages down brings it back too. It stays put for a screen reader, which can't pull.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun titleThatHides(writing: Boolean): TopAppBarScrollBehavior {
    val reader = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    val hides by rememberUpdatedState(writing && !reader.isTouchExplorationEnabled)
    val title = TopAppBarDefaults.enterAlwaysScrollBehavior(canScroll = { hides })
    LaunchedEffect(hides) { animate(title.state.heightOffset, if (hides) title.state.heightOffsetLimit else 0f) { offset, _ -> title.state.heightOffset = offset } }
    return title
}

/** The [chat] with the past ones: beside it in a wide window, and otherwise in a [drawer] that opens over it. */
@Composable
private fun WithChats(vm: AppViewModel, drawer: DrawerState, onGo: (Page) -> Unit, chat: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    if (hasPanel) return Row {
        ChatPanel(vm, onGo)
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f)) { chat() }
    }
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ChatDrawer(vm, visible = drawer.targetValue == DrawerValue.Open, onGo = onGo, onClose = { scope.launch { drawer.close() } }) },
        content = chat,
    )
}

/** The size of one button in [ChatStatus]. */
private val SEGMENT = Modifier.size(44.dp)

/** The chat's browser and how full its context is, side by side in the title bar; a new chat has no context yet. */
@Composable
private fun ChatStatus(vm: AppViewModel) = Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Row {
        BrowserButton(vm, SEGMENT)
        ContextMeter(vm, SEGMENT)
    }
}

/** What the chat is called, over its model and its project; a new chat has only the model. Model and project open what they name. */
@Composable
private fun ChatTitle(vm: AppViewModel, onGo: (Page) -> Unit) {
    val chat = vm.conversation.current
    val models = vm.session.models.takeIf { !vm.conversation.busy }.orEmpty()
    if (chat == null) return ModelPicker(vm.session.config.model, models, onSelect = vm.conversation::switchModel)
    Column {
        Text(chat.title.ifBlank { tr("New chat") }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModelPicker(chat.model, models, Modifier.weight(1f, fill = false), MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onSurfaceVariant, vm.conversation::switchModel)
            vm.projects.named(chat.projectId)?.let { project ->
                ProjectLabel(project.name, Modifier.weight(1f, fill = false).clickable(onClickLabel = tr("Open project")) { onGo(Page(Place.PROJECT, project.id)) })
            }
        }
    }
}

/** The page's [colour] behind what stands at the bottom of a chat, so messages fade out just above it instead of showing through. */
private fun Modifier.pageBelow(colour: Color) = drawBehind {
    val fade = 12.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(colour.copy(alpha = 0f), colour), startY = -fade, endY = 0f), Offset(0f, -fade), Size(size.width, size.height + fade))
}

/**
 * One row of the chat: a turn, and what waits on the person from it ([asks], such as a change the
 * model proposed). The last row also holds what the chat as a whole waits on, so nothing is hidden.
 */
private class ChatRow(val turn: Turn, val asks: List<Ask>)

/**
 * The chat's rows from its [turns] and [asks]. A reply that has not written anything yet still shows,
 * so the [ThinkingBar] has a place, while [busy]. An answer the server has saved is an earlier one:
 * LocalAI sometimes goes on by itself.
 */
private fun rows(turns: List<Turn>, asks: List<Ask>, busy: Boolean): List<ChatRow> {
    val writing = (turns.lastOrNull() as? Turn.Answered)?.takeUnless { (it.answer?.seq ?: 0) > 0 }
    val shown = if (busy && writing == null) turns + Turn.Answered(emptyList()) else turns
    val at = shown.map { turn -> seqs(turn) }
    val placed = asks.groupBy { ask -> at.indexOfLast { ask.seq > 0 && ask.seq in it }.takeIf { it >= 0 } ?: shown.lastIndex }
    return shown.mapIndexed { index, turn -> ChatRow(turn, placed[index].orEmpty()) }
}

/** The transcript places a turn covers. */
private fun seqs(turn: Turn): Set<Long> = when (turn) {
    is Turn.Answered -> turn.lines.map(Line::seq).toSet()
    is Turn.Asked -> setOf(turn.line.seq)
    is Turn.Marked -> setOf(turn.line.seq)
    is Turn.Posted -> setOf(turn.line.seq)
}

/** A chip saying how many things wait on the person, when any do; a tap shows the first. */
@Composable
private fun Waiting(rows: List<ChatRow>, onShow: (Int) -> Unit) {
    val open = rows.sumOf { row -> row.asks.count(Ask::open) }
    if (open == 0) return
    val label = tr("{} waiting", open)
    AssistChip(
        onClick = { onShow(rows.indexOfFirst { row -> row.asks.any(Ask::open) }) },
        label = { Text("$open", Modifier.clearAndSetSemantics { contentDescription = label }) },
        leadingIcon = { Icon(Icons.Outlined.HourglassTop, null, Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

@Composable
private fun Messages(vm: AppViewModel, rows: List<ChatRow>, list: LazyListState, padding: PaddingValues, buttons: Boolean, side: Dp) {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val lines = vm.lines
    val shown = rows.map(ChatRow::turn)
    val busy = vm.conversation.busy
    val page = vm.conversation.current?.let { vm.session.http.webPage(Page(Place.CHAT, it.id).web.orEmpty()).orEmpty() }.orEmpty()
    // The newest words stay in view unless the person scrolled up to read; writing a message goes back to them.
    val chat = vm.conversation.current?.id
    var following by remember(chat) { mutableStateOf(vm.conversation.found == 0L) }
    // Only a person's scroll passes through nested scrolling; the app's own jumps to the end don't.
    val scrolledUp = remember(list, chat) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset.Zero.also { if (consumed.y > 0) following = false }
        }
    }
    LaunchedEffect(list, chat) { snapshotFlow { list.isScrollInProgress }.filterNot { it }.drop(1).collect { if (!list.canScrollForward) following = true } }
    val written = lines.lastOrNull()?.takeIf { it.role == "user" && it.seq == 0L }
    LaunchedEffect(written) { if (written != null) following = true }
    // Also when the space around them changes (a message waits above the message box, the title slides back), so the newest line stays in view.
    // A chat opened at a found message stays there until the person writes.
    val found = vm.conversation.found
    val background = vm.conversation.helpers.isNotEmpty() || vm.conversation.now?.loops.orEmpty().isNotEmpty()
    val localAsk = vm.conversation.current?.id?.takeIf { vm.local.ask(it) != null }
    val end = if (background || localAsk != null) rows.size else maxOf(rows.lastIndex, 0)
    LaunchedEffect(following, shown.size, lines.size, lines.lastOrNull()?.text?.length, rows.lastOrNull()?.asks?.size, background, localAsk, padding.calculateTopPadding(), padding.calculateBottomPadding()) {
        if (following) list.scrollToItem(end, Int.MAX_VALUE)
    }
    LaunchedEffect(found, rows.isEmpty()) {
        if (found > 0) following = false
        if (found > 0) rows.indexOfLast { row -> seqs(row.turn).any { it in 1..found } }.takeIf { it >= 0 }?.let { list.scrollToItem(it) }
    }
    val scope = rememberCoroutineScope()
    // The reply whose steps are open, by its place; a new turn folds them, to show what the model does now.
    var opened by rememberSaveable(chat) { mutableStateOf<Int?>(null) }
    LaunchedEffect(busy) { if (busy) opened = null }
    LazyColumn(
        modifier = Modifier.nestedScroll(scrolledUp),
        state = list,
        contentPadding = PaddingValues(start = side, end = side, top = padding.calculateTopPadding() + THINKING_BAR, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(rows) { index, row ->
            val actions = actionsFor(vm, shown, index, opened == index, onThinking = { opened = index.takeIf { opened != index } }, onEdit = { editing = it.seq }, onShow = { following = false; scope.launch { list.animateScrollToItem(it) } })
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MessageItem(row.turn, vm.session.http, actions, buttons = buttons, onFile = { vm.goTo = Page(Place.FILE, it) })
                row.asks.forEach { ask ->
                    AskCard(
                        ask, page,
                        onYes = { vm.conversation.answer(ask, yes = true) },
                        onNo = { vm.conversation.answer(ask, yes = false) },
                        onReply = { vm.conversation.answer(ask, it) },
                    )
                }
            }
        }
        localAsk?.let { chat -> item(key = "local") { LocalAskCard(chat, vm.local) } }
        if (background) item(key = "background") { Background(vm.conversation.helpers, vm.conversation.now?.loops.orEmpty(), vm.conversation) }
    }
    key(chat) { Thinking(vm, shown, busy, opened, padding, globe = !buttons) { opened = it } }
    if (!following && list.canScrollForward) Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding() + 12.dp), contentAlignment = Alignment.BottomCenter) {
        ElevatedAssistChip(onClick = { following = true }, label = { Text(tr("Newest")) }, leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(AssistChipDefaults.IconSize)) })
    }
    lines.firstOrNull { it.seq == editing }?.let { line ->
        AskText(
            tr("Edit message"), tr("Message"), Icons.Outlined.Edit, initial = Quotes.split(line.text).second, action = tr("Send"), lines = 4,
            onDismiss = { editing = null }, onDone = { editing = null; vm.conversation.edit(line, it) },
        )
    }
}

/**
 * The [ThinkingBar] over the messages: for the reply at [opened] with its steps open, otherwise folded
 * for the reply being written while [busy]. It fades away once neither is there.
 * Its [globe] stands in for the title bar's while that is hidden.
 */
@Composable
private fun Thinking(vm: AppViewModel, turns: List<Turn>, busy: Boolean, opened: Int?, padding: PaddingValues, globe: Boolean, onOpen: (Int?) -> Unit) = BoxWithConstraints(Modifier.padding(top = padding.calculateTopPadding())) {
    val room = maxHeight - padding.calculateBottomPadding()
    val writing = turns.lastIndex.takeIf { busy && (turns[it] as? Turn.Answered)?.run { answer == null || steps.isNotEmpty() } == true }
    BackHandler(opened != null) { onOpen(null) }
    val chat = vm.conversation.current?.id
    val step = chat?.let(vm.local::step)?.let { "$it…" }
    val end: (@Composable () -> Unit)? = if (globe && chat in vm.local.browsing) { { BrowserButton(vm, SEGMENT) } } else null
    AnimatedContent(opened ?: writing, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "thinking") { at ->
        (at?.let(turns::getOrNull) as? Turn.Answered)?.let { reply ->
            // Half of the messages stay in view; with little room, as much as there is.
            ThinkingBar(reply, live = busy && at == turns.lastIndex, open = at == opened, room = (room / 2 - THINKING_BAR).coerceAtLeast(120.dp).coerceAtMost((room - THINKING_BAR).coerceAtLeast(0.dp)), now = step, end = end) { onOpen(at.takeIf { _ -> it }) }
        }
    }
}

/**
 * What one message or reply offers. Everyone can copy; editing, writing again and forking need it to be
 * saved on the server and no reply running; replying needs it saved. A reply forks from its last saved
 * line. Chats that run on this phone keep their new lines here until they are saved, so they offer copy only.
 * [onShow] scrolls to a turn, for a quote to show where it came from; [onThinking] opens or folds a
 * reply's steps, [thinkingOpen] while they show.
 */
private fun actionsFor(vm: AppViewModel, shown: List<Turn>, index: Int, thinkingOpen: Boolean, onThinking: () -> Unit, onEdit: (Line) -> Unit, onShow: (Int) -> Unit): MessageActions? {
    if (vm.conversation.busy && index == shown.lastIndex) return null // still being written
    val turn = shown[index]
    val line = savedLine(turn)
    val saved = line.seq > 0 && vm.conversation.current?.id !in vm.local.open
    val onServer = saved && !vm.conversation.busy
    val quoted = (turn as? Turn.Asked)?.let { Quotes.split(it.line.text).first }
    val answer = (turn as? Turn.Answered)?.text?.trim().orEmpty()
    val last = onServer && turn is Turn.Answered && index == shown.lastIndex
    return MessageActions(
        readAloud = { vm.readAloud.toggle(answer) }.takeIf { answer.isNotEmpty() },
        reading = answer.isNotEmpty() && vm.readAloud.reading == answer,
        edit = { onEdit(line) }.takeIf { onServer && turn is Turn.Asked },
        regenerate = { vm.conversation.regenerate(); Unit }.takeIf { last },
        goOn = vm.conversation::goOn.takeIf { last },
        fork = { vm.conversation.fork(line); Unit }.takeIf { onServer },
        reply = replyTo(shown, index)?.let { reply -> { vm.conversation.replying = reply } }.takeIf { saved },
        showQuoted = quoted?.let { quote -> shown.take(index).indexOfLast { Quotes.matches(quote, words(it)) } }?.takeIf { it >= 0 }?.let { at -> { onShow(at) } },
        thinking = onThinking.takeIf { turn is Turn.Answered && turn.steps.isNotEmpty() },
        thinkingOpen = thinkingOpen,
    )
}

/** The line a turn is saved up to on the server: a message itself, or a reply's last saved line (seq 0 while none is). */
private fun savedLine(turn: Turn) = when (turn) {
    is Turn.Asked -> turn.line
    is Turn.Answered -> turn.lines.lastOrNull { it.seq > 0 } ?: turn.lines.lastOrNull() ?: Line("assistant", "")
    is Turn.Marked -> turn.line
    is Turn.Posted -> turn.line
}

/** What a turn says: a message's own words (without what it replies to), or a reply's answer. */
private fun words(turn: Turn) = when (turn) {
    is Turn.Asked -> Quotes.split(turn.line.text).second
    is Turn.Answered -> turn.text
    is Turn.Marked -> ""
    is Turn.Posted -> turn.line.text
}

/**
 * A reply to turn [index], or null when it has no words to quote. A message is answered together with
 * the reply it got, so a reply that goes on in a new chat keeps both.
 */
private fun replyTo(shown: List<Turn>, index: Int): Reply? {
    val quote = Quotes.excerpt(words(shown[index])).takeIf(String::isNotEmpty) ?: return null
    val end = if (shown[index] is Turn.Asked && shown.getOrNull(index + 1) is Turn.Answered) index + 1 else index
    val from = savedLine(shown[end]).seq.takeIf { it > 0 } ?: savedLine(shown[index]).seq
    return Reply(quote, from, later = end < shown.lastIndex || from != savedLine(shown[end]).seq)
}

/** A new chat: a greeting, what to start it with, and the last chats to go on with. The browser and an agent ask what to do instead. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Greeting(vm: AppViewModel, modifier: Modifier, onTools: () -> Unit, onChat: (Chat) -> Unit) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).wrapContentWidth().widthIn(max = PAGE_WIDTH).fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    val agent = vm.conversation.agent
    val browser = vm.conversation.current?.id in vm.local.browsing
    when {
        browser -> Icon(Icons.Outlined.Language, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
        agent != null -> Icon(Icons.Outlined.SmartToy, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
        else -> BrandLogo(vm.session.branding, 52.dp)
    }
    Text(
        if (browser) tr("What should I do on the web?") else agent?.let { tr("What should {} do?", it.name) } ?: hello(LocalTime.now().hour, vm.session.access.name.substringBefore(' ')),
        style = MaterialTheme.typography.headlineLarge,
        fontFamily = FontFamily.Serif,
        color = MaterialTheme.colorScheme.onBackground,
    )
    if (vm.conversation.current != null || browser) return@Column
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (agent == null && vm.setups.available) SetupChips(vm, onNew = onTools)
        if (!vm.projects.off && agent?.fenced != true) StartIn(vm)
    }
    vm.conversation.project?.let { Hint(tr("This chat starts in {}: its files, memory and tool choices apply.", it.name)) }
    if (agent == null && vm.conversation.project == null && !hasPanel) Recent(vm, onChat)
}

/** The greeting for the [hour] of the day, to [name] when the server knows it. */
internal fun hello(hour: Int, name: String) = when (hour) {
    in 5..11 -> if (name.isEmpty()) tr("Good morning") else tr("Good morning, {}", name)
    in 12..17 -> if (name.isEmpty()) tr("Good afternoon") else tr("Good afternoon, {}", name)
    else -> if (name.isEmpty()) tr("Good evening") else tr("Good evening, {}", name)
}

/** The last chats, to go on with, where the list of all of them isn't open already; Talk's own are not among them. */
@Composable
private fun Recent(vm: AppViewModel, onChat: (Chat) -> Unit) {
    val context = LocalContext.current
    val talks = remember { TalkThreadList(context) }
    val chats = vm.chatList.chats.filter { it !in talks }.take(RECENT)
    if (chats.isEmpty()) return
    Column {
        ListHeader(tr("Go on where you were"))
        Group(chats) { chat ->
            Item(
                chat.title.ifBlank { tr("New chat") }, if (chat.agentId.isNotEmpty()) Icons.Outlined.SmartToy else Icons.AutoMirrored.Outlined.Chat,
                listOf(vm.projects.named(chat.projectId)?.name.orEmpty(), ago(chat.updated)).filter(String::isNotEmpty).joinToString(" · "), onClick = { onChat(chat) },
            ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
        }
    }
}

/** How many of the last chats a new one shows. */
private const val RECENT = 3

/** The project a new chat starts in, as a chip that opens the picker. Only before the first message: later the chat settings move it. */
@Composable
private fun StartIn(vm: AppViewModel) {
    var picking by remember { mutableStateOf(false) }
    val project = vm.conversation.project
    FilterChip(
        selected = project != null,
        onClick = { picking = true },
        label = { Text(project?.name ?: tr("No project")) },
        leadingIcon = { Icon(Icons.Outlined.Folder, null, Modifier.size(FilterChipDefaults.IconSize)) },
        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
    )
    if (picking) ProjectPicker(tr("Start in"), vm.projects.usable, project?.id ?: "", tr("No project"), onDismiss = { picking = false }) {
        picking = false
        vm.conversation.project = it
    }
}
