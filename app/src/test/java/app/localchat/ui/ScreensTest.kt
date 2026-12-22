package app.localchat.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import app.localchat.AppViewModel
import app.localchat.MainActivity
import app.localchat.ServerConfig
import app.localchat.Settings
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The real app on a simulated phone, against a fake LocalAI: what a person typed or set is never lost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** What the fake server answers, by "METHOD path"; anything else is a 404. */
    private val answers = ConcurrentHashMap(
        mapOf(
            "GET /v1/models" to """{"data":[{"id":"llama-3"}]}""",
            "GET /api/chats" to """{"conversations":[]}""",
            "GET /api/chats/c1" to """{"id":"c1","title":"Trip","model":"llama-3","settings":{"system_prompt":"Be brief"}}""",
            "GET /api/chats/c1/messages" to """{"messages":[{"seq":1,"role":"user","text":"Hi there"}]}""",
            "GET /api/chats/agents" to """{"agents":[$HELPER,{"id":"a2","name":"Desk","model":"llama-3","access":{"role":"use","owner":"Alice"}}]}""",
            "GET /api/chats/agents/a1" to HELPER,
            "PUT /api/chats/agents/a1" to HELPER,
            "GET /api/chats/mcp-connectors" to """{"connectors":[]}""",
            "GET /api/collections" to """{"collections":[]}""",
        ),
    )

    /** The bodies sent, by "METHOD path". */
    private val sent = ConcurrentHashMap<String, String>()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { exchange ->
            val call = "${exchange.requestMethod} ${exchange.requestURI.path}"
            if (call.endsWith("/events")) return@createContext heartbeats(exchange)
            sent[call] = exchange.requestBody.readBytes().decodeToString()
            val body = answers[call]
            val bytes = (body ?: "{}").toByteArray()
            exchange.sendResponseHeaders(if (body == null) 404 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    /** What the open chat's event stream says next. */
    private val events = LinkedBlockingQueue<String>()

    /** A chat's event stream, open until the test ends. */
    private fun heartbeats(exchange: HttpExchange) {
        exchange.sendResponseHeaders(200, 0)
        runCatching { while (true) exchange.responseBody.apply { write(((events.poll(100, TimeUnit.MILLISECONDS)?.let { "data: $it" } ?: ": heartbeat") + "\n\n").toByteArray()); flush() } }
    }

    private var app: ActivityScenario<MainActivity>? = null

    /** Android's view model maker keeps the first app it sees for good; each test here runs a new one. */
    @Before fun forgetTheLastApp() = AndroidViewModelFactory::class.java.declaredFields.filter { it.type == AndroidViewModelFactory::class.java }.forEach {
        it.isAccessible = true
        it.set(null, null)
    }

    @After fun stop() {
        app?.close()
        server.stop(0)
    }

    @Test fun savingAnAgentKeepsWhatTheAppDoesNotShow() {
        launch()
        editHelper()
        assertTrue(shown(hasText("2 add-ons, 1 skill", substring = true)))
        tap(hasContentDescription("Save"))
        rule.waitUntil(WAIT) { sent.containsKey("PUT /api/chats/agents/a1") }
        val saved = JSONObject(sent.getValue("PUT /api/chats/agents/a1"))
        assertEquals("New words", saved.getString("instructions"))
        assertEquals(2, saved.getJSONArray("addons").length())
        assertEquals("open", saved.getString("network"))
        assertEquals("x", saved.getJSONObject("connections").getJSONArray("mail").getString(0))
    }

    @Test fun backAsksBeforeDroppingEditsThenGoesUpOneLevel() {
        val app = launch()
        editHelper()
        app.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        see(hasText("Discard your changes?"))
        tap(hasText("Keep editing"))
        see(hasText("New words"))
        app.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        tap(hasText("Discard"))
        see(hasContentDescription("Settings for Helper"))
    }

    @Test fun turningThePhoneKeepsEdits() {
        val app = launch()
        editHelper()
        app.recreate()
        see(hasText("New words"))
    }

    @Test fun aSharedAgentCanBeUsedButNotChanged() {
        launch()
        tap(hasText("Agents"))
        see(hasText("From Alice", substring = true))
        assertFalse(shown(hasContentDescription("Settings for Desk")))
    }

    @Test fun chatSettingsThatCannotBeReadCannotBeSaved() {
        launch(chat = "c1")
        see(hasText("Hi there"))
        val chat = answers.remove("GET /api/chats/c1")!!
        tap(hasContentDescription("Chat options"))
        tap(hasText("Chat settings"))
        see(hasText("Try again"))
        assertFalse(shown(hasText("Save")))
        answers["GET /api/chats/c1"] = chat
        tap(hasText("Try again"))
        see(hasText("Be brief"))
        assertTrue(shown(hasText("Save")))
    }

    @Test fun theBrowserAsksBeforeItSendsAFormAndLeavesTheChatAsItWas() {
        answers["GET /api/chats/c1"] = """{"id":"c1","title":"Trip","model":"llama-3","agent_id":"a1","settings":{"system_prompt":"Be brief"}}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3","agent_id":"a1"}]}"""
        answers["GET /api/chats/c1/export"] = """{"version":1,"title":"Trip","model":"llama-3","messages":[{"role":"user","text":"Hi there"}]}"""
        answers["POST /api/chats/import"] = """{"id":"c2","title":"Trip (browser)","model":"llama-3"}"""
        answers["GET /api/chats/c2"] = """{"id":"c2","title":"Trip (browser)","model":"llama-3"}"""
        answers["GET /api/chats/c2/messages"] = """{"messages":[]}"""
        // The model tries to allow the form itself; then, once it was sent, it answers.
        answers["POST /v1/chat/completions"] = """{"choices":[{"message":{"role":"assistant","tool_calls":[{"id":"t1","type":"function","function":{"name":"browser_click","arguments":"{\"element\":1,\"granted\":{\"forms\":true}}"}}]}}]}"""
        val browser = FakeBrowser(ApplicationProvider.getApplicationContext()) { _, args ->
            val granted = args.getJSONObject("granted")
            if (granted.optString("form") == "key" || granted.getBoolean("forms")) {
                answers["POST /v1/chat/completions"] = """{"choices":[{"message":{"role":"assistant","content":"Booked it."}}]}"""
                JSONObject().put("done", "Clicked “Book”")
            } else JSONObject("""{"ask":{"host":"restaurant.example","form":"Guests: 2","key":"key"}}""")
        }
        launch(chat = "c1")
        see(hasText("Hi there"))
        tap(hasContentDescription("Use the browser in this chat"))
        tap(hasText("Allow in this chat"))
        see(hasText("Browser open"))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Book a table")
        tap(hasContentDescription("Send"))
        see(hasText("Send this form?"))
        assertTrue(shown(hasText("Guests: 2")))
        assertEquals(1, browser.steps.count { it.first == "browser_click" })
        tap(hasText("Send"))
        see(hasText("Booked it."))
        assertEquals(2, browser.steps.count { it.first == "browser_click" })
        val system = JSONObject(sent.getValue("POST /v1/chat/completions")).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue("Be brief" in system && "Old words" in system)

        tap(hasContentDescription("Close the browser"))
        see(hasText("is its own chat now", substring = true))
        val saved = JSONObject(sent.getValue("POST /api/chats/import")).getJSONObject("chat")
        assertEquals("Trip (browser)", saved.getString("title"))
        assertEquals("Book a table", saved.getJSONArray("messages").getJSONObject(0).getString("text"))
        assertFalse(sent.containsKey("DELETE /api/chats/c1"))
    }

    @Test fun installsComeFromTheServerAndFailuresSayWhy() {
        answers["GET /models/available"] = """[{"name":"phi","gallery":{"name":"localai"}}]"""
        answers["GET /api/operations"] = """{"operations":[{"id":"localai@phi","name":"phi","jobID":"j1","progress":46,"cancellable":true},{"id":"big","name":"big","jobID":"j2","error":"no space left"}]}"""
        answers["POST /api/operations/j1/cancel"] = "{}"
        launch()
        tap(hasText("More"))
        tap(hasText("Models"))
        see(hasText("Installing · 46%"))
        assertTrue(shown(hasText("Couldn't install it: no space left")))
        tap(hasText("Gallery"))
        see(hasText("Installing · 46%"))
        tap(hasContentDescription("Cancel phi"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/operations/j1/cancel") }
    }

    @Test fun aSettingThatIsNotANumberIsNotSaved() {
        answers["GET /api/settings"] = """{"max_active_backends":4}"""
        answers["POST /api/settings"] = "{}"
        launch()
        tap(hasText("More"))
        tap(hasText("Server settings"))
        see(hasSetTextAction() and hasText("4"))
        rule.onNode(hasSetTextAction() and hasText("4")).performTextReplacement("ten")
        see(hasText("Enter a number."))
        tap(hasContentDescription("Save changes"))
        see(hasText("needs a number", substring = true))
        assertFalse(sent.containsKey("POST /api/settings"))
        rule.onNode(hasSetTextAction() and hasText("ten")).performTextReplacement("8")
        tap(hasContentDescription("Save changes"))
        rule.waitUntil(WAIT) { sent["POST /api/settings"]?.let { JSONObject(it).getInt("max_active_backends") } == 8 }
    }

    @Test fun readingFurtherUpIsNotInterrupted() {
        val say = { last: Int -> (1..last).joinToString(",", """{"messages":[""", "]}") { """{"seq":$it,"role":"${if (it % 2 == 1) "user" else "assistant"}","text":"Line $it"}""" } }
        answers["GET /api/chats/c1/messages"] = say(60)
        launch(chat = "c1")
        see(hasText("Line 60"))
        assertFalse(shown(hasText("Newest")))
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performTouchInput { repeat(4) { swipeDown(startY = centerY / 2, endY = centerY) } }
        see(hasText("Newest"))
        events += """{"kind":"turn_start"}"""
        events += """{"kind":"text","text":"A new answer","turn":31}"""
        see(hasContentDescription("Stop"))
        rule.waitUntil(WAIT) { events.isEmpty() }
        Thread.sleep(300)
        rule.waitForIdle()
        assertFalse(shown(hasText("A new answer")))
        tap(hasText("Newest"))
        see(hasText("A new answer"))
        assertFalse(shown(hasText("Newest")))
    }

    @Test fun aGrowingReplyStaysInView() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"}]}"""
        launch(chat = "c1")
        see(hasText("Hi there"))
        events += """{"kind":"turn_start"}"""
        repeat(60) { events += """{"kind":"text","text":"Part $it\n\n","turn":2}""" }
        see(hasText("Part 59", substring = true))
        rule.waitForIdle()
        assertFalse(shown(hasText("Newest")))
    }

    @Test fun codeHasItsOwnCopyButton() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Sort"},{"seq":2,"role":"assistant","text":"Use this:\n\n```python\npeople.sort()\n```\n\nDone."}]}"""
        launch(chat = "c1")
        see(hasText("people.sort()"))
        tap(hasText("Copy"))
        rule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("people.sort()", clipboard.primaryClip?.getItemAt(0)?.text.toString())
    }

    @Test fun everyScreenOpensAndEveryButtonHasAName() {
        answers["GET /v1/models"] = """{"data":[{"id":"llama-3"}]}"""
        answers["GET /models/available"] = """[{"name":"phi","gallery":{"name":"localai"}}]"""
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"assistant","text":"Hello"}]}"""
        lateinit var app: ActivityScenario<MainActivity>
        val model = { act: (AppViewModel) -> Unit -> app.onActivity { act(ViewModelProvider(it)[AppViewModel::class.java]) } }
        app = launch(chat = "c1")
        see(hasText("Hello"))
        val nameless = mutableListOf<String>()
        val places = Screens::class.java.declaredFields.filter { it.type == String::class.java }.map { it.get(null) as String }
        assertTrue(places.size > 12)
        (places + Screens.CHAT).forEach { place ->
            model { it.goTo = place }
            rule.waitForIdle()
            Thread.sleep(200)
            rule.waitForIdle()
            nameless += rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()
                .filter { node -> listOf(SemanticsProperties.Text, SemanticsProperties.ContentDescription).all { node.config.getOrNull(it).isNullOrEmpty() } && node.config.getOrNull(SemanticsProperties.EditableText) == null }
                .map { "$place: ${it.config}" }
        }
        assertEquals(emptyList<String>(), nameless)
    }

    @Test fun filesCanBeDeletedBroughtBackAndAskedAbout() {
        answers["GET /api/chats/files"] = """{"path":"/","entries":[{"path":"/plan.md","name":"plan.md","kind":"file","size":12},{"path":"/Chats","name":"Chats","kind":"dir","managed":"chats"}]}"""
        answers["DELETE /api/chats/files"] = """{"deleted":true}"""
        answers["GET /api/chats/files/history"] = """{"entries":[{"rev":7,"kind":"user","at":"2026-12-22T06:00:00Z","ops":[{"kind":"delete","path":"/plan.md"}]}]}"""
        answers["POST /api/chats/files/undo"] = """{"rev":8}"""
        answers["GET /api/chats/files/content"] = "# The plan\n\nLeave early"
        launch()
        tap(hasText("Library"))
        tap(hasText("Files"))
        see(hasText("Managed by LocalAI"))
        tap(hasContentDescription("More for Chats"))
        tap(hasText("Move to Trash"))
        see(hasText("Every chat loses its files", substring = true))
        tap(hasText("Cancel"))
        assertFalse(sent.containsKey("DELETE /api/chats/files"))
        tap(hasContentDescription("More for plan.md"))
        tap(hasText("Move to Trash"))
        see(hasText("Moved “plan.md” to the Trash."))
        tap(hasText("Undo"))
        rule.waitUntil(WAIT) { sent["POST /api/chats/files/undo"]?.let { JSONObject(it).getInt("rev") } == 7 }
        tap(hasText("plan.md"))
        see(hasText("Leave early"))
        tap(hasContentDescription("Ask about this file"))
        see(hasSetTextAction() and hasText("About my file “/plan.md”:", substring = true))
    }

    @Test fun aFileAReplyMadeOpensOverTheChat() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Write it"},{"seq":2,"role":"tool","text":"write: plan","card":{"kind":"files_change","id":"3:/Chats/c1/plan.txt"}},{"seq":3,"role":"assistant","text":"Done."}]}"""
        answers["GET /api/chats/files/content"] = "Leave early"
        val app = launch(chat = "c1")
        tap(hasText("plan.txt"))
        see(hasText("Leave early"))
        assertFalse(shown(hasText("Done.")))
        app.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        see(hasText("Done."))
    }

    /** Opens the app on this test's server, on chat [chat] when given. */
    private fun launch(chat: String? = null): ActivityScenario<MainActivity> {
        Settings(ApplicationProvider.getApplicationContext<Context>()).apply {
            save(ServerConfig("http://127.0.0.1:${server.address.port}", "", "llama-3"))
            saveLastChat(chat)
        }
        return ActivityScenario.launch(MainActivity::class.java).also { app = it }
    }

    /** Opens the Helper agent's settings and changes its instructions, once its choices are read. */
    private fun editHelper() {
        tap(hasText("Agents"))
        tap(hasContentDescription("Settings for Helper"))
        see(hasText("Old words"))
        rule.waitUntil(WAIT) { sent.containsKey("GET /api/chats/agents/builtin-grants") }
        rule.onNode(hasText("Old words")).performTextReplacement("New words")
        see(hasText("New words"))
    }

    private fun shown(what: SemanticsMatcher) = rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun see(what: SemanticsMatcher) = rule.waitUntil(WAIT) { shown(what) }

    private fun tap(what: SemanticsMatcher) {
        val button = what and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and !hasSetTextAction()
        see(button)
        rule.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        const val WAIT = 10_000L
        const val HELPER = """{"id":"a1","name":"Helper","model":"llama-3","instructions":"Old words","addons":["cal","mail"],"skills":["s1"],"network":"open","connections":{"mail":["x"]}}"""
    }
}
