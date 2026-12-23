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
 * A small ring in the top bar once the model's context is nearly full, which spins while the server
 * compacts it; tapping it opens the figures in a bubble. Until then the figures are in the ⋮ menu.
 */
@Composable
fun ContextMeter(vm: AppViewModel) {
    val conversation = vm.conversation
    val chat = conversation.current?.takeIf(vm::hasContext) ?: return
    if (!conversation.stats.nearlyFull && !conversation.compacting) return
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

/** Whether the figures of [chat] are known: a browser chat's new lines live on this phone until it closes. */
fun AppViewModel.hasContext(chat: Chat) = !local.isOpen(chat.id)

@Composable
fun Ring(stats: ContextStats) = CircularProgressIndicator(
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
