package app.localchat.ui

import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.Node
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which parts of a reply are read as formulas. */
class MathsTest {
    @Test fun formulasAmongWordsAreFoundInEveryNotation() {
        assertEquals(setOf("\$\\rightarrow\$"), among("| a | b |\n|---|---|\n| x | \$\\rightarrow\$ PE |"))
        assertEquals(setOf("\$x_1 * y_2 * z\$", "\$a\$"), among("So **\$x_1 * y_2 * z\$** and \\(a\\)."))
        assertEquals(setOf("\$\$x^2\$\$", "\$\$y\$\$"), among("Here \$\$x^2\$\$ and \\[y\\] too"))
        assertEquals(setOf("\$n\$"), among("the \$n\$th term, 设\$n\$为"))
        assertEquals(setOf("\$a \\\\ b\$"), among("\$a \\\\ b\$"))
    }

    @Test fun moneyCodeAndEscapesStayWords() {
        listOf(
            "It costs \$5 and \$10.", "From \$5-\$10 a month", "US\$5 or A\$6", "**\$5** to **\$10**", "a 5\$ to 10\$ range", "\$20/mo (or \$15)",
            "`\$x\$` in code", "```\n\$\$\nx\n\$\$\n```", "costs \\\$5 or 6\\\$", "a \$\$ and \$", "f\\(x", "\$ x \$",
        ).forEach { text -> assertEquals(text, emptySet<String>(), among(text)); assertEquals(text, emptyList<String?>(), blocks(text)) }
    }

    @Test fun formulasOnTheirOwnLinesKeepEveryLine() {
        assertEquals(listOf("x = 1\n- 4\n\n= y"), blocks("Given\n\$\$\nx = 1\n- 4\n\n= y\n\$\$\nso"))
        assertEquals(listOf("a_1 \\\\[4pt]\nb"), blocks("\\[a_1 \\\\[4pt]\nb\\]"))
        assertEquals(listOf("x"), blocks("1. First:\n   \$\$x\$\$\n2. Second"))
        assertEquals(listOf("\\begin{align*}\na &= b \\\\\nc &= d\n\\end{align*}"), blocks("\\begin{align*}\na &= b \\\\\nc &= d\n\\end{align*}"))
        assertEquals(listOf<String?>(null), blocks("\$\$\nx = "))
    }

    @Test fun wordsAroundAFormulaAreNeverLost() {
        val block = markdown.parse("\$\$x\$\$ where \$y\$ is *old*\n\nNext").firstChild as MathBlock
        assertEquals("x", block.tex)
        assertEquals(setOf("\$y\$"), Maths.among(block))
        assertEquals(emptyList<String?>(), blocks("so \$\$\nx\n\$\$\nand more")) // opened mid-line: its end doesn't open another
        assertEquals(setOf("\$\$x\$\$"), among("so \$\$\nx\n\$\$\nand more"))
    }

    @Test fun aVoiceReadsFormulasAsWords() {
        assertEquals("Area is pi r squared.", Maths.spoken("Area is \$\\pi r^2\$."))
        assertEquals("So\nfraction: 1 over 2\nwhere x sub 1 is old\n\nend \$5", Maths.spoken("So\n\$\$\\frac{1}{2}\$\$ where \$x_1\$ is old\n\nend \$5"))
        assertEquals("a\nx squared\n\nb", Maths.spoken("a\n```math\nx^2\n```\nb"))
    }

    private fun among(text: String) = Maths.among(markdown.parse(text))

    private fun blocks(text: String): List<String?> = buildList {
        markdown.parse(text).accept(object : AbstractVisitor() {
            override fun visit(node: CustomBlock) {
                if (node is MathBlock) add(node.tex)
                visitChildren(node)
            }
            override fun visit(node: CustomNode) = visitChildren(node as Node)
        })
    }
}
