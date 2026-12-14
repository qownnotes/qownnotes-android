package org.qownnotes.mobile.core

import java.util.Locale

const val DEFAULT_BOOKMARKS_PATH = "Bookmarks.md"

data class Bookmark(
    val url: String,
    val name: String = "",
    val tags: List<String> = emptyList(),
    val description: String = "",
    val markdown: String = ""
)

data class BookmarksSource(val category: String, val title: String)

private val bookmarkPattern =
    Regex("""[-*]\s+\[([^\[\]]+?)]\(([\w-]+://.+?)\)(.*)$""", RegexOption.MULTILINE)
private val bookmarkTagPattern = Regex("""#([^\s#]+)""")

/** Parses the list-style bookmarks accepted by QOwnNotes Desktop's default parser mode. */
fun parseBookmarks(markdown: String): List<Bookmark> {
    val bookmarks = mutableListOf<Bookmark>()
    bookmarkPattern.findAll(markdown).forEach { match ->
        var additionalText = match.groupValues[3]
        val tags = mutableListOf<String>()
        bookmarkTagPattern.findAll(additionalText).map { it.groupValues[1].trim() }.forEach { tag ->
            if (tag !in tags) {
                tags += tag
                additionalText = additionalText.replace(Regex("#${Regex.escape(tag)}\\b"), "")
            }
        }
        mergeBookmark(
            bookmarks,
            Bookmark(
                url = match.groupValues[2],
                name = match.groupValues[1],
                tags = tags,
                description = additionalText.trim(),
                markdown = match.value
            )
        )
    }
    return bookmarks
}

/** Removes every entry for a merged, exact URL without rewriting unrelated Markdown. */
fun removeBookmark(markdown: String, url: String): String {
    var result = markdown
    bookmarkPattern.findAll(markdown).filter { it.groupValues[2] == url }
        .toList().asReversed().forEach { match ->
            val lineStart = markdown.lastIndexOf('\n', match.range.first - 1) + 1
            val standalone = markdown.substring(lineStart, match.range.first).isBlank()
            val start = if (standalone) lineStart else match.range.first
            var end = match.range.last + 1
            if (standalone && end < markdown.length && markdown[end] == '\r') end++
            if (standalone && end < markdown.length && markdown[end] == '\n') end++
            result = result.removeRange(start, end)
        }
    return result
}

/** Updates all entries for an exact URL, preserving surrounding Markdown and line endings.
 * Returns null for unrepresentable fields, missing entries, or a URL belonging to another bookmark.
 */
fun editBookmark(markdown: String, url: String, replacement: Bookmark): String? {
    val line = bookmarkLine(replacement) ?: return null
    val existing = parseBookmarks(markdown)
    if (existing.none { it.url == url } ||
        (replacement.url != url && existing.any { it.url == replacement.url })
    ) {
        return null
    }
    return bookmarkPattern.replace(markdown) { match ->
        if (match.groupValues[2] == url) {
            // Keep the original list marker; indentation lives outside the match.
            match.value.first() + line.drop(1)
        } else {
            match.value
        }
    }
}

/**
 * Adds [bookmark] as a list entry at the end of the note. A URL that is already bookmarked is
 * updated in place instead: it takes the new name, keeps its tags alongside the new ones, and
 * keeps its description unless a new one is given. Returns null for unrepresentable fields.
 */
fun addBookmark(markdown: String, bookmark: Bookmark): String? {
    val existing = parseBookmarks(markdown).firstOrNull { it.url == bookmark.url }
    if (existing != null) {
        val merged = bookmark.copy(
            tags = (existing.tags + bookmark.tags).distinct(),
            description = bookmark.description.ifBlank { existing.description },
            markdown = ""
        )
        return editBookmark(markdown, bookmark.url, merged)
    }
    val line = bookmarkLine(bookmark) ?: return null
    val lineEnding = if (markdown.contains("\r\n")) "\r\n" else "\n"
    val body = markdown.trimEnd('\r', '\n')
    if (body.isBlank()) return line + lineEnding
    val lastLine = body.substringAfterLast('\n')
    val listMarker = listItemPattern.find(lastLine)?.groupValues?.get(1)
    // Continue a list that ends the note; anything else gets a blank line before the new list.
    return if (listMarker != null) {
        body + lineEnding + listMarker + line.drop(1) + lineEnding
    } else {
        body + lineEnding + lineEnding + line + lineEnding
    }
}

