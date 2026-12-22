package app.localchat

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.EOFException

/** Things on the server that the app keeps up with over an open connection, instead of asking again and again. */
object Live {
    private const val FIRST_WAIT_MS = 2_000L
    private const val LONGEST_WAIT_MS = 5 * 60_000L

    /**
     * What [read] gives, once connected to the events at [path] and again each time the server says
     * something changed, for as long as it is collected. A connection that ends ([onDown] hears why) is
     * made again: soon at first, then less often, and at once when [online] gets a value. [onEvent]
     * runs before each read.
     */
    fun <T> follow(config: ServerConfig, path: String, online: Channel<Unit> = Channel(), onEvent: () -> Unit = {}, onDown: (Exception) -> Unit = {}, read: suspend () -> T): Flow<T> = flow {
        var wait = FIRST_WAIT_MS
        while (true) {
            try {
                Api.events(config, path).conflate().collect { // several changes at once are one look
                    onEvent()
                    emit(read())
                    wait = FIRST_WAIT_MS
                }
                onDown(EOFException("The server ended the stream"))
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive() // no longer wanted
                onDown(failure)
            }
            withTimeoutOrNull(wait) { online.receive() }
            wait = minOf(wait * 2, LONGEST_WAIT_MS)
        }
    }
}
