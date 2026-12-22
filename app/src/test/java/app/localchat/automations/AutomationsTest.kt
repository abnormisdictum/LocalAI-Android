package app.localchat.automations

import app.localchat.core.objects
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationsTest {
    private val weekly = JSONObject(
        """{"id":"t1","name":"Weekly report","prompt":"Report","kind":"schedule","schedule":"weekly mon,fri 09:30","time_zone":"Europe/Paris","daily_cap":4,"run_limit":"30m",
        "enabled":true,"agent_id":"a1","source_chat_id":"c9","acts":["act.files"],"quiet_seconds":7,"summary":"Every Monday and Friday at 09:30","next_run":"2026-12-25T08:30:00Z","read_only":false,
        "delivery":{"target":"channel","connection_id":"k1","connection_name":"Family","channel_label":"#news","mode":"on_change"},"plan":{"reads":"/x"}}""",
    )

    @Test fun theServersSchedulesAreReadAndWrittenTheSame() {
        listOf("daily 08:00", "weekdays 09:30", "weekly mon,thu 09:30", "monthly 15 08:00", "once 2026-12-24 18:00", "0 * * * *", "0 */6 * * *", "*/15 * * * *").forEach {
            val read = Schedule.of(it)
            assertFalse(it, read.repeat == Repeat.CRON)
            assertEquals(it, read.text)
        }
    }

    @Test fun aScheduleNoChoiceStandsForStaysAsItIs() = listOf("15 7 * * 1-5", "0 */5 * * *", "*/7 * * * *", "0 8 1 * *", "").forEach {
        assertEquals(it, Repeat.CRON, Schedule.of(it).repeat)
        assertEquals(it, Schedule.of(it).text)
    }

    @Test fun aChangeKeepsWhatTheFormDoesNotShow() {
        val draft = Automations.draft(weekly, steps = false)
        assertEquals(setOf("mon", "fri"), draft.schedule.days)
        val body = Automations.body(draft.copy(prompt = "Report briefly"), weekly)
        assertEquals("Report briefly", body.getString("prompt"))
        listOf("kind", "schedule", "time_zone", "daily_cap", "run_limit", "enabled", "agent_id", "source_chat_id", "quiet_seconds").forEach { assertEquals(it, weekly.get(it), body.get(it)) }
        assertFalse("unchanged, so not checked again", body.has("delivery") || body.has("acts"))
        assertFalse(body.has("summary") || body.has("next_run"))
    }

    @Test fun onlyWhatChangedAboutAnswersIsSent() {
        val draft = Automations.draft(weekly, steps = false)
        assertEquals("Family · #news", draft.place.label)
        assertEquals("""{"mode":"on_problem"}""", Automations.body(draft.copy(report = Report.PROBLEM), weekly).getJSONObject("delivery").toString())
        assertEquals("inbox", Automations.body(draft.copy(place = Place()), weekly).getJSONObject("delivery").getString("target"))
        val moved = Automations.body(draft.copy(place = Place("k2", "42", "Work · #all")), weekly).getJSONObject("delivery")
        assertEquals("channel k2 42 on_change", listOf("target", "connection", "channel", "mode").joinToString(" ", transform = moved::getString))
        assertEquals("[]", Automations.body(draft.copy(acts = emptyList()), weekly).getJSONArray("acts").toString())
    }

    @Test fun aNewOneIsReadOnlyAndGoesToTheInbox() {
        val body = Automations.body(AutomationDraft(prompt = "Summarise my notes of this week and say what is left to do", model = "m", start = Start.CALL))
        assertEquals("event webhook", body.getString("kind") + " " + body.getString("source"))
        assertEquals("Summarise my notes of this week and say…", body.getString("name"))
        assertFalse(body.has("acts") || body.has("delivery") || body.has("schedule"))
    }

    @Test fun missingPartsAreNamed() {
        assertEquals("Choose the folder to watch.", AutomationDraft(start = Start.FILE).whenProblem)
        assertEquals("Choose the date.", AutomationDraft(schedule = Schedule(Repeat.ONCE)).whenProblem)
        assertEquals("Say what it should do.", AutomationDraft(model = "m").whatProblem)
        assertEquals("Choose an agent or a model.", AutomationDraft(prompt = "x").whatProblem)
        assertNull(AutomationDraft(steps = true).whatProblem)
    }

    @Test fun workflowsJoinTheTriggerThatStartsThem() {
        val flows = JSONArray(
            """[{"id":"w1","name":"x","trigger_id":"t1","enabled":false,"steps":[{"id":"s","kind":"start"},{"id":"a","kind":"agent","title":"Write"},{"id":"b","kind":"send"}],"problems":[{"message":"No channel"}]},
            {"id":"w2","name":"By hand","enabled":true,"steps":[]}]""",
        )
        val (report, hand) = Automations.join(listOf(weekly), flows.objects())
        assertFalse("its steps are off", report.on)
        assertEquals(listOf("Write", "Send a message"), report.flow!!.steps.map(Step::name))
        assertEquals(listOf("No channel"), report.flow!!.problems)
        assertEquals("t1 w2", report.key + " " + hand.key)
        assertEquals(Start.HAND, hand.start)
    }

    @Test fun aRunOfStepsIsNotAChat() {
        val json = JSONObject(weekly.toString()).put("last_run", JSONObject("""{"id":"r1","status":"failed","chat_id":"wfr_9","started":"2026-12-22T08:00:00Z","ended":"2026-12-22T08:02:05Z","due":"2026-12-22T08:00:00Z"}"""))
        val last = Automations.join(listOf(json), emptyList()).single().last!!
        assertEquals("", last.chat)
        assertEquals("2 min", last.length)
        assertTrue(last.failed)
    }

    @Test fun momentsReadLikeACalendar() {
        val today = LocalDate.of(2026, 12, 22)
        val zone = ZoneId.of("Europe/Stockholm")
        assertTrue(moment("2026-12-22T07:00:00Z", today, zone).startsWith("Today "))
        assertTrue("midnight there is another day", moment("2026-12-22T23:30:00Z", today, zone).startsWith("Tomorrow "))
        assertEquals("", moment("", today, zone))
    }
}
