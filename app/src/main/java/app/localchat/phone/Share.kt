package app.localchat.phone

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.MainActivity
import app.localchat.agents.Agents
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.chat.finish
import app.localchat.chat.pending
import app.localchat.chat.stamp
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.knowledge.Knowledge
import app.localchat.settings.Locked
import app.localchat.settings.Settings
import app.localchat.ui.AppTheme
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.MainButton
import app.localchat.ui.OneOf
import app.localchat.ui.Tray
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

/** What to do with something that was shared, and what the model is then asked. */
enum class Wish(private val words: String, private val asks: String) {
    SUMMARISE("Summarise", "Summarise this."),
    TRANSLATE("Translate", "Translate this into %s."),
    EXPLAIN("Explain", "Explain this in simple words."),
    CHECK("Fact-check", "Check the claims in this: which are true, which are not, and how do you know?"),
    ATTACH("Just attach", "");

    val label get() = tr(words)
    private val ask get() = tr(asks)

    /** The message for [words] that were shared, in the person's [language]. */
    fun message(words: String, language: String) = listOf(ask.format(language), words).filter(String::isNotBlank).joinToString("\n\n")
}

/** What another app hands over: [words], and [files] on this phone. */
data class Shared(val title: String = "", val words: String = "", val files: List<Uri> = emptyList()) {
    val isEmpty get() = words.isBlank() && files.isEmpty()

    /** The address, when nothing but one was shared. */
    val link get() = words.trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }?.takeIf { it.none(Char::isWhitespace) }

    companion object {
        /** What [intent] brings. Only files another app offers are taken: an address of this app's own files, or a plain path, could be a trick to have those sent. */
        fun of(intent: Intent, own: String): Shared {
            val files = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
            val words = intent.getCharSequenceExtra(if (intent.action == Intent.ACTION_PROCESS_TEXT) Intent.EXTRA_PROCESS_TEXT else Intent.EXTRA_TEXT)
            return Shared(intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty(), words?.toString().orEmpty(), files.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority?.startsWith(own) == false })
        }
    }
}

/** Where shared things can go: a [chat] ("" for a new one), a new chat with an [agent], a [collection] of Knowledge, or a new chat with the [browser]. */
data class Goal(val label: String, val detail: String, val chat: String = "", val agent: String = "", val collection: String = "", val browser: Boolean = false)

/**
 * What a new chat with the browser is to be asked, left here for the chat screen by the share sheet. It
 * never travels in an intent: another app could send one, and start the browser without the person.
 */
object BrowserTask {
    private var words: String? = null

    fun leave(task: String) {
        words = task
    }

    fun take(): String? = words.also { words = null }
}

/** Sends what was shared, also while the screen turns. */
class ShareModel(app: Application) : AndroidViewModel(app) {
    private val http = Http(Settings(app).load())
    val connected get() = http.config.baseUrl.isNotBlank()
    val new = Goal(tr("New chat"), http.config.model)
    var goals by mutableStateOf(listOf(new)); private set
    var sending by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    init {
        if (connected) viewModelScope.launch {
            // Any of these the server can't give now are simply not offered.
            suspend fun offered(read: suspend () -> List<Goal>) = try { read() } catch (_: IOException) { emptyList() } catch (_: JSONException) { emptyList() }
            goals = coroutineScope {
                listOf(
                    async { offered { Chats.list(http).filterNot(Chat::automated).take(MOST).map { Goal(it.title.ifBlank { tr("Untitled chat") }, tr("Continue this chat"), chat = it.id) } } },
                    async { offered { Agents.list(http).take(MOST).map { Goal(it.name, tr("Agent"), agent = it.id) } } },
                    async { offered { Knowledge.collections(http).take(MOST).map { Goal(tr("Knowledge: {}", it), tr("Keep it for later searches"), collection = it) } } },
                ).awaitAll().flatten().let { listOf(new) + it }
            }
        }
    }

