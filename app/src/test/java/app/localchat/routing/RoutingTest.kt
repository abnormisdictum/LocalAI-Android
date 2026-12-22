package app.localchat.routing

import app.localchat.core.FakeServer
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RoutingTest {
    @get:Rule val server = FakeServer()

    @Test fun aRouterReadsAndSavesTheSame() = runBlocking {
        server.on("/api/router/status", """{"models":[{"name":"smart","policies":[{"label":"code","description":"Programs"},{"label":"short","description":"Quick"}],
            "candidates":[{"model":"coder","labels":["code"]},{"model":"tiny","labels":["short"]}],"fallback":"big"}]}""")
        val router = Routers.list(server.http).single()
        assertEquals(Router("smart", listOf(Way("code", "Programs", "coder"), Way("short", "Quick", "tiny")), "big"), router)
        val body = Routers.body(router.copy(ways = router.ways + Way("fix", "Bugs", "coder"), judge = "judge")).getJSONObject("router")
        assertEquals("""["code","fix"]""", body.getJSONArray("candidates").getJSONObject(0).getJSONArray("labels").toString())
        assertEquals(3, body.getJSONArray("policies").length())
        assertEquals("judge", body.getString("classifier_model"))
    }

    @Test fun aChoiceWithoutAKindIsForEverythingElse() = runBlocking {
        server.on("/api/router/decide", """{"candidate":"big","labels":["code"],"fallback":true,"score":0.2,"latency_ms":24}""")
        assertEquals(Choice("smart", "big", "", 0.2, 24, false), Routers.ask(server.http, "smart", "Hi"))
    }

    @Test fun theFilterTellsKindsNotWords() = runBlocking {
        server.on("/api/pii/redact", """{"redacted_text":"Mail [EMAIL]","masked":true,"entities":[{"entity_type":"EMAIL_ADDRESS"},{"entity_type":"EMAIL_ADDRESS"}]}""")
        assertEquals(Hidden("Mail [EMAIL]", false, listOf("Email address")), Privacy.hide(server.http, "Mail a@b.c", ""))
        assertTrue(!JSONObject(server.sent.last()).has("model"))
    }

    @Test fun onlyTheLastWeekCounts() {
        fun at(time: String, action: String = "mask") = Private("x", action, "", time)
        val found = listOf(at("2026-12-22T08:00:00Z"), at("2026-12-20T08:00:00.5Z", "block"), at("2026-12-21T08:00:00Z", "allow"), at("2026-12-01T08:00:00Z"), at(""))
        assertEquals(2, Privacy.week(found, Instant.parse("2026-12-22T12:00:00Z")))
    }
}
