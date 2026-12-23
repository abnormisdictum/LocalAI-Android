package app.localchat.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.ui.ErrorBanner
import app.localchat.ui.LocalDevMode
import app.localchat.ui.Markdown
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberShare

/** What can be done with one message; an action left null isn't offered. */
class MessageActions(
    val edit: (() -> Unit)? = null,
    val regenerate: (() -> Unit)? = null,
    /** Goes on with a reply that failed. */
    val goOn: (() -> Unit)? = null,
    val fork: (() -> Unit)? = null,
    val reply: (() -> Unit)? = null,
    /** Reads the answer aloud, or stops; [reading] while it does. */
    val readAloud: (() -> Unit)? = null,
    val reading: Boolean = false,
    /** Shows the message a reply quotes. */
    val showQuoted: (() -> Unit)? = null,
)

/** Draws one of your messages, one answer with its steps, or a line LocalAI added; [live] while that answer is still being written. Without [buttons], a reply shows none under it. [onFile] opens a file it shows. */
@Composable
fun MessageItem(turn: Turn, http: Http, actions: MessageActions?, live: Boolean, buttons: Boolean, onFile: (String) -> Unit) = when (turn) {
    is Turn.Asked -> UserBubble(turn.line, http, actions, onFile)
    is Turn.Answered -> Reply(turn, actions, live, buttons, onFile)
    is Turn.Marked -> Marked(Replies.mark(turn.line))
    is Turn.Posted -> Posted(turn.line)
}

/** A change LocalAI marks in the chat, as a quiet line between two rules. */
@Composable
private fun Marked(text: String) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
    HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
}

/** A message an add-on posted: marked with the add-on, and shown as plain text (never its markup). */
@Composable
private fun Posted(line: Line) = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Extension, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(tr("From {}", line.post?.from?.ifBlank { null } ?: tr("an add-on")), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        SelectionContainer { Text(line.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
    }
}

/** User turns sit in a bubble on the right, under the files they carried, with what they reply to at the top; tap or hold it for reply, copy, edit and fork. */
@Composable
private fun UserBubble(line: Line, http: Http, actions: MessageActions?, onFile: (String) -> Unit) = Column(
    Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.End,
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    var menu by remember { mutableStateOf(false) }
    val copy = rememberCopy()
    val (quote, words) = remember(line.text) { Quotes.split(line.text) }
    if (line.files.isNotEmpty()) Box(Modifier.widthIn(max = 300.dp)) { SentFiles(line.files, http, onFile) }
    Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.widthIn(max = 300.dp).combinedClickable(enabled = actions != null, onLongClick = { menu = true }, onClickLabel = tr("Message options")) { menu = true },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            quote?.let { QuoteCard(it, actions?.showQuoted) }
            // A message of files alone still gets a small bubble, so its options stay in reach.
            Text(words.ifBlank { if (line.files.size == 1) tr("Sent 1 file") else tr("Sent {} files", line.files.size) }, style = MaterialTheme.typography.bodyLarge)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions?.reply?.let { reply -> DropdownMenuItem(text = { Text(tr("Reply")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Reply, null) }, onClick = { menu = false; reply() }) }
            DropdownMenuItem(text = { Text(tr("Copy")) }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; copy(words) })
            actions?.edit?.let { edit -> DropdownMenuItem(text = { Text(tr("Edit and send again")) }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; edit() }) }
            actions?.fork?.let { fork -> DropdownMenuItem(text = { Text(tr("Fork from here")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CallSplit, null) }, onClick = { menu = false; fork() }) }
        }
    }
}

/** An answer: its steps folded under one Thinking card, then the answer as selectable Markdown, the files it made, why it ended early, and its actions. */
@Composable
private fun Reply(reply: Turn.Answered, actions: MessageActions?, live: Boolean, buttons: Boolean, onFile: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (live || reply.steps.isNotEmpty()) Steps(reply.steps, live)
    reply.answer?.let { SelectionContainer { Markdown(it.text.trim(), Modifier.fillMaxWidth()) } }
    reply.made.takeIf { it.isNotEmpty() }?.let { MadeFiles(it, onFile) }
    reply.failures.forEach { ErrorBanner(it.text.ifBlank { tr("The turn failed.") }, tr("Go on"), actions?.goOn) }
    actions?.takeIf { buttons || it.reading }?.let { ReplyActions(reply.text.trim(), it) }
}

