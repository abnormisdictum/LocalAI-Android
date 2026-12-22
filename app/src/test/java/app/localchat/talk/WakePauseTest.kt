package app.localchat.talk

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Pause for an hour" ends on time, whatever happens to the service or the phone meanwhile. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WakePauseTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store = TalkStore.of(app)
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))

    @Test fun aPauseIsKeptAndAnAlarmEndsIt() {
        val service = start("pause")
        waitFor { alarms.peekNextScheduledAlarm() != null }
        val until = store.pausedUntil
        assertTrue(until - System.currentTimeMillis() in 3_500_000..3_600_000)
        assertEquals(until, alarms.peekNextScheduledAlarm()!!.triggerAtMs)
        assertEquals("Paused until ${WakeService.clock(until)}", title())
        service.destroy()

        // Android ended the service: started again, it still waits for the same moment.
        val again = start(null)
        waitFor { title() == "Paused until ${WakeService.clock(until)}" }
        assertEquals(until, store.pausedUntil)
        again.destroy()
    }

    @Test fun listenNowEndsThePause() {
        store.pausedUntil = System.currentTimeMillis() + 60_000
        start("listen").also { waitFor { title()?.startsWith("Listening for") == true } }.destroy()
        assertEquals(0, store.pausedUntil)
    }

    @Test fun aPauseNeverOutlivesItsHour() {
        store.pausedUntil = System.currentTimeMillis() + 10 * TalkStore.PAUSE_MS // the clock was set back
        assertEquals(0, store.pausedUntil)
        store.pausedUntil = System.currentTimeMillis() - 1
        assertEquals(0, store.pausedUntil)
    }

    @Test fun aLockedPhoneStaysSilentAtFirst() = assertFalse(store.load().onLockScreen)

    private fun start(action: String?) = Robolectric.buildService(WakeService::class.java, Intent(app, WakeService::class.java).setAction(action)).create().startCommand(0, 1)

    private fun title() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.lastOrNull()?.extras?.getString(Notification.EXTRA_TITLE)

    private fun waitFor(done: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!done()) { check(System.nanoTime() < end) { "Never happened; the notification says ${title()}" }; Thread.sleep(20) }
    }
}
