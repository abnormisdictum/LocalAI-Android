package app.localchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.viewmodel.compose.viewModel
import app.localchat.AppViewModel
import app.localchat.agents.AgentPage
import app.localchat.agents.AgentsScreen
import app.localchat.automations.AutomationPage
import app.localchat.automations.RunPage
import app.localchat.chat.ChatScreen
import app.localchat.chat.DictateButton
import app.localchat.chat.LiveScreen
import app.localchat.chat.PanelBeside
import app.localchat.chat.PanelOver
import app.localchat.chat.SearchScreen
import app.localchat.connections.AddonScreen
import app.localchat.connections.AddonsScreen
import app.localchat.connections.ConnectionScreen
import app.localchat.connections.ConnectionsScreen
import app.localchat.connections.SendersScreen
import app.localchat.core.Access
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Trail
import app.localchat.core.access
import app.localchat.core.branding
import app.localchat.core.start
import app.localchat.core.tr
import app.localchat.create.CreateScreen
import app.localchat.create.FindScreen
import app.localchat.create.MadeScreen
import app.localchat.create.MakeScreen
import app.localchat.create.VoicesScreen
import app.localchat.create.WhoScreen
import app.localchat.files.FileScreen
import app.localchat.files.Files
import app.localchat.files.FilesScreen
import app.localchat.inbox.InboxScreen
import app.localchat.inbox.mail
import app.localchat.knowledge.CollectionScreen
import app.localchat.knowledge.KnowledgeScreen
import app.localchat.phone.PhoneToolsScreen
import app.localchat.projects.ProjectScreen
import app.localchat.projects.ProjectsScreen
import app.localchat.projects.SharedProjectScreen
import app.localchat.ratings.RatingsScreen
import app.localchat.routing.PrivacyScreen
import app.localchat.routing.RouterScreen
import app.localchat.server.AddByLinkScreen
import app.localchat.server.AddModelScreen
import app.localchat.server.ClusterScreen
import app.localchat.server.FarServersScreen
import app.localchat.server.InviteScreen
import app.localchat.server.ModelScreen
import app.localchat.server.ModelsScreen
import app.localchat.server.NodeLogScreen
import app.localchat.server.OverviewScreen
import app.localchat.server.PeopleScreen
import app.localchat.server.PersonScreen
import app.localchat.server.RequestScreen
import app.localchat.server.ServerSettingsScreen
import app.localchat.server.UpdatesScreen
import app.localchat.server.UsageScreen
import app.localchat.settings.ApiKeysScreen
import app.localchat.settings.AppearanceScreen
import app.localchat.settings.BrowserScreen
import app.localchat.settings.LicensesScreen
import app.localchat.settings.PhoneScreen
import app.localchat.settings.ServerScreen
import app.localchat.settings.ServersScreen
import app.localchat.settings.SettingsScreen
import app.localchat.settings.WelcomeScreen
import app.localchat.skills.SkillPage
import app.localchat.skills.SkillsScreen
import app.localchat.training.ShrinkScreen
import app.localchat.training.TrainScreen
import app.localchat.training.TrainingScreen
import kotlinx.coroutines.launch

/** Whether developer mode is on: screens show technical settings and details only then. */
val LocalDevMode = compositionLocalOf { false }

/** What the signed-in user may do on the server; screens show only that. */
val LocalAccess = compositionLocalOf { Access.FULL }

/** After these the models or what the person may do can be other ones. */
private val CHANGE_MODELS = setOf(Place.MODELS, Place.MODEL, Place.ADD_MODEL, Place.FAR_SERVERS, Place.SERVER_SETTINGS)

fun Page.isShown(access: Access) = place.opensFor(access)

/** Shows Settings until a server is set, then the chat or another page. */
@Composable
fun App(vm: AppViewModel = viewModel()) = AppTheme(vm.session.branding.accentLight, vm.session.branding.accentDark) {
    CompositionLocalProvider(LocalDevMode provides vm.session.devMode, LocalAccess provides vm.session.access) {
        val connected = vm.session.connected
        var trail by rememberSaveable(stateSaver = Saver<Trail, String>({ it.write() }, Trail::read)) { mutableStateOf(Trail()) }
        val pages = rememberSaveableStateHolder()
        val walk = { next: Trail ->
            val left = trail.pages - next.pages.toSet()
            left.forEach { pages.removeState(it.write()) } // a page that was left starts afresh next time
            if (left.any { it.place in CHANGE_MODELS }) vm.refresh() else if (left.isNotEmpty() && next.here.place == Place.CHAT) vm.readChats()
            trail = next
        }
        val back = { walk(trail.back() ?: Trail()) }
        BackHandler(enabled = trail.back() != null, back)
        LaunchedEffect(vm.goTo) { vm.goTo?.let { if (connected) walk(trail.to(it)); vm.goTo = null } }
        // Another server, key or proxy: every screen reads afresh, nothing of the last one is shown.
        key(vm.session.config.baseUrl, vm.session.config.apiKey, vm.session.config.headers) {
            if (connected) Places(vm, trail.allowed(vm.session.access), pages, { walk(trail.to(it)) }, back) else WelcomeScreen(vm)
        }
    }
}

