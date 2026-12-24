package app.localchat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private val MARGIN = 12.dp
private val POINTER = 8.dp

/** The widest a [Bubble]'s content can be in this window. */
val bubbleRoom @Composable get() = min(320.dp, with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - MARGIN * 2)

/**
 * A card just below what it is called in, or above it where there is no room, pointing at it: at its middle,
 * or [at] so far from its left side. A tap anywhere else or Back closes it.
 */
@Composable
fun Bubble(onClose: () -> Unit, at: Dp? = null, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val place = remember(density, at) { Beside(density, at) }
    val pointer = with(density) { POINTER.toPx() }
    val corner = with(density) { CornerRadius(24.dp.toPx()) }
    val shape = remember(place.pointsAt, place.above, pointer, corner) {
        GenericShape { size, _ ->
            addRoundRect(RoundRect(0f, pointer, size.width, size.height - pointer, corner))
            val (tip, base) = if (place.above) size.height to size.height - pointer else 0f to pointer
            moveTo(place.pointsAt - pointer, base)
            lineTo(place.pointsAt, tip)
            lineTo(place.pointsAt + pointer, base)
            close()
        }
    }
    Popup(place, onClose, PopupProperties(focusable = true)) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) { Box(Modifier.padding(vertical = POINTER)) { content() } }
    }
}

/** Places a bubble under its anchor, or [above] it, a [MARGIN] from the window's sides; [pointsAt] is how far along the bubble its pointer is. */
private class Beside(private val density: Density, private val at: Dp?) : PopupPositionProvider {
    var pointsAt by mutableFloatStateOf(0f); private set
    var above by mutableStateOf(false); private set

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val margin = with(density) { MARGIN.roundToPx() }
        val target = at?.let { anchorBounds.left + with(density) { it.roundToPx() } } ?: anchorBounds.center.x
        val x = target.minus(popupContentSize.width / 2).coerceAtMost(windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        pointsAt = (target - x).toFloat()
        above = anchorBounds.bottom + popupContentSize.height > windowSize.height - margin && anchorBounds.top >= popupContentSize.height
        return IntOffset(x, if (above) anchorBounds.top - popupContentSize.height else anchorBounds.bottom)
    }
}
