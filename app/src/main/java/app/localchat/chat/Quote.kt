package app.localchat.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.files.what

/**
 * Above the message box while replying: the words being answered, a button to stop replying, and,
 * when messages came after them, whether to go on in a new chat that leaves those out.
 */
@Composable
fun ReplyChip(reply: Reply, onChange: (Reply?) -> Unit) = Surface(
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
) {
    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            QuoteHeading(tr("Replying to"))
            Text(reply.quote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (reply.later) {
                Row(
                    Modifier.padding(top = 4.dp).toggleable(reply.branch, role = Role.Checkbox) { onChange(reply.copy(branch = it)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(reply.branch, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                    Column {
                        Text(tr("Continue in a new chat from here"), style = MaterialTheme.typography.bodyMedium)
                        Text(tr("Leaves out what came after it, so the model reads less."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        IconButton(onClick = { onChange(null) }) { Icon(Icons.Outlined.Close, tr("Cancel the reply"), Modifier.size(20.dp)) }
    }
}

/** The words a sent message replies to, at the top of its bubble; tapping them shows where they were said. */
@Composable
fun QuoteCard(quote: String, onShow: (() -> Unit)?) = Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface,
    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).then(if (onShow != null) Modifier.clickable(onClickLabel = tr("Show the message it replies to"), onClick = onShow) else Modifier),
) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        QuoteHeading(tr("Reply to"))
        Text(quote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuoteHeading(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Icon(Icons.AutoMirrored.Outlined.Reply, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}
