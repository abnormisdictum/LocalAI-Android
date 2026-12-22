package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.core.Errors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the chat screen tells the person above the message box: the last [error], or a [notice] that
 * isn't one. Every server call of the chat runs through [attempt] or [report], so a failure is always
 * shown and never crashes the app. An error stays until the person does something new.
 */
class Feedback(private val scope: CoroutineScope, private val detail: () -> Boolean) {
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)

    /** Shows [failure] in plain words; the technical text too when [detail] (developer mode) is on. */
    fun fail(failure: Throwable) {
        error = Errors.describe(failure, detail())
    }

    /** Shows an error the server sent as text. */
    fun fail(text: String) {
        error = text
    }

    /** Takes back [text] once what it said is over (the connection is back), unless something else is shown by now. */
    fun clear(text: String) {
        if (error == text) error = null
    }

    /**
     * Runs [call], something the person asked for, in [within] (the app's scope unless given): the last
     * error goes, a failure is shown, and [onFailure] undoes what was assumed.
     */
    fun attempt(onFailure: () -> Unit = {}, within: CoroutineScope = scope, call: suspend () -> Unit) = within.launch {
        error = null
        notice = null
        run(onFailure, call)
    }

    /** Runs [call], work the person didn't ask for just now (reading the list again), in [within]: only a failure is shown. */
    fun report(within: CoroutineScope = scope, call: suspend () -> Unit) = within.launch { run({}, call) }

    private suspend fun run(onFailure: () -> Unit, call: suspend () -> Unit) {
        try {
            call()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            fail(failure)
            onFailure()
        }
    }
}
