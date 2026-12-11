package org.qownnotes.mobile.markdown

import java.util.UUID
import org.commonmark.node.CustomNode
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.commonmark.parser.Parser

internal data class MarkdownFormula(val start: Int, val end: Int, val source: String) {
    val display = source.startsWith("$$")
    val latex = source.drop(if (display) 2 else 1).dropLast(if (display) 2 else 1).trim()
}

internal class MathNode(val formula: MarkdownFormula) : CustomNode()

private val mathSyntaxParser = Parser.builder().build()

internal fun mathSyntax(source: String): List<MarkdownFormula> {
    val body = source.withoutFrontmatter()
    val candidates = body.mathCandidates()
    if (candidates.isEmpty()) return emptyList()
    val offset = source.length - body.length
    return parseMath(body, candidates) {
        mathSyntaxParser.parse(it.withInternalLinks())
    }.second.map {
        it.copy(start = it.start + offset, end = it.end + offset)
    }
}

internal fun parseMathMarkdown(source: String, parse: (String) -> Node): Node {
    val candidates = source.mathCandidates()
    return if (candidates.isEmpty()) parse(source) else parseMath(source, candidates, parse).first
}

/**
 * Hide the TeX from Markdown's inline parser (backslashes, underscores, links, etc.). Accept only
 * markers that become ordinary text, never code, HTML, image labels or link destinations. Parse
 * again without rejected markers so those constructs retain their exact original Markdown.
 */
private fun parseMath(
    source: String,
    candidates: List<MarkdownFormula>,
    parse: (String) -> Node
): Pair<Node, List<MarkdownFormula>> {
    val prefix = "QONMATH${UUID.randomUUID().toString().replace("-", "")}X"
    val marker = Regex("""\x24{1,2}$prefix(\d+)Z\x24{1,2}""")
    var active = candidates.indices.toList()
    repeat(2) {
        val tagged = buildString {
            var offset = 0
            for (index in active) {
                val formula = candidates[index]
                val delimiter = if (formula.display) "$$" else "$"
                append(source, offset, formula.start)
                append(delimiter).append(prefix).append(index).append('Z').append(delimiter)
                offset = formula.end
            }
            append(source, offset, source.length)
        }
        val document = parse(tagged)
        sanitizeMarkdownHtml(document)
        val visible = mutableSetOf<Int>()
        val excluded = mutableSetOf<Int>()
        val texts = mutableListOf<Text>()
        fun exclude(value: String?) {
            marker.findAll(value.orEmpty()).forEach { excluded += it.groupValues[1].toInt() }
        }
        document.walk { node ->
            when (node) {
                is Text -> if (prefix in node.literal && !node.isImageLabel()) {
                    texts += node
                    marker.findAll(node.literal).forEach { visible += it.groupValues[1].toInt() }
                }
                is Link -> {
                    exclude(node.destination)
                    exclude(decodeWikiMarkup(node.destination))
                    exclude(node.title)
                }
                is Image -> {
                    exclude(node.destination)
                    exclude(node.title)
                }
            }
        }
        val accepted = active.filter { it in visible && it !in excluded }
        if (accepted == active) {
            for (text in texts) {
                var offset = 0
                for (match in marker.findAll(text.literal)) {
                    if (offset < match.range.first) {
                        text.insertBefore(Text(text.literal.substring(offset, match.range.first)))
                    }
                    text.insertBefore(MathNode(candidates[match.groupValues[1].toInt()]))
                    offset = match.range.last + 1
                }
                val trailing = text.literal.substring(offset)
                if (trailing.isNotEmpty()) text.insertBefore(Text(trailing))
                text.unlink()
            }
            return document to accepted.map(candidates::get)
        }
        if (accepted.isEmpty()) return parse(source) to emptyList()
        active = accepted
    }
    return parse(source) to emptyList()
}

private fun Node.isImageLabel(): Boolean = generateSequence(parent) {
    it.parent
}.any { it is Image }

private const val MAX_FORMULA_LENGTH = 2048
private val displayFence = Regex(""" {0,3}\x24{2}[ \t\r]*""")
private val punctuation = Regex("[\\p{P}\\p{S}]")

private fun String.mathCandidates(): List<MarkdownFormula> {
    if ('$' !in this) return emptyList()
    val result = mutableListOf<MarkdownFormula>()
    var lineStart = 0
    while (lineStart < length) {
        val lineEnd = indexOf('\n', lineStart).let { if (it < 0) length else it }
        if (displayFence.matches(substring(lineStart, lineEnd))) {
            val end = displayEnd(lineEnd + 1, lineStart)
            if (end != null) {
                val start = indexOf('$', lineStart)
                if (substring(start + 2, end - 2).isNotBlank()) {
                    result += MarkdownFormula(start, end, substring(start, end))
                }
                lineStart = indexOf('\n', end).let { if (it < 0) length else it + 1 }
                continue
            }
        }
        var cursor = lineStart
        var opener = -1
        var openerSize = 0
        while (cursor < lineEnd) {
            val start = indexOf('$', cursor)
            if (start < 0 || start >= lineEnd) break
            var end = start + 1
            while (end < lineEnd && this[end] == '$') end++
            val runStart = if (isEscaped(start)) start + 1 else start
            cursor = end
            val size = end - runStart
            if (size !in 1..2) continue
            if (size == openerSize && end - opener <= MAX_FORMULA_LENGTH &&
                isMathBoundary(end, lineEnd)
            ) {
                val content = substring(opener + size, runStart)
                if (content.isNotBlank() && '`' !in content) {
                    result += MarkdownFormula(opener, end, substring(opener, end))
                    opener = -1
                    openerSize = 0
                    continue
                }
            }
            if (isMathBoundary(runStart - 1, lineStart - 1)) {
                opener = runStart
                openerSize = size
            }
        }
        lineStart = lineEnd + 1
    }
    return result
}

private fun String.isMathBoundary(index: Int, lineBoundary: Int): Boolean =
    index == lineBoundary || this[index].isWhitespace() ||
        punctuation.matches(this[index].toString())

private fun String.displayEnd(firstBodyLine: Int, opener: Int): Int? {
    var start = firstBodyLine
    while (start < length && start - opener <= MAX_FORMULA_LENGTH) {
        val end = indexOf('\n', start).let { if (it < 0) length else it }
        if (end - opener > MAX_FORMULA_LENGTH) return null
        val line = substring(start, end)
        if (line.isBlank()) return null
        if (displayFence.matches(line)) return start + line.indexOf('$') + 2
        start = end + 1
    }
    return null
}
