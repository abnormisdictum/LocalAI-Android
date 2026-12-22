package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.Access
import app.localchat.AppViewModel

/** Whether developer mode is on: screens show technical settings and details only then. */
val LocalDevMode = compositionLocalOf { false }

/** What the signed-in user may do on the server; screens show only that. */
val LocalAccess = compositionLocalOf { Access.FULL }

/** Whether the user may use [screen]: chat and Settings are always there, model management and server settings are for administrators. */
fun Access.shows(screen: String) = when (screen) {
    Screens.AGENTS -> can("agents")
    Screens.KNOWLEDGE -> can("collections")
    Screens.CONNECTORS -> can("connectors")
    Screens.MODELS, Screens.SERVER_SETTINGS -> admin
    else -> true
}

/** The screens of the app; the [dock] holds the main places. */
object Screens {
    const val CHAT = "chat"
    const val AGENTS = "agents"
    const val KNOWLEDGE = "knowledge"
    const val MODELS = "models"
    const val SETTINGS = "settings"
    const val SERVER_SETTINGS = "server_settings"
    const val CONNECTORS = "connectors"
    const val API_KEYS = "api_keys"
    const val LICENSES = "licenses"
    const val PROJECTS = "projects"
    const val SEARCH = "search"
    val dock = listOf(
        Destination(CHAT, "Chat", Icons.AutoMirrored.Outlined.Chat),
        Destination(AGENTS, "Agents", Icons.Outlined.SmartToy),
        Destination(KNOWLEDGE, "Knowledge", Icons.AutoMirrored.Outlined.MenuBook),
        Destination(MODELS, "Models", Icons.Outlined.Memory),
        Destination(SETTINGS, "Settings", Icons.Outlined.Settings),
    )

    /** Where Back leads: from a settings page to Settings, from anywhere else to the chat. */
    fun parent(screen: String) = if (screen in listOf(SERVER_SETTINGS, CONNECTORS, API_KEYS, LICENSES)) SETTINGS else CHAT
}

/** Shows Settings until a server is set, then the chat or another place of the dock. */
@Composable
fun App(vm: AppViewModel = viewModel()) = AppTheme(vm.session.branding.accentLight, vm.session.branding.accentDark) {
    CompositionLocalProvider(LocalDevMode provides vm.session.devMode, LocalAccess provides vm.session.access) {
        val connected = vm.session.config.baseUrl.isNotBlank()
        var screen by rememberSaveable { mutableStateOf(if (connected) Screens.CHAT else Screens.SETTINGS) }
        if (!vm.session.access.shows(screen)) screen = Screens.CHAT
        val go = { next: String -> screen = next; if (next == Screens.CHAT) vm.refresh() }
        val dock: @Composable () -> Unit = { Dock(screen, go) }
        BackHandler(enabled = screen != (if (connected) Screens.CHAT else Screens.SETTINGS)) { go(Screens.parent(screen)) }
        LaunchedEffect(vm.showChat) { if (vm.showChat) screen = Screens.CHAT.also { vm.showChat = false } }
        // Another server, key or proxy: every screen reads afresh, nothing of the last one is shown.
        key(vm.session.config.baseUrl, vm.session.config.apiKey, vm.session.config.headers) { Screen(vm, screen, go, dock) }
    }
}

/** The screen named [screen]. */
@Composable
private fun Screen(vm: AppViewModel, screen: String, go: (String) -> Unit, dock: @Composable () -> Unit) {
    val connected = vm.session.connected
    when (screen) {
        Screens.PROJECTS -> ProjectsScreen(vm, go)
        Screens.SEARCH -> SearchScreen(vm, onBack = { go(Screens.CHAT) }, onOpen = { vm.open(it.chat, it.seq); go(Screens.CHAT) })
        Screens.AGENTS -> AgentsScreen(vm.session.config, dock, onChat = { vm.conversation.newChat(it); go(Screens.CHAT) })
        Screens.KNOWLEDGE -> KnowledgeScreen(vm.session.config, dock)
        Screens.MODELS -> ModelsScreen(vm.session.config, dock)
        Screens.SETTINGS -> SettingsScreen(vm, dock.takeIf { connected }, go)
        Screens.SERVER_SETTINGS -> ServerSettingsScreen(vm.session.config, onBack = { go(Screens.SETTINGS) })
        Screens.CONNECTORS -> ConnectorsScreen(vm.session.config, onBack = { go(Screens.SETTINGS) })
        Screens.API_KEYS -> ApiKeysScreen(vm.session.config, onBack = { go(Screens.SETTINGS) })
        Screens.LICENSES -> LicensesScreen(onBack = { go(Screens.SETTINGS) })
        else -> ChatScreen(vm, go)
    }
}
