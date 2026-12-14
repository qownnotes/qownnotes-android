package org.qownnotes.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTitlesTest {
    @Test
    fun findsTheSharedAddressInsideSurroundingText() {
        assertEquals("https://example.com/a?b=c", PageTitles.findUrl("https://example.com/a?b=c"))
        assertEquals(
            "https://example.com/article",
            PageTitles.findUrl("Read this: https://example.com/article.")
        )
        assertEquals(
            "https://example.com/page",
            PageTitles.findUrl("Great page\n\n(https://example.com/page)")
        )
        assertEquals(
            "https://en.wikipedia.org/wiki/Kotlin_(programming_language)",
            PageTitles.findUrl("See https://en.wikipedia.org/wiki/Kotlin_(programming_language)!")
        )
        assertEquals("HTTP://EXAMPLE.COM", PageTitles.findUrl("HTTP://EXAMPLE.COM"))
        assertNull(PageTitles.findUrl("No link here"))
        assertNull(PageTitles.findUrl("ftp://example.com/file"))
        assertNull(PageTitles.findUrl("https://"))
    }

    @Test
    fun fetchesOnlyWebAddressesWithAHost() {
        assertTrue(PageTitles.isFetchable("https://example.com"))
        assertTrue(PageTitles.isFetchable("http://user@example.com:8080/path"))
        assertFalse(PageTitles.isFetchable("file:///sdcard/page.html"))
        assertFalse(PageTitles.isFetchable("javascript:alert(1)"))
        assertFalse(PageTitles.isFetchable("https:///path"))
        assertFalse(PageTitles.isFetchable("https://exa mple.com"))
    }

    @Test
    fun showsTheHostWithoutWwwOrCredentials() {
        assertEquals("example.com", PageTitles.hostOf("https://www.Example.com/path?q"))
        assertEquals("docs.example.com", PageTitles.hostOf("https://me@docs.example.com:8443/"))
        assertNull(PageTitles.hostOf("not a url"))
    }

    @Test
    fun readsTheTitleElementAndDecodesEntities() {
        val html = """
            <!doctype html><html><head>
            <meta property="og:title" content="Open Graph title">
            <TITLE lang="en">
              Caf&eacute; &amp; Bar &#8211; Menu&nbsp;&#x1F600;
            </TITLE></head>
        """.trimIndent()
        assertEquals("Café & Bar – Menu \uD83D\uDE00", PageTitles.parseTitle(html))
    }

    @Test
    fun fallsBackToOpenGraphAndTwitterTitles() {
        assertEquals(
            "Open Graph \"quoted\"",
            PageTitles.parseTitle(
                "<head><title>  </title><meta content='Open Graph \"quoted\"' property='og:title'>"
            )
        )
        assertEquals(
            "Card",
            PageTitles.parseTitle("<meta name=twitter:title content=Card><body>")
        )
        assertNull(PageTitles.parseTitle("<html><body>No title</body></html>"))
    }

    @Test
    fun prefersTheOpenGraphTitleWhenTheTitleIsOnlyTheSiteName() {
        assertEquals(
            "A video",
            PageTitles.parseTitle(
                "<title>Tube</title><meta property=\"og:site_name\" content=\"Tube\">" +
                    "<meta property=\"og:title\" content=\"A video\">"
            )
        )
        assertEquals(
            "A video - Tube",
            PageTitles.parseTitle(
                "<title>A video - Tube</title><meta property=\"og:site_name\" content=\"Tube\">" +
                    "<meta property=\"og:title\" content=\"A video\">"
            )
        )
    }

    @Test
    fun decodesWithTheDeclaredCharset() {
        val latin = "<title>Grüße</title>".toByteArray(Charsets.ISO_8859_1)
        assertEquals(
            "Grüße",
            PageTitles.parseTitle(PageTitles.decode(latin, "text/html; charset=iso-8859-1"))
        )
        val declared = "<meta charset=\"windows-1252\"><title>Grüße</title>"
            .toByteArray(charset("windows-1252"))
        assertEquals("Grüße", PageTitles.parseTitle(PageTitles.decode(declared, "text/html")))
        val utf8 = "\uFEFF<title>Grüße</title>".toByteArray()
        assertEquals("Grüße", PageTitles.parseTitle(PageTitles.decode(utf8, null)))
        assertEquals(
            "Grüße",
            PageTitles.parseTitle(PageTitles.decode(utf8, "text/html; charset=nonsense"))
        )
    }

    @Test
    fun knowsWhenEnoughOfThePageHasBeenRead() {
        assertFalse(PageTitles.hasReadEnough("<html><head><title>Partial"))
        // An empty title may still be followed by an Open Graph title in the head.
        assertFalse(PageTitles.hasReadEnough("<html><head><title></title>"))
        assertTrue(PageTitles.hasReadEnough("<html><head><title>Done</title>"))
        assertTrue(PageTitles.hasReadEnough("<html><head></head>"))
    }
}
