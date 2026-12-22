package app.localchat.chat

import kotlin.math.roundToInt
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

/** From this share of the window on, in percent, the context counts as nearly full, as in LocalAI's web UI. */
private const val NEARLY_FULL = 80

/** How many requests the average speed looks back on, as in LocalAI's web UI. */
private const val AVERAGED = 10

/** A live speed is given only from this many pieces on, over at least [MIN_SPAN]: fewer say nothing. */
private const val MIN_PIECES = 4
private val MIN_SPAN = 1.seconds

/**
 * What one model request used, as LocalAI reports it once the request ends: the tokens it sent
 * ([used]) and wrote ([completion]), out of a window of [limit], how fast it wrote ([speed], in
 * tokens a second) and how long it took to read the prompt. 0 or "" is what the server doesn't know.
 */
data class Usage(
    val used: Int,
    val limit: Int = 0,
    val completion: Int = 0,
    val speed: Double = 0.0,
    val model: String = "",
    val promptMs: Double = 0.0,
)

/**
 * How full the open chat's context is, and what its last model request used. The server reports
 * requests as they end and keeps none of it, so everything but the [window] starts out unknown.
 * [used] is what the context holds now: a compacted or cleared one holds less than [last] sent.
 */
data class ContextStats(
    val window: Int = 0,
    val used: Int? = null,
    val last: Usage? = null,
    private val speeds: List<Double> = emptyList(),
) {
    /** How full the context is, 0 to 100; null while its use or its window is unknown. */
    val percent: Int? get() = used?.takeIf { window > 0 }?.let { (100f * it / window).roundToInt().coerceAtMost(100) }
    val left: Int? get() = used?.takeIf { window > 0 }?.let { (window - it).coerceAtLeast(0) }
    val nearlyFull: Boolean get() = (percent ?: 0) >= NEARLY_FULL

    /** How many requests [average] is of. */
    val averaged: Int get() = speeds.size

    /** The mean speed of the last requests; null with fewer than two. */
    val average: Double? get() = speeds.takeIf { it.size > 1 }?.average()

    /** These figures once the server reported another request. */
    operator fun plus(usage: Usage) = ContextStats(
        window = usage.limit.takeIf { it > 0 } ?: window,
        used = usage.used,
        last = usage,
        speeds = if (usage.speed > 0) (speeds + usage.speed).takeLast(AVERAGED) else speeds,
    )
}

/**
 * Times a reply as it streams, for what the server doesn't say: how long its first words took, and
 * how fast they come before the request ends. It is asked for its figures, rather than telling of
 * every piece, so a fast reply redraws nothing.
 */
class Pace(private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic) {
    /** How long the last timed turn took to write its first piece; null when that wasn't seen. */
    var firstToken: Duration? = null; private set

    /** When the turn began, until its first piece comes. */
    private var waitingSince: ComparableTimeMark? = null
    private var first = clock.markNow()
    private var last = first
    private var pieces = 0

    /** Pieces a second in the request that streams now, close to its tokens a second; null until there is enough to tell. */
    val speed: Double? get() = (last - first).takeIf { pieces >= MIN_PIECES && it >= MIN_SPAN }?.let { (pieces - 1) / it.toDouble(DurationUnit.SECONDS) }

    fun turnStarted() {
        waitingSince = clock.markNow()
        requestEnded()
    }

    fun piece() {
        last = clock.markNow()
        waitingSince?.let { firstToken = last - it }
        waitingSince = null
        if (pieces++ == 0) first = last
    }

    fun requestEnded() {
        pieces = 0
    }

    /** The stream dropped: what comes next comes late, so it times nothing that began before. */
    fun interrupted() {
        if (waitingSince != null) firstToken = null
        waitingSince = null
        requestEnded()
    }
}
