package app.localchat.files

import android.content.ContentResolver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Session
import app.localchat.chat.PendingFile
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Upload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Files being added to one place: how many of [total] are [done], the one going [now] (null once all were tried), and which [failed], with why. */
data class Adding(val total: Int, val done: Int = 0, val now: String? = null, val failed: Map<String, String> = emptyMap())

/**
 * Files on their way to the server, one after the other for each place they go to (a collection of
 * Knowledge, a folder). They go on when the person leaves the page, for as long as the app runs, and
 * one that fails doesn't stop the others.
 */
class Uploads(private val session: Session, private val scope: CoroutineScope) {
    /** What is being added, by place; kept after the last file while there are failures to show. */
    var adding by mutableStateOf(emptyMap<String, Adding>()); private set

    private val running = mutableMapOf<String, Job>()

    /** Adds [files] to [place], after those already on their way there; [send] delivers one of them. */
    fun add(place: String, files: List<PendingFile>, resolver: ContentResolver, send: suspend (Http, Upload) -> Unit) {
        if (files.isEmpty()) return
        val http = session.http
        val before = running[place]
        set(place, (adding[place] ?: Adding(0)).let { it.copy(total = it.total + files.size, now = it.now ?: files.first().name) })
        running[place] = scope.launch {
            before?.join()
            files.forEach { file ->
                change(place) { it.copy(now = file.name) }
                try {
                    send(http, file.upload(resolver))
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (failure: Exception) {
                    change(place) { it.copy(failed = it.failed + (file.name to Errors.describe(failure, session.devMode))) }
                }
                change(place) { it.copy(done = it.done + 1) }
            }
            change(place) { now -> if (now.done < now.total) now else now.copy(now = null).takeIf { it.failed.isNotEmpty() } }
        }
    }

    /** The person has read why [file] wasn't added. */
    fun dismiss(place: String, file: String) = change(place) { now -> now.copy(failed = now.failed - file).takeIf { it.now != null || it.failed.isNotEmpty() } }

    /** Stops everything, for another server. */
    fun reset() {
        running.values.forEach { it.cancel() }
        running.clear()
        adding = emptyMap()
    }

    private fun change(place: String, next: (Adding) -> Adding?) {
        adding[place]?.let { set(place, next(it)) }
    }

    private fun set(place: String, next: Adding?) {
        adding = if (next == null) adding - place else adding + (place to next)
    }
}
