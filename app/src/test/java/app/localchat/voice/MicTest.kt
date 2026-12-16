package app.localchat.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class MicTest {
    @Test fun theMicStaysBusyUntilEveryoneUsingItIsDone() = runBlocking {
        val talkEnds = CompletableDeferred<Unit>()
        val speechEnds = CompletableDeferred<Unit>()
        val talk = launch { Mic.use { talkEnds.await() } }
        val speech = launch { Mic.use { speechEnds.await() } }
        yield() // both start listening
        assertEquals(true, Mic.busy.first())
        talkEnds.complete(Unit) // an old talk ending late must not free the microphone for the wake listener
        talk.join()
        assertEquals(true, Mic.busy.first())
        speechEnds.complete(Unit)
        speech.join()
        assertEquals(false, Mic.busy.first())
    }
}
