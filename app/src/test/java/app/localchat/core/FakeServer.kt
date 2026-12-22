package app.localchat.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.junit.rules.ExternalResource

/** A tiny server on localhost for one test. A path without an answer is "404". */
class FakeServer : ExternalResource() {
    private val threads = Executors.newCachedThreadPool() // a live stream must not hold up other requests
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = threads }
    val config = ServerConfig("http://127.0.0.1:${server.address.port}/", "secret", "")
    val http = Http(config)

    override fun before() = server.start()

    override fun after() {
        server.stop(0)
        threads.shutdownNow()
    }

    fun on(path: String, answer: (HttpExchange) -> Unit) {
        server.createContext(path) { exchange -> exchange.use(answer) }
    }

    /** What was sent to the paths that have a plain answer. */
    val sent = CopyOnWriteArrayList<String>()

    /** Answers [path] with [text]. */
    fun on(path: String, text: String, status: Int = 200) = on(path) { it.requestBody.readBytes().decodeToString().takeIf(String::isNotEmpty)?.let(sent::add); it.say(text, status) }
}

fun HttpExchange.say(text: String, status: Int = 200) {
    sendResponseHeaders(status, 0)
    write(text)
}

/** More of an answer that has begun. */
fun HttpExchange.write(text: String) {
    responseBody.write(text.toByteArray())
    responseBody.flush()
}

/** Keeps an event stream open for [seconds], with heartbeats: the desktop's Java, unlike Android, can't close a connection in the middle of a read. */
fun HttpExchange.stayOpen(seconds: Int = 5) = repeat(seconds * 10) {
    Thread.sleep(100)
    write(": beat\n\n")
}
