package app.localchat.ui

import com.hrm.latex.parser.LatexParser
import com.hrm.latex.parser.visitor.AccessibilityVisitor
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.parser.InlineParser
import org.commonmark.parser.Parser
import org.commonmark.parser.SourceLine
import org.commonmark.parser.SourceLines
import org.commonmark.parser.beta.InlineContentParser
import org.commonmark.parser.beta.InlineContentParserFactory
import org.commonmark.parser.beta.InlineParserState
import org.commonmark.parser.beta.ParsedInline
import org.commonmark.parser.beta.Scanner
import org.commonmark.parser.block.AbstractBlockParser
import org.commonmark.parser.block.AbstractBlockParserFactory
import org.commonmark.parser.block.BlockContinue
import org.commonmark.parser.block.BlockStart
import org.commonmark.parser.block.MatchedBlockParser
import org.commonmark.parser.block.ParserState

/** A formula among words: `$x$`, `\(x\)`, or `$$x$$` and `\[x\]` mid-sentence, which are drawn large. */
class MathInline(val tex: String, large: Boolean) : CustomNode() {
    /** The formula between the marks that say how large it is. */
    val written = if (large) "$$$tex$$" else "$$tex$"
}

/** A formula on lines of its own. [tex] is null while its end isn't written yet; [written] is all of it as written. Words after its end are its children. */
class MathBlock : CustomBlock() {
    var tex: String? = null
    var written = ""
}

/** LaTeX formulas in Markdown, as models write them. Read before anything else, so `_`, `*` and `\\` in a formula keep their meaning. */
object Maths : Parser.ParserExtension {
    override fun extend(builder: Parser.Builder) {
        builder.customBlockParserFactory(MathBlockParser.Factory).customInlineContentParserFactory(MathInlineParser)
    }

    /** The LaTeX of a node that is a whole formula (GitHub's ```math blocks too), or null. */
    fun tex(node: Node): String? = when (node) {
        is MathInline -> node.tex
        is MathBlock -> node.tex
        is FencedCodeBlock -> node.literal.takeIf { node.info == "math" && node.closingFenceLength != null }
        else -> null
    }

    /** The formulas among the words of [node], as [MathInline.written], each once. */
    fun among(node: Node): Set<String> = buildSet {
        node.accept(object : AbstractVisitor() {
            override fun visit(node: CustomNode) {
                if (node is MathInline) add(node.written) else visitChildren(node)
            }
        })
    }

    /** [text] with each formula in words, for a voice to read. */
    fun spoken(text: String): String {
        val said = mutableListOf<Pair<IntRange, String>>()
        markdown.parse(text).accept(object : AbstractVisitor() {
            override fun visit(node: CustomNode) = say(node)
            override fun visit(node: CustomBlock) = if (tex(node) == null) visitChildren(node) else say(node)
            override fun visit(node: FencedCodeBlock) = say(node)

            private fun say(node: Node) {
                val words = words(tex(node) ?: return visitChildren(node))
                // The words after a block's formula are on its last line.
                val end = node.firstChild?.sourceSpans?.firstOrNull()?.inputIndex ?: node.sourceSpans.last().run { inputIndex + length }
                said += node.sourceSpans.first().inputIndex until end to if (node is MathInline) words else "$words\n"
                visitChildren(node)
            }
        })
        return said.sortedByDescending { it.first.first }.fold(text) { all, (range, words) -> all.replaceRange(range, words) }
    }

    private fun words(tex: String) = AccessibilityVisitor.describe(LatexParser().parse(tex))
}

/** Reads a formula that starts a line, up to its end mark, over as many lines as it takes. */
private class MathBlockParser(private val open: String) : AbstractBlockParser() {
    private val node = MathBlock()
    private val lines = mutableListOf<String>()
    private var after: SourceLine? = null

    /** An environment is part of its formula; the other marks only surround theirs. */
    private val environment = open.startsWith("\\begin")
    private val close = Regex("""(?<!\\)(?:\\\\)*(${Regex.escape(if (environment) open.replace("begin", "end") else if (open == "$$") open else "\\]")})""")

    override fun getBlock() = node

    override fun tryContinue(state: ParserState): BlockContinue? = if (node.tex == null) BlockContinue.atIndex(state.index) else BlockContinue.none()

    override fun addLine(line: SourceLine) {
        val from = if (lines.isEmpty()) open.length else 0
        val text = line.content.toString()
        lines += text
        val end = close.find(text, from)?.groups?.get(1)?.range ?: return
        val whole = (lines.dropLast(1) + text.take(end.first)).joinToString("\n")
        node.tex = if (environment) whole + text.substring(end) else whole.drop(open.length).trim()
        after = line.substring(text.length - text.substring(end.last + 1).trimStart().length, text.length).takeIf { it.content.isNotEmpty() }
    }

    override fun closeBlock() {
        node.written = lines.joinToString("\n")
    }

    override fun parseInlines(parser: InlineParser) {
        after?.let { parser.parse(SourceLines.of(it), node) }
    }

    object Factory : AbstractBlockParserFactory() {
        private val start = Regex("""\$\$(?!\$)|\\\[|\\begin\{(equation|align|alignat|gather|multline|eqnarray|displaymath|cases|array|[pbvBV]?matrix)\*?\}""")

        override fun tryStart(state: ParserState, matched: MatchedBlockParser): BlockStart? {
            if (state.indent >= 4) return BlockStart.none() // indented code
            val open = start.matchAt(state.line.content, state.nextNonSpaceIndex)?.value ?: return BlockStart.none()
            // In a paragraph that has a formula open, the mark ends that one instead.
            if (open == "$$" && matched.paragraphLines.content.split(open).size % 2 == 0) return BlockStart.none()
            return BlockStart.of(MathBlockParser(open)).atIndex(state.nextNonSpaceIndex)
        }
    }
}

/** Reads a formula among words. A `$` that could be money stays one: "$5 and $10", "US$5". */
private object MathInlineParser : InlineContentParserFactory, InlineContentParser {
    override fun getTriggerCharacters() = setOf('$', '\\')

    override fun create() = this

    override fun tryParse(state: InlineParserState): ParsedInline? {
        val scanner = state.scanner()
        val before = scanner.peekPreviousCodePoint()
        val tex = when {
            scanner.next("$$") -> until(scanner, "$$")
            scanner.next("\\[") -> until(scanner, "\\]")
            scanner.next("\\(") -> return found(scanner, until(scanner, "\\)"), large = false)
            scanner.next('$') -> return found(scanner, until(scanner, "$")?.takeUnless { isMoney(before, it, scanner.peek()) }, large = false)
            else -> null
        }
        return found(scanner, tex, large = true)
    }

    private fun found(scanner: Scanner, tex: String?, large: Boolean) =
        if (tex.isNullOrBlank()) ParsedInline.none() else ParsedInline.of(MathInline(tex.trim(), large), scanner.position())

    private fun isMoney(before: Int, inside: String, after: Char) =
        before.toChar().let { it == '$' || it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' } ||
            inside.isEmpty() || inside.first().isWhitespace() || inside.last().isWhitespace() || after in '0'..'9'

    /** What is written before [close], stepping over escaped characters; null when it never comes. */
    private fun until(scanner: Scanner, close: String): String? {
        val start = scanner.position()
        while (scanner.hasNext()) {
            val at = scanner.position()
            if (scanner.next(close)) return scanner.getSource(start, at).content
            if (scanner.peek() == '\\') scanner.next()
            scanner.next()
        }
        return null
    }
}
