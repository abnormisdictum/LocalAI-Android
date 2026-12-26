package app.localchat.talk

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.localchat.chat.Chat
import app.localchat.chat.Line
import app.localchat.core.FakeServer
import app.localchat.inbox.Alerts
import app.localchat.inbox.Mail
import app.localchat.inbox.News
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** An agent that starts a talk: which news does, what the phone shows for it, and that the app being open doesn't lose it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CallingTest {
    @get:Rule val server = FakeServer()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alerts = Alerts.of(context)

    private fun run(id: Long, chat: String = "c$id", failed: Boolean = false) = News(id, "Morning plan finished", "You have **two** meetings.", "/app/chats/$chat", "trigger", failed = failed)

    @Before fun forget() = alerts.clear()

    private fun shown(tag: String) = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification

    private fun buttons(notification: Notification) = notification.actions.map { it.title.toString() }

    @Test fun onlyRunsOfChosenAutomationsCallAndTheirChatsStayUnread() = runBlocking {
        server.on("/api/chats") { exchange ->
            assertEquals("/api/chats?origin=trigger&limit=50", exchange.requestURI.toString()) // reading the chat itself would mark the news read
            val body = """{"conversations":[{"id":"c1","origin":"trigger","origin_id":"t1"},{"id":"c2","origin":"trigger","origin_id":"t2"},{"id":"c3","origin":"trigger","origin_id":"t1"}]}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
        }
        val news = listOf(run(1), run(2), run(3, failed = true), run(4), News(5, "Model installed", link = "/app/models"))
        assertEquals(mapOf(1L to "t1"), server.http.calls(news, listOf("t1")).entries.associate { (item, chat) -> item.id to chat.originId })
    }

    @Test fun nothingIsAskedOfTheServerWhenNoAutomationMayCall() = runBlocking {
        assertTrue(server.http.calls(listOf(run(1)), emptyList()).isEmpty()) // the fake server would answer 404
    }

    @Test fun aCallRingsWithTalkAndNotNowAndIsToldOnce() {
        assertTrue(alerts.unheard(Mail(listOf(run(1)))).isEmpty()) // what is there at first is old news
        alerts.seen(Mail(listOf(run(1))))
        val mail = Mail(listOf(run(2), run(1)))
        assertEquals(listOf(2L), alerts.unheard(mail).map(News::id))
        assertTrue(alerts.unheard(mail).isEmpty())
        alerts.arrived(mail, mapOf(run(2) to Chat("c2", "", "")))
        val call = shown("news:2")!!
        assertEquals(listOf("Talk", "Not now"), buttons(call))
        assertEquals("Morning plan", call.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("You have two meetings.", call.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("Wants to talk", call.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(call.channelId).importance)
        assertTrue(call.actions[0].isAuthenticationRequired)
        val opened = shadowOf(call.actions[0].actionIntent).savedIntent
        assertEquals(TalkActivity::class.java.name, opened.component?.className)
        assertEquals(About("c2", "news:2"), About.of(opened.extras))
    }

    @Test fun aCallShowsAlsoWhileTheAppIsOpenAndHasSeenTheNews() {
        alerts.unheard(Mail())
        alerts.seen(Mail())
        assertTrue(alerts.unheard(Mail(listOf(run(1)))).isNotEmpty())
        alerts.back()
        alerts.seen(Mail(listOf(run(2), run(1))))
        val mail = Mail(listOf(run(2), run(1)))
        assertEquals(listOf(2L), alerts.unheard(mail).map(News::id))
        alerts.arrived(mail, mapOf(run(2) to Chat("c2", "", "")))
        assertEquals("news:2", manager.activeNotifications.single().tag) // other news waits in the app
        alerts.arrived(Mail(listOf(run(2).copy(read = true), run(1))))
        assertNull(shown("news:2"))
        alerts.left(emptySet())
    }

    @Test fun otherNewsStaysAsItWas() {
        alerts.seen(Mail())
        alerts.arrived(Mail(listOf(run(1))))
        assertEquals(listOf("Mark read"), buttons(shown("news:1")!!))
    }

    @Test fun aFinishedReplyOffersToTalk() {
        alerts.replied(Chat("c9", "Trip", "m"), listOf(Line("assistant", "Pack light.")))
        assertEquals(listOf("Talk", "Reply"), buttons(shown("chat:c9")!!))
    }

    @Test fun itRingsUnlessThePersonChoseSpeakingAtOnceAndItCan() {
        assertFalse(TalkSettings().speakAtOnce)
        TalkStore.of(context).update { it.copy(speakAtOnce = true) }
        assertFalse(maySpeakNow(context)) // it isn't the phone's assistant
    }

    @Test fun whatArrivesLongAfterItHappenedIsLate() {
        val now = Instant.parse("2026-12-26T08:30:00Z")
        assertTrue(isLate(run(1).copy(at = "2026-12-26T09:00:00+01:00"), now))
        assertFalse(isLate(run(1).copy(at = "2026-12-26T08:29:00Z"), now))
        assertFalse(isLate(run(1), now))
    }
}
