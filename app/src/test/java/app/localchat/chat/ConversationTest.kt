package app.localchat.chat

import android.content.SharedPreferences
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.core.ServerConfig
import app.localchat.core.texts
import app.localchat.settings.Settings
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The open chat against a fake LocalAI: what it shows when chats are switched and turns run. */
class ConversationTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        start()
    }

    /** The app's main thread: one thread, so state is written in order, as on the phone. */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val session = Session(Settings(Prefs()).apply { save(ServerConfig("http://127.0.0.1:${server.address.port}", "", "m")) })
    private val feedback = Feedback(scope) { true }
    private val list = ChatList(session, scope) { null }

    @After fun stop() {
        scope.cancel()
        main.close()
        server.stop(0)
    }

    @Test fun aSlowTranscriptOfALeftChatNeverShowsInTheNextOne() = runBlocking {
        chat("slow", transcript = "Old", transcriptDelayMs = 1_500)
        chat("fast", transcript = "New")
        val conversation = conversation()
        onMain { conversation.open(Chat("slow", "", "m")) }
        delay(200)
        onMain { conversation.open(Chat("fast", "", "m")) }
        delay(2_500) // the slow transcript has arrived by now, for a chat that is no longer open
        assertEquals(listOf("New"), conversation.lines.map { it.text })
        assertEquals("fast", conversation.current?.id)
    }

    @Test fun aRunningTurnShowsItsWordsAndEndsWhenTheServerSaysSo() = runBlocking {
        chat("live", transcript = "Hi", events = listOf("""{"kind":"turn_start"}""", """{"kind":"text","text":"Hel"}""", """{"kind":"text","text":"lo"}"""), running = true)
        val conversation = conversation()
        onMain { conversation.open(Chat("live", "", "m", running = true)) }
        // The new turn's words start a reply of their own, after the last one.
        withTimeout(5_000) { while (conversation.lines.lastOrNull()?.text != "Hello") delay(50) }
        assertEquals(listOf("Hi", "Hello"), conversation.lines.map { it.text })
        assertTrue(conversation.busy)
        // The server ends the turn: the transcript is read again and the chat is no longer working.
        chat("live", transcript = "Hello")
        push("live", """{"kind":"turn_end"}""")
        withTimeout(5_000) { while (conversation.busy) delay(50) }
        assertEquals(listOf("Hello"), conversation.lines.map { it.text })
    }

    @Test fun theContextFiguresFollowTheChat() = runBlocking {
        chat("live", transcript = "Hi", events = listOf("""{"kind":"usage","usage":{"used":5000,"limit":10000,"completion":80,"tokens_per_second":40,"model":"m"}}"""))
        val conversation = conversation()
        onMain { conversation.open(Chat("live", "", "m", window = 8000)) }
        assertEquals(ContextStats(window = 8000), conversation.stats)
        withTimeout(5_000) { while (conversation.stats.last == null) delay(50) }
        assertEquals(50, conversation.stats.percent)
        // Compacting frees the context, and what the last request used stays as it was.
        push("live", """{"kind":"compacted","before":5000,"after":1000}""")
        withTimeout(5_000) { while (conversation.stats.used != 1000) delay(50) }
        assertEquals(5000, conversation.stats.last?.used)
        onMain { conversation.newChat() }
        assertEquals(ContextStats(), conversation.stats)
    }

    @Test fun theLastOpenChatIsRememberedAndOpenedAgain() = runBlocking {
        chat("kept", transcript = "Still here")
        onMain { conversation().open(Chat("kept", "", "m")) }
        assertEquals("kept", session.lastChat)
        val restarted = conversation()
        onMain { restarted.reopen(session.lastChat!!) }
        withTimeout(5_000) { while (restarted.lines.isEmpty()) delay(50) }
        assertEquals("kept", restarted.current?.id)
        assertEquals(listOf("Still here"), restarted.lines.map { it.text })
    }

    @Test fun aChatTheServerNoLongerHasIsForgottenAndTheNewChatStays() = runBlocking {
        session.rememberChat("deleted")
        val conversation = conversation()
        onMain { conversation.reopen("deleted") } // the fake server answers 404
        withTimeout(5_000) { while (session.lastChat != null) delay(50) }
        assertEquals(null, conversation.current)
    }

    @Test fun startingANewChatWhileReopeningWins() = runBlocking {
        server.createContext("/api/chats/late") { Thread.sleep(1_000); reply(it, """{"id":"late","title":"","model":"m"}""") }
        val conversation = conversation()
        onMain { conversation.reopen("late") }
        delay(200)
        onMain { conversation.newChat() }
        delay(1_500) // the chat's record arrived by now, after the person chose a new chat
        assertEquals(null, conversation.current)
        assertEquals(null, session.lastChat)
    }

    @Test fun aMessageTheServerRefusesIsHandedBack() = runBlocking {
        chat("c", transcript = "Hi")
        val conversation = conversation()
        onMain { conversation.open(Chat("c", "", "m")) }
        withTimeout(5_000) { while (conversation.lines.isEmpty()) delay(50) }
        answers["c"] = 500 to "{}"
        val delivered = CompletableDeferred<Boolean>()
        onMain { conversation.send("lost?") { delivered.complete(it) } }
        assertEquals(false, withTimeout(5_000) { delivered.await() })
        assertEquals(listOf("Hi"), conversation.lines.map { it.text })
        assertEquals(false, conversation.busy)
        assertTrue(conversation.accepts)
    }

    @Test fun aMessageSentWhileAReplyRunsWaitsUntilTheModelReadsIt() = runBlocking {
        chat("c", transcript = "Hi", running = true)
        val conversation = conversation()
        onMain { conversation.open(Chat("c", "", "m", running = true)) }
        withTimeout(5_000) { while (conversation.lines.isEmpty()) delay(50) }
        answers["c"] = 202 to """{"pending_id":"p1"}"""
        chat("c", transcript = "Hi", running = true, more = ""","pending":[{"id":"p1","text":"and this"}]""")
        onMain {
            conversation.send("and this")
            assertEquals(false, conversation.accepts) // the next one waits until the server has this one
        }
        withTimeout(5_000) { while (!conversation.accepts) delay(50) }
        assertEquals(listOf(Pending("p1", "and this")), conversation.pending)
        assertEquals(listOf("Hi"), conversation.lines.map { it.text })
        // The model reads it: it leaves the waiting ones for the transcript.
        chat("c", transcript = "Hi, both", running = true)
        push("c", """{"kind":"pending_delivered"}""")
        withTimeout(5_000) { while (conversation.pending.isNotEmpty()) delay(50) }
        assertEquals(listOf("Hi, both"), conversation.lines.map { it.text })
    }

    @Test fun aLongTranscriptIsReadToItsEnd() = runBlocking {
        val total = 1_200
        server.createContext("/api/chats/long/messages") { exchange ->
            val after = Regex("after=(\\d+)").find(exchange.requestURI.query)!!.groupValues[1].toInt()
            reply(exchange, (after + 1..minOf(after + 1_000, total)).joinToString(",", """{"messages":[""", "]}") { """{"seq":$it,"role":"user","text":"$it"}""" })
        }
        assertEquals((1..total).map(Int::toString), Chats.lines(session.http, "long").map { it.text })
    }

    @Test fun aNewChatStartsFromTheUsualSetupWithTheToolsThatStillExist() = runBlocking {
        val created = CompletableDeferred<String>()
        server.createContext("/api/chats") { created.complete(it.requestBody.reader().readText()); reply(it, """{"id":"new","title":"","model":"m"}""") }
        server.createContext("/api/chats/draft/tools") { reply(it, """{"builtins":[{"group":"web"}]}""") }
        server.createContext("/api/chats/skills") { reply(it, """{"skills":[]}""") }
        val conversation = conversation(usual = Setup("s", "Mine", switches = Switches(builtinsOff = listOf("web", "gone"))))
        onMain { conversation.useUsual(); conversation.send("hello") }
        val switches = org.json.JSONObject(withTimeout(5_000) { created.await() }).getJSONObject("switches")
        assertEquals(listOf("web"), switches.texts("builtins_off"))
    }

    private fun conversation(usual: Setup? = null) = Conversation(session, list, feedback, scope, local = { emptyList() }, localWork = { false }, usual = { usual })

    private suspend fun onMain(block: () -> Unit) = kotlinx.coroutines.withContext(main) { block() }

    /** A chat on the fake server: its record, its transcript (one reply) and its live events, held open after them. */
    private fun chat(id: String, transcript: String, transcriptDelayMs: Long = 0, events: List<String> = emptyList(), running: Boolean = false, more: String = "") {
        listOf("/api/chats/$id", "/api/chats/$id/messages").forEach { runCatching { server.removeContext(it) } }
        server.createContext("/api/chats/$id") { exchange ->
            reply(exchange, """{"id":"$id","title":"","model":"m","running":$running$more}""")
        }
        server.createContext("/api/chats/$id/messages") { exchange ->
            Thread.sleep(transcriptDelayMs)
            val (code, answer) = answers[id] ?: (202 to "{}")
            if (exchange.requestMethod == "POST") reply(exchange, answer, code) else reply(exchange, """{"messages":[{"seq":1,"role":"assistant","text":"$transcript"}]}""")
        }
        if (pushed.putIfAbsent(id, LinkedBlockingQueue(events)) == null) server.createContext("/api/chats/$id/events") { stream(it, pushed.getValue(id)) }
    }

    /** What a chat answers to a message sent to it: the code and the body. */
    private val answers = ConcurrentHashMap<String, Pair<Int, String>>()

    /** Events a chat's open stream sends next. */
    private val pushed = ConcurrentHashMap<String, LinkedBlockingQueue<String>>()

    private fun push(id: String, event: String) = pushed.getValue(id).put(event)

    private fun reply(exchange: com.sun.net.httpserver.HttpExchange, body: String, code: Int = 200) {
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    /** Sends [events] as they come, with heartbeats between, as LocalAI keeps a chat's stream open. */
    private fun stream(exchange: com.sun.net.httpserver.HttpExchange, events: LinkedBlockingQueue<String>) {
        exchange.sendResponseHeaders(200, 0)
        runCatching {
            exchange.responseBody.use { out ->
                repeat(300) {
                    out.write((events.poll(100, TimeUnit.MILLISECONDS)?.let { "data: $it\n\n" } ?: ": heartbeat\n\n").toByteArray())
                    out.flush()
                }
            }
        }
    }
}

/** SharedPreferences in memory, for tests. */
class Prefs : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): Map<String, *> = values.toMap()
    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) = values[key] as Set<String>? ?: defValues
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners += listener }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners -= listener }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { changes[key] = values }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value }
        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        override fun remove(key: String) = apply { changes[key] = null }
        override fun clear() = apply { values.keys.forEach { changes[it] = null } }
        override fun commit() = true.also { apply() }
        override fun apply() {
            changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            changes.keys.forEach { key -> listeners.forEach { it.onSharedPreferenceChanged(this@Prefs, key) } }
        }
    }
}
