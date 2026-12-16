package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.DrawerValue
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.Line
import app.localchat.Replies
import app.localchat.Turn
import app.localchat.voice.TalkActivity
import kotlinx.coroutines.launch

/**
 * The conversation. On a fresh chat the dock shows under the box while the keyboard is down; once
 * the chat has started it folds into a button beside the box, leaving the room to the messages.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: AppViewModel, onGo: (String) -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val started = vm.conversation.lines.isNotEmpty()
    var dockOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val talk = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringExtra(TalkActivity.CHAT)?.let(vm::openChat) // shows what was said, read fresh from the server
    }
    val chat = vm.conversation.current
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ChatDrawer(vm, onClose = { scope.launch { drawer.close() } }) },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { ModelPicker(vm.conversation.current?.model ?: vm.session.config.model, vm.session.models.takeIf { !vm.conversation.busy }.orEmpty(), vm.conversation::switchModel) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, "Chats")
                        }
                    },
                    actions = {
                        BrowserButton(vm)
                        IconButton(onClick = { vm.conversation.newChat() }) { Icon(Icons.Outlined.EditNote, "New chat") }
                        ChatMenu(vm)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            bottomBar = {
                Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                    BrowserBubble(vm)
                    Composer(
                        draft = vm.draft,
                        busy = vm.conversation.busy,
                        canSend = vm.session.config.model.isNotBlank(),
                        canAttach = vm.canAttach,
                        error = vm.feedback.error,
                        notice = vm.feedback.notice,
                        onSend = vm::send,
                        onStop = vm::stop,
                        // A browser chat runs on this phone, so only server chats can be talked to.
                        onTalk = { talk.launch(TalkActivity.intent(context, chat)) }.takeUnless { chat != null && vm.browser.isOpen(chat.id) },
                        trailing = { if (started) FoldedDock(Screens.CHAT, dockOpen, { dockOpen = it }, onGo) },
                    )
                    if (!started && !WindowInsets.isImeVisible) Dock(Screens.CHAT, onGo)
                }
            },
        ) { padding ->
            if (started) Messages(vm, padding) else Greeting(vm, Modifier.padding(padding))
        }
        if (dockOpen && started) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)))
    }
}

@Composable
private fun Messages(vm: AppViewModel, padding: PaddingValues) {
    val list = rememberLazyListState()
    var editing by remember { mutableStateOf<Line?>(null) }
    val lines = vm.conversation.lines
    val turns = remember(lines, vm.session.thinkTags) { Replies.group(lines, vm.session.thinkTags) }
    // A reply that has not written anything yet still shows, as a Thinking heading.
    val shown = if (vm.conversation.busy && turns.last() is Turn.Asked) turns + Turn.Answered(emptyList()) else turns
    // Also when the space at the bottom changes (the browser bubble appears), so the newest line stays in view.
    LaunchedEffect(shown.size, lines.size, lines.last().text.length, padding.calculateBottomPadding()) {
        list.scrollToItem(shown.lastIndex, Int.MAX_VALUE)
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(shown) { index, turn ->
            MessageItem(turn, vm.session.config, actionsFor(vm, shown, index) { editing = it }, live = vm.conversation.busy && index == shown.lastIndex)
        }
    }
    editing?.let { line ->
        AskText(
            "Edit message", "Message", Icons.Outlined.Edit, initial = line.text, action = "Send", lines = 4,
            onDismiss = { editing = null }, onDone = { editing = null; vm.conversation.edit(line, it) },
        )
    }
}

/**
 * What one message or reply offers. Everyone can copy; editing, writing again and forking need it to be
 * saved on the server and no reply running. A reply forks from its last saved line. Browser chats keep
 * their new lines on the phone until the browser closes, so they offer copy only.
 */
private fun actionsFor(vm: AppViewModel, shown: List<Turn>, index: Int, onEdit: (Line) -> Unit): MessageActions? {
    if (vm.conversation.busy && index == shown.lastIndex) return null // still being written
    val turn = shown[index]
    val line = when (turn) {
        is Turn.Asked -> turn.line
        is Turn.Answered -> turn.lines.lastOrNull { it.seq > 0 } ?: turn.lines.last()
    }
    val onServer = !vm.conversation.busy && line.seq > 0 && vm.conversation.current?.id !in vm.browser.open
    return MessageActions(
        edit = { onEdit(line) }.takeIf { onServer && turn is Turn.Asked },
        regenerate = { vm.conversation.regenerate(); Unit }.takeIf { onServer && turn is Turn.Answered && index == shown.lastIndex },
        fork = { vm.conversation.fork(line); Unit }.takeIf { onServer },
    )
}

@Composable
private fun Greeting(vm: AppViewModel, modifier: Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val agent = vm.conversation.agent?.name
    val browser = vm.conversation.current?.id in vm.browser.open
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            browser -> Icon(Icons.Outlined.Language, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            agent != null -> Icon(Icons.Outlined.SmartToy, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            else -> BrandLogo(vm.session.branding, 64.dp)
        }
        Text(
            if (browser) "What should I do on the web?" else agent?.let { "What should $it do?" } ?: "How can I help you today?",
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = FontFamily.Serif,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
