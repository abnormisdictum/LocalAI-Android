package app.localchat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Where a row stands, which decides its corners and edges: rows that belong together share one card. */
private enum class Spot(val top: Boolean, val bottom: Boolean) {
    ALONE(true, true), FIRST(true, false), MIDDLE(false, false), LAST(false, true),

    /** In a [Group], which draws the edges itself. */
    INSIDE(false, false),

    /** On a [Plate], which is a card already. */
    FLAT(false, false),
}

private val LocalSpot = compositionLocalOf { Spot.ALONE }

private val EDGE = 1.dp

/** Makes a row a card of its own or its part of the card it shares, in [color] or the cards' usual one. Goes before what makes the row clickable. */
@Composable
fun Modifier.tile(color: Color = Color.Unspecified): Modifier {
    val spot = LocalSpot.current
    val card = if (color == Color.Unspecified) MaterialTheme.colorScheme.surfaceContainerLow else color
    if (spot == Spot.FLAT) return clip(MaterialTheme.shapes.medium).background(color)
    if (spot == Spot.INSIDE) return background(card)
    val round = MaterialTheme.shapes.large
    val shape = round.copy(
        topStart = if (spot.top) round.topStart else ZeroCornerSize, topEnd = if (spot.top) round.topEnd else ZeroCornerSize,
        bottomStart = if (spot.bottom) round.bottomStart else ZeroCornerSize, bottomEnd = if (spot.bottom) round.bottomEnd else ZeroCornerSize,
    )
    // The line between two rows is the lower one's top edge.
    return padding(top = if (spot.top) 4.dp else 0.dp, bottom = if (spot.bottom) 4.dp else 0.dp)
        .background(MaterialTheme.colorScheme.outlineVariant, shape)
        .padding(start = EDGE, top = EDGE, end = EDGE, bottom = if (spot.bottom) EDGE else 0.dp)
        .clip(shape)
        .background(card)
}

/** Rows on one card, with a line between them. There has to be at least one. */
@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalSpot provides Spot.INSIDE) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier.padding(vertical = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, shape).padding(EDGE).clip(shape),
        verticalArrangement = Arrangement.spacedBy(EDGE), content = content,
    )
}

/** A [row] for each of [items], on one card; nothing when there are none. */
@Composable
fun <T> Group(items: List<T>, row: @Composable (T) -> Unit) {
    if (items.isNotEmpty()) Group { items.forEach { row(it) } }
}

/** A [row] for each of [items] of a list, on one card. They glide to their new place when the list changes. */
fun <T> LazyListScope.group(items: List<T>, key: ((T) -> Any)? = null, row: @Composable (T) -> Unit) =
    itemsIndexed(items, key?.let { { _, item -> it(item) } }) { index, item ->
        val spot = when {
            items.size == 1 -> Spot.ALONE
            index == 0 -> Spot.FIRST
            index == items.lastIndex -> Spot.LAST
            else -> Spot.MIDDLE
        }
        Box(Modifier.animateItem()) { CompositionLocalProvider(LocalSpot provides spot) { row(item) } }
    }

/** The card everything else than rows stands on; rows on it lie flat. With [onClick] it can be tapped as a whole. */
@Composable
fun Plate(
    modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.large, color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) = CompositionLocalProvider(LocalSpot provides Spot.FLAT) {
    val colors = CardDefaults.cardColors(containerColor = color)
    val border = BorderStroke(EDGE, MaterialTheme.colorScheme.outlineVariant)
    if (onClick == null) Card(modifier, shape, colors, border = border, content = content) else Card(onClick, modifier, shape = shape, colors = colors, border = border, content = content)
}
