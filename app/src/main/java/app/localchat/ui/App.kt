package app.localchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.Access
import app.localchat.AppViewModel
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Trail

/** Whether developer mode is on: screens show technical settings and details only then. */
val LocalDevMode = compositionLocalOf { false }

/** What the signed-in user may do on the server; screens show only that. */
val LocalAccess = compositionLocalOf { Access.FULL }

/** The pages this version shows; a link to another one opens on LocalAI's web page. */
private val SHOWN = Place.entries - setOf(Place.COLLECTION, Place.SKILL, Place.AGENT, Place.AUTOMATIONS, Place.AUTOMATION, Place.WORKFLOW)

fun Page.isShown(access: Access) = place in SHOWN && place.opensFor(access)

/** Shows Settings until a server is set, then the chat or another place of the dock. */
@Composable
fun App(vm: AppViewModel = viewModel()) = AppTheme(vm.session.branding.accentLight, vm.session.branding.accentDark) {
    CompositionLocalProvider(LocalDevMode provides vm.session.devMode, LocalAccess provides vm.session.access) {
        val connected = vm.session.connected
        var trail by rememberSaveable(stateSaver = Saver<Trail, String>({ it.write() }, Trail::read)) { mutableStateOf(Trail()) }
        val pages = rememberSaveableStateHolder()
        val walk = { next: Trail ->
            (trail.pages - next.pages.toSet()).forEach { pages.removeState(it.write()) } // a page that was left starts afresh next time
            trail = next
            if (next.here.place == Place.CHAT) vm.refresh()
        }
        val back = { walk(trail.back() ?: Trail()) }
        BackHandler(enabled = trail.back() != null, back)
        LaunchedEffect(vm.goTo) { vm.goTo?.let { if (connected) walk(trail.to(it)); vm.goTo = null } }
        // Another server, key or proxy: every screen reads afresh, nothing of the last one is shown.
        key(vm.session.config.baseUrl, vm.session.config.apiKey, vm.session.config.headers) {
            if (connected) Screen(vm, trail.allowed(vm.session.access), pages, { walk(trail.to(it)) }, back) else SettingsScreen(vm, null) {}
        }
    }
}

/** The page at the end of [trail]; [back] leads to the one before it. The [pages] on the way stay as they were, for coming back to. */
@Composable
private fun Screen(vm: AppViewModel, trail: Trail, pages: SaveableStateHolder, go: (Page) -> Unit, back: () -> Unit) {
    val config = vm.session.config
    val here = trail.here
    val dock: @Composable () -> Unit = { Dock(if (here.place == Place.INBOX) Place.MORE else here.place, vm.inbox.mail.count, go) }
    val overChat = here.place == Place.FILE && trail.back()?.here?.place == Place.CHAT
    if (here.place == Place.CHAT || overChat) return Box {
        // The chat stays under a file opened from it, so it is where it was when the file is closed.
        Box(if (overChat) Modifier.clearAndSetSemantics {} else Modifier) { ChatScreen(vm, go) }
        if (overChat) key(here) { FileScreen(config, here.name, onAsk = { vm.askAbout(it, newChat = false) }, onBack = back) }
    }
    pages.SaveableStateProvider(here.write()) {
        when (here.place) {
            Place.LIBRARY -> LibraryScreen(dock, go)
            Place.MORE -> MoreScreen(vm.inbox.mail, dock, go)
            Place.INBOX -> InboxScreen(vm, dock, go, back)
            Place.PROJECTS -> ProjectsScreen(vm, go, back)
            Place.PROJECT -> ProjectScreen(vm, here.name, go, back)
            Place.SHARED_PROJECT -> SharedProjectScreen(vm, here.name, back)
            Place.SEARCH -> SearchScreen(vm, here.name, back, onOpen = { vm.open(it.chat, it.seq); go(Trail.HOME) })
            Place.FILES -> FilesScreen(config, vm.fileUploads, onAsk = { vm.askAbout(it, newChat = true) }, onBack = back)
            Place.FILE -> FileScreen(config, here.name, onAsk = { vm.askAbout(it, newChat = true) }, onBack = back)
            Place.KNOWLEDGE -> KnowledgeScreen(config, vm.uploads, back)
            Place.SKILLS -> SkillsScreen(vm, back)
            Place.MODELS -> ModelsScreen(config, back)
            Place.SETTINGS -> SettingsScreen(vm, back, go)
            Place.SERVER_SETTINGS -> ServerSettingsScreen(config, back)
            Place.CONNECTORS -> ConnectorsScreen(config, back)
            Place.API_KEYS -> ApiKeysScreen(config, back)
            Place.LICENSES -> LicensesScreen(back)
            else -> AgentsScreen(vm, dock, onChat = { vm.conversation.newChat(it); go(Trail.HOME) })
        }
    }
}
