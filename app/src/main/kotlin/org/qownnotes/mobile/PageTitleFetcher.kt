package org.qownnotes.mobile

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.qownnotes.mobile.core.PageTitles

/**
 * Downloads the start of a web page to read its title for a new bookmark.
 *
 * Only the head of the page is read, redirects are followed between web addresses only, and every
 * failure is reported as no title, because a title is a convenience the user can always type.
 */
internal object PageTitleFetcher {
    // Some large sites, such as video platforms, only reach their title far into the page.
    private const val MAXIMUM_BYTES = 2 * 1024 * 1024
    private const val CLOSING_TAG_OVERLAP = 8
    private const val MAXIMUM_REDIRECTS = 5
    private const val TIMEOUT_MILLIS = 8_000
    private const val TOTAL_TIMEOUT_MILLIS = 12_000L

    suspend fun fetch(url: String): String? = withTimeoutOrNull(TOTAL_TIMEOUT_MILLIS) {
        runInterruptible(Dispatchers.IO) {
            // Plain HTTP is not allowed by the platform's default network policy, and most sites
            // serve the same page over HTTPS.
            val candidates = if (url.startsWith("http://", ignoreCase = true)) {
                listOf("https://" + url.substring("http://".length), url)
            } else {
                listOf(url)
            }
            candidates.firstNotNullOfOrNull { candidate ->
                try {
                    read(candidate)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        }
    }

    private fun read(address: String): String? {
        var url = URL(address)
        repeat(MAXIMUM_REDIRECTS + 1) {
            if (url.protocol !in setOf("http", "https")) return null
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9")
                connection.setRequestProperty("Accept-Language", acceptLanguage())
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location") ?: return null
                    url = URL(url, location)
                    return@repeat
                }
                if (status !in 200..299) return null
                val type = connection.contentType
                if (type != null && !type.contains("html", ignoreCase = true)) return null
                val bytes = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var tail = ""
                    while (output.size() < MAXIMUM_BYTES) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        // Only parse again once a closing title or head tag has arrived.
                        val window = tail + String(buffer, 0, read, Charsets.ISO_8859_1)
                        tail = window.takeLast(CLOSING_TAG_OVERLAP)
                        if ((
                                window.contains("</title", ignoreCase = true) ||
                                    window.contains("</head", ignoreCase = true)
                                ) &&
                            PageTitles.hasReadEnough(output.toString("ISO-8859-1"))
                        ) {
                            break
                        }
                    }
                    output.toByteArray()
                }
                return PageTitles.parseTitle(PageTitles.decode(bytes, type))
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun acceptLanguage(): String {
        val language = Locale.getDefault().toLanguageTag()
        return if (language.startsWith("en")) "$language,en;q=0.8" else "$language,en;q=0.5"
    }

    private val USER_AGENT =
        "Mozilla/5.0 (compatible; QOwnNotes/${BuildConfig.VERSION_NAME}; +https://www.qownnotes.org)"
}
