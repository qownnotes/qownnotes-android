package org.qownnotes.mobile.markdown

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Selection
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.util.Linkify
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatTextView
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.core.spans.HeadingSpan
import io.noties.markwon.core.spans.LinkSpan
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListItem
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.ext.tasklist.TaskListSpan
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.SchemeHandler
import io.noties.markwon.image.destination.ImageDestinationProcessor
import io.noties.markwon.linkify.LinkifyPlugin
import io.noties.markwon.movement.MovementMethodPlugin
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.Executors
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.Node
import org.commonmark.parser.Parser
import org.qownnotes.mobile.core.InternalNoteLink
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteListEntry
import org.qownnotes.mobile.core.ResolvedNoteLink
import org.qownnotes.mobile.core.isSafeExternalUrl
import org.qownnotes.mobile.core.parseLegacyNoteLink
import org.qownnotes.mobile.core.parseMarkdownNoteLink
import org.qownnotes.mobile.core.parseRelativeAttachmentLink
import org.qownnotes.mobile.core.parseWikiLink
import org.qownnotes.mobile.core.redactEncryptedMarkdown

class MarkdownRenderer private constructor(
    context: Context,
    imageSchemeHandler: SchemeHandler,
    private val attachmentSchemeHandler: NextcloudAttachmentSchemeHandler?
) {
    constructor(context: Context) : this(
        context,
        SafeHttpsImageSchemeHandler(context.applicationContext.resources),
        null
    )

    constructor(
        context: Context,
        httpClient: NextcloudAttachmentHttpClient
    ) : this(
        context,
        SafeHttpsImageSchemeHandler(context.applicationContext.resources),
        NextcloudAttachmentSchemeHandler(context.applicationContext.resources, httpClient)
    )

    private val applicationContext = context.applicationContext
    private val linkHandlers = WeakHashMap<AppCompatTextView, LinkHandlers>()
    private val taskDragControllers = WeakHashMap<AppCompatTextView, TaskDragController>()
    private val localImageSchemeHandler = LocalImageSchemeHandler(
        context.applicationContext.resources,
        attachmentSchemeHandler
    )
    private val attachmentDestinationProcessor =
        AttachmentDestinationProcessor(localImageSchemeHandler)
    private val mathPreview = MathPreviewPlugin(applicationContext)
    private val textMarkwon = createMarkwon()
    private val imageMarkwon = createMarkwon(imageSchemeHandler)

    internal companion object {
        private val IMAGE_EXECUTOR = Executors.newFixedThreadPool(2)

        fun forTest(context: Context, imageSchemeHandler: SchemeHandler): MarkdownRenderer =
            MarkdownRenderer(context, imageSchemeHandler, null)
    }

    suspend fun prepareNoteEmbeds(
        host: Note,
        accountNotes: List<NoteListEntry>,
        load: suspend (String) -> NoteEmbedSource?
    ): PreparedNoteEmbeds? = NoteEmbedBuilder(textMarkwon::parse, accountNotes, load) { id, title ->
        applicationContext.getString(id, title)
    }.build(host)

    fun render(
        view: AppCompatTextView,
        markdown: String,
        resolveInternalLink: (InternalNoteLink) -> ResolvedNoteLink? = { null },
        onInternalLink: (ResolvedNoteLink) -> Unit = {},
        onAttachmentLink: (String) -> Unit = {},
        onExternalLink: (String) -> Boolean = { false },
        onTaskToggle: ((Int) -> Unit)? = null,
        onTaskMove: ((taskIndex: Int, targetTaskIndex: Int) -> Unit)? = null,
        onTaskDelete: ((Int) -> Unit)? = null,
        taskDragColors: TaskDragColors? = null,
        taskDragAutoScroll: TaskDragAutoScroll? = null,
        heading: String? = null,
        onHeadingPositioned: (Int?) -> Unit = {},
        loadRemoteImages: Boolean = false,
        remoteId: Long? = null,
        accountName: String = "",
        attachmentApiPath: String = "/index.php/apps/notes/api/v1.4/attachment/",
        category: String = "",
        localImages: Map<String, File> = emptyMap(),
        onImageClick: ((NoteImage) -> Unit)? = null,
        noteEmbeds: PreparedNoteEmbeds? = null,
        onEmbeddedAttachmentLink: (localId: String, path: String) -> Unit = { _, _ -> },
        renderLatexMath: Boolean = true
    ) {
        val selectionStart = view.selectionStart
        val selectionEnd = view.selectionEnd
        val preview = noteEmbeds?.takeIf { it.hostContent == markdown }
        attachmentDestinationProcessor.setNoteContext(
            remoteId,
            attachmentApiPath,
            localImages,
            preview?.images.orEmpty()
        )
        attachmentSchemeHandler?.accountName = accountName
        linkHandlers[view] = LinkHandlers(
            resolveInternalLink,
            onInternalLink,
            onAttachmentLink,
            onExternalLink,
            category,
            preview?.links.orEmpty(),
            onEmbeddedAttachmentLink
        )
        // Reading a note includes taking text out of it, and copying needs a selection. This is
        // applied before the Markdown because `setTextIsSelectable` re-sets both the text and the
        // movement method, which would otherwise discard what the renderer just installed.
        view.enableTextSelection()
        val lockedMessage = applicationContext.getString(R.string.encrypted_content_locked)
        val encryption = redactEncryptedMarkdown(markdown, replacement = "")
        val safeMarkdown = if (encryption.blockCount > 0) {
            "> **$lockedMessage**"
        } else {
            encryption.markdown
        }
        val markwon = if (loadRemoteImages) imageMarkwon else textMarkwon
        val document = preview?.document ?: parseMathMarkdown(safeMarkdown.withoutFrontmatter()) {
            markwon.parse(it.withInternalLinks())
        }
        val origins = preview?.blockOrigins()
        markwon.setParsedMarkdown(
            view,
            mathPreview.render(renderLatexMath) {
                markwon.render(document)
            }
        )
        (view as? RenderedMarkdownView)?.tableRows = { renderedTableRows(document) }
        if (onImageClick != null) {
            // Matching images to their source takes another parse, so it waits for a tap.
            val sources = lazy {
                if (encryption.blockCount == 0) {
                    val hostImages = markwon.renderedImageSources(markdown)
                    if (origins == null) hostImages else origins.images.withHostSources(hostImages)
                } else {
                    null
                }
            }
            attachImageSpans(view, sources, onImageClick)
        }
        // Replacing the text reinitializes ArrowKeyMovementMethod's selection at offset zero.
        // TextView then brings that offset into view on its next pre-draw, scrolling a focused
        // checklist to the top. Keep the existing rendered offsets (not Markdown source offsets),
        // including the absence of a selection, instead of creating a new caret at the start.
        (view.text as? Spannable)?.let { text ->
            if (selectionStart >= 0 && selectionEnd >= 0) {
                Selection.setSelection(
                    text,
                    selectionStart.coerceAtMost(text.length),
                    selectionEnd.coerceAtMost(text.length)
                )
            } else {
                Selection.removeSelection(text)
            }
        }
        styleBrokenInternalLinks(view, linkHandlers.getValue(view))
        val taskSources = if (encryption.blockCount == 0 &&
            (onTaskToggle != null || onTaskMove != null || onTaskDelete != null)
        ) {
            val hostTasks = markwon.renderedTaskSources(encryption.markdown)
            if (origins == null) {
                hostTasks
            } else {
                origins.tasks.withHostSources(hostTasks.sourceIndices)?.let {
                    RenderedTaskSources(it, hostTasks.siblingGroups)
                }
            }
        } else {
            null
        }
        attachTaskToggleSpans(view, onTaskToggle, taskSources)
        if (onTaskMove != null || onTaskDelete != null || taskDragControllers.containsKey(view)) {
            taskDragControllers.getOrPut(view) { TaskDragController(view) }.attach(
                markdown = encryption.markdown,
                sources = taskSources,
                onMove = onTaskMove,
                onDelete = onTaskDelete,
                colors = taskDragColors ?: view.defaultTaskDragColors(),
                autoScroll = taskDragAutoScroll
            )
        }
        if (heading != null) {
            view.post { onHeadingPositioned(findHeadingTop(view, heading, origins?.headings)) }
        }
    }

    fun hasRemoteImages(markdown: String): Boolean {
        if (redactEncryptedMarkdown(markdown, replacement = "").blockCount > 0) return false
        var found = false
        val document = parseMathMarkdown(markdown.withoutFrontmatter(), imageDetectionParser::parse)
        sanitizeMarkdownHtml(document)
        document.accept(
            object : AbstractVisitor() {
                override fun visit(image: Image) {
                    val destination = attachmentDestinationProcessor.process(image.destination)
                    if (destination != BLOCKED_IMAGE_DESTINATION) found = true
                }
            }
        )
        return found
    }

    fun hasEncryptedContent(markdown: String): Boolean =
        redactEncryptedMarkdown(markdown, replacement = "").blockCount > 0

    private fun createMarkwon(imageSchemeHandler: SchemeHandler? = null): Markwon {
        val builder = Markwon.builder(applicationContext)
            .fallbackToRawInputWhenEmpty(false)
            .usePlugin(
                object : AbstractMarkwonPlugin() {
                    override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                        builder.syntaxHighlight(BoundedSyntaxHighlight(applicationContext))
                        builder.imageDestinationProcessor(attachmentDestinationProcessor)
                        builder.linkResolver { view, destination ->
                            when {
                                destination.startsWith(EMBED_SCHEME) -> {
                                    dispatchEmbedLink(view, destination)
                                }
                                destination.startsWith(WIKI_SCHEME) -> {
                                    dispatchInternalLink(view, destination)
                                }
                                parseLegacyNoteLink(destination) != null -> {
                                    dispatchInternalLink(view, destination)
                                }
                                parseMarkdownNoteLink(destination) != null -> {
                                    dispatchInternalLink(view, destination)
                                }
                                parseRelativeAttachmentLink(
                                    destination,
                                    (view as? AppCompatTextView)?.let {
                                        linkHandlers[it]?.category
                                    }.orEmpty()
                                ) != null -> {
                                    dispatchAttachmentLink(view, destination)
                                }
                                isSafeExternalUrl(
                                    destination
                                ) -> dispatchExternalLink(view, destination)
                            }
                        }
                    }
                }
            )
            .usePlugin(MovementMethodPlugin.create(SelectableLinkMovementMethod()))
            .usePlugin(MarkdownHtmlSanitizerPlugin())
            .usePlugin(mathPreview)
            .usePlugin(LinkifyPlugin.create(Linkify.WEB_URLS))
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(applicationContext))
            .usePlugin(IndeterminateTaskListPlugin(applicationContext))
            .usePlugin(TaskListPlugin.create(applicationContext))
        if (imageSchemeHandler != null) {
            builder.usePlugin(
                ImagesPlugin.create { images ->
                    images.removeSchemeHandler("http")
                    images.removeSchemeHandler("data")
                    images.addSchemeHandler(imageSchemeHandler)
                    attachmentSchemeHandler?.let { images.addSchemeHandler(it) }
                    images.addSchemeHandler(localImageSchemeHandler)
                    images.executorService(IMAGE_EXECUTOR)
                    images.errorHandler { _, _ -> blockedImageDrawable() }
                }
            )
        }
        return builder.build()
    }

    private fun dispatchInternalLink(view: android.view.View, destination: String) {
        val textView = view as? AppCompatTextView ?: return
        val handler = linkHandlers[textView] ?: return
        parseInternalLink(destination)?.let(handler.resolveInternal)?.let(handler.openInternal)
    }

    private fun dispatchEmbedLink(view: android.view.View, destination: String) {
        val handler = (view as? AppCompatTextView)?.let { linkHandlers[it] } ?: return
        when (val link = handler.embeds[destination]) {
            is EmbedLink.Internal -> link.target?.let(handler.openInternal)
            is EmbedLink.Attachment -> handler.openEmbeddedAttachment(link.localId, link.path)
            null -> Unit
        }
    }

    private fun dispatchAttachmentLink(view: android.view.View, destination: String) {
        val textView = view as? AppCompatTextView ?: return
        val handler = linkHandlers[textView] ?: return
        parseRelativeAttachmentLink(destination, handler.category)?.let(handler.openAttachment)
    }

    private fun dispatchExternalLink(view: android.view.View, destination: String) {
        val handler = (view as? AppCompatTextView)?.let { linkHandlers[it] }
        if (handler?.openExternal?.invoke(destination) != true) openExternal(destination)
    }

    private fun openExternal(destination: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(destination))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            applicationContext.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun blockedImageDrawable(): GradientDrawable {
        val size = (24 * applicationContext.resources.displayMetrics.density).toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.TRANSPARENT)
            setStroke((2 * applicationContext.resources.displayMetrics.density).toInt(), Color.RED)
            setSize(size, size)
        }
    }
}

