package app.localchat.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.inbox.Ask

/**
 * Something LocalAI waits on the person for, in one card style whatever it is: what it is, then
 * its answers. One that only LocalAI's web page may answer offers to open that page ([webPage]). An
 * answered one shrinks to one line. Shown outside its chat, [onChat] leads there.
 */
@Composable
fun AskCard(ask: Ask, webPage: String, onYes: () -> Unit, onNo: () -> Unit, onReply: (String) -> Unit, onChat: (() -> Unit)? = null) {
    if (!ask.open) return Answered(ask)
    val open = LocalUriHandler.current
    AskFrame(ask.title) {
        if (ask.text.isNotBlank()) Text(ask.text, style = MaterialTheme.typography.bodyMedium)
        when {
            ask.web -> {
                Text(tr("LocalAI takes this answer from its web page only."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { open.openUri(webPage) }, Modifier.align(Alignment.End)) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                    Text(tr("Answer on the web page"), Modifier.padding(start = 8.dp))
                }
            }
            ask.reply != null -> {
                var words by rememberSaveable(ask.id) { mutableStateOf("") }
                val send = { if (words.isNotBlank()) onReply(words.trim()) }
                OutlinedTextField(
                    words, { words = it }, Modifier.fillMaxWidth(),
                    label = { Text(tr("Your answer")) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                )
                Button(onClick = send, enabled = words.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text(tr("Send answer")) }
            }
            ask.yes == null && ask.no == null -> Text(tr("Someone else has to answer this one."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> YesNo(ask.yesLabel, ask.noLabel) { yes -> if (yes) onYes() else onNo() }
        }
        onChat?.let { TextButton(onClick = it, Modifier.align(Alignment.End)) { Text(tr("Open chat")) } }
    }
}

/** The card of anything that waits for the person: what it is, then its [content]. */
@Composable
fun AskFrame(title: String, content: @Composable ColumnScope.() -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Icon(Icons.Outlined.HourglassTop, null, Modifier.padding(8.dp).size(20.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Text(tr("Waiting for you"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }

/** The two answers of a card, side by side when they fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YesNo(yes: String, no: String, onAnswer: (Boolean) -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
    OutlinedButton(onClick = { onAnswer(false) }) { Text(no) }
    Button(onClick = { onAnswer(true) }) { Text(yes) }
}

/** An answered ask, in one quiet line. */
@Composable
private fun Answered(ask: Ask) = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            listOf(ask.outcome.ifBlank { tr("Answered") }, ask.title).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
