package app.localchat.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.localchat.agents.Agent
import app.localchat.agents.Agents
import app.localchat.agents.Choices
import app.localchat.agents.Grant
import app.localchat.core.Http
import app.localchat.core.models
import app.localchat.core.optional
import app.localchat.core.webPage
import app.localchat.files.Files
import app.localchat.files.PickFolder
import app.localchat.files.what
import app.localchat.server.Models
import app.localchat.ui.ActionButton
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.LocalDevMode
import app.localchat.ui.NumberField
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.delay

/** What an automation's form offers to pick from, once the server was [read]. */
private data class AutomationChoices(
    val read: Boolean = false,
    val agents: List<Agent> = emptyList(),
    val models: List<String> = emptyList(),
    val grants: List<Grant> = emptyList(),
)

/** The questions of a new automation, in order (mockup B4). */
private enum class Question(val title: String) {
    WHEN("When should it happen?"), WHAT("What should it do?"), WHERE("Where does the answer go?"), MAY("What may it do on its own?")
}

/** An automation's form: a new one is asked one question at a time, a saved one ([original] has its id) shows every part at once. */
@Composable
fun AutomationEditor(http: Http, original: AutomationDraft, onSaved: (Saved) -> Unit, onBack: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(original) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    val choices = rememberRemote {
        AutomationChoices(true, Agents.list(http), http.models(), optional(emptyList()) { Agents.grants(http) })
    }
    val data = choices.data ?: AutomationChoices()
    val change = { new: AutomationDraft -> draft = new; problem = null }
    val save = { ready: AutomationDraft ->
        problem = ready.whenProblem ?: ready.whatProblem
        if (problem == null) choices.finish { onSaved(Automations.save(http, ready)) }
    }
    val form = Modifier.verticalScroll(key(step) { rememberScrollState() }).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp)
    if (original.id.isNotEmpty()) return Section(original.name, onBack, choices, edited = draft != original, button = { ActionButton("Save", Icons.Outlined.Save) { save(draft) } }) {
        problem?.let { ErrorBanner(it) }
        Column(form, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(draft.name, { change(draft.copy(name = it)) }, "Name", Icons.Outlined.Badge)
            if (draft.start in setOf(Start.TIME, Start.FILE)) Panel("When", Icons.Outlined.Schedule) { WhenPart(http, draft, change) }
            if (!draft.steps) {
                Panel("What", Icons.Outlined.SmartToy) { WhatPart(draft, data, change) }
                Panel("Answers", Icons.Outlined.Inbox) { WherePart(http, draft, change) }
                Panel("On its own", Icons.Outlined.Shield) { MayPart(draft, data, change) }
            }
            if (LocalDevMode.current) Limits(draft, change)
        }
    }
    val question = Question.entries[step]
    Section("New automation", onBack = { if (step > 0) step-- else onBack() }, choices, edited = step == 0 && draft != original) {
        LinearProgressIndicator({ (step + 1f) / Question.entries.size }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Column(form, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(question.title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            when (question) {
                Question.WHEN -> {
                    StartChoice(http, draft, change)
                    WhenPart(http, draft, change)
                }
                Question.WHAT -> WhatPart(draft, data, change)
                Question.WHERE -> WherePart(http, draft, change)
                Question.MAY -> {
                    MayPart(draft, data, change)
                    Field(draft.name, { change(draft.copy(name = it)) }, "Name (optional)", Icons.Outlined.Badge)
                    if (LocalDevMode.current) Limits(draft, change)
                }
            }
            val missing = when (question) { Question.WHEN -> draft.whenProblem; Question.WHAT -> draft.whatProblem; else -> null }
            missing?.let { Hint(it) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (question == Question.entries.last()) {
                    OutlinedButton(onClick = { save(draft.copy(on = false)) }) { Text("Save, turned off") }
                    Button(onClick = { save(draft.copy(on = true)) }) { Text("Turn it on") }
                } else Button(onClick = { step++ }, enabled = missing == null) { Text("Next") }
            }
        }
    }
}

/** What a new automation starts at; the kinds only LocalAI's web page can set up lead there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartChoice(http: Http, draft: AutomationDraft, onChange: (AutomationDraft) -> Unit) {
    val browser = LocalUriHandler.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Start.TIME to "At a time", Start.FILE to "A file arrives", Start.CALL to "A web call arrives").forEach { (start, label) ->
            FilterChip(draft.start == start, onClick = { onChange(draft.copy(start = start)) }, label = { Text(label) })
        }
    }
    if (draft.start == Start.CALL) Hint("You get a web address and a secret when it is saved. A service that calls the address with the secret starts it, if it can reach your server.")
    http.webPage("/app/automations/new")?.let { page ->
        TextButton(onClick = { browser.openUri(page) }) { Text("Changes in an add-on, or several steps: use the web page") }
    }
}

/** The time it runs at with what the server makes of it, or the folder it watches. */
@Composable
private fun WhenPart(http: Http, draft: AutomationDraft, onChange: (AutomationDraft) -> Unit) {
    if (draft.start == Start.FILE) FolderField(http, draft.folder) { onChange(draft.copy(folder = it)) }
    if (draft.start != Start.TIME) return
    ScheduleFields(draft.schedule) { onChange(draft.copy(schedule = it)) }
    NextTimes(http, draft)
    if (draft.zone.isNotEmpty() && draft.zone != ZoneId.systemDefault().id) Hint("Its time is on the clock of ${draft.zone}.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleFields(schedule: Schedule, onChange: (Schedule) -> Unit) {
    val offered = Repeat.entries.filter { it != Repeat.CRON || LocalDevMode.current || schedule.repeat == Repeat.CRON }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        offered.forEach { FilterChip(schedule.repeat == it, onClick = { onChange(schedule.copy(repeat = it)) }, label = { Text(it.label) }) }
    }
    when (schedule.repeat) {
        Repeat.WEEKLY -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Schedule.DAYS.forEachIndexed { index, day ->
                FilterChip(day in schedule.days, onClick = { onChange(schedule.copy(days = if (day in schedule.days) schedule.days - day else schedule.days + day)) }, label = { Text(DayOfWeek.of(index + 1).getDisplayName(TextStyle.SHORT, LocalConfiguration.current.locales[0])) })
            }
        }
        Repeat.ONCE -> DateButton(schedule.date) { onChange(schedule.copy(date = it)) }
        Repeat.MONTHLY -> Picker("Day of the month", Icons.Outlined.CalendarMonth, schedule.dayOfMonth, (1..31).associateWith { "$it" }) { onChange(schedule.copy(dayOfMonth = it)) }
        Repeat.HOURS -> Picker("How often", Icons.Outlined.Timer, schedule.hours, Schedule.HOURS.associateWith { if (it == 1) "Every hour" else "Every $it hours" }) { onChange(schedule.copy(hours = it)) }
        Repeat.MINUTES -> Picker("How often", Icons.Outlined.Timer, schedule.minutes, Schedule.MINUTES.associateWith { "Every $it minutes" }) { onChange(schedule.copy(minutes = it)) }
        Repeat.CRON -> Field(schedule.cron, { onChange(schedule.copy(cron = it)) }, "Schedule (cron, five fields)", Icons.Outlined.Schedule)
        else -> Unit
    }
    if (schedule.repeat !in setOf(Repeat.HOURS, Repeat.MINUTES, Repeat.CRON)) TimeButton(schedule.time) { onChange(schedule.copy(time = it)) }
}

