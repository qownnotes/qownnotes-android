package org.qownnotes.mobile.core

import java.nio.charset.Charset

/**
 * Finds the web address in text another application shared, such as a browser's page link or a
 * message that mentions one, and reads the title of a downloaded page.
 */
object PageTitles {
    private val urlPattern = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val titlePattern = Regex(
        """<title\b[^>]*>(.*?)</title\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val metaPattern = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attributePattern =
        Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")
    private val charsetPattern = Regex("""charset\s*=\s*["']?([\w.:-]+)""", RegexOption.IGNORE_CASE)
    private val entityPattern = Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);""")
    private val trailingPunctuation = ".,;:!?'\"»›…"

    /** The first http or https address in [text], without punctuation that ends the sentence. */
    fun findUrl(text: String): String? {
        val match = urlPattern.find(text)?.value ?: return null
        var url = match.trimEnd { it in trailingPunctuation }
        // A closing parenthesis belongs to the address only when the address opened it, as in
        // Wikipedia links, and not when the whole address was written in parentheses.
        while (url.endsWith(')') && url.count { it == ')' } > url.count { it == '(' }) {
            url = url.dropLast(1).trimEnd { it in trailingPunctuation }
        }
        return url.takeIf { it.substringAfter("://").isNotEmpty() }
    }

    /**
     * Whether a title can be looked up for [url]. Only web pages are fetched, never local or
     * custom-scheme addresses.
     */
    fun isFetchable(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.any { it.isWhitespace() }) return false
        val scheme = trimmed.substringBefore("://", missingDelimiterValue = "").lowercase()
        val host = trimmed.substringAfter("://").substringBefore('/').substringBefore('?')
            .substringBefore('#').substringAfterLast('@')
        return (scheme == "http" || scheme == "https") && host.isNotBlank()
    }

    /** The host shown for [url], without a leading `www.`, or null when there is none. */
    fun hostOf(url: String): String? {
        val afterScheme = url.trim().substringAfter("://", missingDelimiterValue = "")
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':')
            .lowercase()
            .removePrefix("www.")
        return host.takeIf { it.isNotBlank() }
    }

    /**
     * Decodes the start of a page. The `Content-Type` header's charset wins, then a charset
     * declared in the page itself, then UTF-8, which is what nearly every page uses.
     */
    fun decode(bytes: ByteArray, contentType: String?): String {
        val declared = contentType?.let { charsetPattern.find(it)?.groupValues?.get(1) }
            ?: charsetPattern.find(
                String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
            )?.groupValues?.get(1)
        val charset = declared?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()
        } ?: Charsets.UTF_8
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    /**
     * The page's `<title>`, or its Open Graph or Twitter title when the page has no usable title
     * element or its title is only the site's name. Entities are decoded and whitespace is
     * collapsed. Returns null when none is found.
     */
    fun parseTitle(html: String): String? {
        val title = titlePattern.find(html)?.groupValues?.get(1)?.let(::cleanText)
            ?.takeIf { it.isNotEmpty() }
        val metaTitles = metaPattern.findAll(html).mapNotNull { tag ->
            val attributes = attributePattern.findAll(tag.value).associate { attribute ->
                attribute.groupValues[1].lowercase() to attribute.groupValues.drop(2)
                    .firstOrNull { it.isNotEmpty() }.orEmpty()
            }
            val key = (attributes["property"] ?: attributes["name"])?.lowercase()
            val content = attributes["content"]?.let(::cleanText)?.takeIf { it.isNotEmpty() }
            if (key == null || content == null) null else key to content
        }.toMap()
        val metaTitle = metaTitles["og:title"] ?: metaTitles["twitter:title"]
        val siteName = metaTitles["og:site_name"]
        return when {
            title == null -> metaTitle
            metaTitle != null && title.equals(siteName, ignoreCase = true) -> metaTitle
            else -> title
        }
    }

    /** Whether [html] has been read far enough to hold the title [parseTitle] looks for. */
    fun hasReadEnough(html: String): Boolean =
        titlePattern.find(html)?.groupValues?.get(1)?.let(::cleanText)?.isNotEmpty() == true ||
            html.contains("</head", ignoreCase = true)

    private fun cleanText(text: String): String = decodeEntities(
        text.replace(Regex("""<[^>]*>"""), " ")
    ).replace(Regex("""[\s\p{Z}\p{Cntrl}]+"""), " ").trim()

    private fun decodeEntities(text: String): String = entityPattern.replace(text) { match ->
        val entity = match.groupValues[1]
        val codePoint = when {
            entity.startsWith("#x") || entity.startsWith("#X") ->
                entity.drop(2).toIntOrNull(16)
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()
            else -> namedEntities[entity]
        }
        if (codePoint == null || !Character.isValidCodePoint(codePoint) || codePoint == 0) {
            match.value
        } else {
            String(Character.toChars(codePoint))
        }
    }

    private val namedEntities = mapOf(
        "amp" to '&'.code,
        "lt" to '<'.code,
        "gt" to '>'.code,
        "quot" to '"'.code,
        "apos" to '\''.code,
        "nbsp" to 0x00A0,
        "ndash" to 0x2013,
        "mdash" to 0x2014,
        "hellip" to 0x2026,
        "lsquo" to 0x2018,
        "rsquo" to 0x2019,
        "sbquo" to 0x201A,
        "ldquo" to 0x201C,
        "rdquo" to 0x201D,
        "bdquo" to 0x201E,
        "laquo" to 0x00AB,
        "raquo" to 0x00BB,
        "lsaquo" to 0x2039,
        "rsaquo" to 0x203A,
        "middot" to 0x00B7,
        "bull" to 0x2022,
        "copy" to 0x00A9,
        "reg" to 0x00AE,
        "trade" to 0x2122,
        "euro" to 0x20AC,
        "pound" to 0x00A3,
        "yen" to 0x00A5,
        "cent" to 0x00A2,
        "deg" to 0x00B0,
        "times" to 0x00D7,
        "auml" to 0x00E4,
        "ouml" to 0x00F6,
        "uuml" to 0x00FC,
        "Auml" to 0x00C4,
        "Ouml" to 0x00D6,
        "Uuml" to 0x00DC,
        "szlig" to 0x00DF,
        "eacute" to 0x00E9,
        "egrave" to 0x00E8,
        "agrave" to 0x00E0,
        "ccedil" to 0x00E7
    )
}
