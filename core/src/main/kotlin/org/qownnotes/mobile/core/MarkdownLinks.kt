package org.qownnotes.mobile.core

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class InternalNoteLinkKind {
    WIKI,
    LEGACY,
    MARKDOWN
}

data class InternalNoteLink(
    val kind: InternalNoteLinkKind,
    val noteName: String,
    val category: String? = null,
    val heading: String? = null,
    val label: String? = null,
    val rootRelative: Boolean = false
)

data class ResolvedNoteLink(val localId: String, val heading: String?)

/** Desktop-compatible note embeds occupy their own line, not inline image syntax. */
fun parseNoteEmbed(line: String): InternalNoteLink? {
    val markup = line.dropWhile { it == ' ' }
    if (line.length - markup.length > 3) return null
    val body = markup.trimEnd(' ', '\t', '\r')
    if (!body.startsWith("![[") || !body.endsWith("]]") || body.length < 6) return null
    val target = body.substring(3, body.length - 2).trim()
    val link = parseWikiLink(target.removePrefix("/")) ?: return null
    if (link.heading?.startsWith('^') == true) return null
    return link.copy(rootRelative = target.startsWith('/'))
}

/** Use an exact account-root path so a duplicate title cannot change a picker's selection. */
fun noteEmbedMarkup(note: NoteListEntry, heading: String? = null): String? {
    val path = listOf(note.category, note.title).filter(String::isNotEmpty).joinToString("/")
    val markup = "![[/$path${heading?.let { "#$it" }.orEmpty()}]]"
    val link = parseNoteEmbed(markup) ?: return null
    return markup.takeIf {
        link.noteName == note.title && link.category.orEmpty() == note.category &&
            link.heading == heading && link.label == null
    }
}

fun parseWikiLink(body: String): InternalNoteLink? {
    if (body.any { it == '[' || it == ']' || it == '\n' || it == '\r' }) return null
    val targetAndHeading = body.substringBefore('|').trim()
    if (targetAndHeading.codePointCount(0, targetAndHeading.length) !in 1..100) return null

    val label = body.substringAfter('|', missingDelimiterValue = "").trim().ifEmpty { null }
    val target = targetAndHeading.substringBefore('#').trim()
    val heading = targetAndHeading.substringAfter('#', missingDelimiterValue = "").trim().ifEmpty {
        null
    }
    if (target.startsWith('/')) return null

    val noteName = target.substringAfterLast('/').trim()
    val category = target.substringBeforeLast('/', missingDelimiterValue = "").trim().ifEmpty {
        null
    }
    if (noteName.isEmpty() ||
        category?.split('/')?.any { it.isBlank() || it == "." || it == ".." } == true
    ) {
        return null
    }
    return InternalNoteLink(InternalNoteLinkKind.WIKI, noteName, category, heading, label)
}

fun parseLegacyNoteLink(destination: String): InternalNoteLink? {
    if (!destination.startsWith("note://", ignoreCase = true)) return null
    val encodedTarget = destination.substring(7).substringBefore('#').removeSuffix("@").decodeUrl()
    if (encodedTarget.isBlank() || encodedTarget.contains('/')) return null
    val heading = destination.substringAfter('#', missingDelimiterValue = "").decodeUrl().ifBlank {
        null
    }
    return InternalNoteLink(InternalNoteLinkKind.LEGACY, encodedTarget, heading = heading)
}

