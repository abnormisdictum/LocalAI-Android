package app.localchat.automations

import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.changes
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.projects.Waiting
import java.io.Serializable
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import org.json.JSONArray
import org.json.JSONObject

/** What starts an automation. This app makes the first three; [EVENT], a change an add-on reports, is chosen on LocalAI's web page. */
enum class Start { TIME, FILE, CALL, EVENT, HAND }

/** One step of a [Flow]: its [kind] in plain words, and its own name if it has one. */
data class Step(val id: String, val kind: String, val title: String) {
    val name get() = title.ifBlank { kind }
}

/** The steps of an automation that has several, as the server holds them in [json]; [problems] keep it from being turned on. */
data class Flow(val id: String, val enabled: Boolean, val steps: List<Step>, val problems: List<String> = emptyList(), val json: JSONObject = JSONObject())

/**
 * Something the server does by itself: when it [start]s, an agent is asked, the person is reminded
 * ([reminds]) or the steps of its [flow] run. [id] is that of its trigger, "" when only a hand starts
 * it. [summary] says when it runs and [next] when that is, as ISO-8601 text.
 */
data class Automation(
    val id: String,
    val name: String,
    val summary: String,
    val start: Start,
    val on: Boolean,
    val prompt: String = "",
    val agentId: String = "",
    val model: String = "",
    val next: String = "",
    val broken: Boolean = false,
    val reminds: Boolean = false,
    val readOnly: Boolean = true,
    val acts: List<String> = emptyList(),
    val place: Place = Place(),
    val report: Report = Report.ALWAYS,
    val address: String = "",
    val last: Run? = null,
    val flow: Flow? = null,
) {
    /** Whether its answers come to the inbox with a chat of their own, so that a talk can start with one. */
    val canTalk get() = id.isNotEmpty() && flow == null && !reminds && place.inbox && report != Report.PROBLEM

    /** What tells it apart from every other one. */
    val key get() = id.ifEmpty { flow?.id.orEmpty() }
}

/** One time an automation ran. [chat] is what it said and did, for one that asks an agent; one with steps has a page of them instead ([steps]). */
data class Run(
    val id: String,
    val status: String,
    val reason: String = "",
    val at: String = "",
    val length: String = "",
    val chat: String = "",
    val file: String = "",
    val steps: Boolean = false,
) {
    val going get() = status in setOf("queued", "running", "waiting")
    val failed get() = status == "failed" || status == "blocked"

    /** How it stands, in a word or two. */
    val label
        get() = when (status) {
            "queued" -> tr("Waiting its turn")
            "running" -> tr("Running")
            "waiting" -> tr("Waits for you")
            "done" -> tr("Done")
            "failed" -> tr("Failed")
            "blocked" -> tr("Not allowed")
            "skipped" -> tr("Skipped")
            "stopped" -> tr("Stopped")
            else -> status
        }
}

/** How one step of a run went; [output] is what it gave, while the server keeps that. */
data class StepRun(val step: String, val run: Run, val output: String)

/** Where answers go: the inbox (nothing set), a [channel] of a chat app's [connection], or, for a [label] alone, where the automation already sends them. */
data class Place(val connection: String = "", val channel: String = "", val label: String = "") : Serializable {
    val inbox get() = connection.isEmpty() && label.isEmpty()
}

/** Which runs are told about. */
enum class Report(val value: String, private val words: String) {
    ALWAYS("always", "Every run"), CHANGE("on_change", "Only when the answer changes"), PROBLEM("on_problem", "Only when it fails");

    val label get() = tr(words)
}

/** An automation as its form holds it. [id] is "" for a new one, which [start] says the kind of; [steps] when a flow does the work. [talks], whether it may start a talk, is kept on this phone alone. */
data class AutomationDraft(
    val id: String = "",
    val name: String = "",
    val start: Start = Start.TIME,
    val schedule: Schedule = Schedule(),
    val zone: String = ZoneId.systemDefault().id,
    val folder: String = "",
    val agentId: String = "",
    val model: String = "",
    val prompt: String = "",
    val place: Place = Place(),
    val report: Report = Report.ALWAYS,
    val acts: List<String> = emptyList(),
    val mostRuns: Int? = null,
    val runLimit: String = "",
    val on: Boolean = true,
    val steps: Boolean = false,
    val reminds: Boolean = false,
    val talks: Boolean = false,
) : Serializable {
    /** Whether its answers come in a way that a talk can start with (see [Automation.canTalk]). */
    val canTalk get() = !steps && !reminds && place.inbox && report != Report.PROBLEM

    /** What is missing about when it runs; null when nothing is. */
    val whenProblem
        get() = when {
            start == Start.TIME -> schedule.problem
            start == Start.FILE && folder.isEmpty() -> tr("Choose the folder to watch.")
            else -> null
        }

    /** What is missing about what it does; null when nothing is. */
    val whatProblem
        get() = when {
            steps -> null
            prompt.isBlank() && !reminds -> tr("Say what it should do.")
            agentId.isEmpty() && model.isEmpty() -> tr("Choose an agent or a model.")
            else -> null
        }

    /** The name it gets when the person gives none: the start of what it does. */
    val title get() = name.trim().ifEmpty { prompt.trim().lineSequence().first().let { if (it.length > 40) it.take(40).substringBeforeLast(' ') + "…" else it } }
}

