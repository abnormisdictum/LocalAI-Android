package app.localchat

import org.json.JSONArray
import org.json.JSONObject

/** Converts between app data and the JSON LocalAI speaks, using Android's built-in org.json. */
object Json {

    fun chatRequest(model: String, messages: List<Message>): String = JSONObject()
        .put("model", model)
        .put("stream", true)
        .put("messages", JSONArray(messages.map(::messageToJson)))
        .toString()

    fun modelIds(body: String): List<String> =
        JSONObject(body).getJSONArray("data").let { data -> List(data.length()) { data.getJSONObject(it).getString("id") } }

    /** The text inside one streamed chunk, or null if the chunk carries none. */
    fun deltaText(chunk: String): String? = JSONObject(chunk)
        .optJSONArray("choices")?.optJSONObject(0)
        ?.optJSONObject("delta")
        ?.takeUnless { it.isNull("content") }
        ?.optString("content")
        ?.takeIf { it.isNotEmpty() }

    fun conversationToJson(conversation: Conversation): String = JSONObject()
        .put("id", conversation.id)
        .put("title", conversation.title)
        .put("messages", JSONArray(conversation.messages.map(::messageToJson)))
        .toString()

    fun conversationFromJson(text: String): Conversation = JSONObject(text).let { json ->
        val messages = json.getJSONArray("messages")
        Conversation(
            id = json.getString("id"),
            title = json.getString("title"),
            messages = List(messages.length()) { messageFromJson(messages.getJSONObject(it)) },
        )
    }

    private fun messageToJson(message: Message) = JSONObject().put("role", message.role).put("content", message.content)

    private fun messageFromJson(json: JSONObject) = Message(json.getString("role"), json.getString("content"))
}
