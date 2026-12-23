package app.localchat.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ElevatedAssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.inbox.Ask
import app.localchat.projects.ProjectPicker
import app.localchat.server.ModelPicker
import app.localchat.ui.AskText
import app.localchat.ui.BrandLogo
import app.localchat.ui.Dock
import app.localchat.ui.FoldedDock
import app.localchat.ui.toggle
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.launch

/**
 * The conversation. On a fresh chat the dock shows under the box while the keyboard is down; once
 * the chat has started it folds into a button beside the box, leaving the room to the messages.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: AppViewModel, onGo: (Page) -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val started = vm.conversation.lines.isNotEmpty()
    var dockOpen by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val lines = vm.conversation.lines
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
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ChatDrawer(vm, visible = drawer.targetValue == DrawerValue.Open, onGo = onGo, onClose = { scope.launch { drawer.close() } }) },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                ModelPicker(vm.conversation.current?.model ?: vm.session.config.model, vm.session.models.takeIf { !vm.conversation.busy }.orEmpty(), vm.conversation::switchModel)
                                vm.projects.named(vm.conversation.current?.projectId.orEmpty())?.let { project ->
                                    ProjectLabel(project.name, Modifier.clickable(onClickLabel = tr("Open project")) { onGo(Page(Place.PROJECT, project.id)) }.padding(start = 12.dp))
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawer.open() } }) {
                                Icon(Icons.Filled.Menu, tr("Chats"))
                            }
                        },
                        actions = {
                            Waiting(rows) { at -> scope.launch { list.animateScrollToItem(at) } }
                            ContextMeter(vm)
                            BrowserButton(vm)
                            IconButton(onClick = { vm.conversation.newChat() }) { Icon(Icons.Outlined.EditNote, tr("New chat")) }
                            ChatMenu(vm)
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                    goal?.let { GoalBar(it, vm.conversation) }
                }
            },
            bottomBar = {
                Column(Modifier.pageBelow(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                    BrowserBubble(vm)
                    WaitingMessages(vm.conversation)
                    if (typing) Commands.rows(vm.draft.text, vm.commands.names).takeIf { it.isNotEmpty() }?.let { found -> CommandList(found) { vm.draft.write(it.insert) } }
                    Composer(
                        draft = vm.draft,
                        busy = vm.conversation.busy,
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
                        trailing = { if (started) FoldedDock(Place.CHAT, vm.inbox.mail.count, dockOpen, { dockOpen = it }, onGo) },
                    )
                    if (!started && !WindowInsets.isImeVisible) Dock(Place.CHAT, vm.inbox.mail.count, onGo)
                }
            },
        ) { padding ->
            if (started) Messages(vm, rows, list, padding) else Greeting(vm, Modifier.padding(padding), onTools = { tools = true })
        }
        if (tools) ToolsSheet(vm) { tools = false }
        if (dockOpen && started) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)))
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
 * as a Thinking heading, while [busy].
 */
private fun rows(turns: List<Turn>, asks: List<Ask>, busy: Boolean): List<ChatRow> {
    val shown = if (busy && turns.lastOrNull() !is Turn.Answered) turns + Turn.Answered(emptyList()) else turns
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
    AssistChip(
        onClick = { onShow(rows.indexOfFirst { row -> row.asks.any(Ask::open) }) },
        label = { Text(tr("{} waiting", open)) },
        leadingIcon = { Icon(Icons.Outlined.HourglassTop, null, Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

@Composable
private fun Messages(vm: AppViewModel, rows: List<ChatRow>, list: LazyListState, padding: PaddingValues) {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val lines = vm.conversation.lines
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
    // Also when the space at the bottom changes (the browser bubble appears), so the newest line stays in view.
    // A chat opened at a found message stays there until the person writes.
    val found = vm.conversation.found
    val background = vm.conversation.helpers.isNotEmpty() || vm.conversation.now?.loops.orEmpty().isNotEmpty()
    val localAsk = vm.conversation.current?.id?.takeIf { vm.local.ask(it) != null }
    val end = if (background || localAsk != null) rows.size else maxOf(rows.lastIndex, 0)
    LaunchedEffect(following, shown.size, lines.size, lines.lastOrNull()?.text?.length, rows.lastOrNull()?.asks?.size, background, localAsk, padding.calculateBottomPadding()) {
        if (following) list.scrollToItem(end, Int.MAX_VALUE)
    }
    LaunchedEffect(found, rows.isEmpty()) {
        if (found > 0) following = false
        if (found > 0) rows.indexOfLast { row -> seqs(row.turn).any { it in 1..found } }.takeIf { it >= 0 }?.let { list.scrollToItem(it) }
    }
    val scope = rememberCoroutineScope()
    LazyColumn(
        modifier = Modifier.nestedScroll(scrolledUp),
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(rows) { index, row ->
            val actions = actionsFor(vm, shown, index, onEdit = { editing = it.seq }, onShow = { following = false; scope.launch { list.animateScrollToItem(it) } })
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MessageItem(row.turn, vm.session.http, actions, live = busy && index == shown.lastIndex, onFile = { vm.goTo = Page(Place.FILE, it) })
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
 * What one message or reply offers. Everyone can copy; editing, writing again and forking need it to be
 * saved on the server and no reply running; replying needs it saved. A reply forks from its last saved
 * line. Chats that run on this phone keep their new lines here until they are saved, so they offer copy only.
 * [onShow] scrolls to a turn, for a quote to show where it came from.
 */
private fun actionsFor(vm: AppViewModel, shown: List<Turn>, index: Int, onEdit: (Line) -> Unit, onShow: (Int) -> Unit): MessageActions? {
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

@Composable
private fun Greeting(vm: AppViewModel, modifier: Modifier, onTools: () -> Unit) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val agent = vm.conversation.agent?.name
    val browser = vm.conversation.current?.id in vm.local.browsing
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            browser -> Icon(Icons.Outlined.Language, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            agent != null -> Icon(Icons.Outlined.SmartToy, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            else -> BrandLogo(vm.session.branding, 64.dp)
        }
        Text(
            if (browser) tr("What should I do on the web?") else agent?.let { tr("What should {} do?", it) } ?: tr("How can I help you today?"),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 32.dp),
            fontFamily = FontFamily.Serif,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        if (vm.conversation.current == null && !browser && !vm.projects.off && vm.conversation.agent?.fenced != true) StartIn(vm)
        if (vm.conversation.current == null && agent == null && vm.setups.available) SetupChips(vm, onNew = onTools)
    }
}

/**
 * The project a new chat starts in, as a chip that opens the picker, and what that means. Only before
 * the first message: later the chat settings move it.
 */
@Composable
private fun StartIn(vm: AppViewModel) = Column(
    Modifier.padding(horizontal = 32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    var picking by remember { mutableStateOf(false) }
    val project = vm.conversation.project
    AssistChip(
        onClick = { picking = true },
        label = { Text(project?.name ?: tr("No project")) },
        leadingIcon = { Icon(Icons.Outlined.Folder, null, Modifier.size(AssistChipDefaults.IconSize)) },
        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(AssistChipDefaults.IconSize)) },
    )
    if (project != null) Text(
        tr("This chat starts in {}: its files, memory and tool choices apply.", project.name),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    if (picking) ProjectPicker(tr("Start in"), vm.projects.usable, project?.id ?: "", tr("No project"), onDismiss = { picking = false }) {
        picking = false
        vm.conversation.project = it
    }
}
