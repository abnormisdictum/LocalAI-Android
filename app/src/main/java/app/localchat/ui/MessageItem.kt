package app.localchat.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.Line
import app.localchat.ThinkTags
import app.localchat.Thinking

/** Draws one transcript line in the style its role calls for; [tags] find thinking written inside a reply. */
@Composable
fun MessageItem(line: Line, tags: ThinkTags) = when (line.role) {
    "user" -> UserBubble(line.text)
    "reasoning" -> Reasoning(line.text)
    "tool" -> Tool(line.text.lineSequence().first())
    "failure" -> ErrorBanner(line.text.ifBlank { "The turn failed." })
    else -> Reply(line.text, tags)
}

/** User turns sit in a bubble on the right. */
@Composable
private fun UserBubble(text: String) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
    Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.widthIn(max = 300.dp),
    ) {
        SelectionContainer { Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** Replies run full width as selectable Markdown, with any inline thinking folded into its own card. */
@Composable
private fun Reply(text: String, tags: ThinkTags) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Thinking.split(text, tags).forEach { part ->
        if (part.thinking) Reasoning(part.text) else SelectionContainer { Markdown(part.text, Modifier.fillMaxWidth()) }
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
