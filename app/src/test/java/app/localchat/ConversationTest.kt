package app.localchat

import android.content.SharedPreferences
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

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

    private fun conversation() = Conversation(session, list, feedback, scope, local = { emptyList() }, localWork = { false })

    private suspend fun onMain(block: () -> Unit) = kotlinx.coroutines.withContext(main) { block() }

    /** A chat on the fake server: its record, its transcript (one reply) and its live events, held open after them. */
    private fun chat(id: String, transcript: String, transcriptDelayMs: Long = 0, events: List<String> = emptyList(), running: Boolean = false) {
        listOf("/api/chats/$id", "/api/chats/$id/messages").forEach { runCatching { server.removeContext(it) } }
        server.createContext("/api/chats/$id") { exchange ->
            reply(exchange, """{"id":"$id","title":"","model":"m","running":$running}""")
        }
        server.createContext("/api/chats/$id/messages") { exchange ->
            Thread.sleep(transcriptDelayMs)
            reply(exchange, """{"messages":[{"seq":1,"role":"assistant","text":"$transcript"}]}""")
        }
        if (pushed.putIfAbsent(id, LinkedBlockingQueue(events)) == null) server.createContext("/api/chats/$id/events") { stream(it, pushed.getValue(id)) }
    }

    /** Events a chat's open stream sends next. */
    private val pushed = ConcurrentHashMap<String, LinkedBlockingQueue<String>>()

    private fun push(id: String, event: String) = pushed.getValue(id).put(event)

    private fun reply(exchange: com.sun.net.httpserver.HttpExchange, body: String) {
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(200, bytes.size.toLong())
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