fun parseMarkdownNoteLink(
    destination: String,
    /** When supplied, resolve a relative file path from this folder, without leaving the account. */
    sourceCategory: String? = null
): InternalNoteLink? {
    val uri = runCatching { URI(destination) }.getOrNull() ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null) return null
    val target = uri.path?.removePrefix("./") ?: return null
    if (target.startsWith('/') || !target.endsWith(".md", ignoreCase = true)) return null
    val path = target.dropLast(3)
    val parts = path.split('/')
    val parents = if (sourceCategory == null) 0 else parts.takeWhile { it == ".." }.size
    val relativeParts = parts.drop(parents)
    if (relativeParts.isEmpty() || relativeParts.any {
            it.isBlank() || it == "." || it == ".." || '\\' in it || '\u0000' in it
        }
    ) {
        return null
    }
    val noteName = parts.last()
    val sourceParts = sourceCategory.orEmpty().split('/').filter(String::isNotEmpty)
    if (parents > sourceParts.size) return null
    val category = (sourceParts.dropLast(parents) + relativeParts.dropLast(1))
        .joinToString("/").ifBlank { null }
    return InternalNoteLink(
        kind = InternalNoteLinkKind.MARKDOWN,
        noteName = noteName,
        category = category,
        heading = uri.fragment?.ifBlank { null },
        rootRelative = sourceCategory != null
    )
}

fun parseRelativeAttachmentLink(destination: String, category: String = ""): String? {
    val uri = runCatching { URI(destination) }.getOrNull() ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null ||
        uri.rawFragment != null
    ) {
        return null
    }
    val path = uri.path?.removePrefix("./") ?: return null
    if (path.startsWith('/') || path.contains('\\') || path.contains('\u0000')) return null
    val allParts = path.split('/')
    val parents = allParts.takeWhile { it == ".." }.size
    if (parents > category.split('/').count(String::isNotBlank)) return null
    val parts = allParts.drop(parents)
    if (parts.size < 2 || parts.any { it.isBlank() || it == "." || it == ".." }) return null
    if (parts.first().lowercase(Locale.ROOT) !in setOf("attachments", "media")) return null
    return path
}

fun isSafeExternalUrl(destination: String): Boolean = runCatching {
    val uri = URI(destination)
    uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https") && !uri.host.isNullOrBlank()
}.getOrDefault(false)

fun resolveInternalNoteLink(
    source: Note,
    accountNotes: List<NoteListEntry>,
    link: InternalNoteLink
): ResolvedNoteLink? {
    val candidates = accountNotes.filter { it.accountId == source.accountId }
    val matches = when (link.kind) {
        InternalNoteLinkKind.WIKI,
        InternalNoteLinkKind.MARKDOWN -> resolveWikiCandidates(source, candidates, link)
        InternalNoteLinkKind.LEGACY -> candidates.filter {
            legacyNameMatches(link.noteName, it.title)
        }
    }
    val preferred = matches.filter { it.category.equals(source.category, ignoreCase = true) }
        .ifEmpty { matches }
        .sortedWith(
            compareByDescending<NoteListEntry> { it.modifiedAtEpochSeconds }
                .thenBy { it.localId }
        )
        .firstOrNull()
        ?: return null
    return ResolvedNoteLink(preferred.localId, link.heading)
}

private fun resolveWikiCandidates(
    source: Note,
    notes: List<NoteListEntry>,
    link: InternalNoteLink
): List<NoteListEntry> {
    val titleMatches = notes.filter { it.title.equals(link.noteName, ignoreCase = true) }
    if (link.rootRelative) {
        return titleMatches.filter {
            it.category.equals(link.category.orEmpty(), ignoreCase = true)
        }
    }
    val category = link.category ?: return titleMatches
    val relativeCategory = listOf(
        source.category,
        category
    ).filter(String::isNotBlank).joinToString("/")
    return titleMatches.filter { it.category.equals(relativeCategory, ignoreCase = true) }
}

private fun legacyNameMatches(encodedName: String, title: String): Boolean {
    val pattern = encodedName.codePoints().toArray()
    val value = title.codePoints().toArray()
    if (pattern.size != value.size) return false
    return pattern.indices.all { index ->
        val expected = pattern[index]
        expected == '_'.code || expected == '-'.code ||
            String(Character.toChars(expected)).equals(
                String(Character.toChars(value[index])),
                ignoreCase = true
            )
    }
}

private fun String.decodeUrl(): String =
    runCatching { URLDecoder.decode(this, StandardCharsets.UTF_8.name()) }.getOrDefault(this)
