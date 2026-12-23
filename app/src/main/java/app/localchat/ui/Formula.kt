package app.localchat.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.hrm.latex.renderer.measure.rememberLatexMeasurer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import kotlin.math.max
import kotlin.math.roundToInt

/** How much larger formulas are set than the words around them: the maths font is a small one. */
private const val SCALE = 1.15f

/** Environments that number their lines. Each formula is drawn by itself, so all of them would be number 1: they are drawn without. */
private val numbered = Regex("""\{(equation|align|alignat|gather|multline|eqnarray)\}""")

/** A formula on a line of its own, in the middle; one wider than the screen scrolls sideways. */
@Composable
fun Formula(tex: String, style: TextStyle) {
    val config = look(style.fontSize)
    val drawn = rememberLatexMeasurer(config).inlineContent(tex.replace(numbered, "{$1*}"), config, isSystemInDarkTheme()) ?: return Text(tex, style = style)
    Box(Modifier.fillMaxWidth().sideways().padding(vertical = 4.dp), contentAlignment = Alignment.Center) { drawn.children(tex) }
}

/**
 * [formulas] to put between words of [style], by their LaTeX: each stands on the line like a word.
 * One wider than [limit] scrolls sideways. One that can't be drawn is left out, so its LaTeX shows.
 */
@Composable
fun inlineFormulas(formulas: Collection<String>, style: TextStyle, limit: Dp): Map<String, InlineTextContent> {
    if (formulas.isEmpty()) return emptyMap()
    val density = LocalDensity.current
    val config = look(style.fontSize)
    val maths = rememberLatexMeasurer(config)
    val words = rememberTextMeasurer()
    // Text can only centre what is put in it, so each formula gets room above or below until its own line is where the words' line is.
    val rise = remember(words, style) { words.measure("x", style.copy(lineHeight = TextUnit.Unspecified)).run { firstBaseline - size.height / 2f } }
    val dark = isSystemInDarkTheme()
    return formulas.associateWithNotNull { tex ->
        val drawn = maths.inlineContent(tex, config, dark) ?: return@associateWithNotNull null
        val size = maths.measure(tex, config, dark) ?: return@associateWithNotNull null
        val half = max(size.contentBaselinePx - rise, size.contentHeightPx - size.contentBaselinePx + rise)
        with(density) {
            val wide = size.contentWidthPx > limit.toPx()
            // It is drawn with an edge around it, which words don't have.
            val at = IntOffset(((size.contentWidthPx - size.widthPx) / 2).roundToInt(), (half + rise - size.baselinePx).roundToInt())
            InlineTextContent(Placeholder(if (wide) limit.toSp() else size.contentWidthPx.toSp(), (half * 2).toSp(), PlaceholderVerticalAlign.TextCenter)) { source ->
                Box((if (wide) Modifier.sideways() else Modifier).wrapContentSize(Alignment.TopStart, unbounded = true).offset { at }) { drawn.children(source) }
            }
        }
    }
}

/** Scrolls sideways, fading out where there is more, so a formula cut by the edge doesn't pass for a whole one. */
@Composable
private fun Modifier.sideways(): Modifier {
    val scroll = rememberScrollState()
    return graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        if (scroll.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - 48.dp.toPx()), blendMode = BlendMode.DstIn)
    }.horizontalScroll(scroll)
}

private inline fun <K, V : Any> Collection<K>.associateWithNotNull(value: (K) -> V?): Map<K, V> = buildMap { this@associateWithNotNull.forEach { key -> value(key)?.let { put(key, it) } } }

@Composable
private fun look(size: TextUnit) =
    LatexConfig(fontSize = size * SCALE, theme = LatexTheme.light(LocalContentColor.current), accessibilityEnabled = true)
