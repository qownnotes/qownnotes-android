package org.qownnotes.mobile.markdown

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.SystemClock
import android.text.Layout
import android.text.Selection
import android.text.Spannable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatTextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.noties.markwon.core.spans.LinkSpan
import io.noties.markwon.ext.tasklist.TaskListSpan
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.image.ImageItem
import io.noties.markwon.image.SchemeHandler
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.qownnotes.mobile.core.InternalNoteLink
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.ResolvedNoteLink
import org.qownnotes.mobile.core.SyncState

@RunWith(AndroidJUnit4::class)
class MarkdownRendererInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun sourceHighlightingPreservesTextAndSelection() {
        val source = "---\ntitle: Test\n---\n# Heading\n[[Wiki]] <!-- comment -->"
        val changed = CountDownLatch(1)
        lateinit var view: MarkdownEditText
        lateinit var binding: MarkdownEditorBinding

        instrumentation.runOnMainSync {
            view = MarkdownEditText(textView().context)
            binding = MarkdownEditorBinding(view.context, view) { changed.countDown() }
            view.setText(source)
            view.setSelection(5, 10)
        }

        assertTrue(changed.await(5, TimeUnit.SECONDS))
        waitForSyntax(view, MarkdownSyntax.FRONTMATTER)
        instrumentation.runOnMainSync {
            assertEquals(source, view.text.toString())
            assertEquals(5, view.selectionStart)
            assertEquals(10, view.selectionEnd)
            val syntax = view.text!!.getSpans(
                0,
                view.length(),
                SupplementalSyntaxSpan::class.java
            ).mapTo(mutableSetOf()) { it.syntax }
            assertTrue(
                syntax.containsAll(
                    setOf(
                        MarkdownSyntax.FRONTMATTER,
                        MarkdownSyntax.WIKI_LINK,
                        MarkdownSyntax.COMMENT
                    )
                )
            )
            binding.close()
        }
    }

    @Test
    fun sourceHighlightingCoversMarkdownSyntax() {
        val source =
            """
                # Heading
                Setext
                ------
                **strong** _emphasis_ ~~strike~~
                > quote
                1. [ ] task
                `inline`
                ```kotlin
                val answer = 42
                ```
                [link](https://example.com) ![image](https://example.com/image.png)
                | A | B |
                [[Wiki]]
                <!-- comment -->

                ![[Source#Heading]]
                ${'$'}x_i${'$'}
            """.trimIndent()
        val changed = CountDownLatch(1)
        lateinit var view: MarkdownEditText
        lateinit var binding: MarkdownEditorBinding

        instrumentation.runOnMainSync {
            view = MarkdownEditText(textView().context)
            binding = MarkdownEditorBinding(view.context, view) { changed.countDown() }
            view.setText(source)
            view.setSelection(4, 11)
        }

        assertTrue(changed.await(5, TimeUnit.SECONDS))
        waitForSyntax(view, MarkdownSyntax.IMAGE)
        instrumentation.runOnMainSync {
            val syntax = view.text!!.getSpans(
                0,
                view.length(),
                SupplementalSyntaxSpan::class.java
            ).mapTo(mutableSetOf()) { it.syntax }
            assertEquals(MarkdownSyntax.entries.toSet() - MarkdownSyntax.FRONTMATTER, syntax)
            assertEquals(source, view.text.toString())
            assertEquals(4, view.selectionStart)
            assertEquals(11, view.selectionEnd)
            binding.close()
        }
    }

    @Test
    fun typesetsMathOfflineAndLeavesTheSourceSelectableWhenDisabledOrUnsupported() {
        val inline = "\$\\alpha_i + \\frac{1}{2}\$"
        val display = "\$\$\n\\sum_{i=1}^n i\n\$\$"
        val unsupported = "\$\\includegraphics{file}\$"
        val markdown = "Inline $inline.\n\n$display\n\n`\\\$code\\\$` $unsupported"
        instrumentation.runOnMainSync {
            val view = textView()
            val renderer = MarkdownRenderer(view.context)
            renderer.render(view, markdown)
            val text = view.text as Spanned
            val spans = text.getSpans(0, text.length, MathSpan::class.java)
                .sortedBy(text::getSpanStart)
            assertEquals(2, spans.size)
            assertEquals(
                listOf(inline, display.replace('\n', ' ')),
                spans.map { text.substring(text.getSpanStart(it), text.getSpanEnd(it)) }
            )
            spans.forEach {
                val small = requireNotNull(it.iconAt(14f))
                val large = requireNotNull(it.iconAt(28f))
                assertTrue(large.iconWidth > small.iconWidth)
            }
            view.measure(
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val line = view.layout.getLineForOffset(text.getSpanStart(spans.last()))
            assertEquals(Layout.Alignment.ALIGN_CENTER, view.layout.getParagraphAlignment(line))
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            bitmap.recycle()
            assertTrue(text.contains(unsupported))

            renderer.render(view, markdown, renderLatexMath = false)
            val plain = view.text as Spanned
            assertTrue(plain.contains(inline))
            assertTrue(plain.contains(display))
            assertTrue(plain.getSpans(0, plain.length, MathSpan::class.java).isEmpty())
        }
    }

    private fun waitForSyntax(view: MarkdownEditText, expected: MarkdownSyntax) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            var found = false
            instrumentation.runOnMainSync {
                found = view.text!!.getSpans(
                    0,
                    view.length(),
                    SupplementalSyntaxSpan::class.java
                ).any { it.syntax == expected }
            }
            if (found) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for $expected highlighting")
    }

    @Test
    fun stylesBrokenInternalLinksAndDisablesClicks() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                "[[Missing]] and [Legacy](note://Also_Missing)"
            )
        }

        val text = view.text as Spanned
        assertEquals(2, text.getSpans(0, text.length, BrokenInternalLinkSpan::class.java).size)
        assertEquals(0, text.getSpans(0, text.length, LinkSpan::class.java).size)
    }

    @Test
    fun resolvedInternalLinkDispatchesResolvedDestination() {
        val expected = ResolvedNoteLink("target", "Section")
        var opened: ResolvedNoteLink? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view = view,
                markdown = "[[Target#Section]]",
                resolveInternalLink = { expected },
                onInternalLink = { opened = it }
            )
            val text = view.text as Spanned
            text.getSpans(0, text.length, LinkSpan::class.java).single().onClick(view)
        }

        assertEquals(expected, opened)
    }

    @Test
    fun renderedEmbedsAreReadOnlyWithoutDisablingHostTasksAndUseTheSourceForAttachments() {
        val project = Note(
            localId = "project",
            accountId = "account",
            remoteId = 42,
            title = "Project",
            content =
            "# Project\n\n- [ ] Embedded \$x_i\$\n\n[Manual](../attachments/manual.pdf)\n\n" +
                "![Embedded photo](../media/photo.jpg)",
            category = "Work",
            modifiedAtEpochSeconds = 1,
            syncState = SyncState.SYNCHRONIZED
        )
        val host = project.copy(
            localId = "host",
            remoteId = 7,
            title = "Host",
            content = "- [ ] First\n\n![[/Work/Project]]\n\n- [ ] Last\n\n![Mine](media/mine.jpg)",
            category = ""
        )
        val renderer = MarkdownRenderer(instrumentation.targetContext)
        val preview = runBlocking {
            renderer.prepareNoteEmbeds(host, listOf(project)) { NoteEmbedSource(project) }
        }
        val toggles = mutableListOf<Int>()
        var opened: Pair<String, String>? = null
        instrumentation.runOnMainSync {
            val view = textView()
            renderer.render(
                view,
                host.content,
                remoteId = host.remoteId,
                loadRemoteImages = true,
                noteEmbeds = requireNotNull(preview),
                onTaskToggle = toggles::add,
                onImageClick = {},
                onEmbeddedAttachmentLink = { id, path -> opened = id to path }
            )
            val text = view.text as Spanned
            assertTrue(text.contains("Embedded"))
            assertEquals(1, text.getSpans(0, text.length, MathSpan::class.java).size)
            assertEquals(3, text.renderedTaskSpans().size)
            text.getSpans(0, text.length, TaskToggleSpan::class.java)
                .sortedBy(text::getSpanStart).forEach { it.toggle(it.index) }
            text.getSpans(0, text.length, LinkSpan::class.java).single {
                text.subSequence(text.getSpanStart(it), text.getSpanEnd(it)).toString() == "Manual"
            }.onClick(view)
            val images = text.getSpans(0, text.length, NoteImageSpan::class.java)
                .sortedBy(text::getSpanStart)
            assertEquals(listOf(null, 0), images.map { it.sourceIndex() })
            assertTrue(images.first().image.drawable.destination.contains("/attachment/42?"))
        }
        assertEquals(listOf(0, 1), toggles)
        assertEquals("project" to "../attachments/manual.pdf", opened)
    }

    @Test
    fun relativeAttachmentLinkDispatchesDecodedPath() {
        var opened: String? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view = view,
                markdown = "[Manual](attachments/Anleitung%20RO400G-600G.pdf)",
                onAttachmentLink = { opened = it }
            )
            val text = view.text as Spanned
            text.getSpans(0, text.length, LinkSpan::class.java).single().onClick(view)
        }

        assertEquals("attachments/Anleitung RO400G-600G.pdf", opened)
    }

    @Test
    fun nestedAudioLinkDispatchesOnlyWithinTheNotesFolder() {
        var opened: String? = null
        instrumentation.runOnMainSync {
            val view = textView()
            val renderer = MarkdownRenderer(view.context)
            renderer.render(
                view = view,
                markdown = "[Audio](../../attachments/audio.m4a)",
                category = "Work/Meetings",
                onAttachmentLink = { opened = it }
            )
            val text = view.text as Spanned
            text.getSpans(0, text.length, LinkSpan::class.java).single().onClick(view)
            assertEquals("../../attachments/audio.m4a", opened)
            opened = null
            renderer.render(
                view = view,
                markdown = "[Audio](../../attachments/audio.m4a)",
                category = "Work",
                onAttachmentLink = { opened = it }
            )
            val unsafe = view.text as Spanned
            unsafe.getSpans(0, unsafe.length, LinkSpan::class.java).single().onClick(view)
        }
        assertNull(opened)
    }

    @Test
    fun unsafeRelativeAttachmentLinkDoesNotDispatch() {
        var opened: String? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view = view,
                markdown = "[Secret](attachments/%2E%2E/secret.pdf)",
                onAttachmentLink = { opened = it }
            )
            val text = view.text as Spanned
            text.getSpans(0, text.length, LinkSpan::class.java).single().onClick(view)
        }

        assertNull(opened)
    }

    @Test
    fun rendersBareWebAddressesAsLinks() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                "Visit https://example.com/docs, www.example.org or example.net."
            )
        }

        val text = view.text as Spanned
        val linkedText = text.getSpans(0, text.length, LinkSpan::class.java)
            .sortedBy(text::getSpanStart)
            .map { text.subSequence(text.getSpanStart(it), text.getSpanEnd(it)).toString() }
        assertEquals(
            listOf("https://example.com/docs", "www.example.org", "example.net"),
            linkedText
        )
    }

    @Test
    fun renderedNoteTextCanBeSelected() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(view, "# Heading\n\nSelect **this** text.")
            Selection.setSelection(view.text as Spannable, 0, "Heading".length)
        }

        assertTrue(view.isTextSelectable)
        // Selection handles and the copy action are only offered when the movement method allows
        // arbitrary selection, so the rendered note cannot use a plain `LinkMovementMethod`.
        assertTrue(view.movementMethod.canSelectArbitrarily())
        assertTrue(view.hasSelection())
        assertEquals("Heading", view.text.substring(0, view.selectionEnd))
    }

    @Test
    fun copyingASelectionAcrossTablesUsesTheTextOfTheirCells() {
        val markdown = "Intro\n\n| Name | **Amount** |\n| --- | ---: |\n| `salt` | [two](x) g |\n" +
            "| [[Pepper]] | a\\|b |\n\n- item\n\n  | Nested |\n  | --- |\n  | cell |\n\nOutro"
        instrumentation.runOnMainSync {
            val view = renderedMarkdownView()
            MarkdownRenderer(view.context).render(view, markdown)
            val text = view.text as Spannable

            Selection.setSelection(text, 0, text.length)
            assertEquals(
                "Intro\nName\tAmount\nsalt\ttwo g\nPepper\ta|b\nitem\nNested\ncell\nOutro",
                view.selectedTextWithTableCells(text)?.replace("\n\n", "\n")
            )

            // A selection that ends inside the first table only copies the rows it covers.
            val firstRow = text.indexOf('\u00a0')
            Selection.setSelection(text, text.indexOf("tro"), firstRow + 1)
            assertEquals("tro\n\nName\tAmount", view.selectedTextWithTableCells(text))

            Selection.setSelection(text, 0, "Intro".length)
            assertNull(view.selectedTextWithTableCells(text))
        }
    }

    @Test
    fun copyingFallsBackToTheRenderedTextWhenTableRowsCannotBeMatched() {
        instrumentation.runOnMainSync {
            val view = renderedMarkdownView()
            MarkdownRenderer(view.context).render(view, "| A |\n| --- |\n| b |")
            val text = view.text as Spannable
            view.tableRows = { listOf(listOf("A")) }
            Selection.setSelection(text, 0, text.length)

            assertNull(view.selectedTextWithTableCells(text))
        }
    }

    @Test
    fun tappingAResolvedLinkOpensItWhileTheNoteIsSelectable() {
        val expected = ResolvedNoteLink("target", null)
        var opened: ResolvedNoteLink? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = laidOutView("[[Target]]", resolve = { expected }, open = { opened = it })
            view.touch(offset = 3, durationMillis = 20)
        }

        assertEquals(expected, opened)
    }

    @Test
    fun tappingARelativeMarkdownNoteLinkOpensItsHeading() {
        val expected = ResolvedNoteLink("target", "Information")
        var resolved: InternalNoteLink? = null
        var opened: ResolvedNoteLink? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = laidOutView(
                "[QOwnNotes](QOwnNotes.md#Information)",
                resolve = {
                    resolved = it
                    expected
                },
                open = { opened = it }
            )
            view.touch(offset = 3, durationMillis = 20)
        }

        assertEquals("QOwnNotes", resolved?.noteName)
        assertEquals("Information", resolved?.heading)
        assertEquals(expected, opened)
    }

    @Test
    fun rerenderingATaskPreservesTheRenderedSelection() {
        instrumentation.runOnMainSync {
            val view = textView()
            val renderer = MarkdownRenderer(view.context)
            val markdown = "# Checklist\n\n- [ ] first\n- [ ] second"
            renderer.render(view, markdown)
            val start = view.text.indexOf("second")
            Selection.setSelection(view.text as Spannable, start, start + 6)

            renderer.render(view, toggleTaskListItem(markdown, 1)!!)

            assertEquals(start, view.selectionStart)
            assertEquals(start + 6, view.selectionEnd)
            assertEquals(
                "second",
                view.text.subSequence(view.selectionStart, view.selectionEnd).toString()
            )
        }
    }

    @Test
    fun rerenderingMarkdownDoesNotCreateASelection() {
        instrumentation.runOnMainSync {
            val view = textView()
            val renderer = MarkdownRenderer(view.context)
            renderer.render(view, "- [ ] task")
            Selection.removeSelection(view.text as Spannable)

            renderer.render(view, "- [x] task")

            assertEquals(-1, view.selectionStart)
            assertEquals(-1, view.selectionEnd)
        }
    }

    @Test
    fun rerenderingShorterMarkdownClampsTheRenderedSelection() {
        instrumentation.runOnMainSync {
            val view = textView()
            val renderer = MarkdownRenderer(view.context)
            renderer.render(view, "A longer note")
            Selection.setSelection(view.text as Spannable, 5, view.length())

            renderer.render(view, "Short")

            assertEquals(view.length(), view.selectionStart)
            assertEquals(view.length(), view.selectionEnd)
        }
    }

    @Test
    fun tappingARenderedCheckboxDispatchesItsTaskIndex() {
        var toggledTask = -1
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view = view,
                markdown = "- [ ] first\n- [x] second",
                onTaskToggle = { toggledTask = it }
            )
            view.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val text = view.text as Spanned
            val task = text.getSpans(0, text.length, TaskToggleSpan::class.java)
                .single { it.index == 1 }
            view.touchTask(task)
        }

        assertEquals(1, toggledTask)
    }

    @Test
    fun tappingANestedCheckboxTogglesThatNestedTask() {
        val markdown = "- [ ] first\n  - [ ] second\n    - [x] third\n- [ ] fourth"
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
        }

        // Tap each checkbox where it is actually drawn and check that its own task toggles.
        for (target in 0..3) {
            var toggledTask = -1
            instrumentation.runOnMainSync {
                MarkdownRenderer(view.context).render(
                    view = view,
                    markdown = markdown,
                    onTaskToggle = { toggledTask = it }
                )
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                val text = view.text as Spanned
                val task = text.getSpans(0, text.length, TaskToggleSpan::class.java)
                    .single { it.index == target }
                view.touchTask(task)
            }
            assertEquals(target, toggledTask)
        }
    }

    /** A press that is long enough to start a selection must not also follow the link under it. */
    @Test
    fun pressingALinkLongEnoughToSelectDoesNotOpenIt() {
        var opened: ResolvedNoteLink? = null
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = laidOutView(
                "[[Target]]",
                resolve = { ResolvedNoteLink("target", null) },
                open = { opened = it }
            )
            view.touch(
                offset = 3,
                durationMillis = ViewConfiguration.getLongPressTimeout().toLong() + 50
            )
        }

        assertNull(opened)
    }

    @Test
    fun findsRenderedHeadingPositionBySlug() {
        lateinit var view: AppCompatTextView
        var headingTop: Int? = null

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                "Introductory paragraph before the target.\n\n## Target heading\n\nBody"
            )
            view.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            headingTop = findHeadingTop(view, "target-heading")
        }

        assertNotNull(headingTop)
        assertTrue(headingTop!! > 0)
    }

    @Test
    fun encryptedPayloadIsRemovedBeforeRendering() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                """
                    # Visible
                    <!-- BEGIN ENCRYPTED TEXT --
                    ciphertext [[Secret]] ![tracker](https://example.com/tracker.png)
                    -- END ENCRYPTED TEXT -->
                """.trimIndent()
            )
        }

        val text = view.text as Spanned
        assertTrue(text.contains("Encrypted content is locked"))
        assertTrue(!text.contains("ciphertext"))
        assertEquals(0, text.getSpans(0, text.length, LinkSpan::class.java).size)
        assertEquals(0, text.getSpans(0, text.length, AsyncDrawableSpan::class.java).size)
    }

    @Test
    fun highlightsSupportedFencedCodeWithoutChangingItsText() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                "```kotlin\nval answer = 42 // highlighted\n```"
            )
        }

        val text = view.text as Spanned
        assertTrue(text.contains("val answer = 42 // highlighted"))
        assertTrue(text.getSpans(0, text.length, ForegroundColorSpan::class.java).isNotEmpty())
    }

    @Test
    fun dispatchesOnlyHttpsImagesToConfiguredHandler() {
        val requested = CountDownLatch(1)
        val requestCount = AtomicInteger()
        lateinit var renderer: MarkdownRenderer
        lateinit var view: AppCompatTextView
        val handler = object : SchemeHandler() {
            override fun supportedSchemes(): Collection<String> = listOf("https")

            override fun handle(raw: String, uri: Uri): ImageItem {
                requestCount.incrementAndGet()
                requested.countDown()
                return ImageItem.withResult(ColorDrawable(Color.BLUE))
            }
        }

        instrumentation.runOnMainSync {
            view = textView()
            renderer = MarkdownRenderer.forTest(view.context, handler)
            renderer.render(
                view,
                "![allowed](https://example.com/image.png)"
            )
        }
        assertFalse(requested.await(250, TimeUnit.MILLISECONDS))

        instrumentation.runOnMainSync {
            renderer.render(
                view,
                "![allowed](https://example.com/image.png) ![blocked](file:///sdcard/private.png)",
                loadRemoteImages = true
            )
        }

        assertTrue(requested.await(5, TimeUnit.SECONDS))
        Thread.sleep(250)
        assertEquals(1, requestCount.get())
    }

    @Test
    fun tappingLoadedImageUsesItsBitmapWithoutOpeningItsWrappingLink() {
        instrumentation.runOnMainSync {
            val view = textView()
            val bitmap = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
            val loaded = BitmapDrawable(view.resources, bitmap)
            loaded.setBounds(0, 0, 100, 80)
            var opened: NoteImage? = null
            var links = 0
            MarkdownRenderer(view.context).render(
                view,
                "[![photo](https://example.com/image.png)](https://example.com)",
                loadRemoteImages = true,
                onImageClick = { opened = it },
                onExternalLink = {
                    links++
                    true
                }
            )
            val text = view.text as Spannable
            val span = text.getSpans(0, text.length, AsyncDrawableSpan::class.java).single()
            span.drawable.setResult(loaded)
            span.drawable.initWithKnownDimensions(320, view.textSize)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            view.touch(text.getSpanStart(span), 50)
            assertTrue(opened?.bitmap === bitmap)
            assertEquals("photo", opened?.description)
            assertEquals(0, links)

            opened = null
            view.touch(text.getSpanStart(span), ViewConfiguration.getLongPressTimeout() + 100L)
            assertNull(opened)
            Selection.setSelection(text, 0, text.length)
            view.touch(text.getSpanStart(span), 50)
            assertNull(opened)
            Selection.removeSelection(text)
            // Tapping beside the image, on the same line, is not an image tap.
            view.touchAt(150f, view.layout.getLineBottom(0) - 40f)
            assertNull(opened)

            // Failed/loading images must not open the viewer or leak to an enclosing URL.
            span.drawable.setResult(ColorDrawable(Color.RED).apply { setBounds(0, 0, 100, 80) })
            view.touch(text.getSpanStart(span), 50)
            assertNull(opened)
            assertEquals(0, links)
        }
    }

    @Test
    fun tappedImageComesWithTheNotesOtherLoadedImagesInReadingOrder() {
        instrumentation.runOnMainSync {
            val view = textView()
            var opened: NoteImage? = null
            MarkdownRenderer(view.context).render(
                view,
                "![one](a.png)\n\n![loading](b.png)\n\n![three](c.png)\n",
                loadRemoteImages = true,
                onImageClick = { opened = it }
            )
            val text = view.text as Spannable
            val spans = text.getSpans(0, text.length, AsyncDrawableSpan::class.java)
                .sortedBy(text::getSpanStart)
            val bitmaps = listOf(0, 2).associateWith {
                Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
            }
            bitmaps.forEach { (index, bitmap) ->
                spans[index].drawable.setResult(
                    BitmapDrawable(view.resources, bitmap).apply { setBounds(0, 0, 100, 80) }
                )
            }
            spans.forEach { it.drawable.initWithKnownDimensions(320, view.textSize) }
            view.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)

            view.touch(text.getSpanStart(spans[2]), 50)

            val image = requireNotNull(opened)
            assertTrue(image.bitmap === bitmaps[2])
            assertEquals(listOf("one", "three"), image.gallery.map { it.description })
            assertEquals(listOf(0, 2), image.gallery.map { it.sourceIndex })
            assertTrue(image.gallery[1] === image)
            assertTrue(image.gallery[0].gallery === image.gallery)
        }
    }

    @Test
    fun matchesTappedImagesToTheirSourceButNotCodeTablesOrReferences() {
        instrumentation.runOnMainSync {
            val view = textView()
            // Inline image syntax in source order: front 0, code 1, one 2, cell 3, two 4.
            val markdown = "---\ntitle: ![front](f.png)\n---\n`![code](c.png)`\n\n" +
                "![one](a.png)\n\n![ref][r]\n\n| ![cell](t.png) |\n| --- |\n\n" +
                "[![two](b.png)](https://example.com)\n\n[r]: r.png\n"
            MarkdownRenderer(view.context).render(
                view,
                markdown,
                loadRemoteImages = true,
                onImageClick = {}
            )
            val text = view.text as Spannable
            val images = text.getSpans(0, text.length, NoteImageSpan::class.java)
                .sortedBy(text::getSpanStart)
            assertEquals(listOf(2, null, 4), images.map { it.sourceIndex() })
        }
    }

    @Test
    fun imagesStayUntappableWithoutAViewerSoTheirLinksStillOpen() {
        instrumentation.runOnMainSync {
            val view = textView()
            var links = 0
            MarkdownRenderer(view.context).render(
                view,
                "[![photo](https://example.com/image.png)](https://example.com)",
                loadRemoteImages = true,
                onExternalLink = {
                    links++
                    true
                }
            )
            val text = view.text as Spannable
            assertEquals(0, text.getSpans(0, text.length, NoteImageSpan::class.java).size)
            text.getSpans(0, text.length, LinkSpan::class.java).single().onClick(view)
            assertEquals(1, links)
        }
    }

    @Test
    fun showsRegisteredLocalImageWithoutRemoteNoteAndBlocksOthers() {
        val file = File(instrumentation.targetContext.cacheDir, "local-image-test.png")
        Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
            file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        lateinit var view: AppCompatTextView
        try {
            instrumentation.runOnMainSync {
                view = textView()
                MarkdownRenderer(view.context).render(
                    view,
                    "![photo](media/image-1.jpg) ![other](media/image-2.jpg)",
                    loadRemoteImages = true,
                    localImages = mapOf("media/image-1.jpg" to file)
                )
            }
            val spans = (view.text as Spanned).let {
                it.getSpans(0, it.length, AsyncDrawableSpan::class.java)
                    .sortedBy(it::getSpanStart)
            }
            assertEquals(2, spans.size)
            assertTrue(spans[0].drawable.destination.startsWith("$LOCAL_IMAGE_SCHEME:"))
            assertFalse(spans[1].drawable.destination.startsWith("$LOCAL_IMAGE_SCHEME:"))
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (!spans[0].drawable.hasResult() && SystemClock.uptimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue(spans[0].drawable.result is BitmapDrawable)
            assertEquals(4, (spans[0].drawable.result as BitmapDrawable).bitmap.width)
        } finally {
            file.delete()
        }
    }

    @Test
    fun detectsOnlySafeRemoteImagesOutsideEncryptedNotes() {
        val renderer = MarkdownRenderer(instrumentation.targetContext)

        assertTrue(renderer.hasRemoteImages("![image](https://example.com/image.png)"))
        assertFalse(renderer.hasRemoteImages("![image](http://example.com/image.png)"))
        assertFalse(
            renderer.hasRemoteImages(
                """
            <!-- BEGIN ENCRYPTED TEXT --
            ![image](https://example.com/private.png)
            -- END ENCRYPTED TEXT -->
                """.trimIndent()
            )
        )
    }

    @Test
    fun rendersQOwnNotesIndeterminateTasksWithoutChangingCode() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(
                view,
                """
                    - [ ] open
                    - [x] done
                    - [-] partial
                      - [-] nested
                    * [-] star
                    + [-] plus
                    1. [-] ordered

                    `- [-] inline code`

                    ```text
                    - [-] fenced code
                    ```
                """.trimIndent()
            )
        }

        val text = view.text as Spanned
        assertEquals(7, text.getSpans(0, text.length, TaskListSpan::class.java).size)
        assertEquals(5, text.getSpans(0, text.length, IndeterminateTaskSpan::class.java).size)
        assertTrue(text.contains("- [-] inline code"))
        assertTrue(text.contains("- [-] fenced code"))
    }

    @Test
    fun canonicalizesEncodedImageBeforeDispatch() {
        val destination = AtomicReference<String>()
        val requested = CountDownLatch(1)
        val handler = object : SchemeHandler() {
            override fun supportedSchemes(): Collection<String> = listOf("https")

            override fun handle(raw: String, uri: Uri): ImageItem {
                destination.set(raw)
                requested.countDown()
                return ImageItem.withResult(ColorDrawable(Color.BLUE))
            }
        }

        instrumentation.runOnMainSync {
            val view = textView()
            MarkdownRenderer.forTest(view.context, handler).render(
                view,
                "![encoded](<HTTPS://EXAMPLE.COM/a b.png?x=1&amp;y=2>)",
                loadRemoteImages = true
            )
        }

        assertTrue(requested.await(5, TimeUnit.SECONDS))
        assertEquals("https://example.com/a%20b.png?x=1&y=2", destination.get())
    }

    @Test
    fun stripsRawHtmlWithoutCreatingLinksOrImageRequests() {
        val requestCount = AtomicInteger()
        val handler = object : SchemeHandler() {
            override fun supportedSchemes(): Collection<String> = listOf("https")

            override fun handle(raw: String, uri: Uri): ImageItem {
                requestCount.incrementAndGet()
                return ImageItem.withResult(ColorDrawable(Color.BLUE))
            }
        }
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer.forTest(view.context, handler).render(
                view,
                """
                    before <b>safe</b> after

                    danger <script>![tracker](https://example.com/tracker.png)</script> tail

                    prefix <a href="https://example.com">plain label</a> suffix

                    <img src="https://example.com/raw.png">

                    `<script>literal code</script>`
                """.trimIndent(),
                loadRemoteImages = true
            )
        }

        Thread.sleep(250)
        val text = view.text as Spanned
        assertTrue(text.contains("before safe after"))
        assertTrue(text.contains("plain label"))
        assertTrue(text.contains("<script>literal code</script>"))
        assertFalse(text.contains("tracker"))
        assertFalse(text.contains("<b>"))
        assertEquals(0, text.getSpans(0, text.length, LinkSpan::class.java).size)
        assertEquals(0, text.getSpans(0, text.length, AsyncDrawableSpan::class.java).size)
        assertEquals(0, requestCount.get())
    }

    @Test
    fun doesNotLeakHtmlOnlyInputThroughRawFallback() {
        lateinit var view: AppCompatTextView

        instrumentation.runOnMainSync {
            view = textView()
            MarkdownRenderer(view.context).render(view, "<!-- private comment -->")
        }

        assertEquals("", view.text.toString())
    }

    private fun laidOutView(
        markdown: String,
        resolve: (InternalNoteLink) -> ResolvedNoteLink?,
        open: (ResolvedNoteLink) -> Unit
    ): AppCompatTextView = textView().also { view ->
        MarkdownRenderer(view.context).render(
            view = view,
            markdown = markdown,
            resolveInternalLink = resolve,
            onInternalLink = open
        )
        view.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    /**
     * Drives the view's movement method the way `TextView.onTouchEvent` does, because that is where
     * a rendered link is turned into a click.
     */
    private fun AppCompatTextView.touch(offset: Int, durationMillis: Long) {
        val line = layout.getLineForOffset(offset)
        val x = layout.getPrimaryHorizontal(offset) + totalPaddingLeft
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f + totalPaddingTop
        val downTime = SystemClock.uptimeMillis()
        listOf(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0),
            MotionEvent.obtain(
                downTime,
                downTime + durationMillis,
                MotionEvent.ACTION_UP,
                x,
                y,
                0
            )
        ).forEach { event ->
            movementMethod.onTouchEvent(this, text as Spannable, event)
            event.recycle()
        }
    }

    private fun AppCompatTextView.touchAt(x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            MotionEvent.obtain(
                downTime,
                downTime + 50,
                action,
                x + totalPaddingLeft,
                y + totalPaddingTop,
                0
            ).also { event ->
                movementMethod.onTouchEvent(this, text as Spannable, event)
                event.recycle()
            }
        }
    }

    /**
     * Taps where the checkbox is actually drawn: centered in the leading margin just before the
     * task's text. Using the text start (which includes every nested list indent) rather than the
     * paragraph edge is what makes this exercise nested checkboxes the way a user taps them.
     */
    private fun AppCompatTextView.touchTask(task: TaskToggleSpan) {
        val text = text as Spannable
        val start = text.getSpanStart(task)
        val line = layout.getLineForOffset(start)
        val x = layout.getPrimaryHorizontal(start) - task.leadingMargin / 2F + totalPaddingLeft
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2F + totalPaddingTop
        val time = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            MotionEvent.obtain(time, time + action, action, x, y, 0).also { event ->
                dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    private fun renderedMarkdownView() = RenderedMarkdownView(themedContext()).apply {
        layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun themedContext() = ContextThemeWrapper(
        instrumentation.targetContext,
        androidx.appcompat.R.style.Theme_AppCompat
    )

    private fun textView(): AppCompatTextView {
        val context = themedContext()
        return AppCompatTextView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }
}