    /** Sends [shared] to [goal]; [done] gets the chat it is in now, or null when it went to Knowledge. */
    fun send(shared: Shared, wish: Wish, goal: Goal, done: (String?) -> Unit) {
        if (sending) return
        sending = true
        error = null
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val files = withContext(Dispatchers.IO) { shared.files.map { resolver.pending(it).upload(resolver) } }
                if (goal.collection.isNotEmpty()) {
                    keep(goal.collection, shared, files)
                    done(null)
                } else {
                    val chat = goal.chat.ifEmpty { Chats.create(http, agentId = goal.agent.ifEmpty { null }).id }
                    Chats.send(http, chat, wish.message(shared.words, Locale.getDefault().displayLanguage), files)
                    done(chat)
                }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                error = Errors.plain(failure)
            } finally {
                sending = false
            }
        }
    }

    /** Puts [shared] into Knowledge: a page is read by the server itself, words become a note. */
    private suspend fun keep(collection: String, shared: Shared, files: List<Upload>) {
        files.forEach { Knowledge.upload(http, collection, it) }
        val link = shared.link
        if (link != null) Knowledge.addSource(http, collection, link, DAY)
        else if (shared.words.isNotBlank()) shared.words.toByteArray().let { Knowledge.upload(http, collection, Upload("Note ${stamp()}.md", "text/markdown", it.size.toLong()) { it.inputStream() }) }
    }

    private companion object {
        const val MOST = 3

        /** How often the server reads a kept page again, in minutes. */
        const val DAY = 24 * 60
    }
}

/** The sheet over another app that something was shared from. */
class ShareActivity : ComponentActivity() {
    private val model: ShareModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = Shared.of(intent, packageName)
        if (shared.isEmpty || !model.connected) {
            Toast.makeText(this, if (shared.isEmpty) tr("There is nothing here LocalAI can take.") else tr("Connect the app to your server first."), Toast.LENGTH_LONG).show()
            return finish()
        }
        setContent { AppTheme { Locked { ShareSheet(model, shared, onClose = ::finish) } } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(model: ShareModel, shared: Shared, onClose: () -> Unit) = ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
    val context = LocalContext.current
    var wish by rememberSaveable { mutableStateOf(if (shared.link != null || shared.words.length > SHORT || shared.files.isNotEmpty()) Wish.SUMMARISE else Wish.EXPLAIN) }
    var goal by remember { mutableStateOf(model.new) }
    val names = remember { shared.files.map { context.contentResolver.pending(it).name } }
    val browser = remember { Goal(tr("New chat with the browser"), tr("Opens the page in a private browser on this phone"), browser = true) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Send to LocalAI"), style = MaterialTheme.typography.titleLarge)
        Item(
            names.firstOrNull() ?: shared.title.ifBlank { shared.words.trim() }, if (names.isEmpty()) Icons.Outlined.Link else Icons.Outlined.AttachFile,
            if (names.size > 1) tr("and {} more", names.size - 1) else shared.link?.toUri()?.host ?: if (shared.title.isBlank()) "" else shared.words.trim(),
        )
        if (goal.collection.isEmpty()) OneOf(Wish.entries.map { it to it.label }, wish, { wish = it })
        Tray {
            (model.goals + listOfNotNull(browser.takeIf { shared.link != null })).forEach { each ->
                Row(Modifier.fillMaxWidth().selectable(each == goal, role = Role.RadioButton) { goal = each }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(if (each.browser) Icons.Outlined.Language else if (each.collection.isNotEmpty()) Icons.AutoMirrored.Outlined.MenuBook else if (each.agent.isNotEmpty()) Icons.Outlined.SmartToy else Icons.AutoMirrored.Outlined.Chat, null)
                    Column(Modifier.weight(1f)) {
                        Text(each.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (each.detail.isNotEmpty()) Hint(each.detail)
                    }
                    RadioButton(each == goal, onClick = null)
                }
            }
        }
        model.error?.let { ErrorBanner(it) }
        if (model.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
        MainButton(tr("Send"), Icons.Outlined.ArrowUpward, enabled = !model.sending, modifier = Modifier.fillMaxWidth()) {
            if (goal.browser) {
                BrowserTask.leave(wish.message(shared.words, Locale.getDefault().displayLanguage))
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                onClose()
            } else model.send(shared, wish, goal) { chat ->
                if (chat == null) Toast.makeText(context, tr("Kept in {}.", goal.label), Toast.LENGTH_LONG).show()
                else context.startActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.CHAT, chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                onClose()
            }
        }
        Hint(tr("Selecting text in any app also offers “Ask LocalAI”."))
    }
}

/** Fewer letters than this are more likely a word to explain than a text to summarise. */
private const val SHORT = 200
