package app.localchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.ChatViewModel

/** Shows Settings until a server is set, then the chat. */
@Composable
fun App(vm: ChatViewModel = viewModel()) = AppTheme {
    var settingsOpen by rememberSaveable { mutableStateOf(vm.config.baseUrl.isBlank()) }
    BackHandler(enabled = settingsOpen && vm.config.baseUrl.isNotBlank()) { settingsOpen = false }
    if (settingsOpen) {
        SettingsScreen(vm, onDone = { settingsOpen = false })
    } else {
        ChatScreen(vm, onOpenSettings = { settingsOpen = true })
    }
}
