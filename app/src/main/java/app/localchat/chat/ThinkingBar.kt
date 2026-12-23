package app.localchat.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.ui.LocalDevMode
import app.localchat.ui.Markdown
import app.localchat.ui.PAGE_WIDTH

/** The room the folded bar takes at the top of the messages, with the space around it. */
val THINKING_BAR = 64.dp

/**
 * How a reply was thought out, in one bar that floats over the top of the messages: while [live] what
 * the model is doing now, and once its answer comes, how long it thought. Tapped, its steps [open]
 * under it, over the messages, in up to [room]; nothing in the chat moves. [now] is what a chat that
 * runs on this phone is doing there, and [end] stands at the end of the bar.
 */
@Composable
fun ThinkingBar(reply: Turn.Answered, live: Boolean, open: Boolean, room: Dp, now: String?, end: (@Composable () -> Unit)?, onOpen: (Boolean) -> Unit) = Box(
    Modifier.fillMaxWidth().pageAbove(MaterialTheme.colorScheme.background).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
    Alignment.TopCenter,
) {
    val raw = LocalDevMode.current
    val thinking = live && reply.answer == null
    val name = tr("Thinking")
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth().semantics { if (open) paneTitle = name },
    ) {
        Column(Modifier.animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = if (open) tr("Fold the steps") else tr("Show the steps")) { onOpen(!open) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (thinking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Lightbulb, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(if (thinking) tr("Thinking…") else Replies.heading(reply.steps), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.weight(1f)) {
                        val latest = reply.steps.lastOrNull()
                        when {
                            !thinking || open -> Unit
                            now != null -> Faint(now, TextOverflow.Ellipsis)
                            latest != null -> Faint(Replies.latest(latest, raw), if (latest.role == "tool") TextOverflow.Ellipsis else TextOverflow.StartEllipsis)
                        }
                    }
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (end != null) {
                    VerticalDivider(Modifier.height(24.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    end()
                }
            }
            if (open && reply.steps.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                // Opened while the model works, it starts at the newest step and stays there as more come.
                val newest = remember { live }
                Column(Modifier.heightIn(max = room).verticalScroll(rememberScrollState(), reverseScrolling = newest).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    reply.steps.forEach { Step(it, raw) }
                }
            }
        }
    }
}

/** The page's [colour] behind the bar, so messages fade out under it instead of showing beside it. */
private fun Modifier.pageAbove(colour: Color) = drawBehind {
    drawRect(Brush.verticalGradient(listOf(colour, colour.copy(alpha = 0f)), startY = size.height - 28.dp.toPx(), endY = size.height))
}

/** The small way back to a finished reply's steps, under it: a light bulb and what [label] says of them. */
@Composable
fun ThinkingChip(label: String, open: Boolean, onClick: () -> Unit) = FilterChip(
    selected = open,
    onClick = onClick,
    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(Icons.Outlined.Lightbulb, tr("Thinking"), Modifier.size(FilterChipDefaults.IconSize)) },
    shape = CircleShape,
    border = null,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        iconColor = MaterialTheme.colorScheme.primary,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
)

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
