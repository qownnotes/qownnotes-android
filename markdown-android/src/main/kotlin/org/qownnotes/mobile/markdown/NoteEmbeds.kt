package org.qownnotes.mobile.markdown

import java.io.File
import java.net.URI
import java.util.UUID
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.qownnotes.mobile.core.InternalNoteLink
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteListEntry
import org.qownnotes.mobile.core.ResolvedNoteLink
import org.qownnotes.mobile.core.SyncState
import org.qownnotes.mobile.core.isSafeExternalUrl
import org.qownnotes.mobile.core.parseNoteEmbed
import org.qownnotes.mobile.core.parseRelativeAttachmentLink
import org.qownnotes.mobile.core.redactEncryptedMarkdown
import org.qownnotes.mobile.core.resolveInternalNoteLink

data class NoteEmbedSource(val note: Note, val localImages: Map<String, File> = emptyMap())

/** A preview-only tree. Never used as an editor or mutation source. */
class PreparedNoteEmbeds internal constructor(
    internal val hostContent: String,
    internal val document: Node,
    internal val quotes: Set<BlockQuote>,
    internal val links: Map<String, EmbedLink>,
    internal val images: Map<String, EmbedImage>
)

internal sealed interface EmbedLink {
    data class Internal(val target: ResolvedNoteLink?) : EmbedLink
    data class Attachment(val localId: String, val path: String) : EmbedLink
}

internal data class EmbedImage(val destination: String, val source: NoteEmbedSource)

