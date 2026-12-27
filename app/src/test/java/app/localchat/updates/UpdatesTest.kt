package app.localchat.updates

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdatesTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val updates = Updates(context)
    private val jobs = context.getSystemService(JobScheduler::class.java)

    private fun job(id: Int): JobInfo? = jobs.getPendingJob(id)

    private fun enabled() = context.packageManager.getComponentEnabledSetting(ComponentName(context, UpdateService::class.java)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    @Test fun nothingRunsUntilTheAppMayCheck() {
        updates.sync()
        assertEquals(Every.NEVER, updates.every)
        assertTrue(jobs.allPendingJobs.isEmpty())
        assertFalse(enabled())
    }

    @Test fun theChoiceSetsHowOftenAndChecksAtOnce() {
        updates.choose(Every.HOURS_6)
        assertTrue(enabled())
        assertEquals(6 * 3_600_000L, job(Updates.LOOK)!!.intervalMillis)
        assertTrue(job(Updates.LOOK_NOW) != null)
        updates.choose(Every.DAYS_5)
        assertEquals(120 * 3_600_000L, job(Updates.LOOK)!!.intervalMillis)
    }

    @Test fun neverEndsEverything() {
        updates.choose(Every.DAY)
        updates.status = Status(Step.READY, 1, release())
        updates.apk(release()).writeText("half")
        updates.download(mobile = false)
        updates.choose(Every.NEVER)
        assertTrue(jobs.allPendingJobs.isEmpty())
        assertFalse(enabled())
        assertFalse(updates.apk(release()).exists())
        assertEquals(Step.NEW, updates.status.step)
    }

    @Test fun aDownloadWaitsForWifiUnlessTold() {
        updates.choose(Every.DAY)
        updates.download(mobile = false)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job(Updates.DOWNLOAD)!!.networkType)
        updates.download(mobile = true)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job(Updates.DOWNLOAD)!!.networkType)
        updates.stop()
        assertNull(job(Updates.DOWNLOAD))
        assertEquals(Step.STOPPED, updates.status.step)
    }

    @Test fun theStatusIsKeptAsItWas() {
        val status = Status(Step.FAILED, 5, release(), "Why \"not\"?")
        updates.status = status
        assertEquals(status, Updates(context).status)
    }

    @Test fun afterTheUpdateItsFileGoes() {
        updates.choose(Every.DAY)
        val now = release(updates.installed.let { "${it / 10_000}.${it / 100 % 100}.${it % 100}" })
        updates.status = Status(Step.READY, 1, now)
        updates.apk(now).writeText("apk")
        assertEquals(now.version, updates.arrived())
        assertFalse(updates.apk(now).exists())
        assertNull(updates.arrived()) // told once
    }

    @Test fun onlyANewerVersionCounts() {
        val new = release("2.10.0")
        assertEquals(21_000, new.code)
        assertEquals(Step.CURRENT, UpdateService.next(Status(), new, installed = 21_000).step)
        assertEquals(Status(Step.WAITING, release = new), UpdateService.next(Status(), new, installed = 20_999))
        val ready = Status(Step.READY, 1, new)
        assertEquals(ready, UpdateService.next(ready, new, installed = 20_306))
        assertEquals(Step.WAITING, UpdateService.next(ready, release("2.11.0", sha = "b"), installed = 20_306).step)
        val refused = Status(Step.REFUSED, 1, new)
        assertEquals(refused, UpdateService.next(refused, new, installed = 20_306))
    }

    @Test fun aReleaseIsReadAsGitHubSaysIt() {
        val release = Release.github(github())
        assertEquals("2.4.0", release.version)
        assertEquals(listOf("Let agents start a talk (#77)", "Plain"), release.changes)
        assertThrows(JSONException::class.java) { Release.github(github().put("tag_name", "v2.4.0/../x")) }
        assertThrows(JSONException::class.java) { Release.github(github().put("assets", null)) }
    }

    @Test fun onlyGitHubIsReached() {
        listOf("https://github.com/a", "https://api.github.com/a", "https://release-assets.githubusercontent.com/a").forEach { assertTrue(it, GitHub.allowed(URL(it))) }
        listOf("http://github.com/a", "https://github.com.evil.org/a", "https://evilgithubusercontent.com/a", "https://github.com:8443/a", "https://github.com@evil.org/a", "https://evil.org/github.com").forEach { assertFalse(it, GitHub.allowed(URL(it))) }
        val asked = mutableListOf<URL>()
        assertThrows(Halt::class.java) { GitHub { url -> asked += url; Answer(url, 302, headers = mapOf("Location" to "https://evil.org/x")) }.latest() }
        assertEquals(listOf("api.github.com"), asked.map { it.host })
    }

    @Test fun aDownloadGoesOnWhereItWas() = runBlocking {
        val file = File(folder.root, "app.apk").apply { writeText("1234") }
        val asked = mutableListOf<Answer>()
        GitHub { url -> (if (url.host == "github.com") Answer(url, 302, headers = mapOf("Location" to "https://objects.githubusercontent.com/f")) else Answer(url, 206, "567890", mapOf("Content-Range" to "bytes 4-9/10"))).also(asked::add) }
            .download(release(size = 10), file)
        assertEquals("1234567890", file.readText())
        assertEquals("bytes=4-", asked.last().sent["Range"])
        assertEquals("LocalAI-Android", asked.last().sent["User-Agent"])
    }

    @Test fun aServerThatStartsOverIsFollowed() = runBlocking {
        val file = File(folder.root, "app.apk").apply { writeText("xxxx") }
        GitHub { Answer(it, 200, "1234567890 and more") }.download(release(size = 10), file)
        assertArrayEquals("1234567890".toByteArray(), file.readBytes())
    }

    @Test fun aDroppedDownloadKeepsWhatCame() {
        val file = File(folder.root, "app.apk")
        assertThrows(IOException::class.java) { runBlocking { GitHub { Answer(it, 200, "123") }.download(release(size = 10), file) } }
        assertEquals("123", file.readText())
        assertThrows(Halt::class.java) { runBlocking { GitHub { Answer(it, 416) }.download(release(size = 10), file) } }
        assertFalse(file.exists())
    }

    private fun release(version: String = "2.4.0", size: Long = 4, sha: String = "a") = Release(version, size, sha.repeat(64), "")

    private fun github() = JSONObject(
        """{"tag_name":"v2.4.0","body":"## What's Changed\r\n* Let agents start a talk (#77) by @abnormis in https://github.com/x/y/pull/77\r\n- Plain\r\n\r\n**Full Changelog**: https://x",
        "assets":[{"name":"other.txt"},{"name":"LocalAI-Chat-v2.4.0.apk","size":9,"digest":"sha256:${"a".repeat(64)}"}]}""",
    )

    /** What a server would say to a request for [url]; [sent] are the request's headers. */
    private class Answer(url: URL, private val code: Int, private val body: String = "", private val headers: Map<String, String> = emptyMap()) : HttpURLConnection(url) {
        val sent = mutableMapOf<String, String>()
        override fun setRequestProperty(key: String, value: String) { sent[key] = value }
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = headers[name]
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }
}
