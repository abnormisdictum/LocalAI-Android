package app.localchat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.localchat.core.Errors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a screen loaded from the server, whether it is working, and the last error ([detail] adds the technical text, for developer mode). */
class Remote<T>(private val scope: CoroutineScope, private val detail: Boolean, private val load: suspend () -> T) {
    var data by mutableStateOf<T?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private val turn = Mutex()
    private var finishing = false

    fun reload() = act {}

    /** Runs a change on the server, then loads the screen's data again. One made meanwhile waits its turn. */
    fun act(change: suspend () -> Unit) = scope.launch {
        turn.withLock {
            busy = true
            try {
                change()
                data = load()
                error = null
            } catch (failure: CancellationException) {
                throw failure // the screen was left: nothing to show
            } catch (failure: Exception) {
                error = Errors.describe(failure, detail)
            } finally {
                busy = false
            }
        }
    }

    /** Loads again without a word: what is shown stays when that fails, or while something else is on its way. */
    suspend fun renew() {
        if (!turn.tryLock()) return
        try {
            data = load()
        } catch (left: CancellationException) {
            throw left
        } catch (_: Exception) {
        } finally {
            turn.unlock()
        }
    }

    /** Runs a change that closes the screen: once, however often it is tapped, unless it failed. */
    fun finish(change: suspend () -> Unit) {
        if (finishing) return
        finishing = true
        act {
            try {
                change()
            } catch (failure: Exception) {
                finishing = false
                throw failure
            }
        }
    }
}

/** A [Remote] that loads as soon as the screen appears. */
@Composable
fun <T> rememberRemote(load: suspend () -> T): Remote<T> {
    val scope = rememberCoroutineScope()
    val detail = LocalDevMode.current
    val remote = remember { Remote(scope, detail, load) }
    LaunchedEffect(remote) { remote.reload() }
    return remote
}
