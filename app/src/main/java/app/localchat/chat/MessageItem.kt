package app.localchat.chat

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.ui.ErrorBanner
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
    /** Says the reply is good (true) or bad; [rated] is what was said of it already. */
    val rate: ((good: Boolean) -> Unit)? = null,
    val rated: Boolean? = null,
    val reply: (() -> Unit)? = null,
    /** Reads the answer aloud, or stops; [reading] while it does. */
    val readAloud: (() -> Unit)? = null,
    val reading: Boolean = false,
    /** Shows the message a reply quotes. */
    val showQuoted: (() -> Unit)? = null,
    /** Opens the steps of a reply in the [ThinkingBar], or folds them; [thinkingOpen] while they show. */
    val thinking: (() -> Unit)? = null,
    val thinkingOpen: Boolean = false,
)

/** Draws one of your messages, one answer, or a line LocalAI added. Without [buttons], a reply that has an answer shows none under it. [onFile] opens a file it shows. */
@Composable
fun MessageItem(turn: Turn, http: Http, actions: MessageActions?, buttons: Boolean, onFile: (String) -> Unit) = when (turn) {
    is Turn.Asked -> UserBubble(turn.line, http, actions, onFile)
    is Turn.Answered -> Reply(turn, actions, buttons, onFile)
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

/** An answer as selectable Markdown, the files it made, why it ended early, and its actions; its steps are in the [ThinkingBar]. */
@Composable
private fun Reply(reply: Turn.Answered, actions: MessageActions?, buttons: Boolean, onFile: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    reply.answer?.let { SelectionContainer { Markdown(it.text.trim(), Modifier.fillMaxWidth()) } }
    reply.made.takeIf { it.isNotEmpty() }?.let { MadeFiles(it, onFile) }
    reply.failures.forEach { ErrorBanner(it.text.ifBlank { tr("The turn failed.") }, tr("Go on"), actions?.goOn) }
    actions?.takeIf { buttons || it.reading || reply.answer == null }?.let { ReplyActions(reply, it) }
}

/** Small buttons under a reply: copy its answer, rate it, hear it; the rest is behind ⋯: write it again, reply to it, fork from here, share it. A light bulb with its thinking time opens its steps. */
@Composable
private fun ReplyActions(reply: Turn.Answered, actions: MessageActions) = Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
    val answer = reply.text.trim()
    val copy = rememberCopy()
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    if (answer.isNotEmpty()) IconButton(onClick = { copy(answer) }) { Icon(Icons.Outlined.ContentCopy, tr("Copy"), Modifier.size(20.dp), tint = tint) }
    actions.rate?.let { rate ->
        Thumb(actions.rated == true, Icons.Filled.ThumbUp, Icons.Outlined.ThumbUp, tr("Good reply"), tint) { rate(true) }
        Thumb(actions.rated == false, Icons.Filled.ThumbDown, Icons.Outlined.ThumbDown, tr("Bad reply"), tint) { rate(false) }
    }
    actions.readAloud?.takeIf { answer.isNotEmpty() }?.let { IconButton(onClick = it) { Icon(if (actions.reading) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp, if (actions.reading) tr("Stop reading aloud") else tr("Read aloud"), Modifier.size(20.dp), tint = if (actions.reading) MaterialTheme.colorScheme.primary else tint) } }
    if (answer.isNotEmpty() || actions.regenerate != null || actions.reply != null || actions.fork != null) MoreActions(answer, actions, tint)
    actions.thinking?.let { ThinkingChip(Replies.thought(reply.steps), actions.thinkingOpen, it) }
}

/** One of the two thumbs, filled once it is [on]. */
@Composable
private fun Thumb(on: Boolean, filled: ImageVector, empty: ImageVector, label: String, tint: Color, onTap: () -> Unit) =
    IconToggleButton(on, onCheckedChange = { onTap() }) { Icon(if (on) filled else empty, label, Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.primary else tint) }

/** The ⋯ button under a reply and its menu. */
@Composable
private fun MoreActions(answer: String, actions: MessageActions, tint: Color) {
    val share = rememberShare()
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, tr("More"), Modifier.size(20.dp), tint = tint) }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            actions.regenerate?.let { DropdownMenuItem({ Text(tr("Write this reply again")) }, { menu = false; it() }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) }) }
            actions.reply?.let { DropdownMenuItem({ Text(tr("Reply to this")) }, { menu = false; it() }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Reply, null) }) }
            actions.fork?.let { DropdownMenuItem({ Text(tr("Fork from here")) }, { menu = false; it() }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CallSplit, null) }) }
            if (answer.isNotEmpty()) DropdownMenuItem({ Text(tr("Share")) }, { menu = false; share(answer) }, leadingIcon = { Icon(Icons.Outlined.Share, null) })
        }
    }
}
