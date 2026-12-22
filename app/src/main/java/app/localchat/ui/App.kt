package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.Access
import app.localchat.AppViewModel

/** Whether developer mode is on: screens show technical settings and details only then. */
val LocalDevMode = compositionLocalOf { false }

/** What the signed-in user may do on the server; screens show only that. */
val LocalAccess = compositionLocalOf { Access.FULL }

/** Whether the user may use [screen]: chat, inbox and settings are always there, model management and server settings are for administrators. */
fun Access.shows(screen: String) = when (screen) {
    Screens.AGENTS -> can("agents")
    Screens.KNOWLEDGE -> can("collections")
    Screens.CONNECTORS -> can("connectors")
    Screens.MODELS, Screens.SERVER_SETTINGS -> admin
    else -> true
}

/** The screens of the app; the [dock] holds the main places, and the others open from them. */
object Screens {
    const val CHAT = "chat"
    const val LIBRARY = "library"
    const val AGENTS = "agents"
    const val MORE = "more"
    const val INBOX = "inbox"
    const val FILES = "files"
    const val KNOWLEDGE = "knowledge"
    const val SKILLS = "skills"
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
        Destination(LIBRARY, "Library", Icons.Outlined.CollectionsBookmark),
        Destination(AGENTS, "Agents", Icons.Outlined.SmartToy),
        Destination(MORE, "More", Icons.Outlined.GridView),
    )

    /** The way to [next] from the end of [trail], which Back walks: the chat is its start, a place of the dock comes right after it, and going to a screen on the way returns there. */
    fun walk(trail: List<String>, next: String): List<String> = when {
        next == CHAT -> listOf(CHAT)
        dock.any { it.screen == next } -> listOf(CHAT, next)
        else -> trail.takeWhile { it != next } + next
    }
}

/** Shows Settings until a server is set, then the chat or another place of the dock. */
@Composable
fun App(vm: AppViewModel = viewModel()) = AppTheme(vm.session.branding.accentLight, vm.session.branding.accentDark) {
    CompositionLocalProvider(LocalDevMode provides vm.session.devMode, LocalAccess provides vm.session.access) {
        val connected = vm.session.config.baseUrl.isNotBlank()
        var trail by rememberSaveable { mutableStateOf(listOf(if (connected) Screens.CHAT else Screens.SETTINGS)) }
        if (!vm.session.access.shows(trail.last())) trail = listOf(Screens.CHAT)
        val go = { next: String -> trail = Screens.walk(trail, next); if (next == Screens.CHAT) vm.refresh() }
        val back = { go(trail.getOrElse(trail.lastIndex - 1) { Screens.CHAT }) }
        BackHandler(enabled = trail.size > 1, back)
        LaunchedEffect(vm.goTo) { vm.goTo?.let { if (connected) trail = Screens.walk(trail, it); vm.goTo = null } }
        // Another server, key or proxy: every screen reads afresh, nothing of the last one is shown.
        key(vm.session.config.baseUrl, vm.session.config.apiKey, vm.session.config.headers) { Screen(vm, trail.last(), go, back) }
    }
}

/** The screen named [screen]; [back] leads to the one before it. */
@Composable
private fun Screen(vm: AppViewModel, screen: String, go: (String) -> Unit, back: () -> Unit) {
    val config = vm.session.config
    val dock: @Composable () -> Unit = { Dock(if (screen == Screens.INBOX) Screens.MORE else screen, vm.inbox.mail.count, go) }
    when (screen) {
        Screens.LIBRARY -> LibraryScreen(dock, go)
        Screens.MORE -> MoreScreen(vm.inbox.mail, dock, go)
        Screens.INBOX -> InboxScreen(vm, dock, back)
        Screens.PROJECTS -> ProjectsScreen(vm, go, back)
        Screens.SEARCH -> SearchScreen(vm, back, onOpen = { vm.open(it.chat, it.seq); go(Screens.CHAT) })
        Screens.FILES -> FilesScreen(config, vm.fileUploads, onAsk = { vm.askAbout(it, newChat = true) }, onBack = back)
        Screens.AGENTS -> AgentsScreen(vm, dock, onChat = { vm.conversation.newChat(it); go(Screens.CHAT) })
        Screens.KNOWLEDGE -> KnowledgeScreen(config, vm.uploads, back)
        Screens.SKILLS -> SkillsScreen(vm, back)
        Screens.MODELS -> ModelsScreen(config, back)
        Screens.SETTINGS -> SettingsScreen(vm, back.takeIf { vm.session.connected }, go)
        Screens.SERVER_SETTINGS -> ServerSettingsScreen(config, back)
        Screens.CONNECTORS -> ConnectorsScreen(config, back)
        Screens.API_KEYS -> ApiKeysScreen(config, back)
        Screens.LICENSES -> LicensesScreen(back)
        else -> Box {
            val file = vm.viewing
            // The chat stays under the file, so it is where it was when the file is closed.
            Box(if (file == null) Modifier else Modifier.clearAndSetSemantics {}) { ChatScreen(vm, go) }
            file?.let { key(it) { FileScreen(config, it, onAsk = { path -> vm.viewing = null; vm.askAbout(path, newChat = false) }, onBack = { vm.viewing = null }) } }
        }
    }
}
