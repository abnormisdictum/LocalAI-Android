package app.localchat.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.tr

private val RING = 30.dp
private val STROKE = 2.5.dp

/** The figures of the open chat: counted here while it runs on this phone, told by the server otherwise. */
val AppViewModel.stats get() = conversation.current?.let { local.stats(it.id) }?.copy(window = conversation.stats.window) ?: conversation.stats

/**
 * The ring of how full the model's context is, with the percent in it: red once it is nearly full, and
 * spinning while the server compacts it. A tap opens the figures in a bubble. It is empty until the first reply.
 */
@Composable
fun ContextMeter(vm: AppViewModel, modifier: Modifier = Modifier) {
    val chat = vm.conversation.current ?: return
    val stats = vm.stats
    var open by remember(chat.id) { mutableStateOf(false) }
    val label = when {
        vm.conversation.compacting -> tr("Compacting the conversation")
        else -> stats.percent?.let { tr("Context {}% full. Show context and speed", it) } ?: tr("Show context and speed")
    }
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.fillMaxSize().semantics { contentDescription = label }) {
            if (vm.conversation.compacting) CircularProgressIndicator(Modifier.size(RING), strokeWidth = STROKE) else Ring(stats)
        }
        if (open) ContextBubble(vm) { open = false }
    }
}

@Composable
private fun Ring(stats: ContextStats) = Box(contentAlignment = Alignment.Center) {
    CircularProgressIndicator(
        progress = { (stats.percent ?: 0) / 100f },
        modifier = Modifier.size(RING),
        color = fullness(stats),
        trackColor = MaterialTheme.colorScheme.outlineVariant,
        strokeWidth = STROKE,
        gapSize = 0.dp,
    )
    // As large as fits in the ring, whatever size of text the person set; the bubble has the number too.
    stats.percent?.let { Text("$it", Modifier.clearAndSetSemantics {}, fontSize = with(LocalDensity.current) { 11.dp.toSp() }, fontWeight = FontWeight.Medium, color = if (stats.nearlyFull) fullness(stats) else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall) }
}

/** The colour of how full the context is: a warning once it is time to compact. */
@Composable
fun fullness(stats: ContextStats): Color = if (stats.nearlyFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