/**
 * The page at the end of [trail], with the side panel: always beside it in a wide window, otherwise
 * drawn in over it from a main page. Talking has the whole window.
 */
@Composable
private fun Places(vm: AppViewModel, trail: Trail, pages: SaveableStateHolder, go: (Page) -> Unit, back: () -> Unit) = Row {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { drawer.close() } }
    val beside = hasPanel && trail.here.place != Place.LIVE
    LaunchedEffect(beside) { if (beside) drawer.snapTo(DrawerValue.Closed) }
    if (beside) {
        PanelBeside(vm, trail.main, go)
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = !beside && (trail.isMain || drawer.isOpen),
        drawerContent = { if (!beside) PanelOver(vm, trail.main, visible = drawer.targetValue == DrawerValue.Open, go, close) },
        modifier = Modifier.weight(1f).consumeWindowInsets(if (beside) WindowInsets.safeDrawing.only(WindowInsetsSides.Start) else WindowInsets()),
    ) {
        CompositionLocalProvider(LocalMenu provides if (beside) null else Menu(vm.inbox.mail.count) { scope.launch { drawer.open() } }) { Screens(vm, trail, pages, go, back) }
    }
    if (drawer.isOpen) BackHandler(onBack = close) // comes last while it is open, so it goes before the page's own
}

/**
 * The page at the end of [trail], moving in as it opens: a page further on slides over the one before,
 * Back slides it away again, and the main places fade into each other.
 */
@Composable
private fun Screens(vm: AppViewModel, trail: Trail, pages: SaveableStateHolder, go: (Page) -> Unit, back: () -> Unit) = AnimatedContent(
    trail,
    transitionSpec = {
        val from = initialState.pages.size
        val to = targetState.pages.size
        val aside = { width: Int -> width / 8 }
        when {
            initialState.isMain && targetState.isMain -> ContentTransform(fadeIn(), ExitTransition.KeepUntilTransitionsFinished, to.toFloat(), null)
            to >= from -> ContentTransform(fadeIn() + slideInHorizontally(initialOffsetX = aside), ExitTransition.KeepUntilTransitionsFinished, to.toFloat(), null)
            else -> ContentTransform(EnterTransition.None, fadeOut() + slideOutHorizontally(targetOffsetX = aside), to.toFloat(), null)
        }
    },
    contentKey = { if (it.here.place == Place.CHAT || it.overChat) "" else it.here.write() },
    label = "page",
) { Screen(vm, it, pages, go, back) }

/** Whether the page is one the side panel leads to, rather than one further on. */
private val Trail.isMain get() = here.place in Trail.MAIN || here.place == Place.AUTOMATIONS

/** The main place this page belongs to. */
private val Trail.main get() = if (here.place == Place.AUTOMATIONS) Place.AGENTS else if (here.place == Place.INBOX) Place.MORE else pages.last { it.place in Trail.MAIN }.place

/** Whether a file stands over the chat it was opened from. */
private val Trail.overChat get() = here.place == Place.FILE && back()?.here?.place == Place.CHAT

