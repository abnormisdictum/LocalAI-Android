package app.localchat.talk

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.chat.Line
import app.localchat.chat.Thinking
import app.localchat.core.Errors
import app.localchat.core.tr
import app.localchat.settings.Locked
import app.localchat.ui.Confirm
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.Markdown
import app.localchat.ui.Section
import kotlinx.coroutines.launch

/**
 * One talk thread, read-only (mockup S): what was said and answered, from Talk's own server. It can
 * be carried on by talking, not typed into, so it stays a talk; or deleted.
 */
class TalkThreadActivity : ComponentActivity() {
    /** Counts returns to this screen, so a talk carried on from here shows when the person comes back. */
    private var shown by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getStringExtra(THREAD) ?: return finish()
        setContent { TalkTheme { Locked { TalkThreadScreen(id, shown, onBack = ::finish) } } }
    }

    override fun onStart() {
        super.onStart()
        shown++
    }

    companion object {
        private const val THREAD = "thread"

        fun intent(context: Context, thread: String): Intent = Intent(context, TalkThreadActivity::class.java).putExtra(THREAD, thread)
    }
}

/** What a thread holds, once read. */
private class Read(val chat: Chat, val lines: List<Line>)

@Composable
private fun TalkThreadScreen(id: String, shown: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { TalkStore.of(context).load() }
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val read by produceState<Read?>(null, shown) {
        runCatching { Read(Chats.get(settings.http, id), Chats.lines(settings.http, id)) }
            .onSuccess { value = it; failure = null }
            .onFailure { failure = Errors.describe(it, settings.advanced) }
    }
    val title = read?.chat?.title?.ifBlank { null } ?: tr("Talk thread")
    Section(title, onBack = onBack) {
        failure?.let { ErrorBanner(it) }
        val thread = read ?: return@Section
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Hint(thread.chat.model)
            val said = thread.lines.filter { it.role == "user" || it.role == "assistant" }
            if (said.isEmpty()) EmptyState(Icons.Outlined.GraphicEq, tr("Nothing was said in this thread yet."))
            said.forEach { line -> if (line.role == "user") Said(line.text) else Answered(line.text, settings) }
            Row(Modifier.padding(vertical = 12.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { context.startActivity(TalkActivity.intent(context, id)) }) {
                    Icon(Icons.Outlined.GraphicEq, null, Modifier.size(18.dp))
                    Text(tr("Continue by talking"), Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { deleting = true }) {
                    Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Text(tr("Delete"), Modifier.padding(start = 8.dp))
                }
            }
            Hint(tr("Read-only here. A talk thread can be continued by voice, not typed into, so it stays a talk."))
        }
    }
    if (deleting) Confirm(tr("Delete “{}”?", title), tr("This removes the talk thread from the server."), tr("Delete"), onDismiss = { deleting = false }, onConfirm = {
        deleting = false
        scope.launch { runCatching { Chats.delete(settings.http, id) }.onSuccess { onBack() }.onFailure { failure = Errors.describe(it, settings.advanced) } }
    })
}

/** What the person said, as a bubble on the right. */
@Composable
private fun Said(text: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
    Surface(shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.padding(start = 48.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

/** What the assistant answered, without its thinking and the end marker. */
@Composable
private fun Answered(text: String, settings: TalkSettings) =
    Markdown(Spoken.shown(Thinking.split(text, settings.thinkTags).filterNot { it.thinking }.joinToString("\n\n") { it.text }))