/**
 * Rewrites image destinations for Markwon.
 *
 * HTTPS destinations pass through unchanged. Relative destinations (such as QOwnNotes `media/`
 * paths) are rewritten to `nextcloud-attachment:` URLs when a server URL and note ID are set,
 * allowing the [NextcloudAttachmentSchemeHandler] to fetch them via SSO authentication. Relative
 * destinations the application has a local file for, such as a captured photo that has not been
 * uploaded yet, are shown from that file instead.
 */
private class AttachmentDestinationProcessor(
    private val localImageSchemeHandler: LocalImageSchemeHandler
) : ImageDestinationProcessor() {
    @Volatile private var remoteId: Long? = null

    @Volatile private var attachmentApiPath: String = "/index.php/apps/notes/api/v1.4/attachment/"

    @Volatile private var localImages: Map<String, File> = emptyMap()

    @Volatile private var embedImages: Map<String, EmbedImage> = emptyMap()

    fun setNoteContext(
        remoteId: Long?,
        attachmentApiPath: String,
        localImages: Map<String, File>,
        embedImages: Map<String, EmbedImage>
    ) {
        this.remoteId = remoteId
        this.attachmentApiPath = attachmentApiPath
        this.localImages = localImages
        this.embedImages = embedImages
    }

    override fun process(destination: String): String {
        if (destination.startsWith(EMBED_SCHEME)) {
            val image = embedImages[destination] ?: return BLOCKED_IMAGE_DESTINATION
            return attachment(
                image.destination,
                image.source.note.remoteId,
                image.source.localImages
            )
        }
        if (destination == BLOCKED_IMAGE_DESTINATION) return destination
        canonicalSafeImageDestination(destination)?.let { return it }
        return attachment(destination, remoteId, localImages)
    }

    private fun attachment(
        destination: String,
        remoteId: Long?,
        localImages: Map<String, File>
    ): String {
        val remote = nextcloudAttachmentDestination(destination, remoteId, attachmentApiPath)
        localImages[destination]?.let { return localImageSchemeHandler.register(it, remote) }
        return remote ?: BLOCKED_IMAGE_DESTINATION
    }
}

