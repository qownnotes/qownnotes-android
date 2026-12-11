package org.qownnotes.mobile.markdown

import org.commonmark.node.Link
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathTest {
    @Test
    fun matchesDesktopDelimitersAndPreservesSourceRanges() {
        val inline = "\$x_i < \\frac{1}{2}\$"
        val display = "\$\$\n\\sum_{i=1}^n i\n\$\$"
        val singleLineDisplay = "\$\$a^2+b^2=c^2\$\$"
        val source = "---\ntitle: \$metadata\$\n---\n" +
            "Euler ($inline).\n\n$display\n\n$singleLineDisplay"
        val formulas = mathSyntax(source)
        assertEquals(listOf(inline, display, singleLineDisplay), formulas.map { it.source })
        assertEquals(listOf(false, true, true), formulas.map { it.display })
        assertEquals(
            listOf("x_i < \\frac{1}{2}", "\\sum_{i=1}^n i", "a^2+b^2=c^2"),
            formulas.map { it.latex }
        )
        assertTrue(formulas.all { source.substring(it.start, it.end) == it.source })
    }

    @Test
    fun skipsEscapesCurrencyCodeAndHtml() {
        val source = "Prices: \$5 and \$10. Escaped: \\\$literal\\\$.\n\n" +
            "Inline code: `\$inline\$` and ``line\n\$multiline\$``.\n\n" +
            "~~~markdown\n\$fenced\$\n\$\$\n\\sum x\n\$\$\n~~~\n\n" +
            "    \$indented\$\n\n<!-- \$comment\$ -->\n\n" +
            "Text <script>\$unsafe\$</script>.\n\n" +
            "\$\$\$not-a-delimiter\$\$\$\n\nReal \$x\$."
        assertEquals(listOf("\$x\$"), mathSyntax(source).map { it.source })
    }

    @Test
    fun protectsFormulaMarkupWithoutChangingLinksOrImageLabels() {
        val source = "[link](attachments/\$file\$.pdf) ![\$alt\$](image.png) " +
            "<https://example.org/\$path\$> and **\$x_1 + [y](url)\$**"
        val formulas = mutableListOf<String>()
        val links = mutableListOf<String>()
        parseMathMarkdown(source, Parser.builder().build()::parse).walk { node ->
            when (node) {
                is MathNode -> formulas += node.formula.source
                is Link -> links += node.destination
            }
        }
        assertEquals(listOf("\$x_1 + [y](url)\$"), formulas)
        assertEquals(listOf("attachments/\$file\$.pdf", "https://example.org/\$path\$"), links)
    }

    @Test
    fun preservesDollarDelimitedTextInWikiLinkDestinations() {
        val parser = Parser.builder().build()
        val source = "[[Price \$x\$]] and \$y\$"
        val document = parseMathMarkdown(source) { parser.parse(it.withInternalLinks()) }
        assertEquals("Price \$x\$ and \$y\$", document.plainText())
        val paragraph = document.firstChild
        val link = paragraph.firstChild as Link
        assertEquals("Price \$x\$", parseInternalLink(link.destination)?.noteName)
        assertEquals("\$y\$", (paragraph.lastChild as MathNode).formula.source)
    }

    @Test
    fun onlyAllowsBoundedPureMathIntoTheRenderer() {
        assertTrue(canTypesetMath("\\frac{1}{2} + \\sqrt{x} + \\alpha_i"))
        assertTrue(canTypesetMath("\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}"))
        listOf(
            "\\includegraphics{file}",
            "\\newcommand{\\x}{a}\\x",
            "\\begin{array}{c}x\\end{array}",
            "\\text{\\includegraphics{file}}",
            "x".repeat(1025),
            "{".repeat(17) + "x" + "}".repeat(17),
            "^1".repeat(97),
            "\\frac{x}{",
            "x\\",
            "x}y",
            "x% comment"
        ).forEach { assertFalse(it, canTypesetMath(it)) }
    }
}
