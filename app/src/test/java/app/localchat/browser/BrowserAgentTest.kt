package app.localchat.browser

import app.localchat.chat.Attached
import app.localchat.chat.Chat
import app.localchat.chat.ChatSettings
import app.localchat.chat.Chats
import app.localchat.chat.Completions
import app.localchat.chat.Line
import app.localchat.chat.Usage
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.objects
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAgentTest {
    private val requests = mutableListOf<JSONObject>()
    private val replies = ArrayDeque<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v1/chat/completions") { exchange ->
            requests += JSONObject(exchange.requestBody.readBytes().decodeToString())
            extras += exchange.requestHeaders.getFirst("Extra-Usage")
            val body = replies.removeFirst().toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val extras = mutableListOf<String?>()
    private val http = Http(ServerConfig("http://127.0.0.1:${server.address.port}", "", "llama"))

    @After fun stop() = server.stop(0)

    @Test fun runsBrowserStepsUntilTheModelAnswers() = runBlocking {
        replies += stream("""{"role":"assistant","reasoning":"Let me "}""", """{"reasoning":"look"}""", call(0, "browser_open", """{"url":"""), """{"tool_calls":[{"index":0,"function":{"arguments":"\"example.com\"}"}}]}""")
        replies += stream("""{"content":"Done, the "}""", """{"content":"page says hello."}""")
        val messages = BrowserAgent.start(listOf(Line("user", "Earlier"), Line("tool", "skipped"), Line("assistant", "Sure")))
        messages.put(Completions.message("user", "Open example.com"))
        val steps = mutableListOf<String>()
        val lines = mutableListOf<Line>()
        val words = mutableListOf<String>()
        val answer = BrowserAgent.turn(
            http, "llama", messages, ChatSettings(temperature = 0.2, reasoningEffort = "low"), JSONArray(BrowserAgent.tools(vision = true)),
            act = { tool, args -> JSONObject().put("done", "Opened ${args.getString("url")}").put("title", tool).put("screenshot", "AAAA") },
            onStep = steps::add, onWords = words::add, onLine = lines::add,
        )
        assertEquals("Done, the page says hello.", answer)
        assertEquals(listOf("Opening example.com"), steps)
        assertEquals(listOf(Line("tool", "Browser: Opened example.com")), lines)
        assertEquals("Done, the page says hello.", words.last())
        assertTrue(requests.first().getBoolean("stream"))
        assertEquals(11, requests.first().getJSONArray("tools").length())
        assertEquals(0.2, requests.first().getDouble("temperature"), 0.0)
        assertEquals("low", requests.first().getString("reasoning_effort"))
        assertFalse(requests.first().has("top_p"))
        // system, user, assistant, user: the tool line from the earlier chat is left out.
        assertEquals(4, requests.first().getJSONArray("messages").length())
        val second = requests.last().getJSONArray("messages")
        assertEquals("Let me look", second.getJSONObject(4).getString("reasoning")) // the server gets the model's thoughts back
        val toolResult = second.getJSONObject(5)
        assertEquals("tool", toolResult.getString("role"))
        assertEquals("t1", toolResult.getString("tool_call_id"))
        assertFalse(toolResult.getString("content").contains("screenshot"))
        assertTrue(second.getJSONObject(6).get("content") is JSONArray) // the picture, for a model that can see
    }

    /** A streamed reply made of [deltas]. */
    private fun stream(vararg deltas: String) =
        deltas.joinToString("") { """data: {"choices":[{"delta":$it}]}""" + "\n\n" } + """data: {"choices":[{"delta":{},"finish_reason":"stop"}]}""" + "\n\ndata: [DONE]\n\n"

    private fun call(index: Int, name: String, arguments: String) =
        """{"tool_calls":[{"index":$index,"id":"t${index + 1}","type":"function","function":{"name":"$name","arguments":${JSONObject.quote(arguments)}}}]}"""

    @Test fun stepsForAPageThatIsGoneAreNotDone() = runBlocking {
        replies += stream("""{"content":"I'll sign up."}""", call(0, "browser_type", """{"element":1,"text":"Sam","more":false}"""), call(1, "browser_click", """{"element":2}"""), call(2, "browser_click", """{"element":3}"""))
        replies += stream("""{"content":"Done."}""")
        val messages = BrowserAgent.start(emptyList()).put(Completions.message("user", "Sign up"))
        val done = mutableListOf<Pair<Int, Boolean>>()
        val lines = mutableListOf<Line>()
        BrowserAgent.turn(
            http, "llama", messages, ChatSettings(), JSONArray(BrowserAgent.tools(vision = false)),
            act = { _, args ->
                done += args.getInt("element") to args.getBoolean(Tab.MORE)
                JSONObject().put("done", "ok").apply { if (args.getInt("element") == 2) put(Tab.CHANGED, true).put("page", "The next page") }
            },
            onStep = {}, onWords = {}, onLine = lines::add,
        )
        assertEquals(listOf(1 to true, 2 to true), done) // the app says whether more follows, not the model
        assertEquals(listOf("assistant", "tool", "tool"), lines.map(Line::role))
        val seen = requests.last().getJSONArray("messages").objects().filter { it.getString("role") == "tool" }.map { it.getString("content") }
        assertEquals(3, seen.size)
        assertTrue("The next page" in seen[1]) // still in full, though a refused step came after it
        assertTrue("Not done" in seen[2])
    }

    @Test fun hearsWhatEachRequestUsed() = runBlocking {
        val counts = """data: {"choices":[],"usage":{"prompt_tokens":3000,"completion_tokens":50,"total_tokens":3050,"timing_prompt_processing":400.0,"timing_token_generation":2500.0}}"""
        replies += stream("""{"content":"Hello."}""").replace("data: [DONE]", "$counts\n\ndata: [DONE]")
        replies += stream("""{"content":"Hello."}""") // a server that doesn't say
        val used = mutableListOf<Usage>()
        repeat(2) {
            BrowserAgent.turn(http, "llama", BrowserAgent.start(emptyList()), ChatSettings(), JSONArray(), act = { _, _ -> JSONObject() }, onStep = {}, onWords = {}, onLine = {}, onUsage = used::add)
        }
        assertTrue(requests.first().getJSONObject("stream_options").getBoolean("include_usage"))
        assertEquals("true", extras.first())
        assertEquals(listOf(Usage(used = 3000, completion = 50, speed = 20.0, model = "llama", promptMs = 400.0)), used)
    }

    @Test fun anAnswerThatBreaksOffIsAFailure() = runBlocking {
        replies += """data: {"choices":[{"delta":{"content":"The price is"}}]}""" + "\n\n"
        val answer = runCatching { Completions.stream(http, Completions.request("llama", JSONArray())).toList() }
        assertTrue(answer.exceptionOrNull() is IOException)
    }

    @Test fun picturesAreOnlyForModelsThatSee() {
        val names = BrowserAgent.tools(vision = false).map { it.getJSONObject("function").getString("name") }
        assertFalse("browser_picture" in names)
        assertEquals(names.toSet() + "browser_picture", BrowserAgent.names)
    }

    @Test fun keepsOnlyTheNewestPageInFull() {
        val picture = { JSONObject().put("role", "user").put("content", JSONArray().put(JSONObject().put("type", "image_url"))) }
        val page = { done: String -> Completions.message("tool", JSONObject().put("done", done).put("url", "https://a.b/").put("page", "long page text").toString()) }
        val refused = Completions.message("tool", """{"error":"Not done"}""")
        val messages = JSONArray().put(page("Opened a.b")).put(picture()).put(page("Clicked “Go”")).put(picture()).put(refused)
        BrowserAgent.compact(messages)
        assertTrue(messages.getJSONObject(1).get("content") is String)
        assertTrue(messages.getJSONObject(3).get("content") is JSONArray)
        val older = JSONObject(messages.getJSONObject(0).getString("content"))
        assertEquals(2, older.length())
        assertEquals("Opened a.b", older.getString("done"))
        assertTrue(messages.getJSONObject(2).getString("content").contains("long page text"))
        BrowserAgent.compact(messages) // again, before the next step: nothing more is lost
        assertEquals("Opened a.b", JSONObject(messages.getJSONObject(0).getString("content")).getString("done"))
    }

    @Test fun scrollCanTargetAnAreaOrElement() {
        val scroll = BrowserAgent.tools(vision = false).map { it.getJSONObject("function") }.first { it.getString("name") == "browser_scroll" }
        val parameters = scroll.getJSONObject("parameters")
        assertTrue(parameters.getJSONObject("properties").has("element"))
        assertEquals(0, parameters.getJSONArray("required").length())
        assertEquals("Scrolling to the bottom", BrowserAgent.doing("browser_scroll", JSONObject().put("direction", "bottom")))
        assertEquals("Scrolling to a part of the page", BrowserAgent.doing("browser_scroll", JSONObject().put("element", 4)))
    }

    @Test fun errorsReadPlainly() =
        assertEquals("Couldn't do that: There is no element 9", BrowserAgent.done(JSONObject().put("error", "There is no element 9")))

    @Test fun savedLinesGoAfterTheChat() {
        val export = JSONObject().put("title", "Trip").put("messages", JSONArray().put(JSONObject().put("role", "user").put("text", "Hi")))
        val saved = Chats.appended(export, listOf(Line("user", "Book it"), Line("assistant", "Booked")), "2026-12-15T15:00:00Z")
        assertEquals(3, saved.getJSONArray("messages").length())
        assertEquals("Booked", saved.getJSONArray("messages").getJSONObject(2).getString("text"))
        assertEquals(1, export.getJSONArray("messages").length()) // the original is untouched
    }

    @Test fun onlyAChatThatLosesNothingIsWrittenAgain() {
        val chat = Chat("c1", "Trip", "llama")
        val lines = listOf(Line("user", "Hi"), Line("tool", "Browser: Opened a.b"), Line("assistant", "Done"))
        assertTrue(Chats.copies(chat, lines))
        assertTrue(Chats.copies(chat.copy(projectId = "p1"), lines)) // the project is set again
        assertFalse(Chats.copies(chat.copy(agentId = "a1"), lines))
        assertFalse(Chats.copies(chat, lines + Line("tool", "write: notes.md")))
        assertFalse(Chats.copies(chat, lines + Line("goal", "Finish")))
        assertFalse(Chats.copies(chat, listOf(Line("user", "Look", files = listOf(Attached("a.pdf", "application/pdf", 1, "/a.pdf", false))))))
    }

    @Test fun knowsTheHomeNetwork() {
        val home = listOf("192.168.1.1", "10.0.0.8", "172.20.3.4", "127.0.0.1", "169.254.1.1", "100.100.1.1", "0.0.0.0", "::1", "fe80::1", "fd12::1", "::ffff:192.168.1.1")
        val internet = listOf("93.184.216.34", "172.32.0.1", "100.128.0.1", "2606:2800:220:1::1")
        assertEquals(emptyList<String>(), home.filterNot { HomeNetwork.local(InetAddress.getByName(it)) })
        assertEquals(emptyList<String>(), internet.filter { HomeNetwork.local(InetAddress.getByName(it)) })
    }
}
