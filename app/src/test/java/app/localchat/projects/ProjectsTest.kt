package app.localchat.projects

import app.localchat.chat.Prefs
import app.localchat.chat.Tools
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.ServerError
import app.localchat.talk.TalkSettings
import app.localchat.talk.TalkStore
import app.localchat.talk.TalkThreads
import app.localchat.talk.Target
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Projects against a small fake LocalAI that keeps its projects in memory, and Talk finding its Voice project there. */
class ProjectsTest {
    /** The fake server's projects, by id, as JSON. */
    private val projects = linkedMapOf<String, JSONObject>()
    private val seen = mutableListOf<String>()
    private var off = false

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            val call = "${exchange.requestMethod} ${exchange.requestURI.rawPath}"
            synchronized(seen) { seen += listOf(call, body).filter(String::isNotEmpty).joinToString(" ") }
            val (code, text) = answer(call, body)
            exchange.sendResponseHeaders(code, if (text.isEmpty()) -1 else 0)
            exchange.responseBody.use { it.write(text.toByteArray()) }
        }
        start()
    }
    private val http = Http(ServerConfig("http://127.0.0.1:${server.address.port}", "", "llama-3"))

    @After fun stop() = server.stop(0)

    /** The project the gardener's chat is in; the agent itself is in p9. */
    private var gardenersOld = "p9"

    private fun answer(call: String, body: String): Pair<Int, String> {
        val base = "/api/chats/projects"
        val id = call.substringAfter("$base/", "").substringBefore('/')
        return when {
            off && call.contains(base) -> 409 to """{"error":{"message":"projects are not available","type":"projects_off"}}"""
            call == "GET $base" -> 200 to JSONObject().put("projects", projects.values.toList()).toString()
            call == "POST $base" -> {
                val made = JSONObject(body).put("id", "p${projects.size + 1}").put("status", "active")
                projects[made.getString("id")] = made
                200 to made.toString()
            }
            call == "GET /api/chats/agents/a1" -> 200 to """{"id":"a1","name":"Gardener","project_id":"p9"}"""
            call == "GET /api/chats/c1" -> 200 to """{"id":"c1","title":"Roses","agent_id":"a1","project_id":"$gardenersOld","updated":"${java.time.OffsetDateTime.now()}"}"""
            call == "POST /api/chats" -> 200 to JSONObject(body).put("id", "c1").put("title", "").toString()
            id.isNotEmpty() && id !in projects -> 404 to """{"error":"not found"}"""
            call == "GET $base/$id" -> 200 to projects.getValue(id).toString()
            call == "POST $base/$id/restore" -> 200 to projects.getValue(id).put("status", "active").toString()
            call == "PATCH $base/$id" -> 200 to JSONObject(body).put("id", id).toString()
            else -> 200 to "{}"
        }
    }

    private fun add(id: String, name: String, status: String = "active") {
        projects[id] = JSONObject().put("id", id).put("name", name).put("status", status)
    }

    @Test fun attachedToolsMustStayInsideALimit() {
        val limit = ToolLists(skills = listOf("pdf"), collections = emptyList())
        val attached = ToolLists(skills = listOf("pdf", "web"), collections = listOf("docs"))
        // An empty limit is no limit: only "web" is outside.
        assertEquals(listOf("web"), attached.outside(limit))
        assertEquals(3, attached.count)
    }

    @Test fun toolListsGoAndComeBackAsTheServerNamesThem() {
        val lists = ToolLists(skills = listOf("a"), addons = listOf("b"), connectors = listOf("c"), mcpServers = listOf("d"), collections = listOf("e"))
        val json = lists.json()
        assertEquals(setOf("skills", "addons", "connectors", "mcp_servers", "collections"), json.keys().asSequence().toSet())
        assertEquals(lists, ToolLists.of(json))
        assertEquals(ToolLists(), ToolLists.of(null))
    }

    @Test fun memoryFileNamesFollowTheServersRule() {
        assertTrue(Projects.validMemoryName("people.md"))
        assertTrue(Projects.validMemoryName("2026_q1-notes.md"))
        assertFalse(Projects.validMemoryName("People.md"))
        assertFalse(Projects.validMemoryName("notes.txt"))
        assertFalse(Projects.validMemoryName("../x.md"))
    }

    @Test fun projectsSwitchedOffAreNotAnError() {
        assertTrue(Projects.isOff(ServerError(409, """{"error":{"message":"projects are not available","type":"projects_off"}}""")))
        assertTrue(Projects.isOff(ServerError(403, "forbidden")))
        assertFalse(Projects.isOff(ServerError(409, "busy")))
        assertFalse(Projects.isOff(ServerError(500, "projects_off")))
    }

    // Saving uses PATCH, which only Android's HttpURLConnection sends; making one sends the same body.
    @Test fun readsAndMakesAProject() = runBlocking {
        add("p1", "Garden")
        assertEquals(listOf(Project("p1", "Garden")), Projects.list(http))
        val made = Projects.create(http, " Shed ", "Tools", ToolLists(collections = listOf("docs")), ToolLists())
        assertEquals(Project("p2", "Shed", "Tools", limit = ToolLists(collections = listOf("docs"))), made)
        val sent = JSONObject(seen.single { it.startsWith("POST /api/chats/projects ") }.substringAfter("projects "))
        assertEquals(listOf("Shed", "Tools", "docs"), listOf(sent.getString("name"), sent.getString("description"), sent.getJSONObject("defaults").getJSONArray("collections").getString(0)))
    }

    @Test fun movesAndPullsAChat() = runBlocking {
        Projects.move(http, "c1", "p1")
        Projects.pull(http, "c1", listOf("p2", "p3"))
        assertTrue("PUT /api/chats/c1/project {\"project_id\":\"p1\"}" in seen)
        assertTrue("PUT /api/chats/c1/projects {\"project_ids\":[\"p2\",\"p3\"]}" in seen)
    }

    private fun talk(store: TalkStore) = TalkThreads(store, TalkSettings(serverUrl = http.config.baseUrl, model = "llama-3"))

    @Test fun talkFollowsItsVoiceProjectAfterARename() = runBlocking {
        val store = TalkStore(Prefs())
        add("p1", "Voice")
        talk(store).create(Target("llama-3"), "llama-3")
        projects.getValue("p1").put("name", "Talks")
        add("p2", "Voice")
        talk(store).create(Target("llama-3"), "llama-3")
        assertEquals(2, seen.count { it.startsWith("POST /api/chats ") && "\"project_id\":\"p1\"" in it })
    }

    @Test fun talkRestoresAnArchivedVoiceProject() = runBlocking {
        val store = TalkStore(Prefs())
        add("p1", "Voice")
        talk(store).create(Target("llama-3"), "llama-3")
        projects.getValue("p1").put("status", "archived")
        talk(store).create(Target("llama-3"), "llama-3")
        assertTrue(seen.any { it.startsWith("POST /api/chats/projects/p1/restore") })
        assertEquals("active", projects.getValue("p1").getString("status"))
    }

    @Test fun talkMakesANewVoiceProjectAfterADelete() = runBlocking {
        val store = TalkStore(Prefs())
        add("p1", "Voice")
        talk(store).create(Target("llama-3"), "llama-3")
        projects.remove("p1")
        talk(store).create(Target("llama-3"), "llama-3")
        assertEquals("Voice", projects.getValue("p1").getString("name"))
        assertEquals(1, seen.count { it.startsWith("POST /api/chats/projects {") })
    }

    @Test fun aTalkWithAnAgentOfAnotherProjectStaysThereAndIsStillListed() = runBlocking {
        val store = TalkStore(Prefs())
        val talk = talk(store)
        assertEquals(emptyList<String>(), talk.list().map { it.id })
        talk.create(Target("", "a1", "Gardener"), "llama-3")
        assertTrue(seen.none { it.startsWith("POST /api/chats ") && "project_id" in it })
        assertEquals(listOf("Roses"), talk.list().map { it.title })
        assertEquals(listOf("c1"), store.apart(http.config.baseUrl))
    }

    @Test fun aTalkStartsAnewOnceItsAgentMoved() = runBlocking {
        val talk = talk(TalkStore(Prefs()))
        val target = Target("", "a1", "Gardener")
        talk.remember(target, talk.create(target, "llama-3"))
        assertEquals("c1", talk.recent(target)?.id)
        gardenersOld = "p8"
        assertEquals(null, talk.recent(target))
    }

    @Test fun talkStillStartsWhenProjectsAreOff() = runBlocking {
        off = true
        val chat = talk(TalkStore(Prefs())).create(Target("llama-3"), "llama-3")
        assertEquals("c1", chat.id)
    }
}
