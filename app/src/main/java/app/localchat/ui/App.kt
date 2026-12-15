package app.localchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.ChatViewModel

/** The screens of the app. The drawer lists every one but [CONNECTION] and [CHAT] by name. */
object Screens {
    const val CHAT = "chat"
    const val CONNECTION = "connection"
    const val MODELS = "Models"
    const val AGENTS = "Agents"
    const val KNOWLEDGE = "Knowledge"
    const val CONNECTORS = "MCP connectors"
    const val SETTINGS = "Server settings"
    val sections = listOf(AGENTS, KNOWLEDGE, CONNECTORS, MODELS, SETTINGS)
}

/** Shows the connection screen until a server is set, then the chat or one server section. */
@Composable
fun App(vm: ChatViewModel = viewModel()) = AppTheme {
    var screen by rememberSaveable { mutableStateOf(if (vm.config.baseUrl.isBlank()) Screens.CONNECTION else Screens.CHAT) }
    val back = { screen = Screens.CHAT; vm.refresh() }
    BackHandler(enabled = screen != Screens.CHAT && vm.config.baseUrl.isNotBlank()) { back() }
    when (screen) {
        Screens.CONNECTION -> SettingsScreen(vm, onDone = back)
        Screens.MODELS -> ModelsScreen(vm.config, back)
        Screens.AGENTS -> AgentsScreen(vm.config, back, onChat = { vm.newChat(it); screen = Screens.CHAT })
        Screens.KNOWLEDGE -> KnowledgeScreen(vm.config, back)
        Screens.CONNECTORS -> ConnectorsScreen(vm.config, back)
        Screens.SETTINGS -> ServerSettingsScreen(vm.config, back)
        else -> ChatScreen(vm, onOpen = { screen = it })
    }
}