internal fun nextcloudAttachmentDestination(
    destination: String,
    remoteId: Long?,
    attachmentApiPath: String = "/index.php/apps/notes/api/v1.4/attachment/"
): String? {
    if (remoteId == null || destination.isBlank() ||
        destination.startsWith("http://") ||
        destination.startsWith("https://") ||
        destination.startsWith("file://") ||
        destination.startsWith(ATTACHMENT_SCHEME)
    ) {
        return null
    }
    return "$ATTACHMENT_SCHEME:$attachmentApiPath$remoteId" +
        "?path=" + URLEncoder.encode(destination, StandardCharsets.UTF_8.name())
}

internal fun Spanned.renderedTaskSpans(): List<TaskListSpan> =
    getSpans(0, length, TaskListSpan::class.java)
        .sortedWith(compareBy({ getSpanStart(it) }, { getSpanEnd(it) }))

internal class TaskToggleSpan(val index: Int, val leadingMargin: Int, val toggle: (Int) -> Unit)

/**
 * Makes every rendered checkbox whose source line is known toggle that line. A checkbox is left
 * alone rather than risk toggling another task when the rendered tasks cannot be matched up.
 */
private fun attachTaskToggleSpans(
    view: AppCompatTextView,
    onTaskToggle: ((Int) -> Unit)?,
    sources: RenderedTaskSources?
) {
    if (onTaskToggle == null || sources == null) return
    val text = view.text as? Spannable ?: return
    val tasks = text.renderedTaskSpans()
    if (tasks.size != sources.sourceIndices.size) return
    tasks.forEachIndexed { renderedIndex, task ->
        val index = sources.sourceIndices[renderedIndex] ?: return@forEachIndexed
        text.setSpan(
            TaskToggleSpan(index, task.getLeadingMargin(true), onTaskToggle),
            text.getSpanStart(task),
            text.getSpanEnd(task),
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}

private fun attachImageSpans(
    view: AppCompatTextView,
    sources: Lazy<List<Int?>?>,
    onImageClick: (NoteImage) -> Unit
) {
    val text = view.text as? Spannable ?: return
    val images = text.getSpans(0, text.length, AsyncDrawableSpan::class.java)
        .sortedWith(compareBy({ text.getSpanStart(it) }, { text.getSpanEnd(it) }))
    images.forEachIndexed { rendered, image ->
        // An image is only matched to its source when the parse found exactly the rendered ones.
        val sourceIndex = { sources.value?.takeIf { it.size == images.size }?.get(rendered) }
        text.setSpan(
            NoteImageSpan(image, sourceIndex, onImageClick),
            text.getSpanStart(image),
            text.getSpanEnd(image),
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}

internal const val BLOCKED_IMAGE_DESTINATION = "qon-blocked-image:blocked"
internal const val EMBED_SCHEME = "qon-embed:"

private data class LinkHandlers(
    val resolveInternal: (InternalNoteLink) -> ResolvedNoteLink?,
    val openInternal: (ResolvedNoteLink) -> Unit,
    val openAttachment: (String) -> Unit,
    val openExternal: (String) -> Boolean,
    val category: String,
    val embeds: Map<String, EmbedLink>,
    val openEmbeddedAttachment: (String, String) -> Unit
)

/**
 * Turns the rendered note into selectable text once.
 *
 * `setTextIsSelectable` also makes the view focusable, clickable, and long-clickable and re-sets
 * its text, so it is applied only while the view is not selectable yet.
 */
private fun AppCompatTextView.enableTextSelection() {
    if (isTextSelectable) return
    setTextIsSelectable(true)
}

private fun styleBrokenInternalLinks(view: AppCompatTextView, handler: LinkHandlers) {
    val text = view.text as? Spannable ?: return
    text.getSpans(0, text.length, LinkSpan::class.java).forEach { span ->
        val embed = handler.embeds[span.link]
        if (embed is EmbedLink.Internal) {
            if (embed.target != null) return@forEach
        } else {
            val link = parseInternalLink(span.link) ?: return@forEach
            if (handler.resolveInternal(link) != null) return@forEach
        }
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        val flags = text.getSpanFlags(span)
        text.removeSpan(span)
        text.setSpan(BrokenInternalLinkSpan(view.brokenLinkColor()), start, end, flags)
    }
}

internal class BrokenInternalLinkSpan(private val color: Int) : CharacterStyle() {
    override fun updateDrawState(textPaint: TextPaint) {
        textPaint.color = color
        textPaint.isStrikeThruText = true
    }
}

internal fun findHeadingTop(
    view: AppCompatTextView,
    requestedHeading: String,
    hostHeadings: List<Boolean>? = null
): Int? {
    val text = view.text as? Spanned ?: return null
    val requestedSlug = requestedHeading.headingSlug()
    val spans = text.getSpans(0, text.length, HeadingSpan::class.java).sortedBy(text::getSpanStart)
    val candidates = if (hostHeadings == null) {
        spans
    } else {
        if (spans.size != hostHeadings.size) return null
        spans.filterIndexed { index, _ -> hostHeadings[index] }
    }
    val heading = candidates.firstOrNull { span ->
        text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString()
            .headingSlug() == requestedSlug
    } ?: return null
    val layout = view.layout ?: return null
    return layout.getLineTop(layout.getLineForOffset(text.getSpanStart(heading)))
}

internal fun parseInternalLink(
    destination: String,
    sourceCategory: String? = null
): InternalNoteLink? = if (destination.startsWith(WIKI_SCHEME)) {
    decodeWikiLink(destination)
} else {
    parseLegacyNoteLink(destination) ?: parseMarkdownNoteLink(destination, sourceCategory)
}

private fun AppCompatTextView.brokenLinkColor(): Int =
    themeColor(android.R.attr.colorError, Color.RED)

private fun AppCompatTextView.defaultTaskDragColors() = TaskDragColors(
    handle = currentTextColor,
    accent = themeColor(android.R.attr.colorAccent, currentTextColor),
    surface = themeColor(android.R.attr.colorBackground, Color.WHITE)
)

private fun AppCompatTextView.themeColor(attribute: Int, fallback: Int): Int {
    val value = TypedValue()
    if (!context.theme.resolveAttribute(attribute, value, true)) return fallback
    return if (value.resourceId != 0) context.getColor(value.resourceId) else value.data
}

internal fun String.headingSlug(): String = lowercase(Locale.ROOT).trim()
    .replace(Regex("[^\\p{L}\\p{N}\\s-]"), "")
    .replace(Regex("[\\s-]+"), "-")

internal fun String.withInternalLinks(): String {
    val processor = InternalLinkPreprocessor()
    var start = 0
    while (start < length) {
        val newline = indexOf('\n', start)
        val end = if (newline < 0) length else newline + 1
        processor.append(substring(start, end))
        start = end
    }
    return processor.result()
}

private class InternalLinkPreprocessor {
    private val output = StringBuilder()
    private var fenceCharacter: Char? = null
    private var fenceLength = 0
    private var codeDelimiterLength = 0

    fun append(line: String): InternalLinkPreprocessor {
        val fence = line.fenceMarker()
        if (fenceCharacter != null) {
            output.append(line)
            if (fence != null && fence.first == fenceCharacter && fence.second >= fenceLength &&
                line.dropWhile { it == ' ' }.drop(fence.second).isBlank()
            ) {
                fenceCharacter = null
                fenceLength = 0
            }
        } else if (fence != null) {
            fenceCharacter = fence.first
            fenceLength = fence.second
            output.append(line)
        } else {
            output.append(line.withInlineInternalLinks())
        }
        return this
    }

    fun result(): String = output.toString()

    private fun String.withInlineInternalLinks(): String {
        val output = StringBuilder(length)
        var index = 0
        var insideHtml = false
        while (index < length) {
            val character = this[index]
            if (character == '`' && !isEscaped(index)) {
                val runLength = countRun(index, '`')
                if (codeDelimiterLength == 0) {
                    codeDelimiterLength = runLength
                } else if (runLength == codeDelimiterLength) {
                    codeDelimiterLength = 0
                }
                output.append(this, index, index + runLength)
                index += runLength
                continue
            }
            if (codeDelimiterLength == 0) {
                if (character == '<') insideHtml = true
                if (!insideHtml && !isEscaped(index) && startsWith("[[", index) &&
                    getOrNull(index - 1) != '!'
                ) {
                    val end = indexOf("]]", index + 2)
                    if (end >= 0) {
                        val body = substring(index + 2, end)
                        val link = parseWikiLink(body)
                        if (link != null) {
                            val label = (
                                link.label ?: body.substringBefore(
                                    '|'
                                ).trim()
                                ).escapeMarkdownLabel()
                            output.append("[").append(label).append("](")
                                .append(encodeWikiLink(body)).append(")")
                            index = end + 2
                            continue
                        }
                    }
                }
                if (!insideHtml && startsWith("note://", index, ignoreCase = true) &&
                    (index == 0 || this[index - 1] !in "<(\"'")
                ) {
                    val end = indexOfFirst(index) { it.isWhitespace() || it in "<>\"')" }
                    val destination = substring(index, end)
                    if (parseLegacyNoteLink(destination) != null) {
                        output.append('<').append(destination).append('>')
                        index = end
                        continue
                    }
                }
                if (character == '>') insideHtml = false
            }
            output.append(character)
            index++
        }
        return output.toString()
    }
}

internal fun String.fenceMarker(): Pair<Char, Int>? {
    val trimmed = dropWhile { it == ' ' }.takeIf { length - it.length <= 3 } ?: return null
    val marker = trimmed.firstOrNull()?.takeIf { it == '`' || it == '~' } ?: return null
    val length = trimmed.countRun(0, marker)
    return if (length >= 3) marker to length else null
}

private fun String.countRun(start: Int, character: Char): Int {
    var end = start
    while (end < length && this[end] == character) end++
    return end - start
}

internal fun String.isEscaped(index: Int): Boolean {
    var slashCount = 0
    var cursor = index - 1
    while (cursor >= 0 && this[cursor] == '\\') {
        slashCount++
        cursor--
    }
    return slashCount % 2 == 1
}

private val imageDetectionParser = Parser.builder().build()

private fun String.indexOfFirst(start: Int, predicate: (Char) -> Boolean): Int {
    for (index in start until length) if (predicate(this[index])) return index
    return length
}

private fun String.escapeMarkdownLabel(): String =
    replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")

private fun encodeWikiLink(body: String): String =
    WIKI_SCHEME + Base64.getUrlEncoder().withoutPadding()
        .encodeToString(body.toByteArray(StandardCharsets.UTF_8))

internal fun decodeWikiMarkup(destination: String): String? {
    if (!destination.startsWith(WIKI_SCHEME)) return null
    return runCatching {
        String(
            Base64.getUrlDecoder().decode(destination.removePrefix(WIKI_SCHEME)),
            StandardCharsets.UTF_8
        )
    }.getOrNull()
}

private fun decodeWikiLink(destination: String): InternalNoteLink? =
    decodeWikiMarkup(destination)?.let(::parseWikiLink)

private const val WIKI_SCHEME = "qon-internal:wiki:"

internal fun String.withoutFrontmatter(): String {
    if (!startsWith("---\n")) return this
    val end = indexOf("\n---\n", startIndex = 4)
    return if (end < 0) this else substring(end + 5)
}

private data class BlockOrigins(
    val tasks: List<Boolean>,
    val images: List<Boolean>,
    val headings: List<Boolean>
)

private fun PreparedNoteEmbeds.blockOrigins(): BlockOrigins {
    val tasks = mutableListOf<Boolean>()
    val images = mutableListOf<Boolean>()
    val headings = mutableListOf<Boolean>()
    fun visit(node: Node, inHost: Boolean) {
        val host = inHost && node !in quotes
        when (node) {
            is TaskListItem -> tasks += host
            is Image -> if (!node.isInTable()) images += host
            is Heading -> headings += host
        }
        node.children().forEach { visit(it, host) }
    }
    visit(document, true)
    return BlockOrigins(tasks, images, headings)
}

/** Keep host actions attached only to proven host positions; embedded content is read-only. */
private fun List<Boolean>.withHostSources(indices: List<Int?>): List<Int?>? {
    if (count { it } != indices.size) return null
    var hostIndex = 0
    return map { if (it) indices[hostIndex++] else null }
}

fun toggleTaskListItem(markdown: String, taskIndex: Int): String? {
    val line = taskListStructure(markdown).taskLines.getOrNull(taskIndex) ?: return null
    var lineStart = markdown.bodyStartAfterFrontmatter()
    repeat(line) { lineStart = markdown.indexOf('\n', lineStart) + 1 }
    val lineEnd = markdown.indexOf('\n', lineStart).takeIf { it >= 0 } ?: markdown.length
    val task = TASK_LIST_MARKER.find(markdown.substring(lineStart, lineEnd)) ?: return null
    val marker = lineStart + task.groups[1]!!.range.first
    val toggled = if (markdown[marker] == 'x' || markdown[marker] == 'X') ' ' else 'x'
    return markdown.replaceRange(marker, marker + 1, toggled.toString())
}

internal fun String.bodyStartAfterFrontmatter(): Int {
    if (!startsWith("---\n")) return 0
    val end = indexOf("\n---\n", startIndex = 4)
    return if (end < 0) 0 else end + 5
}

/**
 * A task as the renderer sees it: at most four spaces before the box, which is followed by
 * whitespace and content. An empty `- [ ]` and `- [ ]text` are plain list items.
 */
internal val TASK_LIST_MARKER =
    Regex("^(?: {0,3}>[ \\t]?)*[ \\t]*(?:[-+*]|\\d+[.)])(?: {1,4}|\\t)\\[([ xX-])](?=[ \\t]+\\S)")
