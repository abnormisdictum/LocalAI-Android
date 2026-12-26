package app.localchat.ratings

import app.localchat.chat.Chat
import app.localchat.core.FakeServer
import app.localchat.core.say
import com.sun.net.httpserver.HttpExchange
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Ratings and notes, against a server that keeps files as LocalAI does: each with a version, and a copy beside it when two change it at once. */
class RatingsTest {
    @get:Rule val server = FakeServer()
    private val files = ConcurrentHashMap<String, Pair<Int, String>>()

    /** Runs once, right before the next file is written: another phone or a model was quicker. */
    private var meanwhile: (() -> Unit)? = null

    private val trip = Chat("c1", "Trip", "llama-3")
    private val rating = Rating(good = false, listOf(Said("user", "Where to?")), "Rome, or \"Oslo\"", "llama-3", at = "2026-12-26T10:00:00Z")

    @Before fun keepFiles() {
        server.on("/api/chats/files") { it.answer() }
        server.on("/api/chats/memory", """{"provider":"builtin"}""")
        server.on("/api/chats/c1/tools", """{"memory":{"on":true}}""")
        server.on("/api/chats/c2/tools", """{"memory":{"on":false,"code":"chat_off"}}""")
        listOf("mine_and_own", "own", "none").forEach { server.on("/api/chats/agents/$it", """{"id":"$it","name":"Helper","memory":"$it"}""") }
        server.on("/api/chats/agents", """{"agents":[{"id":"own","name":"Helper","memory":"own"}]}""")
    }

    private fun HttpExchange.answer() {
        val query = requestURI.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val path = query["path"].orEmpty()
        val sent = requestBody.readBytes().decodeToString()
        when ("$requestMethod ${requestURI.path.removePrefix("/api/chats/files")}") {
            "GET " -> {
                val inside = files.keys.filter { it.startsWith("$path/") }
                val entries = inside.map { it.removePrefix("$path/").substringBefore('/') }.distinct().map { name ->
                    val file = files["$path/$name"]
                    JSONObject().put("path", "$path/$name").put("name", name).put("kind", if (file == null) "dir" else "file").put("version", file?.first ?: 0).put("modified", "2026-12-26T10:00:0${file?.first ?: 0}Z")
                }
                if (inside.isEmpty()) say("{}", 404) else say(JSONObject().put("entries", JSONArray(entries)).toString())
            }
            "GET /content" -> files[path]?.let { say(it.second) } ?: say("{}", 404)
            "GET /history" -> say("""{"entries":[]}""")
            "PUT /content" -> {
                meanwhile?.also { meanwhile = null }?.invoke()
                val now = files[path]?.first
                val clash = now?.toString() != query["base"]
                val to = if (clash) "$path (conflict)" else path
                files[to] = (now ?: 0) + 1 to sent
                say(JSONObject().put("path", to).put("conflict_of", if (clash) path else "").toString())
            }
            "POST /move" -> JSONObject(sent).let { files[it.getString("to")] = files.remove(it.getString("from"))!!; say("{}") }
            "DELETE " -> { files.remove(path); say("{}") }
            else -> say("{}", 404)
        }
    }

    @Test fun aRatingIsKeptAsItWasGiven() = runBlocking {
        val told = rating.copy(reason = Reason.LONG, words = "Name one")
        Ratings.change(server.http, trip) { it + told }
        assertEquals(listOf(told), Ratings.of(server.http, "c1"))
        val kept = JSONObject(files["/Ratings/c1.json"]!!.second).getJSONArray("ratings").getJSONObject(0)
        assertFalse(kept.getBoolean("label"))
        assertEquals("Where to?", kept.getJSONArray("prompt").getJSONObject(0).getString("content"))
        assertEquals("Rome, or \"Oslo\"", kept.getString("completion"))
    }

    @Test fun nothingIsWrittenForNothing() = runBlocking {
        assertEquals(emptyList<Rating>(), Ratings.of(server.http, "c1"))
        Ratings.change(server.http, trip) { emptyList() }
        assertTrue(files.isEmpty())
        assertEquals(emptyList<RatedChat>() to false, Ratings.latest(server.http, 5))
    }

