package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.agents.Agents
import app.localchat.automations.Saved
import app.localchat.browser.BrowserChats
import app.localchat.browser.BrowserLink
import app.localchat.browser.saveClosed
import app.localchat.chat.Aim
import app.localchat.chat.Chat
import app.localchat.chat.ChatList
import app.localchat.chat.Chats
import app.localchat.chat.CommandBook
import app.localchat.chat.Commands
import app.localchat.chat.Conversation
import app.localchat.chat.Dictation
import app.localchat.chat.Draft
import app.localchat.chat.Order
import app.localchat.chat.PendingFile
import app.localchat.chat.ReadAloud
import app.localchat.chat.Setup
import app.localchat.chat.SetupList
import app.localchat.chat.Switch
import app.localchat.chat.SwitchKind
import app.localchat.chat.Switches
import app.localchat.chat.Toolbox
import app.localchat.chat.finish
import app.localchat.chat.outbox
import app.localchat.chat.pending
import app.localchat.core.Errors
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Route
import app.localchat.core.ServerConfig
import app.localchat.core.Trail
import app.localchat.files.Files
import app.localchat.files.Uploads
import app.localchat.inbox.Alerts
import app.localchat.inbox.Inbox
import app.localchat.inbox.NewsService
import app.localchat.projects.Project
import app.localchat.projects.ProjectList
import app.localchat.projects.Projects
import app.localchat.projects.ToolLists
import app.localchat.settings.Settings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Everything the screens show, in parts that each do one job: the [session] (server and this
 * phone's choices), the [chatList], the [projects], the [setups] new chats start from, the open [conversation] and the [browser] chats. This class only
 * does what spans parts. The phone keeps just the server address, key, model and its own choices;
 * chats live on the server.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val session = Session(Settings(app))
    val feedback = Feedback(viewModelScope) { session.devMode }
    /** The message being written. */
    val draft = Draft()

    val chatList: ChatList = ChatList(session, viewModelScope) { conversation.current?.id }
    val projects = ProjectList(session, viewModelScope, feedback)
    val setups = SetupList(session)
    /** Files on their way into Knowledge. */
    val uploads = Uploads(session, viewModelScope)

    /** Files on their way into the person's folders on the server. */
    val fileUploads = Uploads(session, viewModelScope)
    val browser: BrowserChats = BrowserChats(
        session, feedback, viewModelScope, BrowserLink(app),
        onLine = { chat, line -> if (chat == conversation.current?.id) conversation.append(line) },
        onAsk = { chat -> if (chat != conversation.current?.id) chatList.finishedElsewhere(chat) },
        onTurnEnd = ::browserTurnEnded,
    )
    val conversation = Conversation(session, chatList, feedback, viewModelScope, local = browser::unsaved, localWork = browser::working, usual = { setups.default })

    /** Writes what the person says into the message box. */
    val dictation = Dictation(app, session, feedback, viewModelScope, draft::dictate)

    /** Reads answers aloud. */
    val readAloud = ReadAloud(app, session, feedback, viewModelScope)

    /** What "/" commands can name in the open chat. */
    val commands = CommandBook(session) { conversation.toolsOf }

    /** The phone's notifications, and the server's inbox they are about. */
    val alerts = Alerts.of(app)
    val inbox = Inbox(session, viewModelScope, feedback, alerts::seen)

    /** Whether the app is on screen; browser chats are saved to the server when it leaves. */
    private var visible = false

    init {
        Route.watch(app)
        outbox(app.cacheDir).listFiles()?.forEach { it.delete() } // left over from a send the app didn't see finish
        Files.borrowed(app.cacheDir).deleteRecursively()
        refresh()
        if (session.connected) session.lastChat?.let(conversation::reopen)
    }

    /** Reads what the user may do, the models, the chats and the projects from the server again. */
    fun refresh() {
        if (!session.connected) return
        readChats()
        feedback.report { projects.load() }
        feedback.report {
            coroutineScope {
                launch { session.load() }
                launch { setups.load() }
            }
            conversation.useUsual() // which needs to know the models too
        }
    }

    /** Reads the side panel's chats again. */
    fun readChats() = feedback.report { chatList.load() }

    /**
     * Uses another server ([next]), or the same one with another key or headers, which may be another person's.
     * Nothing of the last one is left: its open chat, browsers (saved there first), uploads and lists go.
     */
    fun connect(next: ServerConfig, edited: Boolean = false) {
        val before = session.http
        session.connect(next, edited)
        if (session.config.place != before.config.place) {
            val closed = browser.closeAll()
            conversation.newChat()
            chatList.reset()
            projects.reset()
            setups.reset()
            inbox.reset()
            uploads.reset()
            fileUploads.reset()
            alerts.clear()
            if (closed.isNotEmpty()) feedback.report { saveClosed(before, closed) }
        }
        inbox.follow()
        NewsService.restart(getApplication())
        refresh()
    }

    /** The automation made last, whose secret the server gives only then; kept in memory alone, for its page. */
    var made: Saved? = null

    /** The page that something outside the app's screens (a shortcut, a notification) asked for; the app then shows it. */
    var goTo by mutableStateOf<Page?>(null)

    /** Writes the start of a question about the file at [path], for the open chat or a new one. */
    fun askAbout(path: String, newChat: Boolean) {
        if (newChat) startChat() else goTo = Trail.HOME
        draft.dictate("About my file “$path”:")
    }

    /** Starts a chat with [file] attached (a path in the person's files, or an address on this phone) and [words] in the box. */
    fun bring(file: String, words: String = "") = feedback.attempt {
        val app = getApplication<Application>()
        val attached = if (!file.startsWith("/")) app.contentResolver.pending(file.toUri()) else {
            val copy = Files.borrow(session.http, file, app.cacheDir)
            PendingFile(copy.toUri(), copy.name, Files.mime(copy.name), copy.length(), temporary = copy)
        }
        startChat()
        draft.add(attached)
        draft.write(words)
    }

    /** Starts a chat that asks for an automation, which the model then proposes; the person finishes the words. */
    fun askForAutomation() {
        startChat()
        draft.write("Set up an automation for me: ")
    }

    /** Starts a chat with the skill [name] called; the person adds what it is for. */
    fun useSkill(name: String) {
        startChat()
        draft.write("/skill $name ")
    }

    /** Starts a chat that reads from [project], which someone else shares. */
    fun chatReading(project: Project) = feedback.attempt {
        val chat = Chats.create(session.http)
        Projects.pull(session.http, chat.id, listOf(project.id))
        chatList.load()
        open(Chats.get(session.http, chat.id))
        goTo = Trail.HOME
    }

    /** Shows an empty chat on the chat screen. */
    fun startChat() {
        conversation.newChat()
        goTo = Trail.HOME
    }

    /** Starts a chat with the agent [id], which an icon on the home screen leads to. */
    fun startWith(id: String) {
        goTo = Trail.HOME
        feedback.attempt { conversation.newChat(Agents.get(session.http, id)) }
    }

    /** A notification was tapped: shows [chat], or the inbox when it was about none. */
    fun openNews(chat: String?) {
        if (chat == null) goTo = Page(Place.INBOX) else openChat(chat)
    }

    /** Opens the chat [id], which may not be in the side panel's list, on the chat screen. */
    fun openChat(id: String) {
        goTo = Trail.HOME
        feedback.attempt { open(Chats.get(session.http, id)) }
    }

    /** Opens [chat], at the line [at] when one was searched for. */
    fun open(chat: Chat, at: Long = 0) {
        chatList.seen(chat.id)
        conversation.open(chat, at)
    }

    /** True while [chat]'s model is answering: on the server, in this phone's browser, or in the open chat. */
    fun working(chat: Chat) = chat.running || browser.working(chat.id) || (chat.id == conversation.current?.id && conversation.busy)

    /** Sends the draft, or does what its "/" command asks. A browser chat runs on this phone with words only, so it takes no files and no commands. */
    fun send() {
        val chat = conversation.current
        when {
            chat != null && browser.isOpen(chat.id) -> {
                feedback.notice = null
                browser.send(chat.id, draft.take().first)
            }
            ordering || !conversation.accepts -> Unit
            Commands.looksLike(draft.text) -> order(draft.text.trim())
            else -> post()
        }
    }

    /** A "/" line is being read, which may take a look at the server: a second tap on Send waits for it. */
    private var ordering = false

    private fun order(line: String) {
        ordering = true
        conversation.attempt {
            commands.load()
            run(Commands.read(line, commands.names), line)
        }.invokeOnCompletion { ordering = false }
    }

    /** Does what [line] asks. The line leaves the box, and comes back when the server refuses. */
    private fun run(order: Order?, line: String) {
        val lost = { draft.giveBack(line, emptyList()) }
        when (order) {
            null -> return post()
            is Order.Send -> return post(order)
            is Order.Write -> return draft.write(order.text)
            is Order.Wrong -> error(order.text)
            is Order.SetGoal -> conversation.setGoal(order.text, lost)
            is Order.Repeat -> conversation.startLoop(order.interval, order.prompt, lost)
            Order.ResumeGoal -> conversation.resumeGoal()
            Order.ClearGoal -> conversation.clearGoal()
            Order.StopLoops -> conversation.endLoops()
            Order.Compact -> conversation.compact()
            Order.Clear -> conversation.clear()
        }
        draft.write("")
    }

    /** Sends the draft as a message, or as [order] says; when the server doesn't get it, it is back in the box. */
    private fun post(order: Order.Send? = null) {
        val resolver = getApplication<Application>().contentResolver
        val typed = draft.text
        order?.let { draft.write(it.text) }
        val (text, files) = draft.take()
        conversation.send(text, files.map { it.upload(resolver) }, order?.aim ?: Aim()) { delivered ->
            if (delivered) files.forEach(PendingFile::discard) else draft.giveBack(if (order == null) text else typed, files)
        }
    }

    /** The switches of the open chat, for its tools sheet. What its project attaches stays on while nobody else can write the project. */
    fun toolbox(): Toolbox {
        val project = projects.named(conversation.current?.projectId.orEmpty()) ?: conversation.project
        return Toolbox(
            session.http, conversation.toolsOf, project?.takeUnless(Project::attachedBlocked)?.attached ?: ToolLists(), viewModelScope,
            describe = { Errors.describe(it, session.devMode) }, onChoose = { if (conversation.current == null) conversation.switches = it },
        )
    }

    /** Saves the open chat's model and [rows] of switches as a setup called [name]; a new chat goes on from it. */
    fun saveSetup(name: String, rows: List<Switch>) = feedback.attempt {
        val open = conversation.current
        val switches = if (open == null) conversation.switches else SwitchKind.entries.fold(Switches()) { all, kind -> all.with(kind, rows) }
        val effort = if (open == null) conversation.setup?.effort.orEmpty() else Chats.settings(session.http, open.id).reasoningEffort
        val saved = setups.add(Setup("", name, open?.model ?: session.config.model, effort, switches))
        if (conversation.current == null) conversation.use(saved)
        feedback.notice = "Saved. “${saved.name}” is offered when you start a new chat."
    }

    /** Makes sure the open chat is on the server, to talk in, then does [then] with its id. */
    fun live(then: (String) -> Unit) {
        conversation.attempt { then(conversation.ensureChat().id) }
    }

    /** Whether the open chat can take files: everywhere but in a browser chat. */
    val canAttach get() = conversation.current?.id?.let { !browser.isOpen(it) } ?: true

    fun stop() {
        val chat = conversation.current ?: return
        if (!browser.stop(chat.id)) conversation.stop()
    }

    fun rename(chat: Chat, title: String) = feedback.attempt { chatList.rename(chat, title) }

    fun delete(chat: Chat) = feedback.attempt {
        browser.close(chat.id)
        chatList.delete(chat)
        if (chat.id == conversation.current?.id) conversation.newChat()
    }

    /** Copies a whole chat into a new one, and opens it. */
    fun duplicate(chat: Chat) = feedback.attempt { open(chatList.duplicate(chat)) }

    /**
     * Lets the open chat use the browser, as the person allowed. A new chat is created on the server
     * first, so the conversation has somewhere to be saved. Ad blockers that failed are mentioned,
     * with the reason in developer mode.
     */
    fun startBrowser() = conversation.attempt {
        val problems = browser.start(conversation.ensureChat(), conversation.lines)
        if (problems.isNotEmpty()) {
            feedback.notice = listOfNotNull("Ad blocking is partly off in this browser: some blockers couldn't load.", problems.joinToString("\n").takeIf { session.devMode }).joinToString("\n")
        }
    }

    /** Saves what the open chat's browser said to the server, then closes it. If saving fails, it stays open. */
    fun closeBrowser() {
        val chat = conversation.current ?: return
        feedback.attempt {
            val now = saveBrowser(chat.id)?.id ?: chat.id
            browser.close(now)
        }
    }

    /** The app is on screen again. */
    fun shown() {
        visible = true
        alerts.back()
        inbox.follow()
        chatList.follow()
    }

    /**
     * The app left the screen: every browser chat is saved and every waiting project delete is sent,
     * so nothing is lost if Android closes the app.
     */
    fun hidden() {
        visible = false
        inbox.rest()
        chatList.rest()
        alerts.left(chatList.chats.filter(::working).map(Chat::id).toSet() + setOfNotNull(conversation.current?.id?.takeIf { conversation.busy }) - browser.open)
        dictation.finish()
        projects.flush()
        browser.open.forEach { chat -> feedback.report { saveBrowser(chat) } }
    }

    /** A browser turn ended: the side panel marks it when the chat isn't open, and with the app out of sight it is saved at once. */
    private fun browserTurnEnded(chat: String) {
        if (chat != conversation.current?.id) chatList.finishedElsewhere(chat)
        if (!visible) feedback.report { saveBrowser(chat) }
    }

    /**
     * Saves [chat]'s browser lines; it goes on under its new id everywhere (screen, side panel). When
     * the old chat was kept beside the new one, the person is told where to find what was said.
     */
    private suspend fun saveBrowser(chat: String): Chat? = browser.save(chat)?.also { saved ->
        conversation.replaced(chat, saved)
        chatList.replaced(chat, saved.id)
        chatList.load()
        if (chatList.chats.any { it.id == chat }) feedback.notice = "What was said while browsing is its own chat now, “${saved.title}”. The one you started from is unchanged."
    }

    override fun onCleared() {
        browser.closeAll()
    }
}