/** When the server would run it next, or why it can't take the schedule; asked once the person stops changing it. */
@Composable
private fun NextTimes(http: Http, draft: AutomationDraft) {
    var forecast by remember { mutableStateOf<Forecast?>(null) }
    LaunchedEffect(draft.schedule, draft.zone) {
        forecast = null
        if (draft.schedule.problem != null) return@LaunchedEffect
        delay(400)
        forecast = runCatching { Automations.forecast(http, draft.schedule.text, draft.zone) }.getOrNull()
    }
    forecast?.let {
        if (it.problem.isNotEmpty()) Text(it.problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else Hint("Next: " + it.times.joinToString(", ") { time -> moment(time) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(time: String, onPick: (String) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val now = runCatching { LocalTime.parse(time) }.getOrDefault(LocalTime.of(8, 0))
    Item(now.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), Icons.Outlined.Schedule, "Tap to change the time", onClick = { asking = true })
    if (asking) {
        val state = rememberTimePickerState(now.hour, now.minute)
        AlertDialog(
            onDismissRequest = { asking = false },
            text = { TimePicker(state) },
            confirmButton = { TextButton(onClick = { asking = false; onPick("%02d:%02d".format(Locale.ROOT, state.hour, state.minute)) }) { Text("Set") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(date: String, onPick: (String) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val now = runCatching { LocalDate.parse(date) }.getOrNull()
    Item(now?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) ?: "Choose the date", Icons.Outlined.CalendarMonth, onClick = { asking = true })
    if (asking) {
        val state = rememberDatePickerState((now ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { asking = false },
            confirmButton = { TextButton(onClick = { asking = false; state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } }) { Text("Set") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun FolderField(http: Http, folder: String, onPick: (String) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Item(if (folder.isEmpty()) "Choose a folder" else Files.name(folder), Icons.Outlined.Folder, "It runs for each new file in this folder of your files on the server.", onClick = { asking = true })
    if (asking) PickFolder(http, folder.ifEmpty { Files.HOME }, title = { "Watch ${Files.name(it)}" }, action = "Use this folder", onDismiss = { asking = false }) { asking = false; onPick(it) }
}

/** Who does the work, and what they are told. */
@Composable
private fun WhatPart(draft: AutomationDraft, data: AutomationChoices, onChange: (AutomationDraft) -> Unit) {
    if (!draft.reminds) {
        val agents = mapOf("" to "No agent, only a model") + data.agents.associate { it.id to it.name }
        // Another agent has a model of its own, and may do other things.
        Picker("Agent", Icons.Outlined.SmartToy, draft.agentId, agents, gone = if (data.read) "An agent that is gone" else "…") { id ->
            onChange(draft.copy(agentId = id, model = "", acts = draft.acts.filter(data.agents.find { it.id == id }?.let(::mayDo).orEmpty()::contains)))
        }
        val own = data.agents.find { it.id == draft.agentId }?.model.orEmpty()
        val models = (if (draft.agentId.isEmpty()) emptyMap() else mapOf("" to if (own.isEmpty()) "The agent's model" else "The agent's model ($own)")) + data.models.associateWith { it }
        Picker("Model", Icons.Outlined.Memory, draft.model, models, gone = draft.model.ifEmpty { "Choose a model" }) { onChange(draft.copy(model = it)) }
    }
    Field(draft.prompt, { onChange(draft.copy(prompt = it)) }, if (draft.reminds) "Note" else "What it should do", Icons.AutoMirrored.Outlined.Notes, lines = 4)
    if (!draft.reminds) Hint("Write it as you would in a chat. Each run is a new chat that starts with these words.")
}

/** The inbox, or a channel of a chat app that the person allowed on the server, and which runs are told about. */
@Composable
private fun WherePart(http: Http, draft: AutomationDraft, onChange: (AutomationDraft) -> Unit) {
    val places = rememberRemote { optional(emptyList()) { Automations.places(http, draft) } }
    val kept = rememberSaveable { draft.place }
    val offered = (listOf(Place(), kept) + places.data.orEmpty()).distinct()
    Choices(offered.map { it to if (it.inbox) "Your inbox" to "And your phone, when notifications are on." else it.label to "" }, draft.place) { onChange(draft.copy(place = it)) }
    if (places.data?.isEmpty() == true && kept.inbox) Hint("A chat app can be a place too, once one is connected on LocalAI's web page and has a channel it may write in.")
    Picker("Tell me about", Icons.Outlined.Inbox, draft.report, Report.entries.associateWith(Report::label)) { onChange(draft.copy(report = it)) }
}

/** What [agent] may do in a run that nobody watches, by the names of its abilities. */
private fun mayDo(agent: Agent) = agent.builtins.filter { it.startsWith("act.") }

/** The abilities of its agent that a run may use without anyone there; none are on unless the person says so. */
@Composable
private fun MayPart(draft: AutomationDraft, data: AutomationChoices, onChange: (AutomationDraft) -> Unit) {
    val held = data.agents.find { it.id == draft.agentId }?.let(::mayDo).orEmpty()
    val rows = (held + draft.acts).distinct()
    Hint(
        when {
            draft.agentId.isEmpty() -> "Without an agent it can only read and answer."
            rows.isEmpty() -> "This agent can only read and answer on its own. Its abilities are in its settings, under Agents."
            else -> "It can always read and answer. Turn on only what it needs besides that."
        },
    )
    rows.forEach { act ->
        val grant = data.grants.find { it.name == act }
        SwitchRow(grant?.title ?: act.substringAfter("act.addons:", "").ifEmpty { act }.let { "Use $it" }, grant?.description.orEmpty(), on = act in draft.acts) { on ->
            onChange(draft.copy(acts = if (on) draft.acts + act else draft.acts - act))
        }
    }
}

/** How often and how long it may run; empty is the server's own limit. */
@Composable
private fun Limits(draft: AutomationDraft, onChange: (AutomationDraft) -> Unit) = Panel("Limits", Icons.Outlined.Speed, "Empty uses the server's own", startOpen = false) {
    NumberField("Most runs in a day", draft.mostRuns) { onChange(draft.copy(mostRuns = it)) }
    Field(draft.runLimit, { onChange(draft.copy(runLimit = it)) }, "Longest run, such as 30m or 2h", Icons.Outlined.Timer)
}

/** A row that shows which of [options] (value to words) is [selected] and lists them when tapped; [gone] stands for one that isn't offered. */
@Composable
private fun <T> Picker(label: String, icon: ImageVector, selected: T, options: Map<T, String>, gone: String = "", onSelect: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Item(options[selected] ?: gone, icon, label, onClick = { open = true }, trailing = { Icon(Icons.Filled.ArrowDropDown, null) })
    DropdownMenu(open, onDismissRequest = { open = false }) {
        options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, onClick = { open = false; onSelect(value) }) }
    }
}
