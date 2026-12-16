package app.localchat

import org.json.JSONArray
import org.json.JSONObject

/**
 * One-off requests to the server's OpenAI-style endpoint (/v1/chat/completions), for work that is
 * not a saved chat turn: naming a chat, and the browser's turns, which only the phone can run.
 */
object Completions {

    /** Sends [request] and returns the model's reply message (content and any tool_calls). */
    suspend fun reply(config: ServerConfig, request: JSONObject): JSONObject =
        JSONObject(Api.post(config, "/v1/chat/completions", request.toString())).getJSONArray("choices").getJSONObject(0).getJSONObject("message")

    /** A request for [model] with [messages]. */
    fun request(model: String, messages: JSONArray): JSONObject = JSONObject().put("model", model).put("messages", messages)

    fun message(role: String, text: String): JSONObject = JSONObject().put("role", role).put("content", text)

    /** The text of a reply, or "" when it has none. */
    fun text(reply: JSONObject): String = if (reply.isNull("content")) "" else reply.getString("content")
}
