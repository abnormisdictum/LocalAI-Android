package app.localchat

import org.json.JSONObject

/** A chat that matches a search: the line at [seq] (0 when only its title does), a [snippet] of it with the matching parts at [marks], and who wrote it when. */
data class ChatHit(val chat: Chat, val seq: Long, val snippet: String, val marks: List<IntRange>, val mine: Boolean, val at: String, val matches: Int)

/** What a search found; [incomplete] while the server hasn't looked through every chat. */
data class ChatHits(val hits: List<ChatHit>, val incomplete: Boolean)

/** Searching the words of every chat on the server, old ones too. */
object ChatSearch {
    /** Chats the person started, or automations did, or all of them (""). */
    const val MINE = "person"
    const val AUTOMATED = "automated"

    suspend fun find(config: ServerConfig, words: String, origin: String = ""): ChatHits =
        parse(JSONObject(Api.get(config, "/api/chats/search?limit=100&q=" + Api.encode(words) + if (origin.isEmpty()) "" else "&origin=$origin")))

    fun parse(json: JSONObject) = ChatHits(
        Json.objects(json.optJSONArray("hits")).map { hit ->
            val snippet = hit.optString("snippet")
            ChatHit(
                Chats.chat(hit.getJSONObject("chat")), hit.optLong("seq"), snippet,
                // The server counts in UTF-16 units, as Kotlin's strings do; one past the end would crash the drawing of it.
                Json.objects(hit.optJSONArray("highlights")).map { it.optInt("start") until it.optInt("end") }.filter { !it.isEmpty() && it.first >= 0 && it.last < snippet.length },
                mine = hit.optString("role") == "user", at = hit.optString("at"), matches = hit.optInt("matches"),
            )
        },
        incomplete = json.optBoolean("indexing") || json.optBoolean("partial"),
    )
}
