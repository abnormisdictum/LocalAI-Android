package app.localchat

import app.localchat.talk.Reply
import app.localchat.talk.ReplyPart
import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/** Runs the app's server calls against a tiny fake LocalAI on localhost. */
class ApiTest {
    /** Requests the fake server saw, as "METHOD path body". */
    private val seen = mutableListOf<String>()

    /** The headers of the last request (names match case-insensitively). */
    private var lastHeaders = Headers()
    private var lastQuery: String? = null

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        route("/v1/models") { """{"data":[{"id":"llama-3"},{"id":"qwen"}]}""" }
        route("/api/chats") { if (it.requestMethod == "POST") """{"id":"c1","title":"","model":"llama-3"}""" else """{"conversations":[{"id":"c1","title":"Hi","model":"llama-3"}]}""" }
        route("/api/chats/c1/messages") {
            if (it.requestMethod == "POST") """{"started":true}"""
            else """{"messages":[{"seq":1,"role":"user","text":"hi","attachments":[{"path":"/Chats/c1/a.png","name":"a.png","size":5,"mime":"image/png"}]},{"seq":2,"role":"checkpoint","text":"x"},{"seq":3,"role":"assistant","text":"Hello"}]}"""
        }
        route("/api/chats/c1/events") {
            listOf(
                """data: {"kind":"turn_start"}""",
                "id: r1.1\ndata: {\"kind\":\"text\",\"text\":\"Hel\"}",
                ": heartbeat",
                """data: {"kind":"tool_start","tool":{"name":"search","summary":"cats","call_id":"t1"}}""",
                """data: {"kind":"turn_end"}""",
            ).joinToString("\n\n", postfix = "\n\n")
        }
        route("/models/available") { """[{"name":"phi","size":"2GB","gallery":{"name":"localai"},"installed":false}]""" }
        route("/models/apply") { """{"uuid":"j1","status":"x"}""" }
        route("/models/jobs/j1") { """{"processed":true,"progress":100,"message":"completed","error":null}""" }
        route("/models/delete/my model") { """{"uuid":"j2"}""" }
        route("/models/jobs/j2") { """{"processed":true,"error":"model is in use"}""" }
        route("/api/chats/agents") { """{"agents":[{"id":"a1","name":"Helper","mcp_servers":["connector:m1"],"collections":["docs"],"memory":"own","builtins":["web"]}]}""" }
        route("/api/chats/agents/templates") { """{"templates":[{"id":"t1","name":"Writer","description":"Drafts text","instructions":"x"}]}""" }
        route("/api/chats/agents/builtin-grants") { """{"grants":[{"name":"web","title":"Web","description":"Search the web","sensitive":false}]}""" }
        route("/api/models/capabilities") { """{"data":[{"id":"llama-3","backend":"llama-cpp","capabilities":["chat"],"pinned":true},{"id":"qwen","disabled":true}]}""" }
        route("/system") { """{"loaded_models":[{"id":"llama-3"}]}""" }
        route("/backend/load") { "{}" }
        route("/api/chats/agents/a1") { """{"id":"a1"}""" }
        route("/api/chats/mcp-connectors/m1") { """{"id":"m1"}""" }
        route("/models/toggle-pinned/qwen/pin") { "{}" }
        route("/api/auth/api-keys") { if (it.requestMethod == "POST") """{"key":"lai-secret","id":"k2"}""" else """{"keys":[{"id":"k1","name":"script","keyPrefix":"lai-ab","createdAt":"2026-12-01T00:00:00Z","lastUsed":null,"disabled":false}]}""" }
        route("/api/collections") { """{"collections":["docs"],"count":1,"shared":[{"name":"u2/team","title":"team","owner":"Ann","role":"viewer"}],"embedding_model":"emb","embedding_model_installed":false,"search_mode":"semantic"}""" }
        route("/api/collections/docs/upload") { """{"status":"ok"}""" }
        route("/api/collections/docs/search") { """{"results":[{"content":"passage","similarity":0.8,"metadata":{"filename":"a.md"}}],"count":1}""" }
        route("/api/collections/docs/sources") { """{"sources":[{"url":"https://x.org","update_interval":120,"last_update":"0001-01-01T00:00:00Z"}],"count":1}""" }
        route("/api/collections/docs/entries/a.md") { """{"content":"text","chunk_count":2}""" }
        route("/api/collections/docs/reset") { """{"status":"ok"}""" }
        route("/api/chats/mcp-connectors") { """{"connectors":[{"id":"m1","name":"Search","transport":"http","url":"http://mcp","args":[],"enabled":true}]}""" }
        route("/api/chats/mcp-connectors/m1/test") { """{"ok":true,"tools":["find","read"],"tool_details":[{"name":"find","description":"Finds"},{"name":"read"}]}""" }
        route("/api/settings") { """{"threads":4,"watchdog_enabled":true,"vram_budget":"80%","galleries":[{"url":"x"}]}""" }
        route("/api/auth/status") { """{"authEnabled":true,"user":{"role":"user","permissions":{"agents":true,"collections":true,"connectors":false}}}""" }
        route("/api/features") { """{"chats":true,"agents":true,"collections":false}""" }
        route("/elsewhere/v1/models", status = 302) { "" }
        route("/api/chats/c2/messages") { """{"started":false,"pending_id":"p1"}""" }
        // A live stream, as LocalAI keeps it: a busy chat finishes its turn, then runs the message; the stream stays open.
        createContext("/api/chats/c2/events") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                listOf("text" to "Old", "turn_end" to "", "turn_start" to "", "text" to "Hi", "turn_end" to "").forEach { (kind, text) ->
                    out.write("data: {\"kind\":\"$kind\",\"text\":\"$text\"}\n\n".toByteArray())
                }
                out.flush()
                runCatching { repeat(100) { Thread.sleep(100); out.write(": heartbeat\n\n".toByteArray()); out.flush() } }
            }
        }
        // A busy chat: the message waits, then reaches the running turn; only what comes after that is its reply.
        route("/api/chats/c3/messages") { """{"started":false,"pending_id":"p3"}""" }
        createContext("/api/chats/c3/events") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                listOf(
                    """{"kind":"text","text":"Old"}""", """{"kind":"pending_delivered","ids":["p3"]}""", """{"kind":"text","text":"New"}""", """{"kind":"turn_end"}""",
                ).forEach { out.write("data: $it\n\n".toByteArray()) }
                out.flush()
                runCatching { repeat(100) { Thread.sleep(100); out.write(": heartbeat\n\n".toByteArray()); out.flush() } }
            }
        }
        executor = Executors.newCachedThreadPool() // the live stream must not hold up other requests
        start()
    }
    private val config = ServerConfig("http://127.0.0.1:${server.address.port}/", "secret", "llama-3")

    @After fun stop() = server.stop(0)

    @Test fun readsWhatTheUserMayDo() = runBlocking {
        val access = Access.load(config)
        assertEquals(false, access.admin)
        assertEquals(listOf(true, false, false), listOf("agents", "collections", "connectors").map(access::can))
    }

    @Test fun oldServersShowEverything() = runBlocking {
        assertEquals(Access.FULL, Access.load(config.copy(baseUrl = config.baseUrl + "elsewhere")))
    }

    @Test fun listsInstalledModels() = runBlocking { assertEquals(listOf("llama-3", "qwen"), Models.installed(config)) }

    @Test fun readsTheGalleryWithInstallIds() = runBlocking {
        assertEquals(GalleryModel("localai@phi", "phi", "", "2GB", false), Models.gallery(config).single())
    }

    @Test fun installsAndWaitsForTheJob() = runBlocking {
        val progress = mutableListOf<Double>()
        Models.install(config, "localai@phi") { progress += it }
        assertEquals(listOf(100.0), progress)
        assertTrue("POST /models/apply {\"id\":\"localai@phi\"}" in seen)
    }

    @Test fun failedJobBecomesAnError() {
        val error = assertThrows(IllegalStateException::class.java) { runBlocking { Models.remove(config, "my model") } }
        assertEquals("model is in use", error.message)
    }

    @Test fun chatsLiveOnTheServer() = runBlocking {
        assertEquals(listOf(Chat("c1", "Hi", "llama-3")), Chats.list(config))
        assertEquals("c1", Chats.create(config).id)
        assertEquals(listOf(Line("user", "hi", 1, listOf(Attached("a.png", "image/png", 5, "/Chats/c1/a.png"))), Line("assistant", "Hello", 3)), Chats.lines(config, "c1"))
    }

    @Test fun eventsComeTypedAfterTheConnection() = runBlocking {
        val events = ChatFeed.of(config, "c1").take(5).toList()
        assertEquals(
            listOf(ChatEvent.Connected(caughtUp = false), ChatEvent.TurnStart, ChatEvent.Text("Hel"), ChatEvent.Tool(Line("tool", "search: cats", call = "t1"), done = false), ChatEvent.TurnEnd),
            events,
        )
    }

    @Test fun anIdBelongsToItsOwnEventOnly() = runBlocking {
        val ids = Api.events(config, "/api/chats/c1/events").take(5).toList().filterIsInstance<Sse.Event>().map { it.id }
        assertEquals(listOf("", "r1.1", "", ""), ids)
    }

    @Test fun aDroppedStreamIsConnectedAgainAndResumesAfterTheLastEvent() = runBlocking {
        // c1's stream ends after its events: the feed says so, connects again and asks for what came after r1.1.
        val events = withTimeout(10_000) { ChatFeed.of(config, "c1").take(7).toList() }
        assertTrue(events[5] is ChatEvent.Dropped)
        assertEquals(ChatEvent.Connected(caughtUp = true), events[6])
        assertEquals("after=r1.1", lastQuery)
    }

    @Test fun aRefusedStreamEnds() {
        assertThrows(ServerError::class.java) { runBlocking { ChatFeed.of(config, "missing").toList() } }
    }

    @Test fun readsWhatTheServerDidWithAMessage() = runBlocking {
        assertEquals(Sent(started = true), Chats.send(config, "c1", "hi"))
        assertEquals(Sent(started = false, pendingId = "p1"), Chats.send(config, "c2", "hi"))
        assertTrue("POST /api/chats/c1/messages {\"text\":\"hi\"}" in seen)
    }

    @Test fun eventsAreReadAsTheAppUsesThem() {
        assertEquals(ChatEvent.Tool(Line("tool", "search: cats\n3 found", seq = 7, call = "t1"), done = true), ChatFeed.parse("""{"kind":"tool_end","tool":{"name":"search","summary":"cats","output":"3 found","seq":7,"call_id":"t1"}}"""))
        assertEquals(ChatEvent.Delivered(listOf("p1")), ChatFeed.parse("""{"kind":"pending_delivered","ids":["p1"]}"""))
        assertEquals(ChatEvent.Connected(caughtUp = false), ChatFeed.parse("""{"kind":"resync"}"""))
        assertEquals(ChatEvent.Failed("model_missing"), ChatFeed.parse("""{"kind":"error","detail":"model_missing"}"""))
        assertEquals(ChatEvent.Usage(used = 5200, limit = 32768), ChatFeed.parse("""{"kind":"usage","usage":{"used":5200,"limit":32768,"completion":80}}"""))
        assertEquals(null, ChatFeed.parse("""{"kind":"usage"}"""))
        assertEquals(ChatEvent.Compacted(before = 12400, after = 2100), ChatFeed.parse("""{"kind":"compacted","before":12400,"after":2100}"""))
        assertEquals(ChatEvent.Cleared, ChatFeed.parse("""{"kind":"cleared"}"""))
        assertEquals(null, ChatFeed.parse("not json"))
    }

    @Test fun aReplyIsItsOwnTurnAndEndsWithItWhileTheStreamStaysOpen() = runBlocking {
        assertEquals(listOf(ReplyPart.Words("Hi"), ReplyPart.PieceEnd), withTimeout(5_000) { Reply.to(config, "c2", "hi").toList() })
    }

    @Test fun aMessageToABusyChatIsAnsweredOnceItReachesTheRunningTurn() = runBlocking {
        assertEquals(listOf(ReplyPart.Words("New"), ReplyPart.PieceEnd), withTimeout(5_000) { Reply.to(config, "c3", "hi").toList() })
    }

    @Test fun sendsFilesWithTheWordsAsAForm() = runBlocking {
        Chats.send(config, "c1", "what is this?", listOf(Upload("a.png", "image/png") { "PNG".byteInputStream() }, Upload("b.txt", "text/plain") { "B".byteInputStream() }))
        val sent = seen.single { it.startsWith("POST /api/chats/c1/messages") }
        assertTrue("name=\"text\"\r\n\r\nwhat is this?" in sent)
        assertTrue("name=\"files\"; filename=\"a.png\"\r\nContent-Type: image/png\r\n\r\nPNG" in sent)
        assertTrue("filename=\"b.txt\"" in sent)
        assertTrue(lastHeaders.getFirst("Content-Type").startsWith("multipart/form-data; boundary="))
    }

    @Test fun readsTheServersBranding() = runBlocking {
        server.route("/api/branding") { """{"instance_name":"Acme AI","instance_tagline":"Ours","logo_url":"/branding/asset/logo?v=1","accent_light":"#112233"}""" }
        server.route("/branding/asset/logo") { "PNGDATA" }
        val branding = Brandings.load(config)
        assertEquals("Acme AI", branding.name)
        assertEquals("Ours", branding.tagline)
        assertEquals("PNGDATA", branding.logo?.decodeToString())
        assertEquals("#112233", branding.accentLight)
    }

    @Test fun logosFromOtherHostsAreNeverFetched() {
        assertEquals(null, Brandings.logoPath("https://elsewhere.example/logo.png"))
        assertEquals(null, Brandings.logoPath("//elsewhere.example/logo.png"))
        assertEquals("/static/logo.png", Brandings.logoPath("/static/logo.png"))
    }

    @Test fun editsAndForksMessages() = runBlocking {
        server.route("/api/chats/c1/messages/1/edit") { """{"started":true}""" }
        server.route("/api/chats/c1/fork") { """{"id":"c2","title":"Hi (fork)","model":"llama-3"}""" }
        Chats.edit(config, "c1", 1, "hello")
        assertEquals(Chat("c2", "Hi (fork)", "llama-3"), Chats.fork(config, "c1", 3))
        assertTrue("POST /api/chats/c1/messages/1/edit {\"text\":\"hello\"}" in seen)
        assertTrue("POST /api/chats/c1/fork {\"from_seq\":3}" in seen)
    }

    @Test fun streamedTextJoinsTheLastLine() =
        assertEquals(listOf(Line("user", "a"), Line("assistant", "Hello")), listOf(Line("user", "a")).extend("assistant", "Hel").extend("assistant", "lo"))

    @Test fun agentsKeepTheirGrants() = runBlocking {
        val agent = Agents.list(config).single()
        assertEquals(listOf("connector:m1"), agent.mcpServers)
        assertEquals(listOf("docs"), agent.collections)
        assertEquals("own" to listOf("web"), agent.memory to agent.builtins)
        assertEquals(listOf(AgentTemplate("t1", "Writer", "Drafts text")), Agents.templates(config))
        assertEquals("Web", Agents.grants(config).single().title)
        Agents.save(config, agent)
        assertTrue(seen.any { it.startsWith("PUT /api/chats/agents/a1") && "\"memory\":\"own\"" in it && "\"builtins\":[\"web\"]" in it })
    }

    @Test fun modelsShowTheirState() = runBlocking {
        assertEquals(
            listOf(InstalledModel("llama-3", "llama-cpp", listOf("chat"), pinned = true, loaded = true), InstalledModel("qwen", disabled = true)),
            Models.detailed(config),
        )
        Models.setPinned(config, "qwen", true)
        Models.load(config, "qwen")
        assertTrue(seen.any { it == "PUT /models/toggle-pinned/qwen/pin {}" })
        assertTrue(seen.any { it.startsWith("POST /backend/load") && "\"model\":\"qwen\"" in it })
    }

    @Test fun apiKeysAreListedAndMade() = runBlocking {
        assertEquals(listOf(ApiKey("k1", "script", "lai-ab", "2026-12-01T00:00:00Z", "", false)), Account.keys(config))
        assertEquals("lai-secret", Account.createKey(config, "phone", "30d"))
        assertTrue(seen.any { it.startsWith("POST /api/auth/api-keys") && "\"expiresIn\":\"30d\"" in it })
    }

    @Test fun knowledgeUploadsAndSearches() = runBlocking {
        assertEquals(listOf("docs"), Knowledge.collections(config))
        Knowledge.upload(config, "docs", Upload("notes.txt") { "hello".byteInputStream() })
        assertTrue(seen.any { it.startsWith("POST /api/collections/docs/upload") && "filename=\"notes.txt\"" in it && "hello" in it })
        assertEquals(listOf(Passage("passage", "a.md", 0.8)), Knowledge.search(config, "docs", "hi", 3))
        assertTrue(seen.any { it.startsWith("POST /api/collections/docs/search") && "\"max_results\":3" in it })
        assertEquals(listOf(WebSource("https://x.org", 120, "")), Knowledge.sources(config, "docs"))
        assertEquals(EntryContent("text", 2), Knowledge.content(config, "docs", "a.md"))
        Knowledge.addSource(config, "docs", "https://y.org", 60)
        assertTrue(seen.any { it.startsWith("POST /api/collections/docs/sources") && "\"update_interval\":60" in it })
        Knowledge.reset(config, "docs")
        val library = Knowledge.library(config)
        assertEquals(listOf(SharedCollection("u2/team", "team", "Ann", "viewer")), library.shared)
        assertEquals(false, library.embeddingInstalled)
    }

    @Test fun connectorsListAndTest() = runBlocking {
        val connector = Connectors.list(config).single()
        assertEquals("connector:m1", Connectors.ref(connector))
        assertEquals(ConnectorTest(true, listOf("find" to "Finds", "read" to ""), ""), Connectors.test(config, connector))
        Connectors.save(config, connector, ConnectorSecrets(token = "t", headers = "X-Key: 1"))
        assertTrue(seen.any { it.startsWith("PUT /api/chats/mcp-connectors/m1") && "\"token\":\"t\"" in it && "\"X-Key\":\"1\"" in it && "env" !in it })
    }

    @Test fun settingsShowPlainValuesAndSaveOnlyChanges() = runBlocking {
        assertEquals(listOf("threads", "vram_budget", "watchdog_enabled"), ServerSettings.load(config).map { it.key })
        ServerSettings.save(config, listOf(Setting("threads", 8L)))
        assertTrue("POST /api/settings {\"threads\":8}" in seen)
    }

    @Test fun sendsProxyHeadersWithEveryRequest() = runBlocking {
        val proxied = config.copy(headers = "CF-Access-Client-Id: abc\nnot a header\nX-Token: s3:cr:et")
        Models.installed(proxied)
        assertEquals("abc", lastHeaders.getFirst("CF-Access-Client-Id"))
        assertEquals("s3:cr:et", lastHeaders.getFirst("X-Token"))
    }

    @Test fun proxyHeaderCanReplaceAuthorization() =
        assertEquals(listOf("Authorization" to "Basic dTpw"), config.copy(headers = " Authorization : Basic dTpw ").extraHeaders())

    @Test fun neverFollowsRedirects() {
        assertThrows(IOException::class.java) { runBlocking { Models.installed(config.copy(baseUrl = config.baseUrl + "elsewhere")) } }
    }

    @Test fun rejectsNonHttpAddresses() {
        assertThrows(IllegalArgumentException::class.java) { Api.endpoint("file:///etc", "/v1/models") }
    }

    /** Answers [path] exactly (other paths under it get 404), checking the API key on every request. */
    private fun HttpServer.route(path: String, status: Int = 200, body: (HttpExchange) -> String) = createContext(path) { exchange ->
        val request = exchange.requestBody.readBytes().decodeToString()
        synchronized(seen) { seen += listOfNotNull(exchange.requestMethod, exchange.requestURI.rawPath, request.ifEmpty { null }).joinToString(" ") }
        val text = if (exchange.requestURI.path == path) body(exchange) else ""
        val code = if (exchange.requestURI.path == path) status else 404
        lastHeaders = exchange.requestHeaders
        lastQuery = exchange.requestURI.rawQuery
        assertEquals("Bearer secret", exchange.requestHeaders.getFirst("Authorization"))
        exchange.sendResponseHeaders(code, if (text.isEmpty()) -1 else 0)
        exchange.responseBody.use { it.write(text.toByteArray()) }
    }
}
