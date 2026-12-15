package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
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

/** Draws one transcript line in the style its role calls for. */
@Composable
fun MessageItem(line: Line) = when (line.role) {
    "user" -> UserBubble(line.text)
    "reasoning" -> Reasoning(line.text)
    "tool" -> Tool(line.text.lineSequence().first().take(60))
    "failure" -> ErrorBanner(line.text.ifBlank { "The turn failed." })
    else -> Reply(line.text)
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

/** Replies run full width as plain, selectable text. */
@Composable
private fun Reply(text: String) = SelectionContainer {
    Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.15f))
}

/** A tool the model used, as a small chip. */
@Composable
private fun Tool(name: String) = AssistChip(
    onClick = {},
    label = { Text(name) },
    leadingIcon = { Icon(Icons.Outlined.Build, null, Modifier.size(AssistChipDefaults.IconSize)) },
)

/** The model's thinking, folded to one line until tapped. */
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
            Text(
                if (open) text.trim() else "Thinking: " + text.trim().replace('\n', ' '),
                maxLines = if (open) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                fontStyle = FontStyle.Italic,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Fold" else "Unfold")
        }
    }
}