/** The page at the end of [trail]; [back] leads to the one before it. The [pages] on the way stay as they were, for coming back to. */
@Composable
private fun Screen(vm: AppViewModel, trail: Trail, pages: SaveableStateHolder, go: (Page) -> Unit, back: () -> Unit) {
    val http = vm.session.http
    val here = trail.here
    if (here.place == Place.CHAT || trail.overChat) return Box {
        // The chat stays under a file opened from it, so it is where it was when the file is closed.
        Box(if (trail.overChat) Modifier.clearAndSetSemantics {} else Modifier) { ChatScreen(vm, go) }
        if (trail.overChat) key(here) { FileScreen(http, here.name, onAsk = { vm.askAbout(it, newChat = false) }, onBack = back) }
    }
    pages.SaveableStateProvider(here.write()) {
        when (here.place) {
            Place.LIVE -> LiveScreen(vm, here.name, back)
            Place.CREATE -> CreateScreen(http, dictate = { DictateButton(vm.session, vm.feedback, it) }, go)
            Place.MAKE -> MakeScreen(http, here, go, back)
            Place.MADE -> MadeScreen(vm, here, go, back)
            Place.FIND -> FindScreen(vm, here, back)
            Place.WHO -> WhoScreen(vm, here, back)
            Place.VOICES -> VoicesScreen(http, back)
            Place.LIBRARY -> LibraryScreen(go)
            Place.MORE -> MoreScreen(http, vm.inbox.mail, go)
            Place.INBOX -> InboxScreen(vm, go, back)
            Place.PROJECTS -> ProjectsScreen(vm, go, back)
            Place.PROJECT -> ProjectScreen(vm, here.name, go, back)
            Place.SHARED_PROJECT -> SharedProjectScreen(vm, here.name, back)
            Place.SEARCH -> SearchScreen(vm, here, go, back, onOpen = { vm.open(it.chat, it.seq); go(Trail.HOME) })
            Place.FILES -> FilesScreen(http, vm.fileUploads, onAsk = { vm.askAbout(it, newChat = true) }, onBack = back, start = here.name.ifEmpty { Files.HOME }, title = here.names.getOrElse(1) { tr("Files") })
            Place.FILE -> FileScreen(http, here.name, onAsk = { vm.askAbout(it, newChat = true) }, onBack = back)
            Place.KNOWLEDGE -> KnowledgeScreen(http, go, back)
            Place.COLLECTION -> CollectionScreen(http, here, vm.uploads, back)
            Place.RATINGS -> RatingsScreen(vm, back)
            Place.SKILLS -> SkillsScreen(http, go, back)
            Place.SKILL -> SkillPage(vm, here, back)
            Place.AGENT -> AgentPage(http, here, back)
            Place.AUTOMATION, Place.WORKFLOW -> AutomationPage(vm, here, go, back)
            Place.RUN -> RunPage(vm, here, back)
            Place.OVERVIEW -> OverviewScreen(http, vm::askServer, go, back)
            Place.UPDATES -> UpdatesScreen(http, go, back)
            Place.CLUSTER -> ClusterScreen(http, go, back)
            Place.NODE_LOG -> NodeLogScreen(http, here.name, here.names.getOrElse(1) { "" }, back)
            Place.MODELS -> ModelsScreen(http, go, back)
            Place.MODEL -> ModelScreen(http, here.name, back)
            Place.ADD_MODEL -> AddModelScreen(http, go, back)
            Place.ADD_BY_LINK -> AddByLinkScreen(http, here.name, onAdded = { go(Page(Place.ADD_MODEL)) }, onBack = back)
            Place.FAR_SERVERS -> FarServersScreen(http, back)
            Place.PEOPLE -> PeopleScreen(http, go, back)
            Place.PERSON -> PersonScreen(http, here.name, back)
            Place.INVITE -> InviteScreen(http, back)
            Place.USAGE -> UsageScreen(http, go, back)
            Place.REQUEST -> RequestScreen(http, here.name, back)
            Place.PRIVACY -> PrivacyScreen(http, back)
            Place.ROUTER -> RouterScreen(http, back)
            Place.TRAIN -> TrainScreen(http, go, back)
            Place.TRAINING -> TrainingScreen(http, here.name, back)
            Place.SHRINK -> ShrinkScreen(http, back)
            Place.SETTINGS -> SettingsScreen(vm, back, go)
            Place.SERVERS -> ServersScreen(vm, go, back)
            Place.SERVER -> ServerScreen(vm, here, back)
            Place.APPEARANCE -> AppearanceScreen(vm.session.branding, back)
            Place.PHONE -> PhoneScreen(back)
            Place.BROWSER -> BrowserScreen(vm.session, back)
            Place.PHONE_TOOLS -> PhoneToolsScreen(back)
            Place.SERVER_SETTINGS -> ServerSettingsScreen(http, back)
            Place.CONNECTIONS -> ConnectionsScreen(http, go, back)
            Place.CONNECTION -> ConnectionScreen(http, here, go, back)
            Place.SENDERS -> SendersScreen(http, here.name, back)
            Place.ADDONS -> AddonsScreen(http, go, back)
            Place.ADDON -> AddonScreen(http, here.name, back)
            Place.API_KEYS -> ApiKeysScreen(http, back)
            Place.LICENSES -> LicensesScreen(back)
            else -> AgentsScreen(vm, automations = here.place == Place.AUTOMATIONS, go)
        }
    }
}
