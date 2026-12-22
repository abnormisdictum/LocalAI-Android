package app.localchat.core

import java.io.EOFException
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/** How long to wait before connecting again: twice as long each time, up to [longest]. */
data class Pause(val first: Long = 2_000, val longest: Long = 5 * 60_000)

/**
 * The events at the address [path] gives, over a connection that is made again whenever it is lost,
 * for as long as they are collected. [path] gets the id of the last event, "" before the first, to
 * go on after it. Each loss is a [Signal.Down]; the next try comes after a [pause], or at once when
 * [online] gets a value. A server that refuses (it doesn't know the address, or no longer accepts
 * the key) ends it with that [ServerError], since asking again would change nothing.
 */
fun Http.live(online: Channel<Unit> = Channel(), pause: Pause = Pause(), path: (after: String) -> String): Flow<Signal> = flow {
    var after = ""
    var wait = pause.first
    while (true) {
        val since = System.nanoTime()
        var why: IOException = EOFException(tr("The server ended the stream"))
        events(path(after))
            .catch { if (it is IOException && !it.isFinal()) why = it else throw it } // only the stream's failures, never the collector's
            .collect {
                if (it is Signal.Event && it.id.isNotEmpty()) after = it.id
                emit(it)
            }
        emit(Signal.Down(why))
        if (System.nanoTime() - since > wait * 1_000_000) wait = pause.first // it held for a while: not the same trouble
        withTimeoutOrNull(wait) { online.receive() }
        wait = minOf(wait * 2, pause.longest)
    }
}

/** Whether the server itself said no, rather than being in trouble or too busy. */
private fun IOException.isFinal() = this is ServerError && code in 400..499 && code != 408 && code != 429

/** Tells each time the server says at [path] that something changed, and on every connection, since something may have been missed before it. */
fun Http.changes(path: String): Flow<Unit> = live { path }.filter { it !is Signal.Down }.map {}.conflate() // several changes at once are one look
