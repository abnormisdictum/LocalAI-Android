package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.browser.BrowserChats
import app.localchat.browser.BrowserLink
import app.localchat.browser.saveClosed

/**
 * Everything the screens show, in parts that each do one job: the [session] (server and this
 * phone's choices), the [chatList], the [projects], the open [conversation] and the [browser] chats. This class only
 * does what spans parts. The phone keeps just the server address, key, model and its own choices;
 * chats live on the server.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val session = Session(Settings(app))
    val feedback = Feedback(viewModelScope) { session.devMode }
    val chatList: ChatList = ChatList(session, viewModelScope) { conversation.current?.id }
    val projects = ProjectList(session, viewModelScope, feedback)
    val browser: BrowserChats = BrowserChats(
        session, feedback, viewModelScope, BrowserLink(app),
        onLine = { chat, line -> if (chat == conversation.current?.id) conversation.append(line) },
        onTurnEnd = ::browserTurnEnded,
    )
    val conversation = Conversation(session, chatList, feedback, viewModelScope, local = browser::unsaved, localWork = browser::working)

    /** The message being written. */
    val draft = Draft()

    /** Whether the app is on screen; browser chats are saved to the server when it leaves. */
    private var visible = false

    init {
        outbox(app.cacheDir).listFiles()?.forEach { it.delete() } // left over from a send the app didn't see finish
        refresh()
        if (session.connected) session.lastChat?.let(conversation::reopen)
    }

    /** Reads what the user may do, the models, the chats and the projects from the server again. */
    fun refresh() {
        if (!session.connected) return
        feedback.report { session.load(); chatList.load() }
        feedback.report { projects.load() }
    }

    /**
     * Uses another server, or the same one with another key or headers. Moving to another server
     * leaves nothing of the last one: its open chat, browsers (saved there first) and list go.
     */
    fun connect(baseUrl: String, apiKey: String, headers: String) {
        val before = session.config
        session.connect(baseUrl, apiKey, headers)
        if (session.config.baseUrl != before.baseUrl) {
            val closed = browser.closeAll()
            conversation.newChat()
            chatList.reset()
            projects.reset()
            if (closed.isNotEmpty()) feedback.report { saveClosed(before, closed) }
        }
        refresh()
    }

    /** Set when something outside the chat screen (the "New chat" shortcut) asked for it; the app then shows the chat screen. */
    var showChat by mutableStateOf(false)

    /** Shows an empty chat on the chat screen. */
    fun startChat() {
        conversation.newChat()
        showChat = true
    }

    fun open(chat: Chat) {
        chatList.seen(chat.id)
        conversation.open(chat)
    }

    /** True while [chat]'s model is answering: on the server, in this phone's browser, or in the open chat. */
    fun working(chat: Chat) = chat.running || browser.working(chat.id) || (chat.id == conversation.current?.id && conversation.busy)

    /** Sends the draft. A browser chat runs on this phone with words only, so it never takes files. */
    fun send() {
        val (text, files) = draft.take()
        val chat = conversation.current
        if (chat != null && browser.isOpen(chat.id)) {
            feedback.notice = null
            browser.send(chat.id, text)
        } else {
            val resolver = getApplication<Application>().contentResolver
            conversation.send(text, files.map { it.upload(resolver) }) { files.forEach(PendingFile::discard) }
        }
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

    /** Saves what the open chat's browser said to the server's copy of the chat, then closes it. If saving fails, it stays open. */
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
    }

    /**
     * The app left the screen: every browser chat is saved and every waiting project delete is sent,
     * so nothing is lost if Android closes the app.
     */
    fun hidden() {
        visible = false
        projects.flush()
        browser.open.forEach { chat -> feedback.report { saveBrowser(chat) } }
    }

    /** A browser turn ended: the side panel marks it when the chat isn't open, and with the app out of sight it is saved at once. */
    private fun browserTurnEnded(chat: String) {
        if (chat != conversation.current?.id) chatList.finishedElsewhere(chat)
        if (!visible) feedback.report { saveBrowser(chat) }
    }

    /** Saves [chat]'s browser lines; the chat goes on under its new id everywhere (screen, side panel). */
    private suspend fun saveBrowser(chat: String): Chat? = browser.save(chat)?.also { saved ->
        conversation.replaced(chat, saved)
        chatList.replaced(chat, saved.id)
        chatList.load()
    }

    override fun onCleared() {
        browser.closeAll()
    }
}
