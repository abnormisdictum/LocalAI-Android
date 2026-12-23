package app.localchat.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.localchat.AppViewModel
import app.localchat.core.tr
import app.localchat.server.Models
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.delay

/** How often the bubble reads the pace of a streaming reply: often enough to feel live, not so often that it flickers. */
private const val PACE_MS = 500L
private val MARGIN = 12.dp
private val POINTER = 8.dp

/** What the bubble leaves of the window's height for the bars above and below it; taller figures scroll. */
private val BARS = 160.dp

/**
 * The context ring's bubble, with the figures of the web UI's "Context and speed" box: how full the
 * context is and what the last model request used, and the button that compacts the conversation, which
 * the server does, so not for a chat that runs on this phone. A figure the server didn't give is left out.
 */
@Composable
fun ContextBubble(vm: AppViewModel, onClose: () -> Unit) = Bubble(onClose) {
    val conversation = vm.conversation
    val here = conversation.current?.let { vm.local.isOpen(it.id) } == true
    val stats = vm.stats
    Fullness(stats)
    if (stats.nearlyFull && !here) NearlyFull()
    stats.last?.let { last ->
        val speed by produceState<Double?>(null, conversation.pace) {
            while (true) {
                value = conversation.pace.speed
                delay(PACE_MS)
            }
        }
        val backend by produceState<String?>(null, last.model) {
            value = runCatching { Models.backend(vm.session.http, last.model) }.getOrDefault("")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LastRequest(last, stats, backend, conversation.pace.firstToken.takeUnless { here }, speed.takeIf { conversation.busy && !here })
    }
    if (!here) Button(
        onClick = { onClose(); conversation.compact() },
        enabled = !conversation.busy && !conversation.compacting,
        colors = if (stats.nearlyFull) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Outlined.Compress, null, Modifier.padding(end = 8.dp).size(18.dp))
        Text(tr("Compact conversation"))
    }
}

/** How much of the context window is used, as far as the server said. */
@Composable
private fun Fullness(stats: ContextStats) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val used = stats.used
    val percent = stats.percent
    if (used == null) {
        Text(tr("No figures yet"), style = MaterialTheme.typography.titleMedium)
        Quiet(tr("LocalAI sends these with each reply and does not keep them. They show here after the next reply."))
        if (stats.window > 0) Figure(tr("Context window"), tr("%,d tokens").format(stats.window))
        return@Column
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (percent != null) "$percent%" else "%,d".format(used), Modifier.alignByBaseline(), color = fullness(stats), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Quiet(if (percent != null) tr("of the context used") else tr("tokens in the context"), Modifier.alignByBaseline())
    }
    if (percent != null) {
        LinearProgressIndicator(progress = { percent / 100f }, Modifier.fillMaxWidth().height(8.dp), color = fullness(stats), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {})
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet(tr("%,d of %,d tokens").format(used, stats.window), Modifier.weight(1f))
            Quiet(tr("%,d left").format(stats.left))
        }
    }
}

@Composable
private fun NearlyFull() = Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = MaterialTheme.shapes.medium) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(20.dp))
        Text(tr("This chat is close to the limit. Compacting gives the model a summary of the older messages. You keep every message."), style = MaterialTheme.typography.bodyMedium)
    }
}

/** What the [last] request used. While a reply streams, its [live] speed stands in for the measured one, which comes when it ends. */
@Composable
private fun LastRequest(last: Usage, stats: ContextStats, backend: String?, firstToken: Duration?, live: Double?) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(tr("Last request"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    if (last.model.isNotEmpty()) Figure(tr("Model"), last.model)
    if (backend != "") Figure(tr("Backend"), backend ?: "…")
    Figure(tr("Tokens in"), "%,d".format(last.used))
    if (last.completion > 0) Figure(tr("Tokens out"), "%,d".format(last.completion))
    firstToken?.let { Figure(tr("Time to first token"), took(it)) }
    if (last.promptMs > 0) Figure(tr("Prompt processing"), took(last.promptMs.milliseconds))
    if (live != null) Figure(tr("Speed, estimated"), "≈" + rate(live)) else if (last.speed > 0) Figure(tr("Speed"), rate(last.speed))
    stats.average?.let { Figure(tr("Average of the last {} requests", stats.averaged), rate(it)) }
}

/** One figure: what it is, and its value at the end of the line; the two are read out together. */
@Composable
private fun Figure(label: String, value: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Quiet(label)
    Text(value, Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** Tokens a second: whole from 10 on, one decimal below. */
fun rate(speed: Double) = (if (speed >= 10) "${speed.roundToInt()}" else "%.1f".format(speed)) + " tok/s"

/** How long something short took: "0.8 s", "12 s", "1 min 5 s". */
fun took(time: Duration): String {
    val seconds = time.toDouble(DurationUnit.SECONDS)
    return when {
        seconds < 9.95 -> tr("%.1f s").format(seconds.coerceAtLeast(0.1))
        seconds < 59.5 -> tr("{} s", seconds.roundToInt())
        else -> seconds.roundToInt().let { tr("{} min {} s", it / 60, it % 60) }
    }
}

/** A card just below what it is called in, pointing at it; a tap anywhere else or Back closes it. */
@Composable
private fun Bubble(onClose: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val below = remember(density) { Below(density) }
    val pointer = with(density) { POINTER.toPx() }
    val corner = with(density) { CornerRadius(24.dp.toPx()) }
    val shape = remember(below.pointsAt, pointer, corner) {
        GenericShape { size, _ ->
            addRoundRect(RoundRect(0f, pointer, size.width, size.height, corner))
            moveTo(below.pointsAt - pointer, pointer)
            lineTo(below.pointsAt, 0f)
            lineTo(below.pointsAt + pointer, pointer)
            close()
        }
    }
    Popup(below, onClose, PopupProperties(focusable = true)) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
            Column(
                Modifier
                    .width(min(320.dp, with(density) { LocalWindowInfo.current.containerSize.width.toDp() } - MARGIN * 2))
                    .padding(top = POINTER)
                    .heightIn(max = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } - BARS)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.Start,
            ) { content() }
        }
    }
}

/** Places the bubble under its anchor, a [MARGIN] from the window's sides; [pointsAt] is the anchor's middle, across the bubble. */
private class Below(private val density: Density) : PopupPositionProvider {
    var pointsAt by mutableFloatStateOf(0f); private set

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val margin = with(density) { MARGIN.roundToPx() }
        val x = anchorBounds.center.x.minus(popupContentSize.width / 2).coerceAtMost(windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        pointsAt = (anchorBounds.center.x - x).toFloat()
        return IntOffset(x, anchorBounds.bottom)
    }
}
