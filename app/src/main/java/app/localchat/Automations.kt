package app.localchat

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.transformWhile
import org.json.JSONObject
import java.io.Serializable
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneId

/** What starts an automation. This app makes the first three; [EVENT], a change an add-on reports, is chosen on LocalAI's web page. */
enum class Start { TIME, FILE, CALL, EVENT, HAND }

/** One step of a [Flow]: its [kind] in plain words, and its own name if it has one. */
data class Step(val id: String, val kind: String, val title: String) {
    val name get() = title.ifBlank { kind }
}

/** The steps of an automation that has several, made on LocalAI's web page; [problems] keep it from being turned on. */
data class Flow(val id: String, val enabled: Boolean, val steps: List<Step>, val problems: List<String> = emptyList())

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
            "queued" -> "Waiting its turn"
            "running" -> "Running"
            "waiting" -> "Waits for you"
            "done" -> "Done"
            "failed" -> "Failed"
            "blocked" -> "Not allowed"
            "skipped" -> "Skipped"
            "stopped" -> "Stopped"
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
enum class Report(val value: String, val label: String) {
    ALWAYS("always", "Every run"), CHANGE("on_change", "Only when the answer changes"), PROBLEM("on_problem", "Only when it fails")
}

/** An automation as its form holds it. [id] is "" for a new one, which [start] says the kind of; [steps] when a flow does the work. */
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
) : Serializable {
    /** What is missing about when it runs; null when nothing is. */
    val whenProblem
        get() = when {
            start == Start.TIME -> schedule.problem
            start == Start.FILE && folder.isEmpty() -> "Choose the folder to watch."
            else -> null
        }

    /** What is missing about what it does; null when nothing is. */
    val whatProblem
        get() = when {
            steps -> null
            prompt.isBlank() && !reminds -> "Say what it should do."
            agentId.isEmpty() && model.isEmpty() -> "Choose an agent or a model."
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
    suspend fun list(config: ServerConfig): List<Automation> = coroutineScope {
        val triggers = async { Json.objects(JSONObject(Api.get(config, "/api/chats/automations")).optJSONArray("automations")) }
        val flows = async { optional(emptyList()) { Json.objects(JSONObject(Api.get(config, FLOWS)).optJSONArray("workflows")) } }
        join(triggers.await(), flows.await())
    }

    /** The automations of [triggers] and [flows], as the server lists each. */
    fun join(triggers: List<JSONObject>, flows: List<JSONObject>): List<Automation> {
        val byTrigger = flows.associateBy { it.optString("trigger_id") }
        val known = triggers.map { it.getString("id") }.toSet()
        return triggers.map { automation(it, byTrigger[it.getString("id")]) } + flows.filter { it.optString("trigger_id") !in known }.map(::byHand)
    }

    /** The automation with [key]; null when it is gone. */
    suspend fun find(config: ServerConfig, key: String) = list(config).find { it.key == key }

    /** The form of [automation], with what its trigger says now. */
    suspend fun edit(config: ServerConfig, automation: Automation) = draft(JSONObject(Api.get(config, Api.path(TRIGGERS, automation.id))), automation.flow != null)

    fun draft(json: JSONObject, steps: Boolean) = AutomationDraft(
        id = json.getString("id"),
        name = json.optString("name"),
        start = start(json),
        schedule = Schedule.of(json.optString("schedule")),
        zone = json.optString("time_zone"),
        folder = json.optString("folder"),
        agentId = json.optString("agent_id"),
        model = json.optString("model"),
        prompt = json.optString("prompt"),
        place = place(json),
        report = report(json),
        acts = Json.strings(json.optJSONArray("acts")),
        mostRuns = json.optInt("daily_cap").takeIf { it > 0 },
        runLimit = json.optString("run_limit"),
        on = json.optBoolean("enabled"),
        steps = steps,
        reminds = json.has("watch"),
    )

    /** Makes the automation, or changes the one it is of, which starts from what the server has now: what the form doesn't show stays as it is. */
    suspend fun save(config: ServerConfig, draft: AutomationDraft): Saved {
        val answer = if (draft.id.isEmpty()) Api.post(config, TRIGGERS, body(draft).toString())
        else Api.path(TRIGGERS, draft.id).let { path -> Api.put(config, path, body(draft, JSONObject(Api.get(config, path))).toString()) }
        return JSONObject(answer).let { Saved(it.optString("id").ifEmpty { draft.id }, it.optString("secret")) }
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
        if (draft.acts.toSet() != Json.strings(before?.optJSONArray("acts")).toSet()) json.put("acts", Json.array(draft.acts))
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
    suspend fun turn(config: ServerConfig, automation: Automation, on: Boolean) {
        val way = if (on) "/enable" else "/disable"
        automation.flow?.let { Api.post(config, Api.path(FLOWS, it.id) + way) }
        if (automation.id.isNotEmpty()) Api.post(config, Api.path(TRIGGERS, automation.id) + way)
    }

    /** Starts [automation] now; gives the run when it is one with steps. */
    suspend fun run(config: ServerConfig, automation: Automation): Run? {
        val flow = automation.flow
        if (flow != null) return flowRun(JSONObject(Api.post(config, Api.path(FLOWS, flow.id) + "/run")))
        Api.post(config, Api.path(TRIGGERS, automation.id) + "/run")
        return null
    }

    suspend fun delete(config: ServerConfig, automation: Automation) {
        automation.flow?.let { Api.delete(config, Api.path(FLOWS, it.id)) }
        if (automation.id.isNotEmpty()) Api.delete(config, Api.path(TRIGGERS, automation.id))
    }

    /** The latest runs of [automation], newest first. */
    suspend fun runs(config: ServerConfig, automation: Automation, limit: Int = 20): List<Run> {
        val flow = automation.flow
        val path = if (flow != null) Api.path(FLOWS, flow.id) else Api.path(TRIGGERS, automation.id)
        return Json.objects(JSONObject(Api.get(config, "$path/runs?limit=$limit")).optJSONArray("runs")).map(if (flow != null) ::flowRun else ::run)
    }

    /** The latest runs of all of [automations], newest first, each with the one that ran. One whose runs can't be read is left out. */
    suspend fun recent(config: ServerConfig, automations: List<Automation>): List<Pair<Automation, Run>> = coroutineScope {
        automations.filter { it.last != null || it.flow != null }
            .map { each -> async { optional(emptyList()) { runs(config, each, limit = 10) }.map { each to it } } }.awaitAll().flatten()
            .sortedByDescending { (_, run) -> instant(run.at) }.take(RECENT)
    }

    /** A run with steps and how each went, now and each time that changes until it ended. */
    fun follow(config: ServerConfig, id: String) =
        Live.follow(config, Api.path("$FLOWS/runs", id) + "/events") { flowRunSteps(config, id) }.transformWhile { emit(it); it.first.going }

    suspend fun flowRunSteps(config: ServerConfig, id: String): Pair<Run, List<StepRun>> {
        val json = JSONObject(Api.get(config, Api.path("$FLOWS/runs", id)))
        return flowRun(json.getJSONObject("run")) to Json.objects(json.optJSONArray("steps")).map {
            StepRun(it.optString("step_id"), run(it).copy(reason = it.optString("error"), at = it.optString("started")), it.optJSONObject("output")?.toString(2).orEmpty())
        }
    }

    suspend fun stop(config: ServerConfig, run: Run) = Api.post(config, Api.path("$FLOWS/runs", run.id) + "/stop")

    /** What the server makes of a schedule [text] on the clock of [zone]. */
    suspend fun forecast(config: ServerConfig, text: String, zone: String): Forecast = try {
        val json = JSONObject(Api.get(config, "$TRIGGERS/preview?when=${Api.encode(text)}&tz=${Api.encode(zone)}&n=3"))
        Forecast(json.optString("summary"), Json.strings(json.optJSONArray("times")))
    } catch (refused: ServerError) {
        if (refused.code == 400) Forecast(problem = refused.said) else throw refused
    }

    /** The channels of chat apps that answers may go to, besides the inbox. */
    suspend fun places(config: ServerConfig, draft: AutomationDraft): List<Place> {
        val json = JSONObject(Api.get(config, "$TRIGGERS/destinations?agent_id=${Api.encode(draft.agentId)}&trigger=${Api.encode(draft.id)}"))
        return Json.objects(json.optJSONArray("connections")).flatMap { app ->
            Json.objects(app.optJSONArray("channels")).filterNot { it.optBoolean("current") }.map { channel ->
                Place(app.getString("id"), channel.getString("id"), app.optString("name").ifBlank { app.optString("kind_title") } + " · " + channel.optString("label").ifBlank { channel.getString("id") })
            }
        }
    }

    /** Makes a new secret for one that a web call starts; the old one stops working. */
    suspend fun newSecret(config: ServerConfig, id: String): String = JSONObject(Api.post(config, Api.path(TRIGGERS, id) + "/secret")).getString("secret")

    private fun automation(json: JSONObject, flow: JSONObject?) = Automation(
        id = json.getString("id"),
        name = json.optString("name"),
        summary = json.optString("summary"),
        start = start(json),
        on = json.optBoolean("enabled") && flow?.optBoolean("enabled") != false,
        prompt = json.optString("prompt"),
        agentId = json.optString("agent_id"),
        model = json.optString("model"),
        next = json.optString("next_run"),
        broken = json.optString("status") == "needs_attention",
        reminds = json.has("watch"),
        readOnly = json.optBoolean("read_only"),
        acts = Json.strings(json.optJSONArray("acts_held")),
        place = place(json),
        report = report(json),
        address = json.optString("hook_path"),
        last = json.optJSONObject("last_run")?.let(::run),
        flow = flow?.let(::flow),
    )

    private fun byHand(json: JSONObject) = Automation("", json.optString("name"), "When you start it", Start.HAND, on = json.optBoolean("enabled"), flow = flow(json))

    private fun flow(json: JSONObject) = Flow(
        id = json.getString("id"),
        enabled = json.optBoolean("enabled"),
        steps = Json.objects(json.optJSONArray("steps")).filter { it.optString("kind") != "start" }.map { Step(it.getString("id"), KINDS[it.optString("kind")] ?: "Step", it.optString("title")) },
        problems = Json.objects(json.optJSONArray("problems")).map { it.optString("message") },
    )

    private val KINDS = mapOf(
        "agent" to "Ask an agent", "addon" to "Use an add-on", "paths" to "Choose a way", "send" to "Send a message", "inbox" to "Tell your inbox",
        "filter" to "Go on only if", "extractor" to "Pick out details", "decision" to "Decide",
    )

    private fun start(json: JSONObject) = when (json.optString("kind")) {
        "schedule" -> Start.TIME
        "file" -> Start.FILE
        else -> if (json.optString("source") == "webhook") Start.CALL else Start.EVENT
    }

    private fun place(json: JSONObject): Place {
        val to = json.optJSONObject("delivery") ?: return Place()
        val names = listOf("connection_name", "connection_kind_title", "channel_label").map(to::optString).filter(String::isNotBlank).distinct()
        return if (to.optString("target") in setOf("", "inbox")) Place() else Place(to.optString("connection_id"), label = names.joinToString(" · ").ifEmpty { "A chat app" })
    }

    private fun report(json: JSONObject) = json.optJSONObject("delivery")?.optString("mode").let { mode -> Report.entries.find { it.value == mode } ?: Report.ALWAYS }

    /** The chat of a run that a flow did is that flow's run, not a chat. */
    private fun run(json: JSONObject) = Run(
        id = json.optString("id"),
        status = json.optString("status"),
        reason = json.optString("reason"),
        at = json.optString("started").ifEmpty { json.optString("due") },
        length = length(json),
        chat = json.optString("chat_id").takeUnless { it.startsWith("wfr_") }.orEmpty(),
        file = json.optString("file"),
    )

    private fun flowRun(json: JSONObject) = run(json).copy(reason = json.optString("error"), at = json.optString("started").ifEmpty { json.optString("created") }, steps = true)

    private fun length(json: JSONObject): String {
        val seconds = Duration.between(instant(json.optString("started")) ?: return "", instant(json.optString("ended")) ?: return "").seconds
        return if (seconds < 60) "$seconds s" else if (seconds < 3600) "${seconds / 60} min" else "${seconds / 3600} h ${seconds % 3600 / 60} min"
    }

    private fun instant(time: String) = runCatching { OffsetDateTime.parse(time).toInstant() }.getOrNull()
}
