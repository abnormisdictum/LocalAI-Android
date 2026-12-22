package app.localchat.talk

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.chat.Chat
import app.localchat.core.tr

/**
 * The side panel's Talk threads (mockup R): Talk's own threads, read from Talk's server, in a folding
 * list of their own above the app's chats. Whether it is open is kept on this phone.
 */
class TalkThreadList(context: Context) {
    private val store = TalkStore.of(context)
    var threads by mutableStateOf(emptyList<Chat>()); private set
    var open by mutableStateOf(store.threadsOpen); private set
    var showAll by mutableStateOf(false); private set

    private val server get() = TalkStore.server(store.load())
    private var project by mutableStateOf(store.project(server))
    private var apart by mutableStateOf(store.apart(server))

    /** Whether there was ever a talk that could be listed. */
    val started get() = project != null || apart.isNotEmpty()

    /** Whether [chat] is a talk thread, which the app's chat list leaves out. */
    operator fun contains(chat: Chat) = chat.id in apart || project != null && chat.projectId == project

    /** Whether the last read failed: what shows is what was there before. */
    var failed by mutableStateOf(false); private set

    /** Reads the threads again; a failed read keeps what was shown and says so quietly in its own list, never as an error of the app's chats. */
    suspend fun load() {
        val settings = store.load()
        if (settings.connection.baseUrl.isBlank()) return
        runCatching { TalkThreads(store, settings).list() }.onSuccess { threads = it }.also { failed = it.isFailure }
        project = store.project(server)
        apart = store.apart(server)
    }

    fun toggle() {
        open = !open
        store.threadsOpen = open
    }

    fun expand() {
        showAll = true
    }

    companion object {
        /** How many threads show before "Show all". */
        const val FIRST = 3
    }
}

/** The Talk threads heading, and while open its threads; nothing at all before the first talk. */
fun LazyListScope.talkThreads(list: TalkThreadList, onOpen: (Chat) -> Unit) {
    if (list.threads.isEmpty() && !(list.failed && list.started)) return
    item(key = "talk threads") {
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = if (list.open) tr("Fold") else tr("Unfold"), onClick = list::toggle).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.GraphicEq, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(tr("Talk threads"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${list.threads.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (list.open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (list.open) {
        if (list.failed) item(key = "talk failed") {
            Text(
                tr("Talk's server can't be reached now."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 40.dp, end = 12.dp, bottom = 6.dp),
            )
        }
        val shown = if (list.showAll) list.threads else list.threads.take(TalkThreadList.FIRST)
        items(shown, key = { "talk " + it.id }) { thread -> ThreadRow(thread) { onOpen(thread) } }
        if (shown.size < list.threads.size) item(key = "talk all") {
            Text(
                tr("Show all {}", list.threads.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = list::expand).padding(start = 40.dp, top = 10.dp, bottom = 10.dp),
            )
        }
    }
    item(key = "talk end") { HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
}

/** One talk thread: tap to read it. */
@Composable
private fun ThreadRow(thread: Chat, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Icon(if (thread.agentId.isNotEmpty()) Icons.Outlined.SmartToy else Icons.Outlined.GraphicEq, if (thread.agentId.isNotEmpty()) tr("Agent") else null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
    Text(thread.title.ifBlank { tr("New talk") }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
}
