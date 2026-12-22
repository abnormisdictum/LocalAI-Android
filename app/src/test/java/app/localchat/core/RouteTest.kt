package app.localchat.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.ConnectException
import java.util.Collections

/** Which of a server's two addresses is used, and that a stranger at the home address never sees the key. */
class RouteTest {
    @get:Rule val home = FakeServer()
    @get:Rule val away = FakeServer()
    private val both get() = Http(home.config.copy(away = away.config.baseUrl))

    /** An address where nobody listens. */
    private val nowhere = "http://127.0.0.1:1"

    @Test fun homeIsUsedWhenLocalAIAnswersThere() = runBlocking {
        home.on("/api/branding", """{"instance_name":"LocalAI"}""")
        home.on("/x", """{"at":"home"}""")
        assertEquals("home", both.get("/x").getString("at"))
        assertTrue(both.url("/y").toString().startsWith(home.config.baseUrl))
    }

    @Test fun aStrangerAtTheHomeAddressNeverGetsTheKey() = runBlocking {
        val keys = Collections.synchronizedList(mutableListOf<String?>())
        home.on("/") { keys += it.requestHeaders.getFirst("Authorization"); it.say("<html>A printer</html>") }
        away.on("/x", """{"at":"away"}""")
        assertEquals("away", both.get("/x").getString("at"))
        assertEquals(listOf(null), keys)
    }

    @Test fun awayIsUsedWhenHomeDoesNotAnswer() = runBlocking {
        away.on("/x", """{"at":"away"}""")
        assertEquals("away", Http(away.config.copy(baseUrl = nowhere, away = away.config.baseUrl)).get("/x").getString("at"))
    }

    @Test fun nobodyAnywhereIsAFailure() {
        assertThrows(ConnectException::class.java) { runBlocking { Http(ServerConfig(nowhere, "", "", away = "http://127.0.0.1:2")).get("/x") } }
        assertThrows(ConnectException::class.java) { runBlocking { Http(ServerConfig(nowhere, "", "")).get("/x") } }
    }

    @Test fun aBodyIsSentWithItsHeaders() = runBlocking {
        home.on("/api/branding", """{"instance_name":"LocalAI"}""")
        home.on("/x") { it.say("""{"type":"${it.requestHeaders.getFirst("Content-Type")}","length":${it.requestBody.readBytes().size}}""") }
        val answer = both.post("/x", org.json.JSONObject().put("a", 1))
        assertEquals("application/json", answer.getString("type"))
        assertEquals(7, answer.getInt("length"))
    }
}