/** What the server says about a schedule before it is saved: its words and the next [times]; or [problem], why it can't be. */
data class Forecast(val summary: String = "", val times: List<String> = emptyList(), val problem: String = "")

/** A saved automation; [secret] is given once, for one that a web call starts: every call must carry it. */
data class Saved(val id: String, val secret: String = "") : Serializable

/** The server's automations: triggers (/api/chats/triggers) and the workflows some of them start (/api/chats/workflows). */
object Automations {
    private const val TRIGGERS = "/api/chats/triggers"
    private const val FLOWS = "/api/chats/workflows"
    private const val RECENT = 30

    /** Every automation: those that start by themselves, then the workflows only a hand starts. */
    suspend fun list(http: Http): List<Automation> = coroutineScope {
        val triggers = async { http.get("/api/chats/automations").objects("automations") }
        val flows = async { optional(emptyList()) { http.get(FLOWS).objects("workflows") } }
        join(triggers.await(), flows.await())
    }

    /** The automations of [triggers] and [flows], as the server lists each. */
    fun join(triggers: List<JSONObject>, flows: List<JSONObject>): List<Automation> {
        val byTrigger = flows.associateBy { it.text("trigger_id") }
        val known = triggers.map { it.getString("id") }.toSet()
        return triggers.map { automation(it, byTrigger[it.getString("id")]) } + flows.filter { it.text("trigger_id") !in known }.map(::byHand)
    }

    /** The automation with [key]; null when it is gone. */
    suspend fun find(http: Http, key: String) = list(http).find { it.key == key }

    /** The form of [automation], with what its trigger says now. */
    suspend fun edit(http: Http, automation: Automation) = draft(http.get(Http.path(TRIGGERS, automation.id)), automation.flow != null)

    fun draft(json: JSONObject, steps: Boolean) = AutomationDraft(
        id = json.getString("id"),
        name = json.text("name"),
        start = start(json),
        schedule = Schedule.of(json.text("schedule")),
        zone = json.text("time_zone"),
        folder = json.text("folder"),
        agentId = json.text("agent_id"),
        model = json.text("model"),
        prompt = json.text("prompt"),
        place = place(json),
        report = report(json),
        acts = json.texts("acts"),
        mostRuns = json.optInt("daily_cap").takeIf { it > 0 },
        runLimit = json.text("run_limit"),
        on = json.optBoolean("enabled"),
        steps = steps,
        reminds = json.has("watch"),
    )

    /** Makes the automation, or changes the one it is of, which starts from what the server has now: what the form doesn't show stays as it is. */
    suspend fun save(http: Http, draft: AutomationDraft): Saved {
        val answer = if (draft.id.isEmpty()) http.post(TRIGGERS, body(draft))
        else Http.path(TRIGGERS, draft.id).let { path -> http.put(path, body(draft, http.get(path))) }
        return answer.let { Saved(it.text("id").ifEmpty { draft.id }, it.text("secret")) }
    }

    /** What to send for [draft]. A change replaces the whole trigger, so it carries over what the form doesn't hold from [before]. */
    fun body(draft: AutomationDraft, before: JSONObject? = null): JSONObject {
        val json = JSONObject()
        if (before == null) {
            json.put("kind", when (draft.start) { Start.TIME -> "schedule"; Start.FILE -> "file"; else -> "event" })
            if (draft.start == Start.CALL) json.put("source", "webhook")
        } else CARRIED.forEach { if (before.has(it)) json.put(it, before.get(it)) }
        when (draft.start) {
            Start.TIME -> json.put("schedule", draft.schedule.text).put("time_zone", draft.zone)
            Start.FILE -> json.put("folder", draft.folder)
            else -> Unit
        }
        json.put("name", draft.title).put("prompt", draft.prompt).put("enabled", draft.on)
            .put("agent_id", draft.agentId).put("model", draft.model)
            .put("daily_cap", draft.mostRuns ?: 0).put("run_limit", draft.runLimit.trim())
        if (draft.acts.toSet() != before?.texts("acts").orEmpty().toSet()) json.put("acts", JSONArray(draft.acts))
        delivery(draft, before)?.let { json.put("delivery", it) }
        return json
    }

