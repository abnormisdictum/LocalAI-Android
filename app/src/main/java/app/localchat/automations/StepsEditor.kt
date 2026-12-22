package app.localchat.automations

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import app.localchat.agents.Agent
import app.localchat.agents.Agents
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.inbox.asks
import app.localchat.ui.ActionButton
import app.localchat.ui.Buttons
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.OneOf
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import java.util.Collections

/** The lists the steps pick from. */
private data class StepChoices(val agents: List<Agent> = emptyList(), val places: List<Place> = emptyList())

/** The steps of [automation] one under the other (mockup F9), to change, move and add to. It starts from [original]. */
@Composable
fun StepsEditor(http: Http, automation: Automation, original: List<StepDraft>, onSaved: () -> Unit, onBack: () -> Unit) {
    var steps by rememberSaveable { mutableStateOf(original) }
    var problem by remember { mutableStateOf<String?>(null) }
    val choices = rememberRemote { StepChoices(Agents.list(http), optional(emptyList()) { Automations.places(http, AutomationDraft(id = automation.id)) }) }
    val change = { new: List<StepDraft> -> steps = Steps.tidy(new); problem = null }
    val data = choices.data ?: StepChoices()
    val save = {
        problem = steps.withIndex().firstNotNullOfOrNull { (at, step) -> step.problem?.let { tr("Step {}: {}", at + 1, it) } }
        if (problem == null) choices.finish {
            Automations.saveSteps(http, automation, steps, data.agents.filter { it.gives.isNotEmpty() }.associate { it.id to it.gives })
            onSaved()
        }
    }
    Section(automation.name, onBack, choices, edited = steps != original || automation.flow == null, button = { ActionButton(tr("Save"), Icons.Outlined.Save) { save() } }) {
        problem?.let { ErrorBanner(it) }
        Stack {
            Hint(tr("Starts it: {}. Then each step runs after the one above it.", automation.summary))
            steps.forEachIndexed { at, step ->
                key(step.id) {
                    Tray("${at + 1} · ${step.job.label}") {
                        StepPart(step, steps.take(at), automation.start == Start.FILE, data) { new -> change(steps.map { if (it.id == new.id) new else it }) }
                        Row {
                            Mover(tr("Move step {} up", at + 1), Icons.Outlined.ArrowUpward, at > 0) { change(steps.swapped(at, at - 1)) }
                            Mover(tr("Move step {} down", at + 1), Icons.Outlined.ArrowDownward, at < steps.lastIndex) { change(steps.swapped(at, at + 1)) }
                            Mover(tr("Remove step {}", at + 1), Icons.Outlined.Delete, steps.size > 1) { change(steps - step) }
                        }
                    }
                }
            }
            Tray(tr("Add a step")) {
                Buttons { Job.entries.forEach { job -> SideButton(job.label, job.icon) { change(steps + Steps.next(steps, job)) } } }
            }
        }
    }
}

private val Job.icon
    get() = when (this) {
        Job.ASK -> Icons.Outlined.SmartToy
        Job.ONLY -> Icons.Outlined.FilterAlt
        Job.SEND -> Icons.AutoMirrored.Outlined.Send
        Job.TELL -> Icons.Outlined.Inbox
    }

private fun List<StepDraft>.swapped(one: Int, other: Int) = toMutableList().also { Collections.swap(it, one, other) }

@Composable
private fun Mover(label: String, icon: ImageVector, free: Boolean, onClick: () -> Unit) = IconButton(onClick, enabled = free) { Icon(icon, label) }

/** The fields of one step; [before] are the steps whose answers it can use, and [file]: also the file that started the run. */
@Composable
private fun StepPart(step: StepDraft, before: List<StepDraft>, file: Boolean, data: StepChoices, onChange: (StepDraft) -> Unit) {
    val usable = listOfNotNull((Steps.FILE to tr("The new file")).takeIf { file && step.job != Job.ONLY }) +
        before.mapIndexedNotNull { at, it -> (it.id to tr("Answer of step {}", at + 1)).takeIf { _ -> it.job == Job.ASK } }
    when (step.job) {
        Job.ASK -> Picker(tr("Agent"), Icons.Outlined.SmartToy, step.agentId, data.agents.associate { it.id to it.name }, gone = if (step.agentId.isEmpty()) tr("Choose an agent") else "…") { onChange(step.copy(agentId = it)) }
        Job.SEND -> {
            val at = step.place.copy(label = "")
            Picker(tr("Where"), Icons.Outlined.Forum, at, data.places.associate { it.copy(label = "") to it.label }, gone = if (at.channel.isEmpty()) tr("Choose a channel") else tr("A channel of a chat app")) { onChange(step.copy(place = it)) }
            if (data.places.isEmpty()) Hint(tr("Connect a chat app first, and allow it a channel to write in."))
        }
        else -> Unit
    }
    if (step.job == Job.ONLY) OneOf(usable, step.uses.firstOrNull().orEmpty(), { onChange(step.copy(uses = listOf(it))) })
    val label = when (step.job) { Job.ASK -> tr("What the agent should do"); Job.ONLY -> tr("Has these words in it"); else -> tr("Message") }
    Field(step.text, { onChange(step.copy(text = it)) }, label, Icons.AutoMirrored.Outlined.Notes, lines = if (step.job == Job.ONLY) 1 else 3)
    if (step.job == Job.ONLY) return Hint(if (usable.isEmpty()) tr("Put an agent before this step: this looks at its answer.") else tr("When the answer doesn't have them, the steps after this one don't run."))
    if (usable.isNotEmpty()) Buttons {
        usable.forEach { (id, name) -> FilterChip(id in step.uses, onClick = { onChange(step.copy(uses = if (id in step.uses) step.uses - id else step.uses + id)) }, label = { Text(name) }) }
    }
    if (step.job != Job.TELL) SwitchRow(tr("Ask me first"), if (step.job == Job.ASK) tr("Before the agent sends or deletes something.") else tr("The message waits in your inbox until you agree."), on = step.asks) { onChange(step.copy(asks = it)) }
}
