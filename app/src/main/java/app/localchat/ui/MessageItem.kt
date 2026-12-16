package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.content.ClipData
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.Line
import app.localchat.ServerConfig
import app.localchat.ThinkTags
import app.localchat.Thinking

/** What can be done with one message; an action left null isn't offered. */
class MessageActions(
    val edit: (() -> Unit)? = null,
    val regenerate: (() -> Unit)? = null,
    val fork: (() -> Unit)? = null,
)

/** Draws one transcript line in the style its role calls for; [tags] find thinking written inside a reply. */
@Composable
fun MessageItem(line: Line, tags: ThinkTags, config: ServerConfig, actions: MessageActions? = null) = when (line.role) {
    "user" -> UserBubble(line, config, actions)
    "reasoning" -> Reasoning(line.text)
    "tool" -> Tool(line.text.lineSequence().first())
    "failure" -> ErrorBanner(line.text.ifBlank { "The turn failed." })
    else -> Reply(line.text, tags, actions)
}

/** User turns sit in a bubble on the right, under the files they carried; tap or hold it for copy, edit and fork. */
@Composable
private fun UserBubble(line: Line, config: ServerConfig, actions: MessageActions?) = Column(
    Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.End,
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    var menu by remember { mutableStateOf(false) }
    val copy = rememberCopy()
    if (line.files.isNotEmpty()) Box(Modifier.widthIn(max = 300.dp)) { SentFiles(line.files, config) }
    Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.widthIn(max = 300.dp).combinedClickable(enabled = actions != null, onLongClick = { menu = true }, onClickLabel = "Message options") { menu = true },
    ) {
        // A message of files alone still gets a small bubble, so its options stay in reach.
        Text(line.text.ifBlank { "Sent ${line.files.size} " + if (line.files.size == 1) "file" else "files" }, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge)
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Copy") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; copy(line.text) })
            actions?.edit?.let { edit -> DropdownMenuItem(text = { Text("Edit and send again") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; edit() }) }
            actions?.fork?.let { fork -> DropdownMenuItem(text = { Text("Fork from here") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CallSplit, null) }, onClick = { menu = false; fork() }) }
        }
    }
}

/** Replies run full width as selectable Markdown, with any inline thinking folded into its own card, and actions below. */
@Composable
private fun Reply(text: String, tags: ThinkTags, actions: MessageActions?) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val parts = Thinking.split(text, tags)
    parts.forEach { part ->
        if (part.thinking) Reasoning(part.text) else SelectionContainer { Markdown(part.text, Modifier.fillMaxWidth()) }
    }
    actions?.let { ReplyActions(parts.filterNot { it.thinking }.joinToString("\n\n") { it.text.trim() }, it) }
}

/** Small buttons under a reply: copy (without the thinking), write again, fork from here. */
@Composable
private fun ReplyActions(answer: String, actions: MessageActions) = Row(Modifier.offset(x = (-12).dp)) {
    val copy = rememberCopy()
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    IconButton(onClick = { copy(answer) }) { Icon(Icons.Outlined.ContentCopy, "Copy", Modifier.size(20.dp), tint = tint) }
    actions.regenerate?.let { IconButton(onClick = it) { Icon(Icons.Outlined.Refresh, "Write this reply again", Modifier.size(20.dp), tint = tint) } }
    actions.fork?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Outlined.CallSplit, "Fork from here", Modifier.size(20.dp), tint = tint) } }
}

/** Puts text on the clipboard; Android 13 and newer confirm it themselves, older ones get a short note. */
@Composable
private fun rememberCopy(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return { text ->
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Message", text))) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

/** A tool the model used, as a small chip. */
@Composable
private fun Tool(name: String) = AssistChip(
    onClick = {},
    label = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 6.dp)) },
    leadingIcon = { Icon(if (name.startsWith("Browser")) Icons.Outlined.Language else Icons.Outlined.Build, null, Modifier.size(AssistChipDefaults.IconSize)) },
)

/** The model's thinking, folded to one line until tapped; unfolded, it is Markdown too. */
@Composable
private fun Reasoning(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(
        onClick = { open = !open },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Psychology, null, tint = MaterialTheme.colorScheme.primary)
            if (open) {
                SelectionContainer(Modifier.weight(1f)) { Markdown(text.trim()) }
            } else {
                Text(
                    "Thinking: " + text.trim().replace('\n', ' '),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontStyle = FontStyle.Italic,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Fold" else "Unfold")
        }
    }
}