    /** What a change must send back as it was, or the server drops it. */
    private val CARRIED = listOf("kind", "schedule", "time_zone", "folder", "quiet_seconds", "source", "event_type", "matches", "source_chat_id")

    /** Where the answers go now, for the server; null when that didn't change (it checks each change against the connection). */
    private fun delivery(draft: AutomationDraft, before: JSONObject?): JSONObject? {
        val was = before?.let(::place) ?: Place()
        val mode = JSONObject().put("mode", draft.report.value)
        return when {
            draft.place != was -> if (draft.place.inbox) mode.put("target", "inbox") else mode.put("target", "channel").put("connection", draft.place.connection).put("channel", draft.place.channel)
            draft.report != (before?.let(::report) ?: Report.ALWAYS) -> mode
            else -> null
        }
    }

    /** Turns [automation] on or off: its steps, then its trigger, as the web interface does. */
    suspend fun turn(http: Http, automation: Automation, on: Boolean) {
        val way = if (on) "/enable" else "/disable"
        automation.flow?.let { http.post(Http.path(FLOWS, it.id) + way) }
        if (automation.id.isNotEmpty()) http.post(Http.path(TRIGGERS, automation.id) + way)
    }

    /** Starts [automation] now; gives the run when it is one with steps. */
    suspend fun run(http: Http, automation: Automation): Run? {
        val flow = automation.flow
        if (flow != null) return flowRun(http.post(Http.path(FLOWS, flow.id) + "/run"))
        http.post(Http.path(TRIGGERS, automation.id) + "/run")
        return null
    }

    suspend fun delete(http: Http, automation: Automation) {
        automation.flow?.let { http.delete(Http.path(FLOWS, it.id)) }
        if (automation.id.isNotEmpty()) http.delete(Http.path(TRIGGERS, automation.id))
    }

    /** The latest runs of [automation], newest first. */
    suspend fun runs(http: Http, automation: Automation, limit: Int = 20): List<Run> {
        val flow = automation.flow
        val path = if (flow != null) Http.path(FLOWS, flow.id) else Http.path(TRIGGERS, automation.id)
        return http.get("$path/runs?limit=$limit").objects("runs").map(if (flow != null) ::flowRun else ::run)
    }

    /** The latest runs of all of [automations], newest first, each with the one that ran. One whose runs can't be read is left out. */
    suspend fun recent(http: Http, automations: List<Automation>): List<Pair<Automation, Run>> = coroutineScope {
        automations.filter { it.last != null || it.flow != null }
            .map { each -> async { optional(emptyList()) { runs(http, each, limit = 10) }.map { each to it } } }.awaitAll().flatten()
            .sortedByDescending { (_, run) -> instant(run.at) }.take(RECENT)
    }

    /** A run with steps and how each went, now and each time that changes until it ended. */
    fun follow(http: Http, id: String) =
        http.changes(Http.path("$FLOWS/runs", id) + "/events").map { flowRunSteps(http, id) }.transformWhile { emit(it); it.first.going }

    suspend fun flowRunSteps(http: Http, id: String): Pair<Run, List<StepRun>> {
        val json = http.get(Http.path("$FLOWS/runs", id))
        return flowRun(json.getJSONObject("run")) to json.objects("steps").map {
            StepRun(it.text("step_id"), run(it).copy(reason = it.text("error"), at = it.text("started")), it.optJSONObject("output")?.toString(2).orEmpty())
        }
    }

    /** The steps of [automation] for their form: those it has, or its one task as the first; null when only LocalAI's web page can change them. */
    fun steps(automation: Automation): List<StepDraft>? = when {
        automation.flow != null -> Steps.of(automation.flow.json)
        automation.reminds || automation.start !in setOf(Start.TIME, Start.FILE) -> null
        else -> listOf(StepDraft("step1", Job.ASK, automation.prompt, listOfNotNull(Steps.FILE.takeIf { automation.start == Start.FILE }), automation.agentId))
    }

    /** Saves [steps] as what [automation] does from now on. [gives]: see [Steps.body]. */
    suspend fun saveSteps(http: Http, automation: Automation, steps: List<StepDraft>, gives: Map<String, String>) {
        val flow = automation.flow
        val body = Steps.body(steps, automation.name, automation.id, gives, flow?.json)
        if (flow == null) http.post(FLOWS, body) else http.put(Http.path(FLOWS, flow.id), body)
    }

    suspend fun stop(http: Http, run: Run) = http.post(Http.path("$FLOWS/runs", run.id) + "/stop")

