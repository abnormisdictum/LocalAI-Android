package app.localchat.chat

import app.localchat.core.Http
import org.json.JSONArray

/**
 * Short titles written by the chat's own model. LocalAI names a chat after the first line of its first
 * message; once the first reply is in, the app asks the model for a few words that say what the chat
 * is about, unless the person has named it themselves.
 */
object Titles {
    private const val PROMPT =
        "Write a title of 2 to 6 words for this conversation, in the language it is written in. " +
            "Reply with the title only: no quotes, no full stop, no explanation."

    /** True when [title] is the server's default or its first-line title for [firstMessage], not one the person chose. */
    fun isPlaceholder(title: String, firstMessage: String): Boolean {
        val start = title.removeSuffix("…").trim()
        return start.isEmpty() || start == "New chat" || firstMessage.replace(Regex("\\s+"), " ").trim().startsWith(start)
    }

    /**
     * Names chat [id] after what it is about, once its first reply is in, unless its [title] is one the
     * person chose. Returns the new title, or null when it was left as it is.
     */
    suspend fun name(http: Http, id: String, title: String, model: String, lines: List<Line>): String? {
        val first = lines.firstOrNull { it.role == "user" }?.text ?: return null
        if (lines.none { it.role == "assistant" } || !isPlaceholder(title, first)) return null
        return suggest(http, model, lines).takeIf(String::isNotEmpty)?.also { Chats.rename(http, id, it) }
    }

    /** Asks [model] for a title for the start of [lines]; empty when it gives nothing usable. */
    suspend fun suggest(http: Http, model: String, lines: List<Line>): String {
        val excerpt = lines.filter { it.role == "user" || it.role == "assistant" }.take(4).joinToString("\n\n") { "${it.role}: ${it.text.take(1500)}" }
        val messages = JSONArray().put(Completions.message("system", PROMPT)).put(Completions.message("user", excerpt))
        val request = Completions.request(model, messages).put("max_tokens", 400).put("temperature", 0.3)
        return clean(Completions.text(Completions.reply(http, request)))
    }

    /** The title in a model's [reply]: thinking dropped, first line only, without quotes, labels or a full stop. */
    fun clean(reply: String): String =
        Thinking.split(reply, ThinkTags("", "")).lastOrNull { !it.thinking }?.text.orEmpty()
            .lineSequence().map(String::trim).firstOrNull(String::isNotEmpty).orEmpty()
            .replace(Regex("^(?i)title\\s*:\\s*"), "")
            .trim('"', '\'', '*', '#', '`', '“', '”', ' ', '.')
            .take(80)
}
