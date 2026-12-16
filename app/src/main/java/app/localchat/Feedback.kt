package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the chat screen tells the person above the message box: the last [error], or a [notice] that
 * isn't one. Every server call of the chat runs through [attempt], so a failure is always shown and
 * never crashes the app.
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

    /** Runs [call]; on success the last error is cleared, on failure it is shown and [onFailure] undoes what was assumed. */
    fun attempt(onFailure: () -> Unit = {}, call: suspend () -> Unit) = scope.launch {
        runCatching { call() }
            .onSuccess { error = null }
            .onFailure { if (it is CancellationException) throw it; fail(it); onFailure() }
    }
}
