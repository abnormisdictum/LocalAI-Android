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
 * Where voice talks are saved: chats in the "Voice" project (made the first time). Each model and each
 * saved agent has its own talk chat, which a new talk carries on in while its last message is recent;
 * so a quick switch to an agent and back returns to the same model chat.
 */
object TalkChats {
    const val PROJECT = "Voice"

    /** The last talk chat with [target] when its last message is less than [minutes] old; null starts a new one. */
    suspend fun recent(context: Context, config: ServerConfig, target: Target, minutes: Int): Chat? {
        val id = Settings(context).loadTalkChat(key(target))?.takeIf { minutes > 0 } ?: return null
        val chat = runCatching { Chats.get(config, id) }.getOrNull() ?: return null
        val last = runCatching { OffsetDateTime.parse(chat.updated).toInstant() }.getOrNull() ?: return null
        return chat.takeIf { Duration.between(last, Instant.now()) < Duration.ofMinutes(minutes.toLong()) }
    }

    /**
     * A new chat with [target] for talking: in the Voice project when [inProject] (a server without
     * projects still gets a plain chat), given the talk [instructions] once, as its system prompt.
     */
    suspend fun create(config: ServerConfig, target: Target, inProject: Boolean, instructions: String): Chat {
        val project = if (inProject) runCatching { voiceProject(config) }.getOrNull() else null
        val chat = Chats.create(config, agentId = target.agentId.ifEmpty { null }, model = target.model, projectId = project)
        if (instructions.isNotBlank()) runCatching { Chats.saveSettings(config, chat.id, ChatSettings(systemPrompt = instructions.trim())) }
        return chat
    }

    fun remember(context: Context, target: Target, chat: Chat) = Settings(context).saveTalkChat(key(target), chat.id)

    /** Talk chats are kept per agent; all models share one, switched to the model that answers. */
    private fun key(target: Target) = if (target.isAgent) "agent:${target.agentId}" else "model"

    /** The id of the person's Voice project, made when they have none. */
    private suspend fun voiceProject(config: ServerConfig): String {
        val projects = Json.objects(JSONObject(Api.get(config, "/api/chats/projects")).optJSONArray("projects"))
        projects.firstOrNull { it.optString("name") == PROJECT && it.optString("status", "active") == "active" }?.let { return it.getString("id") }
        val made = Api.post(config, "/api/chats/projects", JSONObject().put("name", PROJECT).put("description", "Talks with the voice assistant").toString())
        return JSONObject(made).getString("id")
    }
}
