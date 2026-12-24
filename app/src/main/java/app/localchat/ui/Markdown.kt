package app.localchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

/** CommonMark with GitHub's tables and strikethrough, and LaTeX formulas. */
internal val markdown: Parser = Parser.builder().extensions(listOf(TablesExtension.create(), StrikethroughExtension.create(), Maths)).includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build()

/**
 * Draws Markdown with Material components. Links and images are shown as text only:
 * the app never opens or fetches anything a reply points to. While a reply is written only its last
 * [Piece] changes, so only that is drawn again.
 */
@Composable
fun Markdown(text: String, modifier: Modifier = Modifier) {
    val pieces = remember(text) { children(markdown.parse(text)).map { Piece(source(text, it), it) }.toList() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) { pieces.forEach { Whole(it) } }
}

/** A block at the top level of a text. Two with the same [source] look the same, whatever was parsed when. */
@Immutable
private class Piece(val source: String, val node: Node) {
    override fun equals(other: Any?) = other is Piece && other.source == source && other.node.javaClass == node.javaClass

    override fun hashCode() = source.hashCode()
}

/** The part of [text] that [node] was read from. */
private fun source(text: String, node: Node) = node.sourceSpans.takeIf { it.isNotEmpty() }?.let { spans -> text.substring(spans.first().inputIndex, spans.last().run { inputIndex + length }) }.orEmpty()

@Composable
private fun Whole(piece: Piece) = Block(piece.node)

/** The direct children of a node, in order. */
private fun children(node: Node) = generateSequence(node.firstChild) { it.next }

@Composable
private fun Blocks(parent: Node) = children(parent).forEach { Block(it) }

@Composable
private fun Block(node: Node) {
    val type = MaterialTheme.typography
    when (node) {
        is Heading -> Words(node, listOf(type.headlineSmall, type.titleLarge, type.titleMedium).getOrElse(node.level - 1) { type.titleSmall })
        is Paragraph -> Words(node, body())
        is BulletList, is OrderedList -> ListBlock(node)
        is FencedCodeBlock -> Maths.tex(node)?.let { Formula(it, body()) } ?: CodeBlock(node.literal, node.info)
        is MathBlock -> MathLines(node)
        is IndentedCodeBlock -> CodeBlock(node.literal, "")
        is BlockQuote -> Quote(node)
        is ThematicBreak -> HorizontalDivider()
        is TableBlock -> Table(node)
        is HtmlBlock -> Text(node.literal.trim(), style = body())
        else -> Blocks(node)
    }
}

/** A formula on lines of its own, then any words that follow its end; as written until it is complete. */
@Composable
private fun MathLines(node: MathBlock) {
    Maths.tex(node)?.let { Formula(it, body()) } ?: Text(node.written, style = body())
    if (node.firstChild != null) Words(node, body())
}

@Composable
private fun body() = MaterialTheme.typography.bodyLarge.let { it.copy(lineHeight = it.lineHeight * 1.15f) }

/** Bulleted or numbered items, each with its own blocks (nested lists included). */
@Composable
private fun ListBlock(list: Node) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val start = (list as? OrderedList)?.markerStartNumber ?: 1
    children(list).forEachIndexed { index, item ->
        Row {
            Text(if (list is OrderedList) "${start + index}." else "•", style = body(), modifier = Modifier.width(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Blocks(item) }
        }
    }
}

/** Code in a monospace box that scrolls sideways, with its language (when given) and a Copy button above. */
@Composable
private fun CodeBlock(code: String, language: String) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth(),
) {
    val copy = rememberCopy()
    Column(Modifier.padding(start = 12.dp, end = 4.dp, bottom = 12.dp)) {
        DisableSelection {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(language.trim(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { copy(code.trimEnd()) }) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                    Text(tr("Copy"), Modifier.padding(start = 6.dp))
                }
            }
        }
        Text(
            code.trimEnd(),
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = MaterialTheme.typography.bodyMedium.fontSize),
            softWrap = false,
            modifier = Modifier.padding(end = 8.dp).horizontalScroll(rememberScrollState()),
        )
    }
}

/** A quote, set off by a bar in the accent colour. */
@Composable
private fun Quote(quote: BlockQuote) = Row(Modifier.height(IntrinsicSize.Min)) {
    Surface(color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(3.dp).fillMaxHeight()) {}
    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Blocks(quote) }
}

