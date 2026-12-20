package app.localchat.talk

import app.localchat.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun tellsOfEverySave() {
        val store = TalkStore(Prefs())
        var saves = 0
        val listener = store.onSaved { saves++ }
        store.update { it.copy(speed = 1.5f) }
        assertEquals(1, saves)
        assertEquals(1.5f, store.load().speed)
        assertNotNull(listener) // kept, as Android holds it weakly
    }
}
