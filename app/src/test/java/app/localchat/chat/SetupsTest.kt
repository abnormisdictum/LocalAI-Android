package app.localchat.chat

import app.localchat.Session
import app.localchat.core.ServerConfig
import app.localchat.settings.Settings
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The setups file against a fake LocalAI that checks versions, as the real one does. */
class SetupsTest {
    private var data = JSONObject("""{"setups":[{"id":"daily","name":"Daily","model":"m","tools":{"builtins_off":["web"]}}],"default":"daily"}""")
    private var version = 1L

    /** Runs before a write is checked: another device may change the file then. */
    private var before: () -> Unit = {}

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/chats/wellknown/setups") { exchange ->
            var code = 200
            if (exchange.requestMethod == "PUT") {
                before()
                before = {}
                if (exchange.requestHeaders.getFirst("If-Match") == "\"$version\"") {
                    data = JSONObject(exchange.requestBody.reader().readText()).getJSONObject("values")
                    version++
                } else code = 409
            }
            val bytes = JSONObject().put("data", data).put("version", version).toString().toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val setups = SetupList(Session(Settings(Prefs()).apply { save(ServerConfig("http://127.0.0.1:${server.address.port}", "", "m")) }))

    @After fun stop() = server.stop(0)

    @Test fun setupsAreReadWithTheirDefault() = runBlocking {
        setups.load()
        assertEquals(Setup("daily", "Daily", "m", switches = Switches(builtinsOff = listOf("web"))), setups.default)
    }

    @Test fun aNewOneGetsAFreeNameAndId() = runBlocking {
        val saved = setups.add(Setup("", "daily", "m"))
        assertEquals("daily-2" to "daily 2", saved.id to saved.name)
        assertEquals(listOf("Daily", "daily 2"), setups.all.map(Setup::name))
        assertEquals("setup", setups.add(Setup("", "日常")).id)
    }

    @Test fun aChangeMadeElsewhereMeanwhileIsKept() = runBlocking {
        before = {
            data = JSONObject("""{"setups":[{"id":"daily","name":"Daily"},{"id":"web","name":"From the web"}],"default":""}""")
            version++
        }
        setups.rename(Setup("daily", "Daily"), "Every day")
        assertEquals(listOf("Every day", "From the web"), setups.all.map(Setup::name))
    }

    @Test fun deletingTheDefaultLeavesNone() = runBlocking {
        setups.load()
        setups.delete(setups.default!!)
        assertEquals(emptyList<Setup>(), setups.all)
        assertEquals("", data.getString("default"))
    }

    @Test fun aServerWithoutSetupsOffersNone() = runBlocking {
        server.removeContext("/api/chats/wellknown/setups")
        setups.load()
        assertEquals(false, setups.available)
    }
}
