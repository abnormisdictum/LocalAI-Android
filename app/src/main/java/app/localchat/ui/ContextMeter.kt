package app.localchat.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import kotlin.math.roundToInt

/** From this share of the window on, the ring turns red: time to compact. */
private const val NEARLY_FULL = 0.8f

/**
 * A small ring in the top bar showing how full the model's context is; tapping it compacts the
 * conversation. Until the server reports a request it is an empty ring, and while the server compacts
 * it spins. A browser chat's new lines live on this phone until it closes, so it has none.
 */
@Composable
fun ContextMeter(vm: AppViewModel) {
    val conversation = vm.conversation
    val chat = conversation.current ?: return
    if (vm.browser.isOpen(chat.id)) return
    val share = conversation.used?.takeIf { conversation.window > 0 }?.let { (it.toFloat() / conversation.window).coerceIn(0f, 1f) }
    val label = when {
        conversation.compacting -> "Compacting the conversation"
        share != null -> "Context ${(share * 100).roundToInt()}% full. Compact the conversation"
        else -> "Compact the conversation"
    }
    val ring = Modifier.size(20.dp)
    IconButton(
        onClick = { conversation.compact() },
        enabled = !conversation.busy && !conversation.compacting,
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        if (conversation.compacting) {
            CircularProgressIndicator(ring, strokeWidth = 2.5.dp)
        } else {
            CircularProgressIndicator(
                progress = { share ?: 0f },
                modifier = ring,
                color = if ((share ?: 0f) >= NEARLY_FULL) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                strokeWidth = 2.5.dp,
                gapSize = 0.dp,
            )
        }
    }
}
