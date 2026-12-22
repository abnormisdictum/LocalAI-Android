package app.localchat.automations

import app.localchat.core.objects
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsTest {
    private val row = listOf(
        StepDraft("step1", Job.ASK, "Read the notes", listOf(Steps.FILE), agentId = "a1"),
        StepDraft("step2", Job.ONLY, "problem", listOf("step1")),
        StepDraft("step3", Job.SEND, "Look at this:", listOf("step1"), place = Place("k1", "42"), asks = true),
        StepDraft("step4", Job.TELL, "", listOf("step1")),
    )

    @Test fun whatIsSavedReadsBackTheSame() = assertEquals(row, Steps.of(Steps.body(row, "Weekly", "t1", mapOf("a1" to "summary"))))

    @Test fun linksOrderTheStepsAndFillThem() {
        val body = Steps.body(row, "Weekly", "t1", mapOf("a1" to "summary"))
        val links = body.objects("links").map { listOf("from", "field", "to", "input").joinToString(" ") { key -> it.optString(key, "-") } }
        assertEquals("start - step1 -", links.first())
        assertTrue("start path step1 path" in links && "step1 summary step2 step1" in links && "step2 - step3 -" in links)
        assertEquals("""["act.send"]""", body.getJSONArray("acts").toString())
        val (_, ask, _, send, tell) = body.objects("steps")
        assertEquals("Read the notes\n\n{path}", ask.getJSONObject("config").getString("instructions"))
        assertTrue(send.has("ask"))
        assertEquals("Weekly", tell.getJSONObject("config").getString("title"))
    }

    @Test fun aChangeKeepsWhatTheFormDoesNotShow() {
        val before = Steps.body(row, "Weekly", "t1", emptyMap()).put("version", 7).put("keep_details_seconds", 0).put("acts", JSONArray(listOf("act.send", "act.addons:mail")))
        before.objects("steps")[1].put("time_limit_seconds", 60)
        val body = Steps.body(row.take(1), "Weekly", "t1", emptyMap(), before)
        assertEquals("7 0 60", "${body.getInt("version")} ${body.getInt("keep_details_seconds")} ${body.objects("steps")[1].getInt("time_limit_seconds")}")
        assertEquals("""["act.addons:mail"]""", body.getJSONArray("acts").toString())
    }

    @Test fun whatIsNotAPlainRowIsLeftToTheWebPage() {
        val body = { Steps.body(row, "Weekly", "t1", emptyMap()) }
        assertNull(Steps.of(body().apply { objects("steps")[1].put("kind", "paths") }))
        assertNull(Steps.of(body().apply { objects("steps")[1].put("each", JSONObject()) }))
        assertNull(Steps.of(body().apply { getJSONArray("links").put(JSONObject().put("from", "step1").put("to", "step4")) }))
        assertNull(Steps.of(body().apply { objects("steps")[1].getJSONObject("config").put("instructions", "About {topic}, briefly\n\n{path}") }))
    }

    @Test fun aStepUsesOnlyWhatComesBeforeIt() {
        val moved = Steps.tidy(listOf(row[1], row[0]))
        assertEquals(listOf(emptyList(), listOf(Steps.FILE)), moved.map(StepDraft::uses))
        assertEquals("Choose whose answer to look at.", moved.first().problem)
        assertFalse(row.any { it.problem != null })
        assertEquals(StepDraft("step5", Job.TELL, uses = listOf("step1")), Steps.next(row, Job.TELL))
    }
}
