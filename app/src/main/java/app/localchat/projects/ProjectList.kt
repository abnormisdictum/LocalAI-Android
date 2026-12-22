package app.localchat.projects

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.core.Http
import app.localchat.core.ServerError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a deleted project can still be brought back before the server is asked, as on the web. */
const val UNDO_MS = 8_000L

/**
 * The person's projects as the app shows them everywhere (the Projects screen, pickers, chat labels),
 * whether the server has projects at all ([off]), the one open on the Projects screen, and deletes
 * that wait out their Undo time. Deleting is sent only once that time is over, or at once when the app
 * leaves the screen ([flush]), so nothing is lost if Android closes it.
 */
class ProjectList(private val session: Session, private val scope: CoroutineScope, private val feedback: Feedback) {
    var projects by mutableStateOf(emptyList<Project>()); private set

    /** Projects other people share: a chat can read from them. */
    var shared by mutableStateOf(emptyList<Project>()); private set

    /** True when the server has projects switched off, or not for this person: projects are then not offered anywhere. */
    var off by mutableStateOf(false); private set

    /** Projects deleted on the phone whose Undo time still runs, each with its server and the job that will delete it there. */
    var deleting by mutableStateOf(emptyMap<Project, Waiting>()); private set

    /** The projects to show: all but those being deleted. */
    val shown get() = projects.filter { project -> deleting.keys.none { it.id == project.id } }

    /** Active projects a chat can be in or pull in. */
    val usable get() = shown.filter(Project::active)

    /** Every project a chat can read from. */
    val readable get() = usable + shared.filter(Project::active)

    fun named(id: String) = (projects + shared).firstOrNull { it.id == id }

    /** Reads the list; a server without projects, or that refuses them to this person, turns them off without an error. */
    suspend fun load() {
        try {
            coroutineScope {
                val others = async { Projects.shared(session.http) }
                projects = Projects.list(session.http)
                shared = others.await()
            }
            off = false
        } catch (failure: ServerError) {
            if (!Projects.isOff(failure)) throw failure
            projects = emptyList()
            shared = emptyList()
            off = true
        }
    }

    /** Forgets this server's projects, for another server. Waiting deletes are sent to the server they belong to first. */
    fun reset() {
        flush()
        projects = emptyList()
        shared = emptyList()
        off = false
    }

    /** Takes [project] out of sight now and deletes it on the server once the Undo time is over. */
    fun delete(project: Project) {
        val http = session.http
        val wait = scope.launch { delay(UNDO_MS) }
        // Sent only when the wait ends by itself: Undo and flush cancel it, and flush sends on its own.
        wait.invokeOnCompletion { stopped -> if (stopped == null) scope.launch { send(project, http) } }
        deleting = deleting + (project to Waiting(http, wait))
    }

    /** Brings back a project whose delete is still waiting; nothing was sent. */
    fun undo(project: Project) {
        deleting[project]?.job?.cancel()
        deleting = deleting - project
    }

    /** Sends every delete still waiting now; one whose wait is over is already on its way and is not sent twice. */
    fun flush() = deleting.filterValues { it.job.isActive }.forEach { (project, waiting) ->
        waiting.job.cancel()
        scope.launch { send(project, waiting.http) }
    }

    private suspend fun send(project: Project, http: Http) {
        feedback.report { Projects.delete(http, project.id) }.join()
        deleting = deleting - project
        if (http == session.http) feedback.report { load() }
    }
}

/** A delete waiting out its Undo time: the server it goes to and the job that sends it. */
class Waiting(val http: Http, val job: Job)
