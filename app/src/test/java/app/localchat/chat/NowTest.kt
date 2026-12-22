package app.localchat.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NowTest {
    private fun now(json: String) = Now.of(JSONObject("""{"id":"c","model":"m",$json}"""))

    @Test fun aQuietChatHasNothingWaiting() = assertEquals(Now(Chat("c", "", "m")), now(""""title":"""""))

    @Test fun waitingMessagesAndThePlaceInLine() {
        val now = now(""""pending":[{"id":"p1","text":"and this","attachments":[{"name":"a.pdf"}]}],"waiting":{"agent_name":"Home","place":2}""")
        assertEquals(Pending("p1", "and this", listOf(Attached("a.pdf", ""))), now.pending.single())
        assertEquals(AgentQueue("Home", 2, false), now.queue)
    }

    @Test fun goalsSayHowTheyStand() {
        fun status(json: String) = now(""""goal":{"text":"g",$json}""").goal!!.status
        assertEquals("Goal · turn 3 of 20", status(""""state":"active","turns":3,"max_turns":20"""))
        assertEquals("Goal · starting", status(""""state":"active","turns":0,"max_turns":20"""))
        assertEquals("Goal paused. You paused it.", status(""""state":"paused","paused_by":"user""""))
        assertEquals("Needs you: which year?", status(""""state":"blocked","note":"which year?""""))
        assertEquals("Goal reached", status(""""state":"done""""))
    }

    @Test fun loopsThatEndedAreGoneAndTheOthersSayWhenTheyRun() {
        val loops = now(
            """"loops":[{"id":"1","prompt":"a","interval_seconds":7200,"state":"paused","reason":"limit"},{"id":"2","prompt":"b","state":"ended"},
            {"id":"3","prompt":"c","state":"pending","interval_seconds":300},{"id":"4","prompt":"d","state":"active","watch":{"reason":"the build","next_check":"2026-01-01T10:00:00Z"}}]""",
        ).loops
        assertEquals(listOf("1", "3", "4"), loops.map(Loop::id))
        assertEquals("Every 2 h · paused (limit)", loops[0].status)
        assertEquals("Every 5 min · waits for your OK", loops[1].status)
        assertEquals("the build", loops[2].prompt)
        assertTrue(loops[2].status.startsWith("Checked by the server · next at "))
    }

    @Test fun searchHitsKeepOnlyMarksInsideTheirWords() {
        val found = ChatSearch.parse(
            JSONObject("""{"partial":true,"hits":[{"chat":{"id":"c","origin":"trigger"},"seq":7,"role":"user","matches":2,"snippet":"the cat","highlights":[{"start":4,"end":7},{"start":5,"end":9},{"start":3,"end":3}]}]}"""),
        )
        val hit = found.hits.single()
        assertTrue(found.incomplete && hit.mine && hit.chat.automated)
        assertEquals(listOf("cat"), hit.marks.map(hit.snippet::substring))
    }

    @Test fun answersAreReadAloudAFewSentencesAtATime() {
        assertEquals(listOf("One. Two? Three!"), ReadAloud.pieces("One. Two?\nThree!"))
        val long = "word ".repeat(50).trim() + "."
        assertEquals(listOf(long, long), ReadAloud.pieces("$long $long"))
        assertEquals(emptyList<String>(), ReadAloud.pieces(" "))
    }
}
