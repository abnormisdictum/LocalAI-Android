package app.localchat.voice

import android.content.Context
import app.localchat.Api
import app.localchat.Chat
import app.localchat.ChatSettings
import app.localchat.Chats
import app.localchat.Json
import app.localchat.ServerConfig
import app.localchat.Settings
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Where voice talks are saved: chats in the "Voice" project (made the first time), and the chat a new
 * talk carries on in while the last one's last message is recent.
 */
object TalkChats {
    const val PROJECT = "Voice"

    /** Every talk chat is told its replies are heard, not read. */
    const val SPOKEN = "Your replies are read aloud by a text-to-speech voice. Answer in plain spoken sentences, as one short paragraph. " +
        "Use no Markdown, lists, headings, tables, code, links or emoji. Write numbers, symbols and units so they read naturally aloud."

    /** The opt-in tool group that lets a chat hand one message to a saved agent. */
    private const val SAVED_AGENTS = "saved_agents"

    /** The last talk's chat when its last message is less than [minutes] old; null starts a new one. */
    suspend fun recent(context: Context, config: ServerConfig, minutes: Int): Chat? {
        val id = Settings(context).loadTalkChat()?.takeIf { minutes > 0 } ?: return null
        val chat = runCatching { Chats.get(config, id) }.getOrNull() ?: return null
        val last = runCatching { OffsetDateTime.parse(chat.updated).toInstant() }.getOrNull() ?: return null
        return chat.takeIf { Duration.between(last, Instant.now()) < Duration.ofMinutes(minutes.toLong()) }
    }

    /**
     * A new chat with [model] for talking: in the Voice project when [inProject], able to hand a
     * message to a saved agent, and told that its replies are heard. A server without projects or
     * saved agents still gets a plain chat.
     */
    suspend fun create(config: ServerConfig, model: String, inProject: Boolean): Chat {
        val project = if (inProject) runCatching { voiceProject(config) }.getOrNull() else null
        val chat = runCatching { Chats.create(config, model = model, projectId = project, toolsOn = listOf(SAVED_AGENTS)) }
            .getOrElse { Chats.create(config, model = model, projectId = project) }
        runCatching { Chats.saveSettings(config, chat.id, ChatSettings(systemPrompt = SPOKEN)) }
        return chat
    }

    fun remember(context: Context, chat: Chat) = Settings(context).saveTalkChat(chat.id)

    /** The id of the person's Voice project, made when they have none. */
    private suspend fun voiceProject(config: ServerConfig): String {
        val projects = Json.objects(JSONObject(Api.get(config, "/api/chats/projects")).optJSONArray("projects"))
        projects.firstOrNull { it.optString("name") == PROJECT && it.optString("status", "active") == "active" }?.let { return it.getString("id") }
        val made = Api.post(config, "/api/chats/projects", JSONObject().put("name", PROJECT).put("description", "Talks with the voice assistant").toString())
        return JSONObject(made).getString("id")
    }
}
