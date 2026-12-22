package app.localchat.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoingTest {
    @Test fun whatIsHeardShowsBeforeTheModelsWork() {
        assertEquals(Doing.Reading, Doing.of(Doing.Using("search"), Doing.Reading))
        assertEquals(Doing.Using("search"), Doing.of(Doing.Using("search"), Doing.Voicing))
        assertEquals(Doing.Voicing, Doing.of(null, Doing.Voicing))
        assertEquals(null, Doing.of(null, null))
    }

    @Test fun ticksOnlyWhileThePersonCanOnlyWait() {
        assertTrue(listOf(Doing.Thinking, Doing.Using("search"), Doing.StillWorking, Doing.Reconnecting, Doing.Voicing).all { it.waits })
        assertFalse(Doing.Listening.waits)
        assertFalse(Doing.Reading.waits)
    }

    @Test fun namesTheToolForPeople() {
        val using = Doing.Using("homeassistant__GetLiveContext")
        assertEquals("Using Homeassistant · Get live context", using.detail(raw = false))
        assertEquals("Using homeassistant__GetLiveContext", using.detail(raw = true))
    }
}