/**
 * Turns a page title or shared subject into a name a bookmark line can hold: one line, no
 * brackets, and no surrounding or repeated whitespace.
 */
fun cleanBookmarkName(name: String): String = name
    .replace('[', '(')
    .replace(']', ')')
    .replace(Regex("""[\s\p{Z}\p{Cntrl}]+"""), " ")
    .trim()
    .take(MAXIMUM_BOOKMARK_NAME_LENGTH)
    .trim()

/**
 * Writes [url] so a Markdown link can hold it. Parentheses and spaces are percent-encoded, which
 * addresses the same page, because a literal `)` would end the link early.
 */
fun normalizeBookmarkUrl(url: String): String = url.trim()
    .replace(" ", "%20")
    .replace("(", "%28")
    .replace(")", "%29")

/** Reads space-separated tags, with or without a leading `#`, without duplicates. */
fun parseBookmarkTags(input: String): List<String> = input.split(Regex("""\s+"""))
    .map { it.trimStart('#') }
    .filter { it.isNotEmpty() }
    .distinct()

private const val MAXIMUM_BOOKMARK_NAME_LENGTH = 200
private val listItemPattern = Regex("""^\s*([-*+])\s""")

/** The single Markdown line for [bookmark], or null when it would not parse back unchanged. */
private fun bookmarkLine(bookmark: Bookmark): String? {
    val fields = listOf(bookmark.name, bookmark.url, bookmark.description) + bookmark.tags
    if (fields.any { field -> field.any { it.isISOControl() } }) return null
    if (bookmark.name.isBlank() || bookmark.url.isBlank() ||
        bookmark.url.any { it.isWhitespace() } ||
        bookmark.tags.any {
            it.isBlank() || it.any { char -> char.isWhitespace() || char == '#' }
        }
    ) {
        return null
    }
    val line = buildString {
        append("- [${bookmark.name}](${bookmark.url})")
        bookmark.tags.forEach { append(" #$it") }
        if (bookmark.description.isNotBlank()) append(" ${bookmark.description}")
    }
    val parsed = parseBookmarks(line).singleOrNull() ?: return null
    if (parsed.copy(markdown = "") != bookmark.copy(markdown = "")) return null
    return line
}

fun parseBookmarksSource(path: String): BookmarksSource? {
    val normalized = path.trim()
    if (normalized.isEmpty() || normalized.startsWith('/') || normalized.contains('\\')) {
        return null
    }
    val parts = normalized.split('/')
    if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
    val fileName = parts.last()
    if (!fileName.endsWith(".md", ignoreCase = true)) return null
    val title = fileName.dropLast(3)
    if (title.isBlank()) return null
    return BookmarksSource(category = parts.dropLast(1).joinToString("/"), title = title)
}

fun filterBookmarks(
    bookmarks: List<Bookmark>,
    query: String,
    selectedTags: Set<String>
): List<Bookmark> {
    val tokens = query.trim().lowercase(
        Locale.ROOT
    ).split(Regex("""\s+""")).filter(String::isNotEmpty)
    return bookmarks.asSequence()
        .filter { bookmark ->
            selectedTags.all(bookmark.tags::contains) && tokens.all { token ->
                bookmark.name.lowercase(Locale.ROOT).contains(token) ||
                    bookmark.url.lowercase(Locale.ROOT).contains(token) ||
                    bookmark.description.lowercase(Locale.ROOT).contains(token)
            }
        }
        .sortedWith(
            compareBy<Bookmark> { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.url.lowercase(Locale.ROOT) }
        )
        .toList()
}

private fun mergeBookmark(bookmarks: MutableList<Bookmark>, bookmark: Bookmark) {
    val index = bookmarks.indexOfFirst { it.url == bookmark.url }
    if (index == -1) {
        bookmarks += bookmark
        return
    }
    val existing = bookmarks[index]
    bookmarks[index] = existing.copy(
        name = if (
            existing.name.isEmpty() ||
            (bookmark.name.isNotEmpty() && bookmark.name.length > existing.name.length)
        ) {
            bookmark.name
        } else {
            existing.name
        },
        tags = (existing.tags + bookmark.tags).distinct().sorted(),
        description = when {
            existing.description.contains(bookmark.description) -> existing.description
            existing.description.isEmpty() -> bookmark.description
            else -> "${existing.description}, ${bookmark.description}"
        }
    )
}
