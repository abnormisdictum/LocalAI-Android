package app.localchat.browser

import app.localchat.Api
import app.localchat.Json
import app.localchat.Line
import app.localchat.ServerConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * Browser turns: the server's model decides, the phone's browser acts. It talks to the server's
 * OpenAI-style endpoint (/v1/chat/completions) with browser tools, because only the phone can
 * reach this browser.
 */
object BrowserAgent {
    /** Most browser steps in one turn, so a confused model cannot loop forever. */
    const val MAX_STEPS = 25

    val instructions = """
        You can use a web browser on the user's phone with the browser tools. Open a page, then click, type and scroll
        using the element numbers from the newest page description; numbers change whenever the page changes.
        Only part of a page shows at a time, so scroll the page, or an inner scrollable area, to see more.
        After each step you get the page again as text, and as a picture when you can see images.
        Never enter passwords, payment details or other secrets unless the user gave them to you in this chat for
        exactly that; ask the user to sign in themselves instead (they can open the browser and tap in it).
        When you are done, answer the user in plain words.
    """.trimIndent().replace("\n", " ")

    val tools: JSONArray = JSONArray(
        listOf(
            tool("browser_open", "Open a web address.", "url" to "string" describedAs "The address, such as example.com or https://example.com/page"),
            tool("browser_look", "Describe the page as it is now."),
            tool("browser_click", "Click an element.", "element" to "integer" describedAs "The element's number from the newest page description"),
            tool(
                "browser_type", "Type text into a field, replacing what is in it.",
                "element" to "integer" describedAs "The field's number from the newest page description",
                "text" to "string" describedAs "What to type",
                "submit" to "boolean" describedAs "Press Enter afterwards, to send a search or form",
            ),
            tool(
                "browser_scroll",
                "Scroll. To scroll the whole page, give only direction. To bring one element into view, give only element. " +
                    "To scroll inside a \"scrollable area\" from the page description, give that area's element and a direction.",
                "direction" to "string" describedAs "up, down, top or bottom",
                "element" to "integer" describedAs "Optional: an element's number from the newest page description",
                optional = setOf("direction", "element"),
            ),
            tool("browser_back", "Go back to the previous page."),
        ),
    )

    /** The model's starting messages: the browser instructions, then the chat so far. */
    fun start(lines: List<Line>) = JSONArray().put(message("system", instructions)).apply {
        lines.filter { it.role == "user" || it.role == "assistant" }.forEach { put(message(it.role, it.text)) }
    }

    fun message(role: String, text: String): JSONObject = JSONObject().put("role", role).put("content", text)

    /**
     * Runs one turn: asks the model, carries out the browser steps it asks for, and repeats until it
     * answers in words. [messages] grows with the whole exchange. Returns the model's answer.
     */
    suspend fun turn(
        config: ServerConfig,
        model: String,
        messages: JSONArray,
        vision: Boolean,
        act: suspend (String, JSONObject) -> JSONObject,
        onStep: (String) -> Unit,
        onLine: (Line) -> Unit,
    ): String {
        repeat(MAX_STEPS) {
            val request = JSONObject().put("model", model).put("messages", compact(messages)).put("tools", tools)
            val reply = JSONObject(Api.post(config, "/v1/chat/completions", request.toString()))
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            messages.put(reply)
            val calls = Json.objects(reply.optJSONArray("tool_calls"))
            if (calls.isEmpty()) return if (reply.isNull("content")) "" else reply.getString("content")
            calls.forEach { call ->
                val name = call.getJSONObject("function").getString("name")
                val args = runCatching { JSONObject(call.getJSONObject("function").optString("arguments")) }.getOrDefault(JSONObject())
                onStep(doing(name, args))
                val result = act(name, args)
                onLine(Line("tool", "Browser · " + done(result)))
                messages.put(JSONObject().put("role", "tool").put("tool_call_id", call.optString("id")).put("content", withoutPicture(result)))
                if (vision && result.optString("screenshot").isNotEmpty()) messages.put(picture(result.getString("screenshot")))
            }
        }
        return "I stopped after $MAX_STEPS browser steps. Tell me if I should carry on."
    }

    /** What the browser is about to do, for the bubble. */
    fun doing(tool: String, args: JSONObject) = when (tool) {
        "browser_open" -> "Opening ${args.optString("url").substringAfter("://").substringBefore('/')}"
        "browser_click" -> "Clicking"
        "browser_type" -> "Typing"
        "browser_scroll" -> when (args.optString("direction")) {
            "up" -> "Scrolling up"
            "down" -> "Scrolling down"
            "top" -> "Scrolling to the top"
            "bottom" -> "Scrolling to the bottom"
            else -> "Scrolling to a part of the page"
        }
        "browser_back" -> "Going back"
        else -> "Reading the page"
    }

    /** What happened, in plain words, for the chat. */
    fun done(result: JSONObject) = result.optString("error").takeIf(String::isNotEmpty)?.let { "Couldn't do that: $it" }
        ?: result.optString("done").ifEmpty { "Looked at the page" }

    /** The tool result as the model reads it: everything but the picture, which goes separately. */
    fun withoutPicture(result: JSONObject) = JSONObject(result.toString()).apply { remove("screenshot") }.toString()

    /**
     * What is sent to the model: the whole exchange, but only the newest page description and picture
     * in full. Older ones shrink to what was done and where, so long tasks still fit small models.
     */
    fun compact(messages: JSONArray): JSONArray {
        val all = Json.objects(messages)
        val pictures = all.indices.filter { all[it].opt("content") is JSONArray }.dropLast(1).toSet()
        val pages = all.indices.filter { all[it].optString("role") == "tool" }.dropLast(1).toSet()
        return JSONArray(
            all.mapIndexed { i, m ->
                when (i) {
                    in pictures -> message(m.getString("role"), "(An older picture of the page was here.)")
                    in pages -> JSONObject(m.toString()).put("content", brief(m.getString("content")))
                    else -> m
                }
            },
        )
    }

    /** An older page description cut down to what happened and which page it was. */
    private fun brief(content: String) = runCatching {
        val page = JSONObject(content)
        JSONObject().apply { listOf("done", "error", "url", "title").forEach { key -> page.opt(key)?.let { put(key, it) } } }.toString()
    }.getOrDefault(content.take(300))

    private fun picture(jpeg: String) = JSONObject().put("role", "user").put(
        "content",
        JSONArray()
            .put(JSONObject().put("type", "text").put("text", "This is the page now."))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$jpeg"))),
    )

    private infix fun Pair<String, String>.describedAs(text: String) = Triple(first, second, text)

    private fun tool(name: String, description: String, vararg params: Triple<String, String, String>, optional: Set<String> = setOf("submit")) = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject().put("name", name).put("description", description).put(
                "parameters",
                JSONObject().put("type", "object")
                    .put("properties", JSONObject().apply { params.forEach { (key, type, text) -> put(key, JSONObject().put("type", type).put("description", text)) } })
                    .put("required", JSONArray(params.map { it.first }.filter { it !in optional })),
            ),
        )
}
