package org.qownnotes.mobile.markdown

import kotlinx.coroutines.runBlocking
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.ResolvedNoteLink
import org.qownnotes.mobile.core.SyncState

class NoteEmbedsTest {
    @Test
    fun expandsOnlyStandaloneMarkdownAndHighlightsTheExactSourceRange() {
        val text = """
            ---
            ![[Frontmatter]]
            ---
            Paragraph ![[Inline]]

            \<escaped>
            \![[Escaped]]

            ```markdown
            ![[Fenced]]
            ```

                ![[Indented]]

            `multiline
            ![[Code]]
            code`

            <!--
            ![[Comment]]
            -->

            > ![[Quote]]

            Before
              ![[First]]
            ![[Second]]
            After
        """.trimIndent()

        val active = noteEmbedSyntax(text)
        val highlighted = findSupplementalSyntax(text).filter {
            it.syntax ==
                MarkdownSyntax.NOTE_EMBED
        }
        val disabled = findSupplementalSyntax(text, false)
        assertEquals(listOf("First", "Second"), active.map { it.link.noteName })
        assertEquals(listOf("![[First]]", "![[Second]]"), active.map { text.substring(it.range) })
        assertEquals(active.map { it.range.first }, highlighted.map { it.start })
        assertFalse(disabled.any { it.syntax == MarkdownSyntax.NOTE_EMBED })
    }

    @Test
    fun sectionsKeepSubheadingsAndSourceScopedReferences() = runBlocking {
        val host = note("host", "Intro\n![[/Work/Project#Next steps]]\nOutro")
        val project = note(
            "Project",
            "---\nsecret: private\n---\n" +
                "# Project\n\nBefore\n\n## Next *steps* ##\n\n" +
                "[Relative](Sibling.md) [Parent](../Sibling.md) [Jump](#Details) " +
                "[Manual][pdf]\n\n" +
                "![Diagram][picture]\n\n### Details\n\nChild\n\nOther\n-----\n\nAfter\n\n" +
                "[pdf]: ../attachments/manual.pdf\n[picture]: media/diagram.png",
            "Work"
        )
        val sibling = note("Sibling", "", "Work")
        val duplicate = note("Sibling", "")
        val preview = build(host, project, sibling, duplicate)
        val text = preview.document.plainText()
        listOf("Intro", "Next steps", "Child", "Outro").forEach {
            assertTrue(it, text.contains(it))
        }
        listOf("private", "Before", "Other", "After").forEach { assertFalse(it, text.contains(it)) }
        val links = mutableMapOf<String, EmbedLink?>()
        val images = mutableListOf<EmbedImage>()
        preview.document.walk {
            if (it is Link) links[it.plainText()] = preview.links[it.destination]
            if (it is Image) preview.images[it.destination]?.let(images::add)
        }
        assertEquals(EmbedLink.Internal(ResolvedNoteLink(sibling.localId, null)), links["Relative"])
        assertEquals(EmbedLink.Internal(ResolvedNoteLink(duplicate.localId, null)), links["Parent"])
        assertEquals(
            EmbedLink.Internal(ResolvedNoteLink(project.localId, "Details")),
            links["Jump"]
        )
        assertEquals(
            EmbedLink.Attachment(project.localId, "../attachments/manual.pdf"),
            links["Manual"]
        )
        assertEquals(EmbedImage("media/diagram.png", NoteEmbedSource(project)), images.single())
        assertEquals(
            listOf("Project", "Next steps", "Details", "Other"),
            noteEmbedHeadings(project.content)
        )
    }

    @Test
    fun missingAndCircularSourcesDoNotPreventRenderingOtherContent() = runBlocking {
        val host = note(
            "Host",
            "![[Project]]\n\n![[Project#Missing heading]]\n\n![[Absent]]\n\nStill visible."
        )
        val target = note("Project", "Version one\n\n![[Host]]")
        val first = build(host, target).document.plainText()
        assertTrue(first.contains("Version one"))
        assertTrue(first.contains(R.string.note_embed_circular.toString()))
        assertTrue(first.contains(R.string.note_embed_missing_heading.toString()))
        assertTrue(first.contains(R.string.note_embed_missing.toString()))
        assertTrue(first.contains("Still visible."))

        val updated = build(host, target.copy(content = "Version two")).document.plainText()
        assertTrue(updated.contains("Version two"))
        assertFalse(updated.contains("Version one"))
    }

    @Test
    fun encryptedSourcesAndUnsafePathsStayBlocked() = runBlocking {
        val host = note("Host", "![[Encrypted]]\n\n![[Project]]")
        val encrypted = note(
            "Encrypted",
            "Never displayed\n<!-- BEGIN ENCRYPTED TEXT --\nsecret\n-- END ENCRYPTED TEXT -->"
        )
        val project = note(
            "Project",
            "[Local](file:///private.md) [Above root](../../Private.md) " +
                "![Private](../../media/private.png)",
            "Work"
        )
        val preview = build(host, encrypted, project)
        val text = preview.document.plainText()
        assertTrue(text.contains(R.string.note_embed_encrypted.toString()))
        assertFalse(text.contains("Never displayed"))
        assertFalse(text.contains("secret"))
        assertTrue(preview.images.isEmpty())
        val unsafeDestinations = mutableListOf<String>()
        preview.document.walk {
            if (it is Link && it.plainText() in listOf("Local", "Above root")) {
                unsafeDestinations += it.destination
            }
        }
        assertEquals(listOf("", ""), unsafeDestinations)
    }

    private suspend fun build(host: Note, vararg notes: Note): PreparedNoteEmbeds {
        val candidates = listOf(host) + notes
        val preview = NoteEmbedBuilder(
            Parser.builder().build()::parse,
            candidates,
            { id -> candidates.firstOrNull { it.localId == id }?.let(::NoteEmbedSource) },
            { id, title -> "$id: $title" }
        ).build(host)
        assertNotNull(preview)
        return requireNotNull(preview)
    }

    private fun note(title: String, body: String, category: String = "") = Note(
        localId = "$category/$title",
        accountId = "account",
        title = title,
        content = body,
        category = category,
        modifiedAtEpochSeconds = 1,
        syncState = SyncState.SYNCHRONIZED
    )
}
