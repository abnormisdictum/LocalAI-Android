package app.localchat.inbox

import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Pause
import app.localchat.core.Place
import app.localchat.core.Signal
import app.localchat.core.live
import app.localchat.core.objects
import app.localchat.core.text
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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
    /** The app's own page for [link]; null when only the web interface has it. */
    val page get() = Page.ofWeb(link)

    /** The chat it is about; null when it is about something else. */
    val chat get() = page?.takeIf { it.place == Place.CHAT }?.name?.ifEmpty { null }

    /** Whether an automation or a connected account sent it. */
    val automated get() = source == "trigger" || source == "connector"

    /** Whether it still asks the person to do something. */
    val waiting get() = needsYou && !read
}

/** The inbox at one moment: its [news], newest first, and the [asks] that wait for the person. */
data class Mail(val news: List<News> = emptyList(), val asks: List<Ask> = emptyList()) {
    /** How many things are new or wait. */
    val count get() = news.count { !it.read } + asks.size

    /** How many of them need the person. */
    val waiting get() = news.count(News::waiting) + asks.size
}

/** News and asks together; a server without automations or proposals simply has no asks. */
suspend fun Http.mail(limit: Int = 200): Mail = coroutineScope {
    val asks = async { asksOutsideChats() }
    Mail(news(get(Http.query(BASE, "limit" to limit))), asks.await())
}

/** An approval has an item here too; it is left out, since it shows as an ask. */
fun news(json: JSONObject) = json.objects("notifications").filterNot { it.text("code").startsWith("approval.") }.map {
    News(
        id = it.getLong("id"),
        title = it.text("title"),
        body = it.text("body"),
        link = it.text("link"),
        source = it.text("source"),
        needsYou = it.text("kind") == "needs_attention",
        failed = it.text("status") == "failed",
        read = it.optBoolean("read"),
        at = it.text("created"),
        progress = it.optJSONObject("params")?.takeIf { _ -> it.text("code") == "updates.run" }?.optInt("progress")?.coerceIn(0, 100),
    )
}

suspend fun Http.readNews(id: Long) = post("$BASE/read", ids(id))

suspend fun Http.readAllNews() = post("$BASE/read", JSONObject().put("all", true))

suspend fun Http.deleteNews(id: Long) = delete(BASE, ids(id))

/** Empties the inbox but for what wasn't read yet. */
suspend fun Http.deleteReadNews() = delete(BASE, JSONObject().put("all", true).put("read_only", true))

private fun ids(id: Long) = JSONObject().put("ids", JSONArray(listOf(id)))

/** What following the inbox tells. */
sealed interface MailSignal {
    /** The server says something changed: the inbox is being read. */
    data object Reading : MailSignal

    data class Now(val mail: Mail) : MailSignal

    /** The inbox can't be followed now; it is tried again. */
    data class Down(val why: Exception) : MailSignal
}

/**
 * The inbox, read once connected to its events and again each time the server says it changed, for as
 * long as it is collected: no asking in between. A look comes at most every [pace] milliseconds,
 * since a running update changes the inbox all the time. Whatever goes wrong is told and tried
 * again after [retry], or at once when [online] gets a value; a refusal too, for a proxy in front
 * of the server may refuse just for a while.
 */
fun Http.followMail(online: Channel<Unit> = Channel(), pace: Long = 5_000, pause: Pause = Pause(), retry: Long = 60_000): Flow<MailSignal> = flow {
    while (true) {
        val why: Exception = try {
            live(online, pause) { "$BASE/events" }.conflate().collect { signal ->
                if (signal is Signal.Down) return@collect emit(MailSignal.Down(signal.why))
                emit(MailSignal.Reading)
                emit(MailSignal.Now(mail()))
                delay(pace)
            }
            return@flow // never: a live stream ends by failing
        } catch (failure: IOException) {
            failure
        } catch (failure: JSONException) { // the page of a proxy instead of the server's answer
            failure
        }
        emit(MailSignal.Down(why))
        withTimeoutOrNull(retry) { online.receive() }
    }
}

private const val BASE = "/api/notifications"