    /** What the server makes of a schedule [text] on the clock of [zone]. */
    suspend fun forecast(http: Http, text: String, zone: String): Forecast = try {
        val json = http.get("$TRIGGERS/preview?when=${Http.encode(text)}&tz=${Http.encode(zone)}&n=3")
        Forecast(json.text("summary"), json.texts("times"))
    } catch (refused: ServerError) {
        if (refused.code == 400) Forecast(problem = refused.said) else throw refused
    }

    /** The channels of chat apps that answers may go to, besides the inbox. */
    suspend fun places(http: Http, draft: AutomationDraft): List<Place> {
        val json = http.get("$TRIGGERS/destinations?agent_id=${Http.encode(draft.agentId)}&trigger=${Http.encode(draft.id)}")
        return json.objects("connections").flatMap { app ->
            app.objects("channels").filterNot { it.optBoolean("current") }.map { channel ->
                Place(app.getString("id"), channel.getString("id"), app.text("name").ifBlank { app.text("kind_title") } + " · " + channel.text("label").ifBlank { channel.getString("id") })
            }
        }
    }

    /** Makes a new secret for one that a web call starts; the old one stops working. */
    suspend fun newSecret(http: Http, id: String): String = http.post(Http.path(TRIGGERS, id) + "/secret").getString("secret")

    private fun automation(json: JSONObject, flow: JSONObject?) = Automation(
        id = json.getString("id"),
        name = json.text("name"),
        summary = json.text("summary"),
        start = start(json),
        on = json.optBoolean("enabled") && flow?.optBoolean("enabled") != false,
        prompt = json.text("prompt"),
        agentId = json.text("agent_id"),
        model = json.text("model"),
        next = json.text("next_run"),
        broken = json.text("status") == "needs_attention",
        reminds = json.has("watch"),
        readOnly = json.optBoolean("read_only"),
        acts = json.texts("acts_held"),
        place = place(json),
        report = report(json),
        address = json.text("hook_path"),
        last = json.optJSONObject("last_run")?.let(::run),
        flow = flow?.let(::flow),
    )

    private fun byHand(json: JSONObject) = Automation("", json.text("name"), tr("When you start it"), Start.HAND, on = json.optBoolean("enabled"), flow = flow(json))

    private fun flow(json: JSONObject) = Flow(
        id = json.getString("id"),
        enabled = json.optBoolean("enabled"),
        steps = json.objects("steps").filter { it.text("kind") != "start" }.map { Step(it.getString("id"), KINDS[it.text("kind")] ?: tr("Step"), it.text("title")) },
        problems = json.objects("problems").map { it.text("message") },
        json = json,
    )

    private val KINDS get() = mapOf(
        "agent" to tr("Ask an agent"), "addon" to tr("Use an add-on"), "paths" to tr("Choose a way"), "send" to tr("Send a message"), "inbox" to tr("Tell your inbox"),
        "filter" to tr("Go on only if"), "extractor" to tr("Pick out details"), "decision" to tr("Decide"),
    )

    private fun start(json: JSONObject) = when (json.text("kind")) {
        "schedule" -> Start.TIME
        "file" -> Start.FILE
        else -> if (json.text("source") == "webhook") Start.CALL else Start.EVENT
    }

    private fun place(json: JSONObject): Place {
        val to = json.optJSONObject("delivery") ?: return Place()
        val names = listOf("connection_name", "connection_kind_title", "channel_label").map(to::text).filter(String::isNotBlank).distinct()
        return if (to.text("target") in setOf("", "inbox")) Place() else Place(to.text("connection_id"), label = names.joinToString(" · ").ifEmpty { tr("A chat app") })
    }

    private fun report(json: JSONObject) = json.optJSONObject("delivery")?.text("mode").let { mode -> Report.entries.find { it.value == mode } ?: Report.ALWAYS }

    /** The chat of a run that a flow did is that flow's run, not a chat. */
    private fun run(json: JSONObject) = Run(
        id = json.text("id"),
        status = json.text("status"),
        reason = json.text("reason"),
        at = json.text("started").ifEmpty { json.text("due") },
        length = length(json),
        chat = json.text("chat_id").takeUnless { it.startsWith("wfr_") }.orEmpty(),
        file = json.text("file"),
    )

    private fun flowRun(json: JSONObject) = run(json).copy(reason = json.text("error"), at = json.text("started").ifEmpty { json.text("created") }, steps = true)

    private fun length(json: JSONObject): String {
        val seconds = Duration.between(instant(json.text("started")) ?: return "", instant(json.text("ended")) ?: return "").seconds
        return if (seconds < 60) "$seconds s" else if (seconds < 3600) tr("{} min", seconds / 60) else tr("{} h {} min", seconds / 3600, seconds % 3600 / 60)
    }

    private fun instant(time: String) = runCatching { OffsetDateTime.parse(time).toInstant() }.getOrNull()
}
