package app.localchat.core

import app.localchat.ServerConfig
import app.localchat.ServerError
import app.localchat.Upload
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

/** The network core against a tiny server on localhost. */
class HttpTest {
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = threads; start() }
    private val http = Http(ServerConfig("http://127.0.0.1:${server.address.port}/", "secret", ""))

    @After fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    private fun on(path: String, answer: (HttpExchange) -> Unit) = server.createContext(path) { exchange -> exchange.use(answer) }

    private fun HttpExchange.say(text: String, status: Int = 200) {
        sendResponseHeaders(status, 0)
        responseBody.write(text.toByteArray())
        responseBody.flush()
    }

    private fun HttpExchange.beat() {
        responseBody.write(": beat\n\n".toByteArray())
        responseBody.flush()
    }

    @Test fun sendsTheKeyAndTheVersionAndReadsTheAnswer() = runBlocking {
        on("/thing") { it.say("""{"key":"${it.requestHeaders.getFirst("Authorization")}","match":${it.requestHeaders.getFirst("If-Match")},"got":${it.requestBody.reader().readText()}}""") }
        val answer = http.put("/thing", JSONObject().put("a", 1), version = 7)
        assertEquals("Bearer secret", answer.text("key"))
        assertEquals("7", answer.text("match"))
        assertEquals(1, answer.getJSONObject("got").getInt("a"))
    }

    @Test fun anEmptyAnswerIsAnEmptyObject() = runBlocking {
        on("/gone") { it.sendResponseHeaders(204, -1) }
        assertEquals(0, http.delete("/gone").length())
    }

    @Test fun aRefusalCarriesTheServersOwnWords() {
        on("/no") { it.say("""{"error":{"message":"not yours","type":"denied"}}""", 403) }
        val refused = assertThrows(ServerError::class.java) { runBlocking { http.get("/no") } }
        assertEquals("Not yours.", refused.said)
    }

    @Test fun aRequestThatTakesTooLongIsClosedAtOnce() {
        on("/slow") { Thread.sleep(5_000) }
        val took = measureTimeMillis { assertThrows(TimeoutCancellationException::class.java) { runBlocking { withTimeout(300) { http.get("/slow") } } } }
        assertTrue("took $took ms", took < 2_000)
    }

    @Test fun nothingLeavesTheServer() {
        assertThrows(IllegalArgumentException::class.java) { http.url("@elsewhere.org/x") }
        assertThrows(IllegalArgumentException::class.java) { Http(ServerConfig("file:///etc", "", "")).url("/x") }
        assertEquals("/a/b%2F..%20c?q=1%262", Http.query(Http.path("/a", "b/.. c"), "q" to "1&2", "left" to null))
    }

    @Test fun aFormKeepsNamesInsideTheirQuotes() = runBlocking {
        var body = ""
        on("/form") { body = it.requestBody.reader().readText(); it.say("{}") }
        val file = Upload("a\"\r\nX: 1.txt", "text/plain\r\nY: 2") { "hello".byteInputStream() }
        http.call("POST", "/form", Body.Form(mapOf("text" to "hi"), listOf("files" to file), "B")) { }
        assertEquals(
            "--B\r\nContent-Disposition: form-data; name=\"text\"\r\n\r\nhi\r\n" +
                "--B\r\nContent-Disposition: form-data; name=\"files\"; filename=\"aX: 1.txt\"\r\nContent-Type: text/plainY: 2\r\n\r\nhello\r\n--B--\r\n",
            body,
        )
    }

    @Test fun eventsComeWithTheirIds() = runBlocking {
        on("/events") { it.say(": beat\n\nid: r.1\ndata: a\ndata: b\n\ndata: c\n\n") }
        assertEquals(listOf(Signal.Open, Signal.Event("r.1", "a\nb"), Signal.Event("", "c")), http.events("/events").toList())
    }

    @Test fun anOpenStreamGivesEachEventAsItComesAndClosesWhenLeft() = runBlocking {
        // With heartbeats: the desktop's Java, unlike Android, can't close a connection in the middle of a read.
        on("/events") { it.say("data: now\n\n"); repeat(50) { _ -> Thread.sleep(100); it.beat() } }
        val took = measureTimeMillis { assertEquals(2, http.events("/events").take(2).toList().size) }
        assertTrue("took $took ms", took < 2_000)
    }

    @Test fun aLostStreamGoesOnAfterTheLastEvent() = runBlocking {
        val asked = mutableListOf<String>()
        on("/events") { synchronized(asked) { asked += it.requestURI.query.orEmpty() }; it.say("id: r.${asked.size}\ndata: x\n\n") }
        val signals = http.live(pause = Pause(10, 20)) { after -> Http.query("/events", "after" to after.ifEmpty { null }) }.take(5).toList()
        assertEquals(listOf("Open", "Event", "Down", "Open", "Event"), signals.map { it::class.simpleName })
        assertEquals(listOf("", "after=r.1"), asked.take(2))
    }

    @Test fun aStreamNobodyWatchesIsNotMadeAgain() = runBlocking {
        val asked = AtomicInteger()
        on("/events") { asked.incrementAndGet(); it.say("data: x\n\n") }
        http.live(pause = Pause(10, 20)) { "/events" }.first { it is Signal.Event }
        Thread.sleep(200)
        assertEquals(1, asked.get())
    }

    @Test fun aStreamTheServerRefusesEnds() {
        val asked = AtomicInteger()
        on("/events") { it.say("{}", if (asked.incrementAndGet() == 1) 503 else 404) }
        assertThrows(ServerError::class.java) { runBlocking { http.live(pause = Pause(10, 20)) { "/events" }.collect { } } }
        assertEquals(2, asked.get())
    }

    @Test fun missingValuesAreNeverTheWordNull() {
        val json = JSONObject("""{"a":null,"n":3,"list":["x",null,{"b":1}],"on":{"p":true,"q":false}}""")
        assertEquals("", json.text("a"))
        assertNull(json.textOrNull("a"))
        assertEquals(3L, json.whole("n"))
        assertNull(json.number("a"))
        assertEquals(listOf("x"), json.texts("list"))
        assertEquals(1, json.objects("list").size)
        assertEquals(setOf("p"), json.switchedOn("on"))
        assertFalse(json.has("gone"))
    }

    @Test fun aFileThatIsTooLargeIsRefused() {
        assertEquals(3, "abc".byteInputStream().all(3).size)
        assertEquals(2, "abc".byteInputStream().start(2).size)
        assertThrows(IllegalStateException::class.java) { "abcd".byteInputStream().all(3) }
    }
}
