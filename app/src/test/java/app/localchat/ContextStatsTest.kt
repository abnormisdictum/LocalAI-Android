package app.localchat

import app.localchat.ui.rate
import app.localchat.ui.took
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** The figures behind the context ring, and the timing of a reply as it streams. */
class ContextStatsTest {
    @Test fun fullnessNeedsBothUseAndWindow() {
        assertNull(ContextStats(window = 1000).percent)
        assertNull((ContextStats() + Usage(500)).percent)
        val stats = ContextStats(window = 1000) + Usage(790)
        assertEquals(79, stats.percent)
        assertEquals(210, stats.left)
        assertFalse(stats.nearlyFull)
        assertTrue((stats + Usage(800)).nearlyFull)
        assertEquals(100, (stats + Usage(1200)).percent) // the window shrank under the chat
        assertEquals(0, (stats + Usage(1200)).left)
    }

    @Test fun theAverageIsOfTheLastTenTimedRequests() {
        val one = ContextStats() + Usage(1, speed = 1000.0)
        assertNull(one.average)
        val many = (1..10).fold(one) { stats, _ -> stats + Usage(1, speed = 20.0) } + Usage(1) // the last had no timing
        assertEquals(20.0, many.average!!, 0.001)
        assertEquals(10, many.averaged)
    }

    @Test fun aReplyIsTimedAsItStreams() {
        val clock = TestTimeSource()
        val pace = Pace(clock)
        pace.turnStarted()
        clock += 800.milliseconds
        pace.piece()
        assertEquals(800.milliseconds, pace.firstToken)
        assertNull(pace.speed)
        repeat(20) { clock += 100.milliseconds; pace.piece() }
        assertEquals(10.0, pace.speed!!, 0.001)
        pace.requestEnded() // a tool runs; the next request is timed on its own
        assertNull(pace.speed)
        clock += 30.seconds
        repeat(5) { clock += 500.milliseconds; pace.piece() }
        assertEquals(2.0, pace.speed!!, 0.001)
        assertEquals(800.milliseconds, pace.firstToken)
    }

    @Test fun aDroppedStreamTimesNothingThatBeganBefore() {
        val clock = TestTimeSource()
        val pace = Pace(clock)
        pace.turnStarted()
        clock += 1.seconds
        pace.piece()
        pace.interrupted() // between the pieces: the first one was seen
        assertEquals(1.seconds, pace.firstToken)
        pace.turnStarted()
        pace.interrupted() // while waiting for it: when it came is unknown
        clock += 60.seconds
        pace.piece()
        assertNull(pace.firstToken)
    }

    @Test fun figuresReadPlainly() {
        assertEquals(listOf("42 tok/s", "3.6 tok/s"), listOf(rate(41.6), rate(3.61)))
        assertEquals(listOf("0.1 s", "0.8 s", "12 s", "1 min 5 s"), listOf(20.milliseconds, 800.milliseconds, 12.seconds, 65.seconds).map(::took))
    }
}
