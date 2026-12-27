package app.localchat.updates

import android.annotation.SuppressLint
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import app.localchat.core.tr
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Looks for a new version on GitHub and downloads it, in a process of its own (":updates") that
 * lives only while there is something to do. Android starts it when [Updates] has asked for it;
 * while the person's choice is Never it is disabled, and ends itself should it ever start.
 */
@SuppressLint("SpecifyJobSchedulerIdRange") // no library in this app schedules jobs
class UpdateService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val works = mutableMapOf<Int, Job>()
    private val updates by lazy { Updates(this) }

    override fun onCreate() {
        super.onCreate()
        if (updates.every == Every.NEVER) Process.killProcess(Process.myPid())
    }

    override fun onStartJob(params: JobParameters): Boolean {
        val before = works[params.jobId]
        works[params.jobId] = scope.launch {
            before?.cancelAndJoin() // one at a time writes the file
            jobFinished(params, if (params.jobId == Updates.DOWNLOAD) download() else check())
        }
        return true
    }

    /** Android ends the work: its network is gone, or its time is up. A download goes on later where it was. */
    override fun onStopJob(params: JobParameters): Boolean {
        works[params.jobId]?.cancel()
        if (params.jobId == Updates.DOWNLOAD && updates.status.step == Step.DOWNLOADING) updates.status = updates.status.copy(step = Step.WAITING)
        return params.jobId != Updates.LOOK_NOW
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
        Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
    }

    /** Asks GitHub for the latest release, and has a newer one downloaded. Never to be tried again at once. */
    private suspend fun check(): Boolean {
        val old = updates.status
        if (old.step == Step.DOWNLOADING && updates.downloads) return false
        if (!old.step.have) updates.status = old.copy(step = Step.CHECKING)
        val now = System.currentTimeMillis()
        val next = try {
            next(old, GitHub().latest(), updates.installed).copy(checked = now)
        } catch (problem: Exception) {
            // What is in hand stays good, whatever became of this check.
            if (old.step.have) old else Status(Step.FAILED, now, why = said(problem))
        }
        currentCoroutineContext().ensureActive()
        if (next.release == null || next.step == Step.WAITING) updates.tidy(next.release)
        updates.status = next
        if (next.step == Step.WAITING) updates.download(mobile = false)
        return false
    }

    /** Downloads the release in hand, checks it and says that it is ready. True when it has to be tried again. */
    private suspend fun download(): Boolean {
        val status = updates.status
        val release = status.release?.takeIf { status.step != Step.READY && status.step != Step.REFUSED } ?: return false
        val file = updates.apk(release)
        updates.status = status.copy(step = Step.DOWNLOADING)
        val step = try {
            // The file, Android's own copy while it installs, and the installed app.
            if (file.parentFile!!.usableSpace < 3 * release.size - file.length()) throw Halt(tr("There is not enough free space on this phone."))
            GitHub().download(release, file)
            if (sha256(file) != release.sha256) {
                file.delete()
                throw Halt(tr("The download was damaged."))
            }
            if (ours(file)) Step.READY else Step.REFUSED.also { file.delete() }
        } catch (_: IOException) {
            return true // the network went; the job waits for it and goes on
        } catch (problem: Halt) {
            updates.status = Status(Step.FAILED, status.checked, why = said(problem))
            return false
        }
        currentCoroutineContext().ensureActive()
        updates.status = status.copy(step = step)
        if (step == Step.READY) UpdateNotes(this).ready(release)
        return false
    }

    private fun said(problem: Exception) = when (problem) {
        is Halt -> problem.message.orEmpty()
        is IOException -> tr("GitHub can't be reached.")
        else -> tr("GitHub's answer makes no sense.")
    }

    /** Whether [file] is this app, signed with the same key. Android checks that again when it installs; this saves the person a dead end. Before Android 9 it is left to that. */
    private fun ours(file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return true
        val flag = PackageManager.GET_SIGNING_CERTIFICATES
        val new = packageManager.getPackageArchiveInfo(file.path, flag) ?: return false
        val signers = new.signingInfo?.apkContentsSigners ?: return true
        return new.packageName == packageName && signers.contentEquals(packageManager.getPackageInfo(packageName, flag).signingInfo?.apkContentsSigners)
    }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").also { digest ->
        file.inputStream().use { from -> ByteArray(64 * 1024).let { part -> generateSequence { from.read(part).takeIf { it >= 0 } }.forEach { digest.update(part, 0, it) } } }
    }.digest().joinToString("") { "%02x".format(it) }

    companion object {
        /** What the latest [release] means for an app of version code [installed] that stood at [old]. */
        fun next(old: Status, release: Release, installed: Long): Status = when {
            release.code <= installed -> Status(Step.CURRENT)
            old.release?.sha256 == release.sha256 && old.step in setOf(Step.READY, Step.REFUSED) -> old
            else -> Status(Step.WAITING, release = release)
        }
    }
}
