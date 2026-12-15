package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.localchat.ChatViewModel
import app.localchat.Line
import app.localchat.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, onOpen: (String) -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ChatDrawer(vm, onClose = { scope.launch { drawer.close() } }, onOpen) },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { ModelPicker(vm.current?.model ?: vm.config.model, vm.models.takeIf { vm.current == null }.orEmpty(), vm::selectModel) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(painterResource(R.drawable.ic_menu), "Chats")
                        }
                    },
                    actions = {
                        IconButton(onClick = vm::newChat) { Icon(painterResource(R.drawable.ic_add), "New chat") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            bottomBar = {
                Composer(
                    busy = vm.busy,
                    canSend = vm.config.model.isNotBlank(),
                    error = vm.error,
                    onSend = vm::send,
                    onStop = vm::stop,
                )
            },
        ) { padding ->
            if (vm.lines.isEmpty()) Greeting(vm.agent?.name, Modifier.padding(padding)) else Messages(vm, padding)
        }
    }
}

@Composable
private fun Messages(vm: ChatViewModel, padding: PaddingValues) {
    val list = rememberLazyListState()
    val shown = if (vm.busy && vm.lines.last().role == "user") vm.lines + Line("assistant", "…") else vm.lines
    LaunchedEffect(shown.size, shown.last().text.length) {
        list.scrollToItem(shown.lastIndex, Int.MAX_VALUE)
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(shown) { MessageItem(it) }
    }
}

@Composable
private fun Greeting(agent: String?, modifier: Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Text(
        agent?.let { "What should $it do?" } ?: "How can I help you today?",
        style = MaterialTheme.typography.headlineMedium,
        fontFamily = FontFamily.Serif,
        color = MaterialTheme.colorScheme.onBackground,
    )
}
