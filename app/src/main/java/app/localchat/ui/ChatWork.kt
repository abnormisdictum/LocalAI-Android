package app.localchat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.Conversation
import app.localchat.Goal
import app.localchat.Helper
import app.localchat.Loop
import app.localchat.Pending

/** The chat's goal under the title bar: how it stands, and pause (which stops the reply), resume and clear. */
@Composable
fun GoalBar(goal: Goal, conversation: Conversation) = Surface(
    shape = MaterialTheme.shapes.large,
    color = if (goal.waits) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
) {
    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Flag, null, Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(goal.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(goal.status, style = MaterialTheme.typography.bodySmall)
        }
        if (goal.active) IconButton(onClick = { conversation.pauseGoal() }) { Icon(Icons.Outlined.Pause, "Pause the goal") }
        if (goal.waits) IconButton(onClick = { conversation.resumeGoal() }) { Icon(Icons.Outlined.PlayArrow, "Resume the goal") }
        IconButton(onClick = { conversation.clearGoal() }) { Icon(Icons.Outlined.Close, "Clear the goal") }
    }
}

/** What goes on in the chat by itself: sub-agents at work and loops, each with its controls. */
@Composable
fun Background(helpers: List<Helper>, loops: List<Loop>, conversation: Conversation) = Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = Modifier.fillMaxWidth(),
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text("Working in the background", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
        helpers.forEach { helper ->
            WorkRow(helper.title, "Helper at work", Icons.Outlined.SmartToy) {
                IconButton(onClick = { conversation.stopHelper(helper) }) { Icon(Icons.Outlined.Stop, "Stop ${helper.title}") }
            }
        }
        loops.forEach { loop ->
            WorkRow(loop.prompt, loop.status, if (loop.watch) Icons.Outlined.Visibility else Icons.Outlined.Repeat) {
                when (loop.state) {
                    "pending" -> TextButton(onClick = { conversation.runLoop(loop, on = true) }) { Text("Start") }
                    "paused" -> IconButton(onClick = { conversation.runLoop(loop, on = true) }) { Icon(Icons.Outlined.PlayArrow, "Resume this") }
                    else -> IconButton(onClick = { conversation.runLoop(loop, on = false) }) { Icon(Icons.Outlined.Pause, "Pause this") }
                }
                IconButton(onClick = { conversation.endLoop(loop) }) { Icon(Icons.Outlined.Close, "End this") }
            }
        }
    }
}

@Composable
private fun WorkRow(title: String, status: String, icon: ImageVector, controls: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row { controls() }
}

/**
 * The messages that wait for the model, above the message box. While a reply runs they reach it by
 * themselves at its next step; after a stopped reply they stay until sent, changed or removed.
 */
@Composable
fun WaitingMessages(conversation: Conversation) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val pending = conversation.pending
    val queue = conversation.now?.queue
    if (pending.isEmpty() && queue == null) return
    Column(
        Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        queue?.let {
            WaitingCard(if (it.gaveUp) "${it.agent} was busy for too long" else "In line for ${it.agent}" + if (it.place > 0) " · place ${it.place}" else "", "") {
                if (!it.gaveUp) TextButton(onClick = { conversation.leaveQueue() }) { Text("Leave") }
            }
        }
        pending.forEach { message ->
            val sent = message.id.isNotEmpty()
            val label = when {
                !sent -> "Sending"
                conversation.busy -> "Waiting for the next step"
                else -> "Not sent to the model yet"
            }
            WaitingCard(label, message.text.ifBlank { message.files.joinToString { it.name } }) {
                if (sent) {
                    IconButton(onClick = { editing = message.id }) { Icon(Icons.Outlined.Edit, "Change this message", Modifier.size(20.dp)) }
                    IconButton(onClick = { conversation.cancelPending(message) }) { Icon(Icons.Outlined.Close, "Remove this message", Modifier.size(20.dp)) }
                }
            }
        }
        if (!conversation.busy && queue?.gaveUp != false && pending.any { it.id.isNotEmpty() }) TextButton(onClick = { conversation.sendNow() }, modifier = Modifier.align(Alignment.End)) { Text("Send now") }
    }
    pending.firstOrNull { it.id == editing }?.let { message ->
        AskText("Change the message", "Message", Icons.Outlined.Edit, initial = message.text, action = "Save", lines = 4, onDismiss = { editing = null }, onDone = { editing = null; conversation.editPending(message, it) })
    }
}

@Composable
private fun WaitingCard(label: String, text: String, controls: @Composable () -> Unit) = Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
) {
    Row(Modifier.heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.HourglassTop, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        controls()
    }
}
