package app.localchat

import android.content.Context
import java.io.File

/** Keeps each conversation as one JSON file in app-private storage. */
class Store(context: Context) {
    private val dir = File(context.filesDir, "chats").apply { mkdirs() }

    fun list(): List<Conversation> =
        dir.listFiles().orEmpty().sortedByDescending(File::lastModified).mapNotNull { runCatching { Json.conversationFromJson(it.readText()) }.getOrNull() }

    fun save(conversation: Conversation) = file(conversation.id).writeText(Json.conversationToJson(conversation))

    fun delete(id: String) = file(id).delete()

    private fun file(id: String) = File(dir, "$id.json")
}
