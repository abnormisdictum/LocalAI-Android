package app.localchat

import android.content.ContentResolver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Files being added to a collection: how many of [total] are [done], the one going [now] (null once all were tried), and which [failed], with why. */
data class Adding(val total: Int, val done: Int = 0, val now: String? = null, val failed: Map<String, String> = emptyMap())

/**
 * Files on their way into Knowledge collections, one after the other. They go on when the person
 * leaves the page, for as long as the app runs, and one that fails doesn't stop the others.
 */
class Uploads(private val session: Session, private val scope: CoroutineScope) {
    /** What is being added, by collection; kept after the last file while there are failures to show. */
    var adding by mutableStateOf(emptyMap<String, Adding>()); private set

    private val running = mutableMapOf<String, Job>()

    /** Adds [files] to [collection], after those already on their way there. */
    fun add(collection: String, files: List<PendingFile>, resolver: ContentResolver) {
        if (files.isEmpty()) return
        val config = session.config
        val before = running[collection]
        set(collection, (adding[collection] ?: Adding(0)).let { it.copy(total = it.total + files.size, now = it.now ?: files.first().name) })
        running[collection] = scope.launch {
            before?.join()
            files.forEach { file ->
                change(collection) { it.copy(now = file.name) }
                try {
                    Knowledge.upload(config, collection, file.upload(resolver))
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (failure: Exception) {
                    change(collection) { it.copy(failed = it.failed + (file.name to Errors.describe(failure, session.devMode))) }
                }
                change(collection) { it.copy(done = it.done + 1) }
            }
            change(collection) { now -> if (now.done < now.total) now else now.copy(now = null).takeIf { it.failed.isNotEmpty() } }
        }
    }

    /** The person has read why [file] wasn't added. */
    fun dismiss(collection: String, file: String) = change(collection) { now -> now.copy(failed = now.failed - file).takeIf { it.now != null || it.failed.isNotEmpty() } }

    /** Stops everything, for another server. */
    fun reset() {
        running.values.forEach { it.cancel() }
        running.clear()
        adding = emptyMap()
    }

    private fun change(collection: String, next: (Adding) -> Adding?) {
        adding[collection]?.let { set(collection, next(it)) }
    }

    private fun set(collection: String, next: Adding?) {
        adding = if (next == null) adding - collection else adding + (collection to next)
    }
}
