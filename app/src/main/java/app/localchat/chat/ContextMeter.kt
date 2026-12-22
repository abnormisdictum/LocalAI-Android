package app.localchat.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.tr

/**
 * A small ring in the top bar showing how full the model's context is; tapping it opens the figures
 * in a bubble. Until the server reports a request it is an empty ring, and while the server compacts
 * it spins. A browser chat's new lines live on this phone until it closes, so it has none.
 */
@Composable
fun ContextMeter(vm: AppViewModel) {
    val conversation = vm.conversation
    val chat = conversation.current ?: return
    if (vm.local.isOpen(chat.id)) return
    var open by remember(chat.id) { mutableStateOf(false) }
    val label = when {
        conversation.compacting -> tr("Compacting the conversation")
        else -> conversation.stats.percent?.let { tr("Context {}% full. Show context and speed", it) } ?: tr("Show context and speed")
    }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
            if (conversation.compacting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp) else Ring(conversation.stats)
        }
        if (open) ContextBubble(vm) { open = false }
    }
}

@Composable
private fun Ring(stats: ContextStats) = CircularProgressIndicator(
    progress = { (stats.percent ?: 0) / 100f },
    modifier = Modifier.size(20.dp),
    color = fullness(stats),
    trackColor = MaterialTheme.colorScheme.outlineVariant,
    strokeWidth = 2.5.dp,
    gapSize = 0.dp,
)

/** The colour of how full the context is: a warning once it is time to compact. */
@Composable
fun fullness(stats: ContextStats): Color = if (stats.nearlyFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
