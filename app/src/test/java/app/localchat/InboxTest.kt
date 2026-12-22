package app.localchat

import app.localchat.ui.Screens
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The inbox against a fake LocalAI: what it holds, what is told on the phone, and how it is kept up to date. */
class InboxTest {
    @Volatile private var news = """{"notifications":[]}"""
    @Volatile private var approvals = """{"approvals":[]}"""
    @Volatile private var changes = "[]"
    @Volatile private var answerCode = 200

    /** "" ends the event stream; anything else is sent as an event. */
    private val events = LinkedBlockingQueue<String>()
    private val asked = CopyOnWriteArrayList<String>()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { call ->
            val path = call.requestURI.path
            asked += "${call.requestMethod} $path " + call.requestBody.reader().readText()
            if (path.endsWith("/events")) {
                call.sendResponseHeaders(200, 0)
                runCatching {
                    while (true) {
                        val event = events.poll(100, TimeUnit.MILLISECONDS)
                        if (event == "") break
                        call.responseBody.write((event?.let { "data: $it\n\n" } ?: ": still here\n\n").toByteArray())
                        call.responseBody.flush()
                    }
                }
                call.close()
                return@createContext
            }
            val text = when (path) {
                "/api/notifications" -> news
                "/api/chats/approvals" -> approvals
                "/api/chats/changes" -> changes
                else -> "{}"
            }.toByteArray()
            call.sendResponseHeaders(if (call.requestMethod == "POST") answerCode else 200, text.size.toLong())
            call.responseBody.use { it.write(text) }
        }
        start()
    }
    private val config = ServerConfig("http://127.0.0.1:${server.address.port}", "", "m")
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val feedback = Feedback(scope) { false }

    @After fun stop() {
        scope.cancel()
        main.close()
        server.stop(0)
    }

    private fun item(id: Long, more: String = "") = """{"id":$id,"title":"Item $id"$more}"""

    @Test fun newsKnowsItsChatAndAnApprovalShowsOnlyAsAnAsk() {
        val news = Mails.news(JSONObject("""{"notifications":[
            ${item(3, ""","code":"approval.waiting"""")},
            ${item(2, ""","link":"/app/chats/ab-1","source":"trigger","kind":"needs_attention"""")},
            ${item(1, ""","link":"/app/models","read":true,"code":"updates.run","params":{"progress":140}""")}]}"""))
        assertEquals(listOf(2L, 1L), news.map(News::id))
        assertEquals("ab-1", news[0].chat)
        assertTrue(news[0].automated && news[0].waiting)
        assertNull(news[1].chat)
        assertEquals(100, news[1].progress)
        assertEquals(1, Mail(news).count)
    }

    @Test fun aLinkOnlyEverLeadsToTheServersOwnPages() {
        assertEquals(config.baseUrl + "/app/models", Mails.webPage(config, "/app/models"))
        listOf("https://elsewhere.example/app/", "//elsewhere.example", "", "/api/settings", "/app/\\elsewhere").forEach { assertNull(it, Mails.webPage(config, it)) }
    }

    @Test fun everythingIsToldOnce() {
        val ask = Ask("a", "", "")
        val told = Told(last = 5, asks = setOf("gone"))
        val mail = Mail(listOf(News(7, "", read = true), News(6, ""), News(5, ""), News(8, "", progress = 10)), listOf(ask))
        assertEquals(listOf(6L), told.news(mail).map(News::id))
        assertEquals(listOf(ask), told.asks(mail))
        assertEquals(Told(8, setOf("a")), told.and(mail))
        assertTrue(told.and(mail).let { it.news(mail).isEmpty() && it.asks(mail).isEmpty() })
    }

    @Test fun approvalsAndProposalsWaitTogether() = runBlocking {
        approvals = """{"approvals":[{"id":"x/1","workflow_name":"Weekly report","step_title":"Send","message":"Shall I?","inputs":{"to":"#team"}},{"id":"y","can_answer":false}]}"""
        changes = """[{"id":"c","kind":"memory","status":"pending","summary":"Likes tea","source":{"chat":"k"}},{"id":"d","kind":"delivery","status":"pending"}]"""
        val asks = Asks.waiting(config)
        assertEquals("Weekly report: Send", asks[0].title)
        assertEquals("Shall I?\nto: #team", asks[0].text)
        assertEquals("/api/chats/approvals/x%2F1/approve", asks[0].yes?.path)
        assertTrue(asks[1].yes == null && asks[1].no == null)
        assertEquals("k", asks[2].chat)
        assertFalse(asks[2].web)
        assertTrue(asks[3].web)
    }

    @Test fun theInboxIsReadOnConnectingAndOnEachEventAndNeverInBetween() = runBlocking {
        val seen = CopyOnWriteArrayList<Mail>()
        val following = scope.launch { Mails.follow(config).collect(seen::add) }
        until { seen.size == 1 }
        delay(700) // several of the server's signs of life pass
        assertEquals(1, reads())
        news = """{"notifications":[${item(1)}]}"""
        events.put("""{"kind":"notification"}""")
        until { seen.size == 2 }
        assertEquals(listOf(1L), seen.last().news.map(News::id))
        assertEquals(2, reads())
        following.cancel()
    }

    @Test fun aDroppedConnectionIsMadeAgainAtOnceWhenTheNetworkIsBack() = runBlocking {
        val online = Channel<Unit>(Channel.CONFLATED)
        val down = CopyOnWriteArrayList<Exception>()
        val seen = CopyOnWriteArrayList<Mail>()
        val following = scope.launch { Mails.follow(config, online, onDown = down::add).collect(seen::add) }
        until { seen.size == 1 }
        events.put("")
        until { down.size == 1 }
        online.send(Unit)
        withTimeout(1_500) { while (seen.size < 2) delay(20) } // sooner than the wait of 2 seconds
        following.cancel()
    }

    @Test fun anAnswerThatDoesNotArriveBringsTheAskBack() = runBlocking {
        approvals = """{"approvals":[{"id":"x","workflow_name":"Report"}]}"""
        val inbox = Inbox(Session(Settings(Prefs()).apply { save(config) }), scope, feedback) {}
        withContext(main) { inbox.load() }
        answerCode = 500
        withContext(main) { inbox.answer(inbox.mail.asks.single(), yes = true); assertTrue(inbox.mail.asks.isEmpty()) }
        until { feedback.error != null && inbox.mail.asks.size == 1 }
        answerCode = 200
        approvals = """{"approvals":[]}"""
        withContext(main) { inbox.answer(inbox.mail.asks.single(), yes = false) }
        until { asked.any { it.startsWith("POST /api/chats/approvals/x/reject") } && inbox.mail.asks.isEmpty() }
        assertNull(feedback.error)
    }

    @Test fun backWalksTheWayThePersonCame() {
        val settings = listOf(Screens.MORE, Screens.SETTINGS, Screens.API_KEYS).fold(listOf(Screens.CHAT), Screens::walk)
        assertEquals(listOf(Screens.CHAT, Screens.MORE, Screens.SETTINGS, Screens.API_KEYS), settings)
        assertEquals(listOf(Screens.CHAT, Screens.MORE, Screens.SETTINGS), Screens.walk(settings, Screens.SETTINGS))
        assertEquals(listOf(Screens.CHAT, Screens.LIBRARY), Screens.walk(settings, Screens.LIBRARY))
        assertEquals(listOf(Screens.CHAT), Screens.walk(settings, Screens.CHAT))
    }

    private fun reads() = asked.count { it.startsWith("GET /api/notifications ") }

    private suspend fun until(done: () -> Boolean) = withTimeout(5_000) { while (!done()) delay(20) }
}
