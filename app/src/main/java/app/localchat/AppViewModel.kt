package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.browser.BrowserChats
import app.localchat.browser.BrowserLink
import java.time.Instant

/**
 * Everything the screens show, in four parts that each do one job: the [session] (server and this
 * phone's choices), the [chatList], the open [conversation] and the [browser] chats. This class only
 * does what spans parts. The phone keeps just the server address, key, model and its own choices;
 * chats live on the server.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val session = Session(Settings(app))
    val feedback = Feedback(viewModelScope) { session.devMode }
    val chatList: ChatList = ChatList(session, viewModelScope) { conversation.current?.id }
    val conversation: Conversation = Conversation(session, chatList, feedback, viewModelScope)
    val browser = BrowserChats(
        session, feedback, viewModelScope, BrowserLink(app),
        onLine = { chat, line -> if (chat == conversation.current?.id) conversation.append(line) },
        onTurnEnd = { chat -> if (chat == conversation.current?.id) conversation.working(false) else chatList.finishedElsewhere(chat) },
    )

    /** The message being written. */
    val draft = Draft()

    init {
        outbox(app.cacheDir).listFiles()?.forEach { it.delete() } // left over from a send the app didn't see finish
        refresh()
    }

    /** Reads what the user may do, the models and the chats from the server again. */
    fun refresh() {
        if (session.connected) feedback.attempt { session.load(); chatList.load() }
    }

    fun connect(baseUrl: String, apiKey: String, headers: String) {
        session.connect(baseUrl, apiKey, headers)
        refresh()
    }

    /** Set when something outside the chat screen (a talk, a shortcut) asked for it; the app then shows the chat screen. */
    var showChat by mutableStateOf(false)

    /** Shows chat [id] on the chat screen, read fresh from the server. */
    fun openChat(id: String) {
        open(chatList.chats.firstOrNull { it.id == id } ?: Chat(id, title = "", model = ""))
        showChat = true
    }

    /** Shows an empty chat on the chat screen. */
    fun startChat() {
        conversation.newChat()
        showChat = true
    }

    fun open(chat: Chat) {
        chatList.seen(chat.id)
        conversation.open(chat, browser.unsaved(chat.id), browser.working(chat.id))
    }

    /** True while [chat]'s model is answering: on the server, in this phone's browser, or in the open chat. */
    fun working(chat: Chat) = chat.running || browser.working(chat.id) || (chat.id == conversation.current?.id && conversation.busy)

    /** Sends the draft. A browser chat runs on this phone with words only, so it never takes files. */
    fun send() {
        feedback.notice = null
        val (text, files) = draft.take()
        val chat = conversation.current
        if (chat != null && browser.isOpen(chat.id)) {
            conversation.working(true)
            browser.send(chat, text)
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
    fun startBrowser() = feedback.attempt {
        feedback.notice = null
        val problems = browser.start(conversation.ensureChat(), conversation.lines)
        if (problems.isNotEmpty()) {
            feedback.notice = listOfNotNull("Ad blocking is partly off in this browser: some blockers couldn't load.", problems.joinToString("\n").takeIf { session.devMode }).joinToString("\n")
        }
    }

    /** Closes the open chat's browser and saves what was said meanwhile to the server's copy of the chat. */
    fun closeBrowser() {
        val chat = conversation.current ?: return
        val unsaved = browser.close(chat.id)
        if (unsaved.isNotEmpty()) feedback.attempt {
            val saved = Chats.saveLines(session.config, chat, unsaved, Instant.now().toString())
            chatList.load()
            if (chat.id == conversation.current?.id) open(saved)
        }
    }

    override fun onCleared() = browser.closeAll()
}
