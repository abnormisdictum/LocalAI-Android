package app.localchat.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.Errors
import app.localchat.projects.chats
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.ListPadding
import app.localchat.ui.Section
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** How long typing has to rest before the server is asked. */
private const val REST_MS = 300L

/** Searches the words of every chat on the server; a tapped result opens its chat at that message. */
@Composable
fun SearchScreen(vm: AppViewModel, start: String, onBack: () -> Unit, onOpen: (ChatHit) -> Unit) {
    var words by rememberSaveable { mutableStateOf(start) }
    var origin by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<ChatHits?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (words.isEmpty()) field.requestFocus() }
    LaunchedEffect(words, origin) {
        error = null
        if (words.isBlank()) { found = null; busy = false; return@LaunchedEffect }
        busy = true
        delay(REST_MS)
        try {
            found = ChatSearch.find(vm.session.http, words.trim(), origin)
        } catch (left: CancellationException) {
            throw left
        } catch (failure: Exception) {
            found = null
            error = Errors.describe(failure, vm.session.devMode)
        }
        busy = false
    }
    Section("Search", onBack = onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            FilterField(words, { words = it }, "Search every chat", Modifier.focusRequester(field))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "Everything", ChatSearch.MINE to "My chats", ChatSearch.AUTOMATED to "Automated").forEach { (value, label) ->
                    FilterChip(selected = origin == value, onClick = { origin = value }, label = { Text(label) })
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { ErrorBanner(it) }
        val hits = found
        when {
            words.isBlank() -> EmptyState(Icons.Outlined.Search, "Find anything you or the model wrote, in any chat.")
            hits == null -> Unit
            hits.hits.isEmpty() -> if (!busy) EmptyState(Icons.Outlined.SearchOff, "Nothing found" + if (hits.incomplete) " yet: the server is still reading older chats." else ".")
            else -> LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hits.hits, key = { it.chat.id }) { hit -> Hit(hit) { onOpen(hit) } }
                if (hits.incomplete) item { Hint("The server is still reading older chats, so some may be missing.") }
            }
        }
    }
}

/** A chat that matches: its name, who wrote the line and when, and the line with the found words marked. */
@Composable
private fun Hit(hit: ChatHit, onClick: () -> Unit) = Card(
    onClick = onClick,
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.fillMaxWidth(),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (hit.chat.automated) Icons.Outlined.Bolt else if (hit.chat.agentId.isNotEmpty()) Icons.Outlined.SmartToy else Icons.AutoMirrored.Outlined.Chat, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(hit.chat.title.ifBlank { "Untitled chat" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        period(hit.at.ifBlank { hit.chat.updated }, LocalDate.now()),
                        if (hit.seq == 0L) "in the title" else if (hit.mine) "your message" else "a reply",
                        "${hit.matches} matches".takeIf { hit.matches > 1 },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (hit.snippet.isNotBlank()) {
            val mark = SpanStyle(background = MaterialTheme.colorScheme.primaryContainer, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Medium)
            Text(
                buildAnnotatedString { append(hit.snippet); hit.marks.forEach { addStyle(mark, it.first, it.last + 1) } },
                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
