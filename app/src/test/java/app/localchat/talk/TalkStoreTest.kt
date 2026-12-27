package app.localchat.talk

import app.localchat.chat.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkStoreTest {
    @Test
    fun copiesTheAppsConnectionOnlyTheFirstTime() {
        val store = TalkStore(Prefs())
        store.seed(TalkSettings(serverUrl = "https://app.example"))
        store.update { it.copy(serverUrl = "https://talk.example") }
        store.seed(TalkSettings(serverUrl = "https://app.example"))
        assertEquals("https://talk.example", store.load().serverUrl)
    }

    @Test
    fun remembersThreadsPerServerAndTarget() {
        val store = TalkStore(Prefs())
        store.saveLastThread("https://a", "model", "t1")
        store.saveLastThread("https://a", "agent:x", "t2")
        assertEquals("t1", store.lastThread("https://a", "model"))
        assertEquals("t2", store.lastThread("https://a", "agent:x"))
        assertNull(store.lastThread("https://b", "model"))
    }

    @Test
    fun remembersPerServerWhichAutomationsMayStartATalk() {
        val store = TalkStore(Prefs())
        store.saveCaller("https://a", "t1", may = true)
        store.saveCaller("https://a", "t2", may = true)
        store.saveCaller("https://a", "t2", may = true)
        store.saveCaller("https://a", "t1", may = false)
        assertEquals(listOf("t2"), store.callers("https://a"))
        assertEquals(emptyList<String>(), store.callers("https://b"))
    }

    @Test
    fun aChangeShowsAtOnceAndIsSaved() {
        val store = TalkStore(Prefs())
        val prefs = TalkPrefs(store)
        prefs.update { it.copy(speed = 1.5f) }
        assertEquals(1.5f, prefs.settings.speed)
        assertEquals(1.5f, store.load().speed)
    }

    @Test
    fun aChangeMadeElsewhereShowsAfterRefresh() {
        val store = TalkStore(Prefs())
        val prefs = TalkPrefs(store)
        store.update { it.copy(alwaysListen = true) }
        prefs.refresh()
        assertEquals(true, prefs.settings.alwaysListen)
    }
}
