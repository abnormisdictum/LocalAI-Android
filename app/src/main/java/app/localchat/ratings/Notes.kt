package app.localchat.ratings

import app.localchat.agents.Agents
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.files.Listing
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** The file at [path] that LocalAI puts before the model in every chat, or only in those of one agent, by its name. */
data class Notebook(val path: String, val agent: String = "")

/** Something the model was told to remember about how to answer. */
data class Note(val book: Notebook, val text: String)

/**
 * What the model remembers from ratings: lines of LocalAI's own memory, "- topic: what to know". The
 * app adds and removes only lines about [TOPIC]; the rest is the person's and the model's.
 */
object Notes {
    private const val TOPIC = "- replies: "
    private const val AGENTS = "/Memory/agents"
    private val EVERY_CHAT = Notebook("/Memory/index.md")

    /** LocalAI reads this much of a memory file, and leaves out the rest without a word. */
    private const val MOST_LINES = 40
    private const val MOST_BYTES = 2 shl 10

    /** The longest note, so a few of them fit. */
    const val LONGEST = 200

    /** What [chat] reads and may be told to remember in; null when its memory is off, or isn't LocalAI's own. */
    suspend fun of(http: Http, chat: Chat): Notebook? {
        val on = http.get(Chats.path(chat.id, "/tools")).optJSONObject("memory")?.optBoolean("on") == true
        if (!on || http.get("/api/chats/memory").text("provider") != "builtin") return null
        if (chat.agentId.isEmpty()) return EVERY_CHAT
        val agent = Agents.get(http, chat.agentId)
        return when (agent.memory) {
            "mine", "mine_and_own" -> EVERY_CHAT
            "own" -> Notebook(ofAgent(agent.id), agent.name)
            else -> null
        }
    }

    suspend fun add(http: Http, note: Note) = Files.change(http, note.book.path) { text ->
        val line = line(note)
        if (line in text.lines()) text else (text.trimEnd() + "\n" + line + "\n").trimStart().also {
            check(it.lines().count(String::isNotBlank) <= MOST_LINES && it.encodeToByteArray().size <= MOST_BYTES) {
                tr("The model's memory is full. Forget something on the Ratings page first, or tidy your memory on LocalAI's web page.")
            }
        }
    }

    suspend fun forget(http: Http, note: Note) = Files.change(http, note.book.path) { text -> text.lines().filterNot { it == line(note) }.joinToString("\n") }

    /** Every note, the ones for all chats first. */
    suspend fun all(http: Http): List<Note> = coroutineScope {
        val names = async { optional(emptyList()) { Agents.list(http) }.associate { it.id to it.name } }
        val books = (Files.find(http, AGENTS) ?: Listing()).entries.filter { it.folder }.map { Notebook(ofAgent(it.name), names.await()[it.name] ?: tr("a deleted agent")) }
        (listOf(EVERY_CHAT) + books).map { book -> async { Files.read(http, book.path).orEmpty().lines().filter { it.startsWith(TOPIC) }.map { Note(book, it.removePrefix(TOPIC)) } } }.awaitAll().flatten()
    }

    private fun ofAgent(id: String) = "$AGENTS/$id/index.md"

    /** A note is one line, whatever was typed. */
    private fun line(note: Note) = TOPIC + note.text.trim().replace(Regex("\\s+"), " ")
}
