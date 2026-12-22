package app.localchat.routing

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.server.ModelDetails
import java.time.Instant
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Something private that was found in a message: [kind] says what it is, never the words themselves. */
data class Private(val kind: String, val action: String, val user: String, val at: String) {
    val stopped get() = action == "block"
    val shown get() = when (action) { "block" -> tr("Stopped"); "allow" -> tr("Let through"); else -> tr("Hidden") }
}

/** A model, and whether what goes to it is looked through by [detectors]. */
data class Filtered(val model: String, val on: Boolean, val detectors: List<String>)

/** What the filter makes of a text: the same with private words hidden, or [stopped]. */
data class Hidden(val text: String, val stopped: Boolean, val kinds: List<String>)

/** LocalAI's filter that hides private words before a model sees them; for administrators. */
object Privacy {
    /** What was found lately, the newest first. */
    suspend fun found(http: Http): List<Private> = http.get("/api/pii/events?kind=pii&limit=1000").objects("events").map { Private(name(it.text("pattern_id")), it.text("action"), it.text("user_id"), it.text("created_at")) }

    /** How many of [found] were hidden or stopped in the week before [now]. */
    fun week(found: List<Private>, now: Instant = Instant.now()) = found.count { it.action != "allow" && runCatching { Instant.parse(it.at) }.getOrNull()?.isAfter(now.minusSeconds(7 * 86_400)) == true }

    /** The models a filter can look after, and whether there is anything on the server that finds private words. */
    suspend fun models(http: Http): Pair<List<Filtered>, Boolean> = (http.get("/api/middleware/status").optJSONObject("pii") ?: JSONObject()).let { json ->
        json.objects("models").map { Filtered(it.text("name"), it.optBoolean("enabled"), it.texts("detectors")) }.sortedByDescending(Filtered::on) to json.objects("detector_models").isNotEmpty()
    }

    suspend fun filter(http: Http, model: String, on: Boolean) = ModelDetails.set(http, model, mapOf("pii.enabled" to on))

    /** What the filter of [model] ("": the server's usual one) makes of [text]. */
    suspend fun hide(http: Http, text: String, model: String): Hidden =
        http.post("/api/pii/redact", JSONObject().put("text", text).apply { if (model.isNotEmpty()) put("model", model) }).let { json ->
            Hidden(json.text("redacted_text"), json.optBoolean("blocked"), json.objects("entities").map { name(it.text("entity_type")) }.distinct())
        }

    /** What the server calls [kind], in words: "EMAIL_ADDRESS" is "Email address". */
    fun name(kind: String): String = kind.substringAfterLast(':').replace('_', ' ').replace('-', ' ').trim().lowercase().replaceFirstChar(Char::uppercase).ifEmpty { tr("Something private") }
}