/** A table that scrolls sideways; header cells are bold. */
@Composable
private fun Table(table: TableBlock) = Box(Modifier.horizontalScroll(rememberScrollState())) {
    val rows = children(table).flatMap(::children).map { children(it).toList() }.toList()
    val line = MaterialTheme.colorScheme.outlineVariant
    Grid(rows.first().size, Modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, line, MaterialTheme.shapes.medium), line = { HorizontalDivider(color = line) }) {
        rows.flatten().forEach { cell ->
            val head = (cell as? TableCell)?.isHeader == true
            Words(
                cell,
                MaterialTheme.typography.bodyMedium.let { if (head) it.copy(fontWeight = FontWeight.Bold) else it },
                (if (head) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier).padding(horizontal = 12.dp, vertical = 8.dp),
                CELL - 24.dp,
            )
        }
    }
}

/** The widest a table column gets. */
private val CELL = 240.dp

/** [cells], given row by row, in [columns] that are each as wide as their widest cell up to a limit, with a [line] between rows. */
@Composable
private fun Grid(columns: Int, modifier: Modifier, line: @Composable () -> Unit, cells: @Composable () -> Unit) = SubcomposeLayout(modifier) { _ ->
    val rows = subcompose("cells", cells).chunked(columns)
    val widths = List(columns) { at -> rows.maxOf { it[at].maxIntrinsicWidth(Constraints.Infinity) }.coerceAtMost(CELL.roundToPx()) }
    val heights = rows.map { row -> row.withIndex().maxOf { (at, cell) -> cell.maxIntrinsicHeight(widths[at]) } }
    val placed = rows.mapIndexed { index, row -> row.mapIndexed { at, cell -> cell.measure(Constraints.fixed(widths[at], heights[index])) } }
    val lines = subcompose("lines") { repeat(rows.size - 1) { line() } }.map { it.measure(Constraints.fixedWidth(widths.sum())) }
    layout(widths.sum(), heights.sum() + lines.sumOf { it.height }) {
        var y = 0
        placed.forEachIndexed { index, row ->
            val _ = row.foldIndexed(0) { at, x, cell -> cell.placeRelative(x, y); x + widths[at] }
            y += heights[index]
            lines.getOrNull(index)?.let { it.placeRelative(0, y); y += it.height }
        }
    }
}

/** A block's own words, with its formulas between them; none is wider than [limit]. */
@Composable
private fun Words(node: Node, style: TextStyle, modifier: Modifier = Modifier, limit: Dp = LocalConfiguration.current.screenWidthDp.dp.coerceAtMost(PAGE_WIDTH) - 100.dp) {
    val text = inline(node)
    val formulas = inlineFormulas(remember(node) { Maths.among(node) }, style, limit)
    // A line grows for a tall formula instead of letting it cover the lines around it.
    val roomy = if (formulas.isEmpty()) style else style.copy(lineHeightStyle = (style.lineHeightStyle ?: LineHeightStyle.Default).copy(mode = LineHeightStyle.Mode.PerLine))
    Text(text, modifier, style = roomy, inlineContent = formulas)
}

/** The inline content of a block (emphasis, code, links...) as styled text. */
@Composable
private fun inline(node: Node): AnnotatedString {
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = MaterialTheme.colorScheme.surfaceContainerHighest)
    val link = SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    return buildAnnotatedString { appendInline(node, code, link) }
}

private fun AnnotatedString.Builder.appendInline(node: Node, code: SpanStyle, link: SpanStyle): Unit = children(node).forEach { child ->
    when (child) {
        is org.commonmark.node.Text -> append(child.literal)
        is Code -> withStyle(code) { append(child.literal) }
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(child, code, link) }
        is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(child, code, link) }
        is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendInline(child, code, link) }
        is org.commonmark.node.Link -> withStyle(link) { appendInline(child, code, link) }
        is MathInline -> appendInlineContent(child.written, child.written)
        is SoftLineBreak -> append(" ")
        is HardLineBreak -> append("\n")
        is HtmlInline -> append(child.literal)
        else -> appendInline(child, code, link) // images show their alt text
    }
}

