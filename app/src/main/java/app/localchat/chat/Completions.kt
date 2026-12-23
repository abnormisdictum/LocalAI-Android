package app.localchat.chat

import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One-off requests to the server's OpenAI-style endpoint (/v1/chat/completions), for work that is
 * not a saved chat turn: naming a chat, and the browser's turns, which only the phone can run.
 */
object Completions {

    /**
     * Sends [request] and gives the model's reply message as it is written: its words so far, each time
     * there are more, and last the whole message with any tool_calls. Whoever is slow to read misses
     * steps in between, never the last one. [onUsage] hears before that what the request used, when the
     * server says so.
     */
    fun stream(http: Http, request: JSONObject, onUsage: (Usage) -> Unit = {}): Flow<JSONObject> = channelFlow {
        val asked = request.put("stream", true).put("stream_options", JSONObject().put("include_usage", true))
        http.call("POST", "/v1/chat/completions", Body.Json(asked, mapOf("Extra-Usage" to "true")), patience = Http.LONG) { answer ->
            val reply = Pieces()
            answer.bufferedReader().lineSequence().mapNotNull { it.substringAfter("data:", "").trim().ifEmpty { null } }.takeWhile { it != "[DONE]" }
                .forEach { if (reply.add(JSONObject(it))) trySend(message("assistant", reply.words)) }
            reply.usage?.let { onUsage(usage(request.text("model"), it)) }
            trySend(reply.whole())
        }
    }.buffer(Channel.CONFLATED)

    /** The counts at the end of a stream; its times, in milliseconds, are LocalAI's own. */
    private fun usage(model: String, counts: JSONObject): Usage {
        val written = counts.optInt("completion_tokens")
        val took = counts.optDouble("timing_token_generation", 0.0)
        return Usage(
            used = counts.optInt("prompt_tokens"),
            completion = written,
            speed = if (took > 0) written * 1000 / took else 0.0,
            model = model,
            promptMs = counts.optDouble("timing_prompt_processing", 0.0),
        )
    }

    /** Sends [request] and returns the model's reply message (content and any tool_calls). */
    suspend fun reply(http: Http, request: JSONObject): JSONObject =
        http.post("/v1/chat/completions", request).getJSONArray("choices").getJSONObject(0).getJSONObject("message")

    /** A request for [model] with [messages], answered as [settings] say (its instructions are the caller's to add). */
    fun request(model: String, messages: JSONArray, settings: ChatSettings = ChatSettings()): JSONObject = JSONObject().put("model", model).put("messages", messages)
        .putOpt("temperature", settings.temperature)
        .putOpt("top_p", settings.topP)
        .putOpt("top_k", settings.topK)
        .putOpt("reasoning_effort", settings.reasoningEffort.ifBlank { null })

    fun message(role: String, text: String): JSONObject = JSONObject().put("role", role).put("content", text)

    /** The text of a reply, or "" when it has none. */
    fun text(reply: JSONObject): String = if (reply.isNull("content")) "" else reply.getString("content")
}

/** Puts a reply that comes in pieces together again. */
private class Pieces {
    private val content = StringBuilder()

    /** What the model thought, under the name the server gave it, so that it gets it back the same way. */
    private val thoughts = linkedMapOf<String, StringBuilder>()
    private val calls = sortedMapOf<Int, JSONObject>()
    private var finished = false

    val words get() = content.toString()

    /** What the request used: it comes at the end, in an event without choices. */
    var usage: JSONObject? = null; private set

    /** Adds one [event] of the stream; true when it brought words. */
    fun add(event: JSONObject): Boolean {
        if (event.has("error")) throw ServerError(event.optJSONObject("error")?.optInt("code")?.takeIf { it >= 400 } ?: 500, event.toString())
        event.optJSONObject("usage")?.takeIf { it.optInt("prompt_tokens") > 0 }?.let { usage = it }
        val choice = event.objects("choices").firstOrNull() ?: return false
        finished = finished || choice.text("finish_reason").isNotEmpty()
        val delta = choice.optJSONObject("delta") ?: return false
        listOf("reasoning_content", "reasoning").forEach { key -> delta.text(key).takeIf(String::isNotEmpty)?.let { thoughts.getOrPut(key, ::StringBuilder).append(it) } }
        delta.objects("tool_calls").forEach(::call)
        return delta.text("content").also(content::append).isNotEmpty()
    }

    /** A piece of a tool call: its id and name come once, its arguments bit by bit. */
    private fun call(piece: JSONObject) {
        val call = calls.getOrPut(piece.optInt("index")) { JSONObject().put("type", "function").put("function", JSONObject().put("name", "").put("arguments", "")) }
        val function = call.getJSONObject("function")
        piece.text("id").takeIf(String::isNotEmpty)?.let { call.put("id", it) }
        piece.optJSONObject("function")?.let {
            if (function.text("name").isEmpty()) function.put("name", it.text("name"))
            function.put("arguments", function.text("arguments") + it.text("arguments"))
        }
    }

    fun whole(): JSONObject {
        if (!finished) throw IOException(tr("The connection to the server dropped. Check your connection and try again."))
        return Completions.message("assistant", words).apply {
            thoughts.forEach { (key, text) -> put(key, text.toString()) }
            if (calls.isNotEmpty()) put("tool_calls", JSONArray(calls.values))
        }
    }
}
