package app.localchat.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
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
import org.commonmark.parser.Parser

/** CommonMark with GitHub's tables and strikethrough. */
private val parser = Parser.builder().extensions(listOf(TablesExtension.create(), StrikethroughExtension.create())).build()

/**
 * Draws Markdown with Material components. Links and images are shown as text only:
 * the app never opens or fetches anything a reply points to.
 */
@Composable
fun Markdown(text: String, modifier: Modifier = Modifier) {
    val document = remember(text) { parser.parse(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) { Blocks(document) }
}

/** The direct children of a node, in order. */
private fun children(node: Node) = generateSequence(node.firstChild) { it.next }

@Composable
private fun Blocks(parent: Node) = children(parent).forEach { Block(it) }

@Composable
private fun Block(node: Node) {
    val type = MaterialTheme.typography
    when (node) {
        is Heading -> Text(inline(node), style = listOf(type.headlineSmall, type.titleLarge, type.titleMedium).getOrElse(node.level - 1) { type.titleSmall })
        is Paragraph -> Text(inline(node), style = body())
        is BulletList, is OrderedList -> ListBlock(node)
        is FencedCodeBlock -> CodeBlock(node.literal, node.info)
        is IndentedCodeBlock -> CodeBlock(node.literal, "")
        is BlockQuote -> Quote(node)
        is ThematicBreak -> HorizontalDivider()
        is TableBlock -> Table(node)
        is HtmlBlock -> Text(node.literal.trim(), style = body())
        else -> Blocks(node)
    }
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

/** Code in a monospace box that scrolls sideways, with its language above when given. */
@Composable
private fun CodeBlock(code: String, language: String) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth(),
) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (language.isNotBlank()) Text(language.trim(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            code.trimEnd(),
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = MaterialTheme.typography.bodyMedium.fontSize),
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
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
    Column(Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)) {
        children(table).flatMap(::children).forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row {
                children(row).forEach { cell ->
                    Text(
                        inline(cell),
                        fontWeight = if ((cell as? TableCell)?.isHeader == true) FontWeight.Bold else null,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.widthIn(min = 96.dp, max = 240.dp).padding(8.dp),
                    )
                }
            }
        }
    }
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
        is SoftLineBreak -> append(" ")
        is HardLineBreak -> append("\n")
        is HtmlInline -> append(child.literal)
        else -> appendInline(child, code, link) // images show their alt text
    }
}

