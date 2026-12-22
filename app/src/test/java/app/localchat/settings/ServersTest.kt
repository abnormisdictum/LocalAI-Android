package app.localchat.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.localchat.Session
import app.localchat.core.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServersTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val home = ServerConfig("http://home", "k1", "m", away = "https://away", name = "Home")
    private val workshop = ServerConfig("http://workshop", "k2", "")

    @Test fun switchingKeepsTheOtherServer() {
        val session = Session(Settings(context))
        session.connect(home, edited = false)
        assertTrue(session.others.isEmpty())
        session.connect(workshop, edited = false)
        assertEquals(home, session.others.single().config)
        session.connect(home, edited = false)
        val again = Session(Settings(context))
        assertEquals(home, again.config)
        assertEquals(workshop, again.others.single().config)
        again.connect(home.copy(name = "House", apiKey = "k3"), edited = true)
        assertEquals(1, again.others.size) // the old key isn't a server of its own
        again.forget(again.others.single())
        assertTrue(Session(Settings(context)).others.isEmpty())
    }

    @Test fun theLockComesBackAfterTheChosenTime() {
        val lock = AppLock.of(context)
        lock.turn(true)
        lock.askAfter(60_000)
        lock.shown(1_000_000)
        assertTrue(lock.locked)
        lock.open()
        lock.left(2_000_000)
        lock.shown(2_030_000)
        assertFalse(lock.locked)
        lock.left(2_100_000)
        lock.shown(2_200_000)
        assertTrue(lock.locked)
        lock.turn(false)
        assertFalse(lock.locked)
    }
}
