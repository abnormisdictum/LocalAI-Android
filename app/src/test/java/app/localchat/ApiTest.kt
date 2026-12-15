package app.localchat

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress

/** Runs Api against a tiny fake LocalAI server on localhost. */
class ApiTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        reply("/v1/models", 200, """{"object":"list","data":[{"id":"llama-3"},{"id":"qwen"}]}""")
        reply(
            "/v1/chat/completions", 200,
            listOf(
                """data: {"choices":[{"delta":{"role":"assistant","content":null}}]}""",
                """data: {"choices":[{"delta":{"content":"Hel"}}]}""",
                ": keep-alive",
                """data: {"choices":[{"delta":{"content":"lo"}}]}""",
                "data: [DONE]",
                """data: {"choices":[{"delta":{"content":"ignored"}}]}""",
            ).joinToString("\n\n"),
        )
        reply("/elsewhere/v1/models", 302, "", "Location" to "http://example.com/")
        start()
    }
    private val config = ServerConfig("http://127.0.0.1:${server.address.port}/", "secret", "llama-3")

    @After fun stop() = server.stop(0)

    @Test fun listsModels() = assertEquals(listOf("llama-3", "qwen"), Api.models(config))

    @Test fun streamsReplyUntilDone() = runBlocking {
        assertEquals(listOf("Hel", "lo"), Api.chat(config, listOf(Message("user", "hi"))).toList())
    }

    @Test fun neverFollowsRedirects() {
        assertThrows(IOException::class.java) { Api.models(config.copy(baseUrl = config.baseUrl + "elsewhere")) }
    }

    @Test fun rejectsNonHttpAddresses() {
        assertThrows(IllegalArgumentException::class.java) { Api.endpoint("file:///etc", "models") }
    }

    @Test fun conversationRoundTrips() {
        val conversation = Conversation("id1", "Title", listOf(Message("user", "a"), Message("assistant", "b")))
        assertEquals(conversation, Json.conversationFromJson(Json.conversationToJson(conversation)))
    }

    private fun HttpServer.reply(path: String, status: Int, body: String, header: Pair<String, String>? = null) =
        createContext(path) { exchange ->
            assertEquals("Bearer secret", exchange.requestHeaders.getFirst("Authorization"))
            header?.let { exchange.responseHeaders.add(it.first, it.second) }
            exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else 0)
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
}