    @Test fun twoPhonesRatingAtOnceLoseNothing() = runBlocking {
        val other = rating.copy(answer = "Paris")
        Ratings.change(server.http, trip) { it + rating }
        val both = files["/Ratings/c1.json"]!!.second.let { JSONObject(it).apply { getJSONArray("ratings").put(JSONObject().put("completion", "Paris").put("label", false).put("prompt", JSONArray("""[{"role":"user","content":"Where to?"}]""")).put("model", "llama-3").put("at", other.at)) }.toString() }
        meanwhile = { files["/Ratings/c1.json"] = 2 to both }
        val third = rating.copy(answer = "Bonn")
        assertEquals(listOf(rating, other, third), Ratings.change(server.http, trip) { it + third })
        assertEquals(setOf("/Ratings/c1.json"), files.keys)
    }

    @Test fun aDamagedFileIsNeitherWrittenOverNorHidesTheOthers() = runBlocking {
        Ratings.change(server.http, trip) { it + rating }
        files["/Ratings/c9.json"] = 1 to "{ half"
        assertThrows(JSONException::class.java) { runBlocking { Ratings.change(server.http, Chat("c9", "", "")) { it + rating } } }
        assertEquals("{ half", files["/Ratings/c9.json"]!!.second)
        assertEquals(listOf(RatedChat("c1", "Trip", listOf(rating))) to false, Ratings.latest(server.http, 5))
    }

    @Test fun theChatsRatedLastComeFirst() = runBlocking {
        listOf("a" to 1, "b" to 3, "c" to 2).forEach { (chat, version) -> files["/Ratings/$chat.json"] = version to "{}" }
        val (chats, more) = Ratings.latest(server.http, 2)
        assertEquals(listOf("b", "c"), chats.map { it.id })
        assertTrue(more)
    }

    @Test fun ratingsGoWithTheirChat() = runBlocking {
        Ratings.change(server.http, trip) { it + rating }
        Ratings.move(server.http, "c1", "c5")
        assertEquals(setOf("/Ratings/c5.json"), files.keys)
        Ratings.forget(server.http, "c5")
        Ratings.forget(server.http, "c5")
        assertTrue(files.isEmpty())
    }

    @Test fun aReplyIsKnownByItsWordsAndTheQuestion() {
        assertTrue(rating.sameReply(rating.copy(good = true, said = listOf(Said("assistant", "Hi")) + rating.said)))
        assertFalse(rating.sameReply(rating.copy(answer = "Paris")))
        assertFalse(rating.sameReply(rating.copy(said = listOf(Said("user", "And then?")))))
    }

    @Test fun aNoteGoesWhereTheChatReadsIt() = runBlocking {
        assertEquals(Notebook("/Memory/index.md"), Notes.of(server.http, trip))
        assertEquals(Notebook("/Memory/index.md"), Notes.of(server.http, trip.copy(agentId = "mine_and_own")))
        assertEquals(Notebook("/Memory/agents/own/index.md", "Helper"), Notes.of(server.http, trip.copy(agentId = "own")))
        assertNull(Notes.of(server.http, trip.copy(agentId = "none")))
        assertNull(Notes.of(server.http, trip.copy(id = "c2")))
    }

    @Test fun notesLeaveTheRestOfTheMemoryAlone() = runBlocking {
        files["/Memory/index.md"] = 1 to "- garden: roses -> garden.md\n"
        val note = Note(Notebook("/Memory/index.md"), "Keep answers\n short. ")
        repeat(2) { Notes.add(server.http, note) }
        assertEquals("- garden: roses -> garden.md\n- replies: Keep answers short.\n", files["/Memory/index.md"]!!.second)
        Notes.add(server.http, Note(Notebook("/Memory/agents/own/index.md"), "Be kind"))
        val all = Notes.all(server.http)
        assertEquals(listOf("" to "Keep answers short.", "Helper" to "Be kind"), all.map { it.book.agent to it.text })
        Notes.forget(server.http, all.first())
        assertEquals("- garden: roses -> garden.md\n", files["/Memory/index.md"]!!.second)
    }

    @Test fun aNoteTheModelWouldNotReadIsRefused() {
        val full = (1..40).joinToString("\n", postfix = "\n") { "- t$it: x" }
        files["/Memory/index.md"] = 1 to full
        assertThrows(IllegalStateException::class.java) { runBlocking { Notes.add(server.http, Note(Notebook("/Memory/index.md"), "Be brief")) } }
        assertEquals(full, files["/Memory/index.md"]!!.second)
    }
}
