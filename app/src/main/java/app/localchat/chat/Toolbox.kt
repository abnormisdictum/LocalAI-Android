package app.localchat.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.projects.ToolLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The switches of one chat ([chat]) while its tools sheet is open. A switch moves at once; the server
 * is told one change after the other, and what it made of them is read back, so a refused change goes
 * back by itself. In a new chat nothing is saved yet: [onChoose] keeps the choices for its first message.
 */
class Toolbox(
    private val http: Http,
    private var chat: ToolsOf,
    private val attached: ToolLists,
    private val scope: CoroutineScope,
    private val describe: (Throwable) -> String,
    private val onChoose: (Switches) -> Unit,
) {
    var rows by mutableStateOf(emptyList<Switch>()); private set
    var reach by mutableStateOf<Reach?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(true); private set
    val draft get() = chat.id == null

    private val saving = Mutex()

    /** Changes made so far: what is read back shows only when no newer change was made meanwhile. */
    private var changes = 0

    suspend fun load() {
        val seen = changes
        busy = true
        try {
            coroutineScope {
                val where = async { optional(Reach("unknown")) { Tools.reach(http, chat) } }
                val fresh = Tools.of(http, chat, attached)
                val now = where.await()
                if (seen == changes) {
                    rows = fresh
                    reach = now
                }
            }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = describe(failure)
        } finally {
            busy = false
        }
    }

    fun set(switch: Switch, on: Boolean) {
        changes++
        error = null
        rows = rows.map { if (it.kind == switch.kind && it.id == switch.id) it.copy(on = on) else it }
        val id = chat.id
        if (id == null) {
            chat = chat.copy(switches = chat.switches.with(switch.kind, rows))
            onChoose(chat.switches)
        }
        val wanted = rows
        scope.launch {
            saving.withLock {
                if (id != null) try {
                    Tools.save(http, id, switch.kind, wanted)
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    error = describe(failure)
                }
                load() // an add-on may bring a tool or a skill along, and where words go may have changed
            }
        }
    }
}
