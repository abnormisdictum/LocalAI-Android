package app.localchat.updates

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import app.localchat.core.text
import app.localchat.core.tr
import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** How often the app looks for a new version of itself. */
enum class Every(val hours: Long) {
    NEVER(0), HOUR(1), HOURS_6(6), HOURS_12(12), DAY(24), DAYS_3(72), DAYS_5(120);

    val label get() = when (this) {
        NEVER -> tr("Never")
        HOUR -> tr("Every hour")
        DAY -> tr("Every day")
        else -> if (hours < 24) tr("Every {} hours", hours) else tr("Every {} days", hours / 24)
    }
}

/** How far an update is. Those with a release in hand [have] one that is newer than this app. */
enum class Step(val have: Boolean = false) {
    /** Nothing was looked up yet. */
    NEW,
    CHECKING,

    /** There is nothing newer. */
    CURRENT,

    /** The check or the download went wrong; the next check tries again. */
    FAILED,

    /** Its APK isn't by the makers of this app, so it is never fetched again. */
    REFUSED(have = true),

    /** To be downloaded once there is Wi-Fi. */
    WAITING(have = true),

    /** The person stopped the download. */
    STOPPED(have = true),
    DOWNLOADING(have = true),
    READY(have = true),
}

/** Where the update to [release] stands, when GitHub was last asked, and [why] it went wrong. */
data class Status(val step: Step = Step.NEW, val checked: Long = 0, val release: Release? = null, val why: String = "") {
    fun json(): JSONObject = JSONObject().put("step", step.name).put("checked", checked).put("release", release?.json()).put("why", why)

    companion object {
        fun read(json: String): Status = JSONObject(json).let {
            Status(Step.valueOf(it.text("step")), it.optLong("checked"), it.optJSONObject("release")?.let(Release::read), it.text("why"))
        }
    }
}

/**
 * The app's updates, as the rest of the app sees them: the person's choice, the files, and Android's
 * scheduler that wakes [UpdateService]. While the choice is Never that service is disabled in
 * Android itself, so nothing can start it, and its process is ended if there is one.
 */
class Updates(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val service = ComponentName(context, UpdateService::class.java)
    private val folder = File(context.filesDir, "updates")
    private val note = File(folder, "status.json")

    val every: Every get() = Every.entries.find { it.name == prefs.getString(EVERY, null) } ?: Every.NEVER

    /** The version code of this app as it is installed. */
    val installed: Long get() = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun choose(every: Every) {
        prefs.edit(commit = true) { putString(EVERY, every.name) } // on disk before the other process may read it
        jobs.cancel(LOOK)
        sync()
        if (every != Every.NEVER) check()
    }

    /** Makes everything as the choice says: at the app's start, after an update, and after a change. */
    fun sync() {
        if (every == Every.NEVER) return end()
        enable(true)
        if (jobs.getPendingJob(LOOK) == null) {
            jobs.schedule(job(LOOK, JobInfo.NETWORK_TYPE_ANY).setPeriodic(TimeUnit.HOURS.toMillis(every.hours)).setPersisted(true).build())
        }
    }

    /** Looks for a new version now. */
    fun check() {
        jobs.schedule(JobInfo.Builder(LOOK_NOW, service).setMinimumLatency(0).build())
    }

    /** Fetches the new version: on Wi-Fi, or on [mobile] data too. */
    fun download(mobile: Boolean) {
        jobs.schedule(job(DOWNLOAD, if (mobile) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build())
    }

    /** Whether a download is on its way, or waits for its network. */
    val downloads: Boolean get() = jobs.getPendingJob(DOWNLOAD) != null

    /** Stops the download; what is there is kept for later. */
    fun stop() {
        jobs.cancel(DOWNLOAD)
        kill() // so it can't write its status after this
        status = status.copy(step = Step.STOPPED)
    }

    /** Whoever changes it holds the lock of its own process; the app does so only while the other process is gone. */
    @get:Synchronized @set:Synchronized
    var status: Status
        get() = runCatching { Status.read(note.readText()) }.getOrDefault(Status())
        set(value) {
            folder.mkdirs()
            File(folder, "status.new").apply { writeText(value.json().toString()) }.renameTo(note) // at once, for who reads it meanwhile
        }

    /** Where the APK of [release] is, or is being put. */
    fun apk(release: Release) = File(folder, Release.file(release.version))

    /** Deletes every APK but that of [release]. */
    fun tidy(release: Release? = null) = folder.listFiles().orEmpty().filter { it.extension == "apk" && it.name != release?.let { one -> Release.file(one.version) } }.forEach(File::delete)

    /** The app was replaced by another version of itself: the version it now is, when that came from here. */
    fun arrived(): String? {
        val release = status.release?.takeIf { it.code <= installed }
        if (release != null) {
            jobs.cancel(DOWNLOAD)
            kill()
            tidy()
            UpdateNotes(context).cancel()
            status = Status(Step.CURRENT, status.checked)
        }
        sync()
        return release?.takeIf { it.code == installed }?.version
    }

    private fun end() {
        listOf(LOOK, LOOK_NOW, DOWNLOAD).forEach(jobs::cancel)
        enable(false)
        kill()
        folder.deleteRecursively()
        UpdateNotes(context).cancel()
    }

    private fun enable(on: Boolean) = context.packageManager.setComponentEnabledSetting(
        service, if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
    )

    /** Ends the process that talks to GitHub, if there is one. */
    private fun kill() = context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        .filter { it.processName == context.packageName + PROCESS }.forEach { Process.killProcess(it.pid) }

    private fun job(id: Int, network: Int) = JobInfo.Builder(id, service).setRequiredNetworkType(network)

    companion object {
        /** The end of the name of the process [UpdateService] runs in, as the manifest has it. */
        const val PROCESS = ":updates"

        const val LOOK = 1
        const val LOOK_NOW = 2
        const val DOWNLOAD = 3
        private const val EVERY = "every"
    }
}
