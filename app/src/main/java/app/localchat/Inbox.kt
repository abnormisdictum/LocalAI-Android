package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException

/**
 * One item of the server's inbox: something that happened while the person was elsewhere. [link] is
 * the page of LocalAI's web interface it is about; [progress] is set (0 to 100) while an update runs.
 */
data class News(
    val id: Long,
    val title: String,
    val body: String = "",
    val link: String = "",
    val source: String = "",
    val needsYou: Boolean = false,
    val failed: Boolean = false,
    val read: Boolean = false,
    val at: String = "",
    val progress: Int? = null,
) {
    /** The chat it is about, which the app opens itself; null when it is about something else. */
    val chat get() = CHAT.matchEntire(link)?.groupValues?.get(1)

    /** Whether an automation or a connected account sent it. */
    val automated get() = source == "trigger" || source == "connector"

    /** Whether it still asks the person to do something. */
    val waiting get() = needsYou && !read

    private companion object {
        val CHAT = Regex("/app/chats/([A-Za-z0-9_-]+)")
    }
}

/** The inbox at one moment: its [news], newest first, and the [asks] that wait for the person. */
data class Mail(val news: List<News> = emptyList(), val asks: List<Ask> = emptyList()) {
    /** How many things are new or wait. */
    val count get() = news.count { !it.read } + asks.size

    /** How many of them need the person. */
    val waiting get() = news.count(News::waiting) + asks.size
}

/** The calls of the server's inbox (/api/notifications). */
object Mails {
    private const val BASE = "/api/notifications"

    /** News and asks together; a server without automations or proposals simply has no asks. */
    suspend fun load(config: ServerConfig, limit: Int = 200): Mail = coroutineScope {
        val asks = async { Asks.waiting(config) }
        Mail(news(JSONObject(Api.get(config, "$BASE?limit=$limit"))), asks.await())
    }

    /** An approval has an item here too; it is left out, since it shows as an ask. */
    fun news(json: JSONObject) = Json.objects(json.optJSONArray("notifications")).filter { !it.optString("code").startsWith("approval.") }.map {
        News(
            id = it.getLong("id"),
            title = it.optString("title"),
            body = it.optString("body"),
            link = it.optString("link"),
            source = it.optString("source"),
            needsYou = it.optString("kind") == "needs_attention",
            failed = it.optString("status") == "failed",
            read = it.optBoolean("read"),
            at = it.optString("created"),
            progress = it.optJSONObject("params")?.takeIf { _ -> it.optString("code") == "updates.run" }?.optInt("progress")?.coerceIn(0, 100),
        )
    }

    suspend fun read(config: ServerConfig, ids: List<Long>) = Api.post(config, "$BASE/read", JSONObject().put("ids", JSONArray(ids)).toString())

    suspend fun readAll(config: ServerConfig) = Api.post(config, "$BASE/read", JSONObject().put("all", true).toString())

    suspend fun delete(config: ServerConfig, id: Long) = Api.delete(config, BASE, JSONObject().put("ids", JSONArray(listOf(id))).toString())

    /** Empties the inbox but for what wasn't read yet. */
    suspend fun deleteRead(config: ServerConfig) = Api.delete(config, BASE, JSONObject().put("all", true).put("read_only", true).toString())

    /**
     * The inbox, once connected and again each time the server says it changed, for as long as it is
     * collected. A connection that ends ([onDown] hears why) is made again: soon at first, then less
     * often, and at once when [online] gets a value. [onEvent] runs before the inbox is read.
     */
    fun follow(config: ServerConfig, online: Channel<Unit> = Channel(), onEvent: () -> Unit = {}, onDown: (Exception) -> Unit = {}): Flow<Mail> = flow {
        var wait = FIRST_WAIT_MS
        while (true) {
            try {
                Api.events(config, "$BASE/events").conflate().collect { // several changes at once are one look
                    onEvent()
                    emit(load(config))
                    wait = FIRST_WAIT_MS
                }
                onDown(EOFException("The server ended the stream"))
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive() // no longer wanted
                onDown(failure)
            }
            withTimeoutOrNull(wait) { online.receive() }
            wait = minOf(wait * 2, LONGEST_WAIT_MS)
        }
    }

    private const val FIRST_WAIT_MS = 2_000L
    private const val LONGEST_WAIT_MS = 5 * 60_000L

    /** The page [link] names on the server's own web interface; null when it isn't one of its pages. */
    fun webPage(config: ServerConfig, link: String) = link.takeIf { it.startsWith("/app/") && '\\' !in it }?.let { Api.endpoint(config.baseUrl, it).toString() }
}

/**
 * The inbox as the app shows it. While the app is on screen it follows the server's live events, so
 * the badge is always right; otherwise it is quiet. [onSeen] hears what it holds each time it was read.
 */
class Inbox(private val session: Session, private val scope: CoroutineScope, private val feedback: Feedback, private val onSeen: (Mail) -> Unit) {
    var mail by mutableStateOf(Mail()); private set
    private var following: Job? = null

    /** Follows the inbox until [rest]. A server that has none, or can't be reached, leaves it as it was. */
    fun follow() {
        following?.cancel()
        if (session.connected) following = scope.launch { Mails.follow(session.config).collect(::show) }
    }

    fun rest() {
        following?.cancel()
    }

    /** Forgets this server's inbox, for another server. */
    fun reset() {
        rest()
        mail = Mail()
    }

    suspend fun load() = show(Mails.load(session.config))

    private fun show(mail: Mail) {
        this.mail = mail
        onSeen(mail)
    }

    fun read(news: News) = change { Mails.read(it, listOf(news.id)) }

    fun readAll() = change(call = Mails::readAll)

    fun delete(news: News) = change { Mails.delete(it, news.id) }

    fun deleteRead() = change(call = Mails::deleteRead)

    /** Answers [ask], which leaves the inbox at once and comes back when the server didn't take the answer. */
    fun answer(ask: Ask, yes: Boolean) = (if (yes) ask.yes else ask.no)?.let { call ->
        mail = mail.copy(asks = mail.asks - ask)
        change(onFailure = { mail = mail.copy(asks = mail.asks.filter { it.id != ask.id } + ask) }) { Asks.answer(it, call) }
    }

    /** Runs [call], then shows what the server made of it. */
    private fun change(onFailure: () -> Unit = {}, call: suspend (ServerConfig) -> Unit) = feedback.attempt(onFailure) {
        try {
            call(session.config)
        } catch (answered: ServerError) {
            throw if (answered.code == 409) IllegalStateException("This was already answered, or it timed out.", answered) else answered
        }
        load()
    }
}
