package app.localchat.ui

import android.app.Application
import android.content.Context
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.localchat.AppViewModel
import app.localchat.MainActivity
import app.localchat.browser.BrowserService
import app.localchat.browser.Pages
import app.localchat.chat.hello
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.ServerConfig
import app.localchat.core.Trail
import app.localchat.files.what
import app.localchat.projects.chats
import app.localchat.settings.Accent
import app.localchat.settings.Look
import app.localchat.settings.Settings
import app.localchat.settings.Shade
import app.localchat.talk.TalkStore
import app.localchat.updates.Every
import app.localchat.updates.Updates
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
            if (call.endsWith("/events")) return@createContext stream(exchange, if (call == "GET /api/chats/c1/events") events else LinkedBlockingQueue())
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

    /** An event stream that says [events], open until the test ends. The app follows several at once, so each has its own. */
    private fun stream(exchange: HttpExchange, events: LinkedBlockingQueue<String>) {
        exchange.sendResponseHeaders(200, 0)
        val _ = runCatching { while (true) exchange.responseBody.apply { write(((events.poll(100, TimeUnit.MILLISECONDS)?.let { "data: $it" } ?: ": heartbeat") + "\n\n").toByteArray()); flush() } }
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
        see(hasContentDescription("Options for Helper"))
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
        assertFalse(shown(hasContentDescription("Options for Desk")))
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

    @Test fun aNewChatGreetsAndOffersTheLastChats() {
        answers["GET /api/auth/status"] = """{"authEnabled":true,"user":{"role":"admin","name":"Sam Field"}}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"},{"id":"c2","title":"Bread","model":"llama-3"}]}"""
        launch()
        see(hasText(", Sam", substring = true))
        see(hasText("Bread"))
        tap(hasText("Trip"))
        see(hasText("Hi there"))
        assertFalse(shown(hasText("Go on where you were")))
        assertTrue(shown(hasText("Trip")))
    }

    @Test fun theRestOfAReplysButtonsAreBehindMore() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"assistant","text":"Hello Sam"}]}"""
        launch(chat = "c1")
        see(hasText("Hello Sam"))
        assertFalse(shown(hasText("Fork from here")))
        tap(hasContentDescription("More"))
        see(hasText("Fork from here"))
        assertTrue(shown(hasText("Share")))
        tap(hasText("Reply to this"))
        see(hasText("Hello Sam"))
        assertFalse(shown(hasText("Fork from here")))
    }

    @Test fun anAgentSaysWhenItRunsByItself() {
        answers["GET /api/chats/automations"] = """{"automations":[$PLAN]}"""
        launch()
        tap(hasText("Agents"))
        see(hasText("Every day at 08:00"))
    }

    @Test fun moreSaysHowTheServerIs() {
        answers["GET /api/resources"] = """{"type":"gpu","aggregate":{"used_memory":17000000000,"total_memory":24000000000},"disk":{"total":1000000000000,"available":310000000000}}"""
        launch()
        tap(hasText("More"))
        see(hasText("Everything is fine"))
        assertTrue(shown(hasText("GPU memory")))
    }

    @Test fun theLookIsChosenOnThePhone() {
        launch().onActivity { ViewModelProvider(it)[AppViewModel::class.java].goTo = Page(Place.APPEARANCE) }
        val look = Look.of(ApplicationProvider.getApplicationContext())
        tap(hasText("Dark"))
        tap(hasContentDescription("Plum"))
        rule.waitForIdle()
        assertEquals(Shade.DARK to Accent.PLUM, look.shade to look.accent)
        look.choose(Shade.PHONE)
        look.choose(null as Accent?)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land") fun aTabletKeepsTheSidePanelBesideEveryPage() {
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"}]}"""
        launch(chat = "c1")
        see(hasText("Hi there"))
        assertTrue(shown(hasContentDescription("Search chats and messages")))
        assertFalse(shown(hasContentDescription("Open navigation")))
        tap(hasText("Agents"))
        see(hasContentDescription("Options for Helper"))
        assertFalse(shown(hasContentDescription("Open navigation")))
        tap(hasText("Trip"))
        see(hasText("Hi there"))
        tap(hasContentDescription("Chat options"))
        tap(hasText("New chat"))
        see(hasText("Good ", substring = true))
    }

    @Test fun theSidePanelLeadsEverywhere() {
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"}]}"""
        answers["GET /api/auth/status"] = """{"authEnabled":true,"user":{"role":"admin","name":"Sam Field"}}"""
        launch(chat = "c1")
        see(hasText("Hi there"))
        val gear = rule.onNode(hasContentDescription("Settings"))
        assertFalse(gear.isDisplayed())
        tap(hasContentDescription("Open navigation"))
        rule.waitUntil(WAIT) { gear.isDisplayed() }
        see(hasText("Sam Field"))
        tap(hasText("Library"))
        see(hasText("Knowledge"))
        rule.waitUntil(WAIT) { !gear.isDisplayed() }
        tap(hasContentDescription("Open navigation"))
        rule.waitUntil(WAIT) { gear.isDisplayed() }
        app!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(WAIT) { !gear.isDisplayed() }
        assertTrue(shown(hasText("Knowledge")))
        tap(hasText("Trip"))
        see(hasText("Hi there"))
    }

    @Test fun oneSearchFindsTitlesAndMessages() {
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"},{"id":"c2","title":"Bread","model":"llama-3"}]}"""
        answers["GET /api/chats/search"] = """{"hits":[{"chat":{"id":"c1","title":"Trip"},"seq":1,"role":"user","snippet":"bread for the way"}]}"""
        launch()
        see(hasText("Bread"))
        tap(hasContentDescription("Open navigation"))
        rule.onNode(hasSetTextAction() and hasContentDescription("Search chats and messages")).performTextReplacement("bread")
        see(hasText("bread for the way"))
        assertTrue(shown(hasText("Search files and knowledge")))
        tap(hasText("bread for the way"))
        see(hasText("Hi there"))
    }

    @Test fun aRowSaysWhatTheChatBelongsToAndWhatHappensInIt() {
        answers["GET /api/chats/projects"] = """{"projects":[$GARDEN]}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"},{"id":"c2","title":"Bread","model":"qwen-3"},{"id":"c3","title":"Roses","project_id":"p1"},{"id":"c4","title":"Taxes","running":true}]}"""
        launch(chat = "c1")
        fun row(title: String, line: String) = see(hasText(title) and hasText(line) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        row("Bread", "qwen-3")
        row("Roses", "Garden")
        row("Taxes", "Thinking…")
        app!!.onActivity { ViewModelProvider(it)[AppViewModel::class.java].chatList.finishedElsewhere("c2") }
        row("Bread", "New message")
    }

    @Test fun holdingAChatOffersToMoveIt() {
        answers["GET /api/chats/projects"] = """{"projects":[$GARDEN]}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"},{"id":"c2","title":"Bread","model":"llama-3"}]}"""
        answers["PUT /api/chats/c2/project"] = "{}"
        launch(chat = "c1")
        val row = hasText("Bread") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        see(row)
        rule.onNode(row).performSemanticsAction(SemanticsActions.OnLongClick)
        see(hasText("Duplicate") and hasAnyAncestor(isPopup()))
        tap(hasText("Move"))
        tap(hasText("Garden"))
        rule.waitUntil(WAIT) { sent["PUT /api/chats/c2/project"]?.contains("p1") == true }
        assertFalse(shown(hasText("Duplicate")))
    }

    @Test fun theChatsCanBeNarrowedToAnAgents() {
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"},{"id":"c2","title":"Bread","model":"llama-3","agent_id":"a1"}]}"""
        launch(chat = "c1")
        see(hasText("Hi there"))
        val row = hasText("Trip") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        see(row)
        tap(hasContentDescription("Choose which chats to show"))
        rule.onAllNodes(hasText("Agents") and hasAnyAncestor(isPopup())).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(WAIT) { !shown(row) }
        assertTrue(shown(hasText("Bread")))
    }

    @Test fun theKeyboardLeavesTheRoomToTheMessages() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"assistant","text":"Hello Sam"}]}"""
        launch(chat = "c1")
        see(hasContentDescription("Copy"))
        val title = rule.onNode(hasText("Trip"))
        val messages = rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Hello Sam")))
        rule.waitUntil(WAIT) { title.isDisplayed() }
        keyboard(true)
        rule.waitUntil(WAIT) { !title.isDisplayed() }
        assertFalse(shown(hasContentDescription("Copy")))
        messages.performTouchInput { swipeDown() }
        rule.waitUntil(WAIT) { title.isDisplayed() }
        messages.performTouchInput { swipeUp() }
        rule.waitUntil(WAIT) { !title.isDisplayed() }
        keyboard(false)
        rule.waitUntil(WAIT) { title.isDisplayed() }
        assertTrue(shown(hasContentDescription("Copy")))
    }

    @Test fun thePlusOpensWhatTheChatCanUse() {
        launch(chat = "c1")
        see(hasText("Hi there"))
        tap(hasContentDescription("Add to your message"))
        tap(hasText("What this chat can use"))
        see(hasText("This chat can use"))
    }

    @Test fun thinkingFloatsOverTheChatAndLeavesASmallButton() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"}]}"""
        val app = launch(chat = "c1")
        see(hasText("Hi there"))
        assertFalse(shown(hasText("Thinking…")))
        events += """{"kind":"turn_start"}"""
        events += """{"kind":"reasoning","text":"They say hi","turn":2}"""
        see(hasText("Thinking…"))
        see(hasText("They say hi"))
        val place = rule.onNode(hasText("Hi there")).fetchSemanticsNode().positionInRoot
        tap(hasText("Thinking…"))
        see(hasText("Thinking"))
        assertEquals(place, rule.onNode(hasText("Hi there")).fetchSemanticsNode().positionInRoot)
        tap(hasText("Thinking…"))
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"reasoning","text":"They say hi","turn":2,"dur_ms":14000},{"seq":3,"role":"assistant","text":"Hello Sam","turn":2}]}"""
        events += """{"kind":"text","text":"Hello Sam","turn":2}"""
        events += """{"kind":"turn_end"}"""
        see(hasText("14s"))
        rule.waitUntil(WAIT) { !shown(hasText("Thought", substring = true)) }
        tap(hasText("14s"))
        see(hasText("Thought for 14s"))
        see(hasText("They say hi"))
        app.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(WAIT) { !shown(hasText("They say hi")) }
        assertTrue(shown(hasText("Hello Sam")))
    }

    @Test fun aTurnTheServerStartsShowsItsOwnThinking() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"reasoning","text":"They say hi","turn":2,"dur_ms":14000},{"seq":3,"role":"assistant","text":"Hello Sam","turn":2}]}"""
        launch(chat = "c1")
        see(hasText("14s"))
        events += """{"kind":"turn_start"}"""
        see(hasText("Thinking…"))
        assertFalse(shown(hasText("Thought for 14s")))
        assertTrue(shown(hasText("14s")))
    }

    @Test fun aReplyThatStoppedAtItsStepsKeepsTheWayToThem() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"tool","text":"web_search: weather\nSunny","turn":2}]}"""
        launch(chat = "c1")
        tap(hasText("Used 1 tool"))
        see(hasText("Web search"))
        tap(hasText("Used 1 tool"))
        rule.waitUntil(WAIT) { !shown(hasText("Web search")) }
    }

    @Test fun theGreetingFollowsTheClock() {
        assertEquals("Good morning, Sam", hello(5, "Sam"))
        assertEquals("Good afternoon", hello(12, ""))
        assertEquals("Good evening, Sam", hello(18, "Sam"))
        assertEquals("Good evening", hello(4, ""))
    }

    @Test fun theBrowserAsksBeforeItSendsAFormAndLeavesTheChatAsItWas() {
        answers["GET /api/chats/c1"] = """{"id":"c1","title":"Trip","model":"llama-3","agent_id":"a1","settings":{"system_prompt":"Be brief"},"harness":{"window":8192}}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3","agent_id":"a1"}]}"""
        answers["GET /api/chats/c1/export"] = """{"version":1,"title":"Trip","model":"llama-3","messages":[{"role":"user","text":"Hi there"}]}"""
        answers["POST /api/chats/import"] = """{"id":"c2","title":"Trip (browser)","model":"llama-3"}"""
        answers["GET /api/chats/c2"] = """{"id":"c2","title":"Trip (browser)","model":"llama-3"}"""
        answers["GET /api/chats/c2/messages"] = """{"messages":[]}"""
        // The model tries to allow the form itself; then, once it was sent, it answers.
        answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"t1","type":"function","function":{"name":"browser_click","arguments":"{\"element\":1,\"granted\":{\"forms\":true}}"}}]},"finish_reason":"tool_calls"}]}"""
        val browser = FakeBrowser(ApplicationProvider.getApplicationContext()) { _, args ->
            val granted = args.getJSONObject("granted")
            if (granted.optString("form") == "key" || granted.getBoolean("forms")) {
                answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"content":"Booked it."},"finish_reason":"stop"}]}""" + "\n\n" + """data: {"choices":[],"usage":{"prompt_tokens":2048,"completion_tokens":9}}"""
                JSONObject().put("done", "Clicked “Book”")
            } else JSONObject("""{"ask":{"host":"restaurant.example","form":"Guests: 2","key":"key"}}""")
        }
        launch(chat = "c1")
        see(hasText("Hi there"))
        tap(hasContentDescription("Chat options"))
        tap(hasText("Use the browser in this chat"))
        tap(hasText("Allow in this chat"))
        see(hasContentDescription("Browser open", substring = true))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Book a table")
        tap(hasContentDescription("Send"))
        see(hasText("Send this form?"))
        assertTrue(shown(hasText("Guests: 2")))
        assertEquals(1, browser.steps.count { it.first == "browser_click" })
        tap(hasText("Send"))
        see(hasText("Booked it."))
        assertEquals(2, browser.steps.count { it.first == "browser_click" })
        see(hasContentDescription("Context 25% full", substring = true)) // counted here, out of the server's window
        val system = JSONObject(sent.getValue("POST /v1/chat/completions")).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue("Be brief" in system && "Old words" in system)

        tap(hasContentDescription("Chat options"))
        tap(hasText("Close the browser"))
        see(hasText("is its own chat now", substring = true))
        val saved = JSONObject(sent.getValue("POST /api/chats/import")).getJSONObject("chat")
        assertEquals("Trip (browser)", saved.getString("title"))
        assertEquals("Book a table", saved.getJSONArray("messages").getJSONObject(0).getString("text"))
        assertFalse(sent.containsKey("DELETE /api/chats/c1"))
    }

    @Test fun whoeverTakesThePageOverIsWaitedFor() {
        answers["GET /api/chats/c1"] = """{"id":"c1","title":"Trip","model":"llama-3"}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Trip","model":"llama-3"}]}"""
        answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"t1","type":"function","function":{"name":"browser_click","arguments":"{\"element\":1}"}}]},"finish_reason":"tool_calls"}]}"""
        lateinit var browser: FakeBrowser
        browser = FakeBrowser(ApplicationProvider.getApplicationContext()) { tool, _ ->
            if (tool == "browser_click") browser.person(BrowserService.HOLD, on = true) // while the first click is done
            else answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"content":"You signed in."},"finish_reason":"stop"}]}"""
            JSONObject().put("done", "ok").put("page", "Welcome")
        }
        launch(chat = "c1")
        tap(hasContentDescription("Chat options"))
        tap(hasText("Use the browser in this chat"))
        tap(hasText("Allow in this chat"))
        see(hasContentDescription("Browser open", substring = true))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Sign in")
        tap(hasContentDescription("Send"))
        see(hasText("You have the page…"))
        assertEquals(listOf("browser_click"), browser.steps.map { it.first }.filter(String::isNotEmpty)) // the second click waits
        browser.person(BrowserService.HOLD, on = false)
        see(hasText("You signed in."))
        assertEquals(listOf("browser_click", "browser_look"), browser.steps.map { it.first }.filter(String::isNotEmpty))
        assertTrue("took over the page" in sent.getValue("POST /v1/chat/completions"))
    }

    @Test fun aFileFromAPageGoesToTheServerOnceThePersonSaysSo() {
        answers["GET /api/chats/c1"] = """{"id":"c1","title":"Bills","model":"llama-3"}"""
        answers["GET /api/chats"] = """{"conversations":[{"id":"c1","title":"Bills","model":"llama-3"}]}"""
        answers["GET /api/chats/files"] = """{"entries":[],"max_file_size":1000}"""
        answers["PUT /api/chats/files/content"] = """{"path":"/Browser/bill (2).txt","name":"bill (2).txt","kind":"file"}"""
        answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"t1","type":"function","function":{"name":"browser_click","arguments":"{\"element\":1}"}}]},"finish_reason":"tool_calls"}]}"""
        val copy = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "browser/x/bill.txt").apply { parentFile!!.mkdirs(); writeText("December: 81 euros") }
        lateinit var browser: FakeBrowser
        browser = FakeBrowser(ApplicationProvider.getApplicationContext()) { tool, _ ->
            if (tool == Pages.KEEP) {
                answers["POST /v1/chat/completions"] = """data: {"choices":[{"delta":{"content":"It was 81 euros."},"finish_reason":"stop"}]}"""
                JSONObject().put("path", copy.path)
            } else {
                browser.person(BrowserService.FILE, details = JSONObject("""{"name":"bill.txt","size":18,"host":"energy.example"}"""))
                JSONObject().put("done", "Clicked “Bill”").put("page", "Your bills")
            }
        }
        launch(chat = "c1")
        tap(hasContentDescription("Chat options"))
        tap(hasText("Use the browser in this chat"))
        tap(hasText("Allow in this chat"))
        see(hasContentDescription("Browser open", substring = true))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Get my bill")
        tap(hasContentDescription("Send"))
        see(hasText("Save this file?"))
        assertFalse(sent.containsKey("PUT /api/chats/files/content"))
        tap(hasText("Save"))
        see(hasText("It was 81 euros."))
        assertEquals("December: 81 euros", sent.getValue("PUT /api/chats/files/content"))
        val asked = sent.getValue("POST /v1/chat/completions")
        assertTrue("December: 81 euros" in asked && "bill (2).txt" in asked)
        assertFalse(copy.exists()) // nothing stays on the phone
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
        tap(hasContentDescription("Add a model"))
        see(hasText("Installing · 46%"))
        tap(hasContentDescription("Cancel phi"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/operations/j1/cancel") }
    }

    @Test fun aModelsSettingsAreNotLostByGoingBack() {
        answers["GET /api/models/capabilities"] = """{"data":[{"id":"llama-3","capabilities":["chat"]}]}"""
        answers["GET /api/models/config-json/llama-3"] = """{"name":"llama-3","context_size":4096,"gpu_layers":null}"""
        answers["GET /api/models/config-metadata"] = """{"sections":[{"id":"llm","label":"Model"}],"fields":[{"path":"context_size","label":"Context Size","ui_type":"int","section":"llm"},{"path":"gpu_layers","label":"GPU Layers","ui_type":"int","section":"llm"}]}"""
        launch()
        tap(hasText("More"))
        tap(hasText("Models"))
        tap(hasText("llama-3"))
        tap(hasText("Settings"))
        see(hasText("4096"))
        assertFalse(shown(hasContentDescription("Save changes")))
        rule.onNode(hasSetTextAction() and hasText("4096")).performTextReplacement("8192")
        see(hasContentDescription("Save changes")) // sending it is a PATCH, which the desktop's Java doesn't know
        tap(hasContentDescription("Back"))
        see(hasText("Discard your changes?"))
    }

    @Test fun theServersPagesShowHowItIs() {
        answers["GET /api/resources"] = """{"type":"gpu","aggregate":{"total_memory":16000000000,"used_memory":9000000000},"disk":{"total":100000000000,"available":31000000000}}"""
        answers["GET /system"] = """{"loaded_models":[{"id":"llama-3"}]}"""
        answers["GET /api/traces/summary"] = """{"total":1284,"errors":4,"p95_ms":842}"""
        answers["GET /api/auth/admin/users"] = """{"users":[{"id":"u2","name":"Jonas","status":"pending","role":"user"}]}"""
        answers["PUT /api/auth/admin/users/u2/status"] = "{}"
        answers["GET /api/p2p/status"] = """{"mode":"share","running":true}"""
        answers["GET /api/p2p/devices"] = """{"devices":[{"id":"d1","label":"Marta's phone","online":true}]}"""
        answers["POST /api/p2p/invites"] = """{"link":"localai://pair/abc","expires_at":"2026-12-22T12:10:00Z"}"""
        launch()
        tap(hasText("More"))
        tap(hasText("Your server"))
        see(hasText("Jonas asked for an account"))
        assertTrue(shown(hasText("GPU memory")) && shown(hasText("0.3%")))
        tap(hasText("Approve"))
        rule.waitUntil(WAIT) { sent["PUT /api/auth/admin/users/u2/status"] == """{"status":"active"}""" }
        tap(hasContentDescription("Back"))
        tap(hasText("Cluster"))
        tap(hasText("Sharing"))
        see(hasText("1 paired device"))
        tap(hasText("Pair a device"))
        rule.onNode(hasSetTextAction() and !hasContentDescription("Search chats and messages")).performTextReplacement("Tablet")
        tap(hasText("Show the code"))
        see(hasContentDescription("QR code"))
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

    @Test fun theNewestWordsStayInViewWhenTheKeyboardCloses() {
        answers["GET /api/chats/c1/messages"] = (1..60).joinToString(",", """{"messages":[""", "]}") { """{"seq":$it,"role":"${if (it % 2 == 1) "user" else "assistant"}","text":"Line $it"}""" }
        launch(chat = "c1")
        see(hasText("Line 60"))
        val end = { rule.onAllNodes(hasScrollToIndexAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].let { it.value() >= it.maxValue() } }
        rule.waitUntil(WAIT) { end() }
        keyboard(true)
        rule.waitUntil(WAIT) { !shown(hasContentDescription("Copy")) }
        keyboard(false)
        rule.waitUntil(WAIT) { rule.onNode(hasText("Trip")).isDisplayed() }
        rule.waitForIdle()
        assertTrue(end())
    }

    @Test fun aThumbRatesAReplyAndAsksOnlyWhenItWasBad() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Hi there"},{"seq":2,"role":"assistant","text":"Hello Sam"}]}"""
        answers["GET /api/chats/c1/tools"] = """{"memory":{"on":true}}"""
        answers["GET /api/chats/memory"] = """{"provider":"builtin"}"""
        answers["PUT /api/chats/files/content"] = "{}"
        launch(chat = "c1")
        tap(hasContentDescription("Good reply"))
        written { "\"label\": true" in it }
        assertFalse(shown(hasText("What was wrong?")))
        tap(hasContentDescription("Bad reply"))
        see(hasText("What was wrong?"))
        written { "\"label\": false" in it }
        tap(hasText("Too long"))
        see(hasText("Remember this"))
        assertFalse(shown(hasText("Keep answers short.")))
        rule.onNode(hasText("Remember this") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).performSemanticsAction(SemanticsActions.OnClick)
        see(hasText("Keep answers short."))
        tap(hasText("Done"))
        written { it == "- replies: Keep answers short.\n" }
        rule.waitUntil(WAIT) { !shown(hasText("What was wrong?")) }
    }

    @Test fun ratingsAreInTheLibrary() {
        launch()
        tap(hasText("Library"))
        tap(hasText("Ratings"))
        see(hasText("Nothing yet. Tap a thumb under a reply to rate it."))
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
        val model: ((AppViewModel) -> Unit) -> Unit = { act -> app.onActivity { act(ViewModelProvider(it)[AppViewModel::class.java]) } }
        app = launch(chat = "c1")
        see(hasText("Hello"))
        val nameless = mutableListOf<String>()
        (Place.entries.map { Page(it, List(it.web.split("{}").size - 1) { "x" }) } + Page(Place.FILE, "/a.txt") + Trail.HOME).forEach { place ->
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

    @Test fun someoneWhoWroteToABotCanBeAllowed() {
        val bot = """{"id":"b1","name":"Garden bot","kind":"telegram","agent_id":"a1","enabled":true,"active":true,"allow":["7"],"caps":[]}"""
        answers["GET /api/chats/connectors"] = """{"connectors":[$bot]}"""
        answers["GET /api/chats/connectors/b1"] = bot
        answers["GET /api/chats/connectors/kinds"] = """{"kinds":[{"kind":"telegram","title":"Telegram"}],"capabilities":[]}"""
        answers["GET /api/chats/connectors/b1/senders"] = """{"senders":[{"id":"9","name":"Lena","allowed":false},{"id":"7","name":"Jonas","allowed":true}]}"""
        answers["POST /api/chats/connectors/b1/senders/9/allow"] = bot
        answers["POST /api/chats/connectors/b1/pairing"] = """{"code":"4821-77"}"""
        launch()
        tap(hasText("More"))
        tap(hasText("Connections"))
        see(hasText("Telegram · Helper"))
        tap(hasText("Review"))
        see(hasText("Jonas"))
        tap(hasText("Make a code"))
        see(hasText("4821-77"))
        tap(hasText("Allow"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/chats/connectors/b1/senders/9/allow") }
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

    @Test fun aStepIsAddedToAnAutomation() {
        answers["GET /api/chats/automations"] = """{"automations":[$PLAN]}"""
        answers["POST /api/chats/workflows"] = "{}"
        launch()
        tap(hasText("Agents"))
        tap(hasText("Automations"))
        tap(hasText("Morning plan"))
        tap(hasText("Add a step"))
        see(hasText("1 · Ask an agent"))
        tap(hasText("Tell my inbox"))
        see(hasText("2 · Tell my inbox"))
        tap(hasContentDescription("Save"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/chats/workflows") }
        val saved = JSONObject(sent.getValue("POST /api/chats/workflows"))
        assertEquals("t1 3 3", "${saved.getString("trigger_id")} ${saved.getJSONArray("steps").length()} ${saved.getJSONArray("links").length()}")
    }

    @Test fun severalFilesGoToTheTrashTogether() {
        answers["GET /api/chats/files"] = """{"path":"/","entries":[{"path":"/a.md","name":"a.md","kind":"file"},{"path":"/b.md","name":"b.md","kind":"file"},{"path":"/Chats","name":"Chats","kind":"dir","managed":"chats"}]}"""
        answers["DELETE /api/chats/files"] = """{"deleted":true}"""
        launch()
        tap(hasText("Library"))
        tap(hasText("Files"))
        see(hasText("a.md"))
        rule.onNode(hasText("a.md")).performSemanticsAction(SemanticsActions.OnLongClick)
        tap(hasText("b.md"))
        see(hasText("2 chosen"))
        tap(hasText("Chats"))
        see(hasText("2 chosen"))
        tap(hasContentDescription("Move them to the Trash"))
        rule.waitUntil(WAIT) { sent.containsKey("DELETE /api/chats/files") }
        assertFalse(shown(hasText("2 chosen")))
    }

    @Test fun aFailedReplyGoesOnFromWhereItStopped() {
        answers["GET /api/chats/c1/messages"] = """{"messages":[{"seq":1,"role":"user","text":"Write it"},{"seq":2,"role":"failure","text":"The model went away"}]}"""
        answers["POST /api/chats/c1/resume"] = """{"started":false}"""
        launch(chat = "c1")
        see(hasText("The model went away"))
        tap(hasText("Go on"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/chats/c1/resume") }
        see(hasText("Go on"))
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

    @Test fun automationsAreTurnedOffRunAndEditedWithoutLosingAnything() {
        answers["GET /api/chats/automations"] = """{"automations":[$PLAN]}"""
        answers["GET /api/chats/triggers/t1"] = PLAN
        answers["PUT /api/chats/triggers/t1"] = PLAN
        answers["POST /api/chats/triggers/t1/disable"] = PLAN
        answers["POST /api/chats/triggers/t1/run"] = "{}"
        answers["GET /api/chats/triggers/t1/runs"] = """{"runs":[{"id":"r1","status":"failed","reason":"The model is gone","due":"2026-12-22T07:00:00Z"}]}"""
        launch()
        tap(hasText("Agents"))
        tap(hasText("Automations"))
        see(hasText("Every day at 08:00 · Helper"))
        rule.onNode(hasContentDescription("Morning plan")).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/chats/triggers/t1/disable") }
        tap(hasText("Morning plan"))
        see(hasText("The model is gone", substring = true))
        tap(hasContentDescription("Run now"))
        rule.waitUntil(WAIT) { sent.containsKey("POST /api/chats/triggers/t1/run") }
        tap(hasText("Start a talk"))
        see(hasText("It needs notifications, which are off."))
        assertEquals(listOf("t1"), callers())
        tap(hasContentDescription("Edit Morning plan"))
        see(hasSetTextAction() and hasText("Plan my day"))
        rule.onNode(hasSetTextAction() and hasText("Plan my day")).performTextReplacement("Plan my week")
        tap(hasContentDescription("Save"))
        rule.waitUntil(WAIT) { sent.containsKey("PUT /api/chats/triggers/t1") }
        val saved = JSONObject(sent.getValue("PUT /api/chats/triggers/t1"))
        assertEquals("Plan my week|daily 08:00|a1|c7", listOf("prompt", "schedule", "agent_id", "source_chat_id").joinToString("|", transform = saved::getString))
        assertFalse(saved.has("acts") || saved.toString().contains("talk")) // that is this phone's own matter
        assertEquals(listOf("t1"), callers())
    }

    @Test fun aNewAutomationIsAskedOneQuestionAtATime() {
        answers["GET /api/chats/automations"] = """{"automations":[]}"""
        answers["POST /api/chats/triggers"] = """{"id":"t2","secret":"s3cret-of-the-call"}"""
        val app = launch()
        tap(hasText("Agents"))
        tap(hasText("Automations"))
        see(hasText("Automations work while you don't", substring = true))
        tap(hasContentDescription("New automation"))
        tap(hasText("A web call arrives"))
        tap(hasText("Next"))
        see(hasText("Say what it should do."))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Answer the request")
        app.recreate()
        see(hasText("Answer the request"))
        tap(hasText("Next"))
        see(hasText("Your inbox"))
        tap(hasText("Start a talk"))
        see(hasText("Tip: ask for a short answer", substring = true))
        tap(hasText("Next"))
        see(hasText("Without an agent it can only read and answer."))
        answers["GET /api/chats/automations"] = """{"automations":[{"id":"t2","name":"Answer the request","kind":"event","source":"webhook","hook_path":"/api/hooks/t2","enabled":true,"summary":"When a call arrives"}]}"""
        tap(hasText("Turn it on"))
        see(hasText("s3cret-of-the-call"))
        see(hasText("/api/hooks/t2", substring = true))
        val made = JSONObject(sent.getValue("POST /api/chats/triggers"))
        assertEquals(listOf("t2"), callers())
        assertEquals("event webhook llama-3 true", listOf("kind", "source", "model", "enabled").joinToString(" ") { made.get(it).toString() })
    }

    @Test fun aSkillIsWrittenAndThenUsedInAChat() {
        answers["GET /api/chats/skills"] = """{"skills":[]}"""
        answers["POST /api/chats/skills"] = "{}"
        val app = launch()
        tap(hasText("Library"))
        tap(hasText("Skills"))
        tap(hasContentDescription("Add"))
        tap(hasText("Write a skill"))
        tap(hasContentDescription("Save"))
        see(hasText("A name has small letters", substring = true))
        write(0, "Weekly Review")
        write(1, "At the end of a week")
        write(2, "List what was done")
        app.recreate()
        see(hasText("List what was done"))
        answers["GET /api/chats/skills"] = """{"skills":[$REVIEW]}"""
        answers["GET /api/chats/skills/personal/weekly-review"] = """{"name":"weekly-review","description":"At the end of a week","body":"List what was done","editable":true}"""
        tap(hasContentDescription("Save"))
        tap(hasText("weekly-review"))
        assertEquals("personal weekly-review", JSONObject(sent.getValue("POST /api/chats/skills")).let { it.getString("layer") + " " + it.getString("name") })
        see(hasText("List what was done"))
        tap(hasContentDescription("Use in a chat"))
        see(hasText("/skill weekly-review "))
    }

    @Test fun aProjectShowsItsFilesSkillsAndAutomations() {
        answers["GET /api/chats/projects"] = """{"projects":[$GARDEN]}"""
        answers["GET /api/chats/projects/shared"] = """{"projects":[{"ref":"s:12","name":"Boat","status":"active","mode":"read","owner_name":"Alice"}]}"""
        answers["GET /api/chats/projects/p1"] = GARDEN
        answers["GET /api/chats/projects/p1/agents"] = """{"agents":[{"id":"a1","name":"Helper"}]}"""
        answers["GET /api/chats/projects/p1/triggers"] = """{"triggers":[{"id":"t1","name":"Water","enabled":true,"agent_name":"Helper"}],"workflows":[]}"""
        answers["GET /api/chats/projects/p1/loops"] = """{"loops":[]}"""
        answers["GET /api/chats/projects/p1/connections"] = """{"connections":[]}"""
        answers["GET /api/chats/skills"] = """{"skills":[{"name":"prune","layer":"project","description":"Cutting back","editable":true}]}"""
        launch()
        tap(hasText("Library"))
        tap(hasText("Projects"))
        see(hasText("From Alice", substring = true))
        tap(hasText("Garden"))
        tap(hasText("Files"))
        see(hasText("No files yet."))
        tap(hasText("Skills"))
        see(hasText("prune"))
        tap(hasText("Automations"))
        see(hasText("Water"))
        tap(hasText("Connections"))
        see(hasText("No chat app is connected", substring = true))
    }

    /** Opens the app on this test's server, on chat [chat] when given. */
    @Test fun theAppChecksForUpdatesOnlyWhenTold() {
        val app = launch()
        app.onActivity { ViewModelProvider(it)[AppViewModel::class.java].goTo = Page(Place.SETTINGS) }
        val updates = Updates(ApplicationProvider.getApplicationContext<Context>())
        see(hasText("not running and cannot start", substring = true))
        tap(hasText("Never"))
        tap(hasText("Every 3 days"))
        see(hasText("Checks go to GitHub", substring = true))
        assertEquals(Every.DAYS_3, updates.every)
        tap(hasText("Every 3 days"))
        tap(hasText("Never"))
        see(hasText("not running and cannot start", substring = true))
        assertEquals(Every.NEVER, updates.every)
    }

    private fun launch(chat: String? = null): ActivityScenario<MainActivity> {
        Settings(ApplicationProvider.getApplicationContext<Context>()).apply {
            save(ServerConfig("http://127.0.0.1:${server.address.port}", "", "llama-3"))
            saveLastChat(chat)
        }
        return ActivityScenario.launch(MainActivity::class.java).also { app = it }
    }

    /** The automations that may start a talk on this phone. */
    private fun callers() = TalkStore.of(ApplicationProvider.getApplicationContext()).callers("http://127.0.0.1:${server.address.port}")

    /** Opens the Helper agent's settings and changes its instructions, once its choices are read. */
    private fun editHelper() {
        tap(hasText("Agents"))
        tap(hasContentDescription("Options for Helper"))
        tap(hasText("Settings"))
        see(hasText("Old words"))
        rule.waitUntil(WAIT) { sent.containsKey("GET /api/chats/agents/builtin-grants") }
        rule.onNode(hasText("Old words")).performTextReplacement("New words")
        see(hasText("New words"))
    }

    /** Fills the text field at place [index] on the page. */
    private fun write(index: Int, text: String) = rule.onAllNodes(hasSetTextAction())[index].performTextReplacement(text)

    /** Android's word that the keyboard came up or went away; Robolectric has none of its own. */
    private fun keyboard(up: Boolean) = app!!.onActivity {
        val ime = WindowInsets.Type.ime()
        it.window.decorView.dispatchApplyWindowInsets(WindowInsets.Builder().setInsets(ime, Insets.of(0, 0, 0, if (up) 390 else 0)).setVisible(ime, up).build())
    }

    private fun shown(what: SemanticsMatcher) = rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun see(what: SemanticsMatcher) = rule.waitUntil(WAIT) { shown(what) }

    /** Waits until a file as [right] is saved; that takes several calls, and between them the app needs its turn. */
    private fun written(right: (String) -> Boolean) = rule.waitUntil(WAIT) { rule.waitForIdle(); sent["PUT /api/chats/files/content"]?.let(right) == true }

    private fun tap(what: SemanticsMatcher) {
        val button = what and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and !hasSetTextAction()
        see(button)
        rule.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        const val WAIT = 10_000L
        const val GARDEN = """{"id":"p1","slug":"garden","name":"Garden","status":"active"}"""
        const val REVIEW = """{"name":"weekly-review","layer":"personal","description":"At the end of a week","editable":true}"""
        const val PLAN = """{"id":"t1","name":"Morning plan","prompt":"Plan my day","kind":"schedule","schedule":"daily 08:00","enabled":true,"agent_id":"a1","source_chat_id":"c7","acts":["act.files"],"summary":"Every day at 08:00"}"""
        const val HELPER = """{"id":"a1","name":"Helper","model":"llama-3","instructions":"Old words","addons":["cal","mail"],"skills":["s1"],"network":"open","connections":{"mail":["x"]}}"""
    }
}
