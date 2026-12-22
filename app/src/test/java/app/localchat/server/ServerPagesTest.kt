package app.localchat.server

import app.localchat.core.FakeServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerPagesTest {
    @get:Rule val server = FakeServer()
    private val http get() = server.http

    @Test fun updatesNameWhatIsNewAndLeaveOutWhatIsNot() = runBlocking {
        server.on("/api/backends/updates", """{"items":[{"id":"gallery:llama-cpp","kind":"gallery","name":"llama-cpp","state":"update"}]}""")
        server.on("/api/models/updates", """{"items":[{"name":"qwen","state":"update-available","configOnly":true},{"name":"mine","state":"edited"},{"name":"old","state":"up-to-date"},{"name":"kept","state":"held"}]}""")
        val updates = Updates.list(http)
        assertEquals(listOf("gallery:llama-cpp", "model:qwen", "model:mine"), updates.map(Update::key))
        assertEquals(listOf(true, true, false), updates.map(Update::ready))
    }

    @Test fun updatingSaysWhatItStopsAndSendsKindAndName() = runBlocking {
        server.on("/api/updates/runs/preview", """{"items":[{"key":"gallery:a:b","risk":[{"code":"stops_models"}]}]}""")
        assertEquals("Models that use these stop for a moment.", Updates.risks(http, listOf("gallery:a:b")))
        assertEquals("""[{"kind":"gallery","name":"a:b"}]""", JSONObject(server.sent.last()).getJSONArray("items").toString())
    }

    @Test fun cleaningOnlyDeletesWhenAskedTo() = runBlocking {
        server.on("/api/storage/reclaim", """{"evict":[{"id":"a.png"}],"evict_total":3,"bytes_freed":4800}""")
        val heap = Heap("outputs", 5000, 9, on = true)
        assertEquals(Cleaning(heap, listOf("a.png"), 3, 4800), Updates.clean(http, heap))
        assertTrue(JSONObject(server.sent.last()).getBoolean("dry_run"))
        Updates.clean(http, heap, now = true)
        assertFalse(JSONObject(server.sent.last()).getBoolean("dry_run"))
    }

    @Test fun aPersonKeepsApartWhatWasDecidedFromTheDefaults() = runBlocking {
        server.on("/api/auth/admin/users", """{"users":[{"id":"u1","name":"Elin","role":"user","status":"active","permissions":{"agents":true,"images":false},"explicit_permissions":{"agents":true,"images":null},
            "allowed_models":{"enabled":true,"models":["a"]},"quotas":[{"id":"q","model":"","max_total_tokens":100000,"max_requests":null,"window":"1d","current_total_tokens":41000}]}]}""")
        val elin = People.list(http).single()
        assertEquals(mapOf("agents" to true), elin.set)
        assertEquals(false, elin.may["images"])
        assertEquals(Allowed(true, listOf("a")), elin.models)
        assertFalse(elin.addons.limited)
        assertEquals(Limit("q", "", 100_000, null, "1d", 41_000, 0), elin.limits.single())
    }

    @Test fun anInvitationIsALinkToThisServer() = runBlocking {
        server.on("/api/auth/admin/invites", """{"id":"i","code":"abc+1"}""")
        assertEquals(server.config.baseUrl.trimEnd('/') + "/invite/abc%2B1", People.invite(http, " ", 7))
        assertEquals(168, JSONObject(server.sent.last()).getInt("expiresInHours"))
    }

    @Test fun usageAddsUpByModelAndPerson() = runBlocking {
        server.on("/api/usage/all", """{"usage":[{"model":"a","user_id":"1","user_name":"Elin","total_tokens":10,"request_count":1},{"model":"b","user_id":"2","total_tokens":50,"request_count":2},{"model":"a","user_id":"2","total_tokens":45,"request_count":1}]}""")
        val usage = Activity.usage(http, "week", all = true)
        assertEquals(listOf("a" to 55L, "b" to 50L), usage.models)
        assertEquals(mapOf("1" to "Elin", "2" to "2"), usage.people)
        assertEquals(10L, usage.of("1").tokens)
        assertEquals(listOf("950", "9.5 k", "412 k", "1.3 M"), listOf(950L, 9_500, 412_300, 1_300_000).map(::short))
    }

    @Test fun aRequestShowsWhatWasSent() = runBlocking {
        server.on("/api/traces/t1", """{"id":"t1","duration":842000000,"request":{"method":"POST","path":"/v1/chat/completions","body":"SGk="},"response":{"status":500,"body":null}}""")
        val (request, asked, answered) = Activity.request(http, "t1")
        assertEquals("Chat", request.title)
        assertEquals(842L, request.millis)
        assertTrue(request.failed)
        assertEquals("Hi", asked)
        assertEquals("", answered)
    }

    @Test fun aServerAloneHasNoCluster() = runBlocking {
        server.on("/api/nodes", """{"error":"distributed mode not enabled"}""", 503)
        assertNull(Cluster.nodes(http))
    }

    @Test fun aRuleKeepsTheMachinesItIsFor() = runBlocking {
        server.on("/api/nodes/scheduling", "{}")
        Cluster.place(http, Placement("qwen", 1, 2, everywhere = false, where = """{"room":"attic"}"""))
        assertEquals("attic", JSONObject(server.sent.last()).getJSONObject("node_selector").getString("room"))
    }

    @Test fun modelSettingsAreSentAsATree() {
        val sent = ModelDetails.nested(mapOf("context_size" to 8192L, "parameters.temperature" to 0.5, "parameters.top_k" to 4L, "stopwords" to listOf("a")))
        assertEquals(0.5, sent.getJSONObject("parameters").getDouble("temperature"), 0.0)
        assertEquals(4, sent.getJSONObject("parameters").getInt("top_k"))
        assertEquals("a", sent.getJSONArray("stopwords").getString(0))
        val number = Option("x", "X", "", "", "int", emptyMap(), false)
        assertNull(ModelDetails.typed(number, "ten"))
        assertEquals(10L, ModelDetails.typed(number, " 10 "))
    }

    @Test fun aPageOfHuggingFaceIsARepository() {
        assertEquals("huggingface://unsloth/Qwen3-14B-GGUF", Adding.link(" https://huggingface.co/unsloth/Qwen3-14B-GGUF?x=1 "))
        assertEquals("ollama://gemma3:4b", Adding.link("ollama.com/library/gemma3:4b"))
        val file = "https://huggingface.co/a/b/resolve/main/c.gguf"
        assertEquals(file, Adding.link(file))
        assertFalse(Adding.canLook(file))
    }

    @Test fun aModelSeveralEnginesRunAsksWhich() {
        server.on("/models/import-uri", """{"error":"ambiguous import","candidates":["vllm","mlx"]}""", 400)
        assertEquals(listOf("vllm", "mlx"), assertThrows(ManyEngines::class.java) { runBlocking { Adding.add(http, "huggingface://a/b") } }.engines)
    }

    @Test fun anotherServerThatCantBeUsedSaysWhy() {
        server.on("/api/remotes/test", """{"ok":false,"step":"auth","message":"401"}""")
        assertEquals("It refused the key.", assertThrows(IllegalStateException::class.java) { runBlocking { FarServers.test(http, "openai", " http://x ", "k") } }.message)
        assertEquals("http://x", JSONObject(server.sent.last()).getString("url"))
    }
}
