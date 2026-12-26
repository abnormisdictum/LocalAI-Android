package app.localchat.ratings

import app.localchat.chat.Chat
import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Entry
import app.localchat.files.Files
import app.localchat.files.Listing
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Why a reply was bad: what is kept of it, and the [note] that would have helped ("" when only the person can say it). */
enum class Reason {
    WRONG, LONG, SHORT, ASKED, TONE;

    val title
        get() = when (this) {
            WRONG -> tr("Not correct")
            LONG -> tr("Too long")
            SHORT -> tr("Too short")
            ASKED -> tr("Not what I asked")
            TONE -> tr("Wrong tone")
        }

    val note
        get() = when (this) {
            WRONG -> tr("If you aren't sure, say so.")
            LONG -> tr("Keep answers short.")
            SHORT -> tr("Give fuller answers.")
            ASKED -> tr("Answer exactly what I ask.")
            TONE -> ""
        }
}

/** Something said in a chat, by the "user" or the "assistant". */
data class Said(val role: String, val text: String)

/**
 * What the person thinks of one [answer] of a [model]: [good] or not, and if they said so, why ([reason], [words]).
 * It keeps a copy of the answer and of what was [said] before it, so it still tells everything once the
 * reply was written again.
 */
data class Rating(
    val good: Boolean, val said: List<Said>, val answer: String, val model: String,
    val reason: Reason? = null, val words: String = "", val at: String = Instant.now().toString(),
) {
    /** What the answer was to. */
    val question get() = said.lastOrNull { it.role == "user" }?.text.orEmpty()

    /** Whether both are about the same reply. A reply has no lasting name of its own: the server numbers its lines anew when a chat is changed or saved again. */
    fun sameReply(other: Rating) = answer == other.answer && question == other.question
}

/** The ratings given in the chat [id], called [title] at the time. */
data class RatedChat(val id: String, val title: String, val ratings: List<Rating>)

/** LocalAI has no ratings of its own, so they are files of the person's on the server: one for each chat, in the folder Ratings. */
object Ratings {
    private const val FOLDER = "/Ratings"

    suspend fun of(http: Http, chat: String): List<Rating> = Files.read(http, path(chat))?.let(::ratings).orEmpty()

    /** Changes the ratings of [chat], and gives them as they are then. */
    suspend fun change(http: Http, chat: Chat, change: (List<Rating>) -> List<Rating>): List<Rating> {
        var now = emptyList<Rating>()
        Files.change(http, path(chat.id)) { text ->
            now = change(ratings(text))
            if (text.isEmpty() && now.isEmpty()) text else write(RatedChat(chat.id, chat.title, now))
        }
        return now
    }

    /** The ratings of the [most] chats rated last, and whether there are more. */
    suspend fun latest(http: Http, most: Int): Pair<List<RatedChat>, Boolean> = coroutineScope {
        val files = (Files.find(http, FOLDER) ?: Listing()).entries.filter { it.path.endsWith(ENDING) }.sortedByDescending(Entry::modified)
        files.take(most).map { file ->
            async { Files.read(http, file.path)?.let { chat(file.name.removeSuffix(ENDING), it) } }
        }.awaitAll().filterNotNull() to (files.size > most)
    }

    /** The chat [old] goes on as [next]. */
    suspend fun move(http: Http, old: String, next: String) {
        if (Files.has(http, path(old))) Files.move(http, path(old), path(next))
    }

    /** Removes the ratings of [chat], and with them the words of it they keep. */
    suspend fun forget(http: Http, chat: String) {
        if (Files.has(http, path(chat))) Files.delete(http, path(chat))
    }

    private fun path(chat: String) = Files.inside(FOLDER, chat + ENDING)

    private fun write(chat: RatedChat) = JSONObject().put("title", chat.title).put("ratings", JSONArray(chat.ratings.map(::json))).toString(1)

    /** Named as programs that train models name them. */
    private fun json(rating: Rating) = JSONObject()
        .put("label", rating.good).put("prompt", JSONArray(rating.said.map { JSONObject().put("role", it.role).put("content", it.text) }))
        .put("completion", rating.answer).put("model", rating.model).put("at", rating.at)
        .putOpt("reason", rating.reason?.name?.lowercase()).putOpt("words", rating.words.ifEmpty { null })

    /** The ratings in [text]; null when it is damaged, so one file never hides the others. */
    private fun chat(id: String, text: String) = try {
        RatedChat(id, parse(text).text("title"), ratings(text))
    } catch (_: JSONException) {
        null
    }

    private fun ratings(text: String) = parse(text).objects("ratings").map { json ->
        Rating(
            json.optBoolean("label"), json.objects("prompt").map { Said(it.text("role"), it.text("content")) }, json.text("completion"), json.text("model"),
            Reason.entries.find { it.name.equals(json.text("reason"), ignoreCase = true) }, json.text("words"), json.text("at"),
        )
    }

    /** A file that isn't what the app wrote is an error, so it is never written over. */
    private fun parse(text: String) = if (text.isBlank()) JSONObject() else JSONObject(text)

    private const val ENDING = ".json"
}