/** Small buttons under a reply: copy its answer, hear it, write it again; the rest is behind ⋯: reply to it, fork from here, share it. */
@Composable
private fun ReplyActions(answer: String, actions: MessageActions) = Row(Modifier.offset(x = (-12).dp)) {
    val copy = rememberCopy()
    val share = rememberShare()
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    if (answer.isNotEmpty()) IconButton(onClick = { copy(answer) }) { Icon(Icons.Outlined.ContentCopy, tr("Copy"), Modifier.size(20.dp), tint = tint) }
    actions.readAloud?.takeIf { answer.isNotEmpty() }?.let { IconButton(onClick = it) { Icon(if (actions.reading) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp, if (actions.reading) tr("Stop reading aloud") else tr("Read aloud"), Modifier.size(20.dp), tint = if (actions.reading) MaterialTheme.colorScheme.primary else tint) } }
    actions.regenerate?.let { IconButton(onClick = it) { Icon(Icons.Outlined.Refresh, tr("Write this reply again"), Modifier.size(20.dp), tint = tint) } }
    if (answer.isEmpty() && actions.reply == null && actions.fork == null) return@Row
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, tr("More"), Modifier.size(20.dp), tint = tint) }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            actions.reply?.let { DropdownMenuItem({ Text(tr("Reply to this")) }, { menu = false; it() }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Reply, null) }) }
            actions.fork?.let { DropdownMenuItem({ Text(tr("Fork from here")) }, { menu = false; it() }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CallSplit, null) }) }
            if (answer.isNotEmpty()) DropdownMenuItem({ Text(tr("Share")) }, { menu = false; share(answer) }, leadingIcon = { Icon(Icons.Outlined.Share, null) })
        }
    }
}

/** Every step of a reply under one quiet heading, folded until tapped, when they show on a card; while [live], the heading follows the latest step. */
@Composable
private fun Steps(steps: List<Line>, live: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val raw = LocalDevMode.current
    Surface(shape = MaterialTheme.shapes.medium, color = if (open) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = if (open) tr("Fold the steps") else tr("Show the steps")) { open = !open }.padding(horizontal = if (open) 14.dp else 0.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (live) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Lightbulb, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f, fill = false)) {
                    Text(if (live) Replies.working(steps) else Replies.heading(steps), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    steps.lastOrNull()?.takeIf { live && !open }?.let { Faint(Replies.latest(it, raw), TextOverflow.StartEllipsis) }
                }
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (open && steps.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { steps.forEach { Step(it, raw) } }
            }
        }
    }
}

/** One step: a line that names it, tapped open for the whole of it. A tool shows what it was asked and what came back. */
@Composable
private fun Step(step: Line, raw: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val tool = ToolCall.of(step.text).takeIf { step.role == "tool" }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClickLabel = if (open) tr("Fold") else tr("Show all")) { open = !open }.padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(stepIcon(step.role, tool?.name), null, Modifier.size(18.dp), tint = if (step.role == "reasoning") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                when {
                    tool != null -> {
                        Text(Replies.name(tool.name, raw), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (!open && tool.input.isNotEmpty()) Faint(tool.input, TextOverflow.Ellipsis, FontFamily.Monospace)
                    }
                    step.role == "reasoning" -> {
                        Text(tr("Thinking"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (!open) Faint(step.text.trim(), TextOverflow.Ellipsis)
                    }
                    open -> SelectionContainer { Markdown(step.text.trim()) } // words written on the way
                    else -> Faint(step.text.trim(), TextOverflow.Ellipsis, style = FontStyle.Italic)
                }
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open && step.role != "assistant") Column(Modifier.padding(start = 32.dp, end = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tool == null) SelectionContainer { Markdown(step.text.trim()) }
            else {
                if (tool.input.isNotEmpty()) Detail(tr("Asked with"), tool.input)
                Detail(tr("Result"), tool.output.ifEmpty { tr("Nothing came back yet.") })
            }
        }
    }
}

/** A labelled block of a tool call's input or result, in the type the model wrote it in. */
@Composable
private fun Detail(label: String, text: String) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer { Text(text, Modifier.padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}

/** One faint line of a step, cut at [cut]. */
@Composable
private fun Faint(text: String, cut: TextOverflow, family: FontFamily? = null, style: FontStyle? = null) = Text(
    text.replace('\n', ' '),
    maxLines = 1,
    overflow = cut,
    fontFamily = family,
    fontStyle = style,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

private fun stepIcon(role: String, tool: String?): ImageVector = when {
    role == "reasoning" -> Icons.Outlined.Lightbulb
    tool == null -> Icons.Outlined.ChatBubbleOutline
    tool.startsWith(tr("Browser"), ignoreCase = true) -> Icons.Outlined.Language
    else -> Icons.Outlined.Build
}
