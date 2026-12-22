package app.localchat.phone

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.localchat.R
import app.localchat.core.FakeServer
import app.localchat.core.Http
import app.localchat.settings.AppLock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What reaches the app from outside it, and what of it shows there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneTest {
    @get:Rule val server = FakeServer()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun onlyFilesOfOtherAppsAreTaken() {
        val offered = listOf("content://photos/1", "content://app.localchat.outbox/borrowed/x", "file:///data/data/app.localchat/shared_prefs/settings.xml").map(Uri::parse)
        val shared = Shared.of(Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(offered)), "app.localchat")
        assertEquals(offered.take(1), shared.files)
        assertTrue(Shared.of(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, offered[2]), "app.localchat").isEmpty)
    }

    @Test fun selectedTextAndPagesAreUnderstood() {
        assertEquals("habeas corpus", Shared.of(Intent(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT, "habeas corpus"), "x").words)
        assertEquals("https://example.org/a", Shared(words = " https://example.org/a\n").link)
        assertEquals(null, Shared(words = "Look: https://example.org/a").link)
        assertEquals("Translate this into German.\n\nHello", Wish.TRANSLATE.message("Hello", "German"))
        assertEquals("Hello", Wish.ATTACH.message("Hello", "German"))
    }

    @Test fun theWidgetShowsWhatWaitsAndHidesItBehindTheLock() {
        server.on("/api/notifications", """{"notifications":[{"id":1,"title":"Reply ready","body":"Two lease offers","read":false}]}""")
        assertEquals("Reply ready", ask().findViewById<TextView>(R.id.title1).text.toString())
        AppLock.of(app).turn(true)
        try {
            assertEquals("1 new", ask().findViewById<TextView>(R.id.title1).text.toString())
        } finally {
            AppLock.of(app).turn(false)
        }
    }

    @Test fun aServerThatIsAwayIsSaidToBe() {
        val shown = show { ServerWidget().draw(app, Http(server.config.copy(baseUrl = "http://127.0.0.1:1")), 1) }
        assertTrue(shown.findViewById<TextView>(R.id.text).text.contains("Can't be reached"))
        assertEquals(View.GONE, shown.findViewById<View>(R.id.bar).visibility)
    }

    private fun ask() = show { AskWidget().draw(app, server.http, 1) }

    private fun show(views: suspend () -> RemoteViews): View = runBlocking { views() }.apply(app, FrameLayout(app))
}