internal class NoteEmbedBuilder(
    private val parse: (String) -> Node,
    private val notes: List<NoteListEntry>,
    private val load: suspend (String) -> NoteEmbedSource?,
    private val message: (Int, String) -> String
) {
    private val sources = mutableMapOf<String, NoteEmbedSource?>()
    private val quotes = mutableSetOf<BlockQuote>()
    private val links = mutableMapOf<String, EmbedLink>()
    private val images = mutableMapOf<String, EmbedImage>()
    private val prefix = "$EMBED_SCHEME${UUID.randomUUID()}:"
    private var remainingEmbeds = 128
    private var remainingCharacters = 4 * 1024 * 1024

    suspend fun build(host: Note): PreparedNoteEmbeds? {
        if (!host.content.contains("![[") || host.content.isEncrypted()) return null
        val document = parseMathMarkdown(host.content.withoutFrontmatter()) {
            parseEmbedDocument(it, parse)
        }
        if (document.children().none { it is EmbedDirective }) return null
        expand(document, host, setOf(host.localId))
        return PreparedNoteEmbeds(host.content, document, quotes, links, images)
    }

    private suspend fun expand(document: Node, source: Note, active: Set<String>) {
        for (directive in document.children().filterIsInstance<EmbedDirective>()) {
            val quote = embed(source, directive, active)
            quotes += quote
            directive.insertBefore(quote)
            directive.unlink()
        }
    }

    private suspend fun embed(
        source: Note,
        directive: EmbedDirective,
        active: Set<String>
    ): BlockQuote {
        val quote = BlockQuote()
        val label = directive.markup
        fun unavailable(resource: Int) = quote.apply {
            appendChild(Paragraph().apply { appendChild(Text(message(resource, label))) })
        }

        if (--remainingEmbeds < 0 || active.size >= 8 || remainingCharacters <= 0) {
            return unavailable(R.string.note_embed_limit)
        }
        val target = resolveInternalNoteLink(source, notes, directive.link)
            ?: return unavailable(R.string.note_embed_missing)
        if (target.localId in active) return unavailable(R.string.note_embed_circular)
        if (target.localId !in sources) sources[target.localId] = load(target.localId)
        val embedded = sources[target.localId]?.takeIf {
            it.note.accountId == source.accountId && it.note.syncState != SyncState.PENDING_DELETION
        } ?: return unavailable(R.string.note_embed_missing)
        val markdown = embedded.note.content
        if (markdown.length > remainingCharacters) return unavailable(R.string.note_embed_limit)
        remainingCharacters -= markdown.length
        if (markdown.isEncrypted()) return unavailable(R.string.note_embed_encrypted)
        val parsed = parseMathMarkdown(markdown.withoutFrontmatter()) {
            parseEmbedDocument(it, parse)
        }
        val blocks = parsed.children()
        val section = if (target.heading != null) {
            val slug = target.heading.orEmpty().headingSlug()
            val start = blocks.indexOfFirst {
                it is Heading && it.plainText().headingSlug() == slug
            }
            if (start < 0) return unavailable(R.string.note_embed_missing_heading)
            val level = (blocks[start] as Heading).level
            listOf(blocks[start]) + blocks.drop(start + 1).takeWhile {
                it !is Heading || it.level > level
            }
        } else {
            blocks
        }
        val selection = Document()
        section.forEach(selection::appendChild)
        scopeDestinations(selection, embedded)
        expand(selection, embedded.note, active + target.localId)
        quote.appendChild(
            Paragraph().apply {
                appendChild(
                    Link(register(EmbedLink.Internal(target)), null).apply {
                        val name = target.heading?.let { "${embedded.note.title} › $it" }
                            ?: embedded.note.title
                        appendChild(Text(message(R.string.note_embed_open_source, name)))
                    }
                )
            }
        )
        selection.children().forEach(quote::appendChild)
        return quote
    }

    private fun register(link: EmbedLink): String = "$prefix${links.size}".also { links[it] = link }

    private fun scopeDestinations(document: Node, source: NoteEmbedSource) {
        document.walk { node ->
            when (node) {
                is Link -> {
                    val destination = node.destination
                    val internal = parseInternalLink(destination, source.note.category)
                    val heading = if (destination.startsWith('#')) {
                        runCatching { URI(destination).fragment }.getOrNull()
                            ?.takeIf(String::isNotBlank)
                    } else {
                        null
                    }
                    val path = parseRelativeAttachmentLink(destination, source.note.category)
                    node.destination = when {
                        internal != null -> register(
                            EmbedLink.Internal(
                                resolveInternalNoteLink(source.note, notes, internal)
                            )
                        )
                        heading != null -> register(
                            EmbedLink.Internal(ResolvedNoteLink(source.note.localId, heading))
                        )
                        path != null -> register(EmbedLink.Attachment(source.note.localId, path))
                        isSafeExternalUrl(destination) -> destination
                        else -> ""
                    }
                }
                is Image -> {
                    if (canonicalSafeImageDestination(node.destination) == null) {
                        val path =
                            parseRelativeAttachmentLink(node.destination, source.note.category)
                        node.destination = if (path == null) {
                            BLOCKED_IMAGE_DESTINATION
                        } else {
                            "$prefix${images.size}".also {
                                images[it] = EmbedImage(node.destination, source)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Only headings that can delimit a section, including Setext and styled headings. */
fun noteEmbedHeadings(markdown: String): List<String> {
    if (markdown.isEncrypted()) return emptyList()
    return parseEmbedDocument(
        markdown,
        embedSyntaxParser::parse
    ).children().filterIsInstance<Heading>()
        .map { it.plainText().trim() }.filter(String::isNotEmpty).distinctBy { it.headingSlug() }
}

internal data class EmbedSyntax(val range: IntRange, val link: InternalNoteLink)

internal fun noteEmbedSyntax(markdown: String): List<EmbedSyntax> {
    if (!markdown.contains("![[") || markdown.isEncrypted()) return emptyList()
    return parseEmbedDocument(markdown, embedSyntaxParser::parse).children()
        .filterIsInstance<EmbedDirective>().map { EmbedSyntax(it.range, it.link) }
}

private val embedSyntaxParser = Parser.builder().build()

private class EmbedDirective(val markup: String, val link: InternalNoteLink, val range: IntRange) :
    org.commonmark.node.CustomBlock()

/**
 * Protect candidates from inline Markdown, then let CommonMark decide whether each one was
 * really a top-level paragraph line. Code (including multiline inline code), HTML, lists,
 * escaped examples, and inline uses must not turn into embeds.
 */
private fun parseEmbedDocument(markdown: String, parse: (String) -> Node): Node {
    val body = markdown.withoutFrontmatter()
    if (!body.contains("![[")) return parse(body.withInternalLinks()).also(::sanitizeMarkdownHtml)
    val prefix = "QONEMBED${UUID.randomUUID().toString().replace("-", "")}X"
    val directives = mutableListOf<EmbedDirective>()
    var offset = markdown.length - body.length
    val tagged = body.splitToSequence('\n').joinToString("\n") { line ->
        val link = parseNoteEmbed(line)
        val result = if (link == null) {
            line
        } else {
            val markup = line.trim()
            val start = offset + line.indexOf('!')
            val marker = "$prefix${directives.size}Z"
            directives += EmbedDirective(markup, link, start until start + markup.length)
            line.replaceRange(start - offset, start - offset + markup.length, marker)
        }
        offset += line.length + 1
        result
    }
    val document = parse(tagged.withInternalLinks())
    sanitizeMarkdownHtml(document)
    if (directives.isEmpty()) return document
    val pattern = Regex("$prefix(\\d+)Z")
    fun MatchResult.directive() = groups[1]?.value?.toIntOrNull()?.let(directives::getOrNull)
    for (paragraph in document.children().filterIsInstance<Paragraph>()) {
        val children = paragraph.children()
        val embeds = children.mapIndexedNotNull { index, child ->
            val previous = children.getOrNull(index - 1)
            val next = children.getOrNull(index + 1)
            if (child !is Text || (previous != null && !previous.isLineBreak()) ||
                (next != null && !next.isLineBreak())
            ) {
                null
            } else {
                pattern.matchEntire(child.literal)?.directive()?.let { index to it }
            }
        }.toMap()
        if (embeds.isEmpty()) continue
        var current = Paragraph()
        for ((index, child) in children.withIndex()) {
            val embed = embeds[index]
            if (embed != null) {
                if (current.firstChild != null) paragraph.insertBefore(current)
                paragraph.insertBefore(embed)
                current = Paragraph()
            } else if (!child.isLineBreak() || (index - 1 !in embeds && index + 1 !in embeds)) {
                current.appendChild(child)
            }
        }
        if (current.firstChild != null) paragraph.insertBefore(current)
        paragraph.unlink()
    }
    fun restore(value: String): String = pattern.replace(value) {
        it.directive()?.markup ?: it.value
    }
    document.walk { node ->
        when (node) {
            is Text -> node.literal = restore(node.literal)
            is Code -> node.literal = restore(node.literal)
            is FencedCodeBlock -> node.literal = restore(node.literal)
            is IndentedCodeBlock -> node.literal = restore(node.literal)
            is Link -> {
                node.destination = restore(node.destination)
                node.title = node.title?.let(::restore)
            }
            is Image -> {
                node.destination = restore(node.destination)
                node.title = node.title?.let(::restore)
            }
        }
    }
    return document
}

private fun Node.isLineBreak(): Boolean = this is SoftLineBreak || this is HardLineBreak

private fun String.isEncrypted(): Boolean = redactEncryptedMarkdown(this, "").blockCount > 0

internal fun Node.walk(visit: (Node) -> Unit) {
    visit(this)
    var child = firstChild
    while (child != null) {
        child.walk(visit)
        child = child.next
    }
}
