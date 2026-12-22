package app.localchat.server

import app.localchat.chat.period
import app.localchat.core.Http
import app.localchat.core.all
import app.localchat.core.objects
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import java.util.Base64
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** Tokens of one model that one person used in a while. */
data class Use(val model: String, val user: String, val name: String, val tokens: Long, val requests: Long)

/** What was used in a while, of which the parts can be added up by model or person. */
class Usage(val uses: List<Use>) {
    val tokens get() = uses.sumOf(Use::tokens)
    val requests get() = uses.sumOf(Use::requests)

    /** Tokens by model, the most used first. */
    val models get() = uses.groupBy(Use::model).map { (model, uses) -> model.ifEmpty { tr("Unknown") } to uses.sumOf(Use::tokens) }.sortedByDescending { it.second }

    /** Who used something: id to name. */
    val people get() = uses.filter { it.user.isNotEmpty() }.associate { it.user to it.name.ifEmpty { it.user } }

    fun of(user: String) = if (user.isEmpty()) this else Usage(uses.filter { it.user == user })
}

/** One request the server answered. [millis] is how long it took. */
data class Request(val id: String, val method: String, val path: String, val status: Int, val at: String, val millis: Long, val error: String, val who: String) {
    val failed get() = status >= 400 || error.isNotEmpty()

    /** What was asked for, in words. */
    val title get() = KINDS.firstOrNull { (start, _) -> path.contains(start) }?.second ?: "$method $path"

    private companion object {
        val KINDS get() = listOf(
            "/chat/completions" to tr("Chat"), "/responses" to tr("Chat"), "/completions" to tr("Text"), "/embeddings" to tr("Search data"), "/images/" to tr("Picture"), "/audio/speech" to tr("Speech"), "/tts" to tr("Speech"),
            "/audio/transcriptions" to tr("Dictation"), "/video" to tr("Video"), "/sound-generation" to tr("Sound"), "/rerank" to tr("Sorting"), "/realtime" to tr("Live voice"),
        )
    }
}

/** What was sent and answered in one request, as text; "" when the server kept none. */
data class Exchange(val request: Request, val asked: String, val answered: String)

/** What the server was used for, its last requests and what its engines wrote. */
object Activity {
    private const val SHOWN = 6_000

    /** The person's own use in the last "day", "week" or "month"; with [all] everyone's, for administrators. */
    suspend fun usage(http: Http, period: String, all: Boolean) = Usage(http.get(Http.query(if (all) "/api/usage/all" else "/api/usage", "period" to period)).objects("usage").map {
        Use(it.text("model"), it.text("user_id"), it.text("user_name"), it.optLong("total_tokens"), it.optLong("request_count"))
    })

    /** The latest first; empty too when the server doesn't watch them. */
    suspend fun requests(http: Http): List<Request> = http.list("/api/traces?limit=100").map(::request)

    suspend fun request(http: Http, id: String): Exchange = http.get(Http.path("/api/traces", id)).let { Exchange(request(it), body(it, "request"), body(it, "response")) }

    private fun request(json: JSONObject): Request {
        val asked = json.optJSONObject("request")
        return Request(
            json.text("id"), asked?.text("method").orEmpty(), asked?.text("path").orEmpty(), json.optJSONObject("response")?.optInt("status") ?: 0,
            json.text("timestamp"), json.optLong("duration") / 1_000_000, json.text("error"), json.text("user_name"),
        )
    }

    private fun body(json: JSONObject, side: String) = json.optJSONObject(side)?.text("body").orEmpty().let { runCatching { Base64.getDecoder().decode(it).decodeToString() }.getOrDefault("") }.take(SHOWN)

    /** The models whose engine wrote something. */
    suspend fun logs(http: Http): List<String> = http.call("GET", "/api/backend-logs") { JSONArray(it.bufferedReader().readText()).let { list -> List(list.length(), list::getString) } }

    /** The last lines the engine of [model] wrote. */
    suspend fun log(http: Http, model: String): String = lines(http.list(Http.path("/api/backend-logs", model)))

    fun lines(json: List<JSONObject>) = json.takeLast(500).joinToString("\n") { it.text("text").trimEnd() }
}
