package org.qownnotes.mobile.markdown

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.text.LineBreaker
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import android.view.ActionMode
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import android.widget.Toast
import androidx.appcompat.widget.AppCompatEditText
import io.noties.markwon.Markwon
import io.noties.markwon.editor.MarkwonEditor
import io.noties.markwon.editor.MarkwonEditorTextWatcher
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.qownnotes.mobile.core.InternalNoteLink
import org.qownnotes.mobile.core.ResolvedNoteLink

enum class MarkdownFormatAction {
    BOLD,
    ITALIC,
    STRIKETHROUGH,
    CODE,
    LINK,
    HEADING,
    BULLET,
    NUMBERED,
    TASK,
    QUOTE,
    INDENT,
    OUTDENT
}

data class MarkdownTextEdit(val text: String, val selectionStart: Int, val selectionEnd: Int)

fun insertMarkdownImage(
    source: String,
    selectionStart: Int,
    selectionEnd: Int,
    fallbackDescription: String,
    path: String
): MarkdownTextEdit {
    val start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
    val end = maxOf(selectionStart, selectionEnd).coerceIn(start, source.length)
    val description = source.substring(start, end).ifBlank { fallbackDescription }
        .replace("\r", " ")
        .replace("\n", " ")
        .replace("\\", "\\\\")
        .replace("[", "\\[")
        .replace("]", "\\]")
    val replacement = "![$description]($path)"
    val caret = start + replacement.length
    return MarkdownTextEdit(source.replaceRange(start, end, replacement), caret, caret)
}

fun supportsMarkdownSourceHighlighting(sourceLength: Int): Boolean =
    sourceLength <= MAX_HIGHLIGHTED_SOURCE_LENGTH

fun applyMarkdownFormat(
    source: String,
    selectionStart: Int,
    selectionEnd: Int,
    action: MarkdownFormatAction
): MarkdownTextEdit {
    val start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
    val end = maxOf(selectionStart, selectionEnd).coerceIn(start, source.length)
    val selected = source.substring(start, end)
    return when (action) {
        MarkdownFormatAction.BOLD -> source.wrap(start, end, "**", "**")
        MarkdownFormatAction.ITALIC -> source.wrap(start, end, "_", "_")
        MarkdownFormatAction.STRIKETHROUGH -> source.wrap(start, end, "~~", "~~")
        MarkdownFormatAction.CODE -> source.formatCode(start, end, selected)
        MarkdownFormatAction.LINK -> {
            val label = selected.ifEmpty { "text" }
            val replacement = "[$label](url)"
            MarkdownTextEdit(
                source.replaceRange(start, end, replacement),
                start + replacement.length - 4,
                start + replacement.length - 1
            )
        }
        MarkdownFormatAction.HEADING -> source.prefixLines(start, end, "# ")
        MarkdownFormatAction.BULLET -> source.prefixLines(start, end, "- ")
        MarkdownFormatAction.NUMBERED -> source.prefixLines(start, end, "1. ")
        MarkdownFormatAction.TASK -> source.prefixLines(start, end, "- [ ] ")
        MarkdownFormatAction.QUOTE -> source.prefixLines(start, end, "> ")
        MarkdownFormatAction.INDENT -> source.indentLines(start, end, outdent = false)
        MarkdownFormatAction.OUTDENT -> source.indentLines(start, end, outdent = true)
    }
}

/**
 * Makes the current or selected lines ATX headings of [level], replacing any heading marker they
 * already have, so the level can be changed without stacking markers. Level 0 removes the marker.
 */
fun applyMarkdownHeading(
    source: String,
    selectionStart: Int,
    selectionEnd: Int,
    level: Int
): MarkdownTextEdit {
    require(level in 0..MAX_HEADING_LEVEL) { "Heading level $level is out of range" }
    val start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
    val end = maxOf(selectionStart, selectionEnd).coerceIn(start, source.length)
    val lineStart = source.lastIndexOf('\n', maxOf(0, start - 1)).let { if (it < 0) 0 else it + 1 }
    val lastLineEnd = source.indexOf('\n', end).let { if (it < 0) source.length else it }
    val lineStarts = buildList {
        add(lineStart)
        for (index in lineStart until lastLineEnd) {
            if (source[index] == '\n' && index + 1 < lastLineEnd) add(index + 1)
        }
    }
    val prefix = if (level == 0) "" else "#".repeat(level) + " "
    val changes = lineStarts.map { offset ->
        val lineEnd = source.indexOf('\n', offset).let { if (it < 0) source.length else it }
        offset to (HEADING_MARKER.find(source.substring(offset, lineEnd))?.value?.length ?: 0)
    }
    val result = StringBuilder(source)
    changes.asReversed().forEach { (offset, removed) ->
        result.replace(offset, offset + removed, prefix)
    }
    // A position inside a replaced marker moves to the end of the new one.
    fun adjusted(position: Int): Int = position + changes.sumOf { (offset, removed) ->
        when {
            position < offset -> 0
            position >= offset + removed -> prefix.length - removed
            else -> offset + prefix.length - position
        }
    }
    return MarkdownTextEdit(result.toString(), adjusted(start), adjusted(end))
}

const val MAX_HEADING_LEVEL = 6

private val HEADING_MARKER = Regex("^ {0,3}#{1,6}(?:[ \\t]+|$)")

private fun String.indentLines(start: Int, end: Int, outdent: Boolean): MarkdownTextEdit {
    val lineStart = if (start == 0) 0 else lastIndexOf('\n', start - 1) + 1
    // A selection ending at the next line's start does not include that line.
    val lastSelectedOffset = if (end > start) end - 1 else end
    val lineStarts = buildList {
        add(lineStart)
        for (index in lineStart until lastSelectedOffset) {
            if (this@indentLines[index] == '\n') add(index + 1)
        }
    }
    val changes = lineStarts.map { offset ->
        val removed = if (outdent) {
            (offset until minOf(offset + 4, length)).takeWhile { this[it] == ' ' }.size
        } else {
            0
        }
        offset to removed
    }
    val result = StringBuilder(this)
    changes.asReversed().forEach { (offset, removed) ->
        if (outdent) result.delete(offset, offset + removed) else result.insert(offset, "    ")
    }
    fun adjustedSelection(position: Int): Int = position + changes.sumOf { (offset, removed) ->
        if (outdent) {
            -(position - offset).coerceIn(0, removed)
        } else if (offset <= position) {
            4
        } else {
            0
        }
    }
    return MarkdownTextEdit(result.toString(), adjustedSelection(start), adjustedSelection(end))
}

private fun String.wrap(start: Int, end: Int, before: String, after: String): MarkdownTextEdit {
    val replacement = before + substring(start, end) + after
    return MarkdownTextEdit(
        replaceRange(start, end, replacement),
        start + before.length,
        end + before.length
    )
}

private val CODE_LINE_BREAK = Regex("\\r\\n|[\\r\\n]")
private val CODE_FENCE_RUN = Regex("`{3,}")

private fun String.formatCode(start: Int, end: Int, selected: String): MarkdownTextEdit {
    val lineBreak = CODE_LINE_BREAK.find(selected)?.value ?: return wrap(start, end, "`", "`")
    // A backtick run in the selection must not close the new block.
    val longestRun = CODE_FENCE_RUN.findAll(selected).maxOfOrNull { it.value.length } ?: 2
    val fence = "`".repeat(longestRun + 1)
    val beforeFence = if (start > 0 && this[start - 1] !in "\r\n") lineBreak else ""
    val beforeClosing = if (selected.last() !in "\r\n") lineBreak else ""
    val afterFence = if (end < length && this[end] !in "\r\n") lineBreak else ""
    return wrap(start, end, "$beforeFence$fence$lineBreak", "$beforeClosing$fence$afterFence")
}

private fun String.prefixLines(start: Int, end: Int, prefix: String): MarkdownTextEdit {
    val lineStart = lastIndexOf('\n', maxOf(0, start - 1)).let { if (it < 0) 0 else it + 1 }
    val lineEnd = indexOf('\n', end).let { if (it < 0) length else it }
    val lineStarts = buildList {
        add(lineStart)
        for (index in lineStart until lineEnd) {
            if (this@prefixLines[index] == '\n' && index + 1 < lineEnd) add(index + 1)
        }
    }
    val result = StringBuilder(this)
    lineStarts.asReversed().forEach { result.insert(it, prefix) }
    return MarkdownTextEdit(
        result.toString(),
        start + lineStarts.count { it <= start } * prefix.length,
        end + lineStarts.count { it <= end } * prefix.length
    )
}

internal fun applyMarkdownNewline(source: String, newlineOffset: Int): MarkdownTextEdit? {
    if (newlineOffset !in source.indices || source[newlineOffset] != '\n') return null
    val listEdit = continueMarkdownList(source, newlineOffset)
    // An empty list item has already been removed, including its marker's trailing space.
    if (listEdit != null && listEdit.selectionStart <= newlineOffset) return listEdit
    if (source.getOrNull(newlineOffset - 1) != ' ' ||
        source.getOrNull(newlineOffset - 2) == ' '
    ) {
        return listEdit
    }

    // Two or more spaces are an intentional Markdown hard break. Only remove a lone space.
    val text = (listEdit?.text ?: source).removeRange(newlineOffset - 1, newlineOffset)
    val caret = (listEdit?.selectionStart ?: (newlineOffset + 1)) - 1
    return MarkdownTextEdit(text, caret, caret)
}

fun continueMarkdownList(source: String, newlineOffset: Int): MarkdownTextEdit? {
    if (newlineOffset !in source.indices || source[newlineOffset] != '\n') return null
    val lineStart = source.lastIndexOf('\n', newlineOffset - 1).let { if (it < 0) 0 else it + 1 }
    if (source.isInsideFence(lineStart)) return null
    val line = source.substring(lineStart, newlineOffset).removeSuffix("\r")
    if (line.isEmpty()) {
        val nextLineStart = newlineOffset + 1
        val nextLineEnd = source.indexOf('\n', nextLineStart).let {
            if (it < 0) source.length else it
        }
        val nextLine = source.substring(nextLineStart, nextLineEnd).removeSuffix("\r")
        val nextUnordered = UNORDERED_LIST.matchEntire(nextLine)
        val nextOrdered = ORDERED_LIST.matchEntire(nextLine)
        val prefix = nextUnordered?.let { it.unorderedListPrefix() }
            ?: nextOrdered?.let {
                it.groupValues[1] + it.groupValues[2] + it.groupValues[3] + it.groupValues[4]
            }
            ?: return null
        val text = source.substring(0, newlineOffset) + prefix + source.substring(newlineOffset)
        val caret = newlineOffset + prefix.length
        return MarkdownTextEdit(text, caret, caret)
    }
    val unordered = UNORDERED_LIST.matchEntire(line)
    val ordered = ORDERED_LIST.matchEntire(line)
    val content = unordered?.groupValues?.get(6) ?: ordered?.groupValues?.get(5) ?: return null
    if (content.isBlank()) {
        val text = source.removeRange(lineStart, newlineOffset)
        return MarkdownTextEdit(text, lineStart + 1, lineStart + 1)
    }
    val prefix = if (unordered != null) {
        unordered.unorderedListPrefix()
    } else {
        val match = requireNotNull(ordered)
        val nextNumber = match.groupValues[2].toLongOrNull()?.plus(1) ?: return null
        match.groupValues[1] + nextNumber + match.groupValues[3] + match.groupValues[4]
    }
    val insertionPoint = newlineOffset + 1
    val text = source.substring(0, insertionPoint) + prefix + source.substring(insertionPoint)
    val caret = insertionPoint + prefix.length
    return MarkdownTextEdit(text, caret, caret)
}

private fun MatchResult.unorderedListPrefix(): String =
    groupValues[1] + groupValues[2] + groupValues[3] +
        if (groupValues[4].isEmpty()) "" else "[ ]${groupValues[5]}"

private fun String.isInsideFence(beforeOffset: Int): Boolean {
    var fence: Char? = null
    substring(0, beforeOffset).lineSequence().forEach { line ->
        val marker = FENCE.matchEntire(line)?.groupValues?.get(1) ?: return@forEach
        if (fence == null) {
            fence = marker.first()
        } else if (fence == marker.first()) {
            fence = null
        }
    }
    return fence != null
}

private val UNORDERED_LIST = Regex("^([ \\t]*)([-+*])([ \\t]+)(?:\\[([ xX-])]([ \\t]+))?(.*)$")
private val ORDERED_LIST = Regex("^([ \\t]*)(\\d+)([.)])([ \\t]+)(.*)$")
private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})(?:[^`]*)$")

class MarkdownEditText @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatEditText(context, attrs) {
    var onSelectionChanged: ((Int, Int) -> Unit)? = null
    var onVerticalScrollChanged: ((value: Int, range: Int) -> Unit)? = null
        set(value) {
            field = value
            post(::reportVerticalScroll)
        }

    /** Set and read only on the thread that owns the view, through [onViewThread]. */
    private var inputFocusRequest: Runnable? = null

    // The view hierarchy may only be touched from the thread that created it, which is the thread
    // constructing this view.
    private val viewThread = Handler(Looper.myLooper() ?: Looper.getMainLooper())
    internal var loadLinkTitle: (String) -> FetchedLink = LinkTitleFetcher()::fetch
    internal var linkTitleTaskExecutor: Executor = linkTitleExecutor
    internal var clipboardWebUrlProvider: () -> String? = ::readClipboardWebUrl

    /** Reads the clipboard only when the writer explicitly opens the link dialog. */
    fun clipboardWebUrl(): String? = clipboardWebUrlProvider()
    private var attachmentGeneration = 0
    private val verticalFling = OverScroller(context)
    private val flingDetector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean = true

                override fun onFling(
                    down: MotionEvent?,
                    up: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    if (kotlin.math.abs(velocityY) <= kotlin.math.abs(velocityX)) return false
                    val range = verticalScrollRange()
                    if (range == 0) return false
                    verticalFling.fling(
                        0,
                        scrollY,
                        0,
                        -velocityY.toInt(),
                        0,
                        0,
                        0,
                        range
                    )
                    postInvalidateOnAnimation()
                    return true
                }
            }
        )

    /**
     * Invoked before an edit the writer did not type, such as a formatting action, so that an undo
     * history can close the current group and make that edit a single step.
     */
    var onEditBoundary: (() -> Unit)? = null

    var resolveNoteEmbed: ((InternalNoteLink) -> ResolvedNoteLink?)? = null
    var onOpenNoteEmbed: ((ResolvedNoteLink) -> Unit)? = null
    private var controlClickEmbed: ResolvedNoteLink? = null

    private fun embedAt(offset: Int): ResolvedNoteLink? {
        val resolve = resolveNoteEmbed ?: return null
        val source = text?.toString() ?: return null
        return noteEmbedSyntax(source).firstOrNull { offset in it.range }?.link?.let(resolve)
    }

    private val markdownLinkActionModeCallback =
        object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode?, menu: Menu): Boolean {
                if (clipboardWebUrlProvider() != null) {
                    menu.add(
                        Menu.NONE,
                        R.id.paste_as_markdown_link,
                        Menu.NONE,
                        R.string.paste_as_markdown_link
                    ).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                if (embedAt(selectionStart) != null && onOpenNoteEmbed != null) {
                    menu.add(
                        Menu.NONE,
                        R.id.open_embed_source,
                        Menu.NONE,
                        R.string.open_embed_source
                    ).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem): Boolean {
                if (item.itemId == R.id.open_embed_source) {
                    val target = embedAt(selectionStart) ?: return false
                    val open = onOpenNoteEmbed ?: return false
                    mode?.finish()
                    open(target)
                    return true
                }
                if (item.itemId != R.id.paste_as_markdown_link) return false
                val handled = pasteClipboardUrlAsMarkdownLink()
                if (handled) mode?.finish()
                return handled
            }

            override fun onDestroyActionMode(mode: ActionMode?) = Unit
        }

    init {
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
        setHorizontallyScrolling(false)
        breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        // `AppCompatEditText` takes its default style from the AppCompat `editTextStyle` theme
        // attribute. A host theme that is not an AppCompat descendant leaves that attribute
        // undefined, so `Widget.AppCompat.EditText` is never applied and the view stays
        // non-focusable in touch mode: tapping it would never show a cursor or the keyboard.
        // These flags make interactive editing independent of the hosting theme.
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        isLongClickable = true
        isCursorVisible = true
        showSoftInputOnFocus = true
        // The editor fills a Compose surface that already supplies padding and background.
        background = null
        isVerticalScrollBarEnabled = true
        customSelectionActionModeCallback = markdownLinkActionModeCallback
        customInsertionActionModeCallback = markdownLinkActionModeCallback
    }

    /** Gives the editor input focus and asks the input method to open. */
    fun focusForInput() = onViewThread {
        cancelInputFocusRequest()
        val request = Runnable {
            inputFocusRequest = null
            if (isFocused || requestFocus()) {
                inputMethodManager()?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        if (isAttachedToWindow && hasWindowFocus()) {
            request.run()
        } else {
            // A detached view has no handler, so `post` holds the request until it is attached.
            inputFocusRequest = request
            post(request)
        }
    }

    /** Releases input focus and hides the input method when editing stops. */
    fun releaseInputFocus() = onViewThread {
        cancelInputFocusRequest()
        inputMethodManager()?.hideSoftInputFromWindow(windowToken, 0)
        clearFocus()
    }

    private fun cancelInputFocusRequest() {
        inputFocusRequest?.let(::removeCallbacks)
        inputFocusRequest = null
    }

    /**
     * Runs [action] on the thread that owns this view, immediately when the caller is already on
     * it.
     *
     * Focus and input-method calls are made from coroutine callbacks, and a coroutine resumes on
     * whichever thread completed the call it awaited: Room finishes its queries and transactions
     * on its own executor. Touching a view from any other thread throws, so the view brings itself
     * back rather than trusting every caller to.
     */
    private fun onViewThread(action: () -> Unit) {
        if (Looper.myLooper() == viewThread.looper) action() else viewThread.post(action)
    }

    fun applyFormat(action: MarkdownFormatAction) {
        val editable = text ?: return
        onEditBoundary?.invoke()
        val source = editable.toString()
        val edit = applyMarkdownFormat(
            source,
            selectionStart.coerceAtLeast(0),
            selectionEnd.coerceAtLeast(0),
            action
        )
        // Replace only the changed range so undo history, spans, and any in-progress input-method
        // composition outside that range survive the formatting action.
        replaceChangedRange(editable, source, edit.text)
        setSelection(
            edit.selectionStart.coerceIn(0, editable.length),
            edit.selectionEnd.coerceIn(0, editable.length)
        )
    }

    /** Sets the heading level of the current or selected lines; 0 makes them normal text. */
    fun applyHeading(level: Int) {
        val editable = text ?: return
        onEditBoundary?.invoke()
        val source = editable.toString()
        val edit = applyMarkdownHeading(
            source,
            selectionStart.coerceAtLeast(0),
            selectionEnd.coerceAtLeast(0),
            level
        )
        replaceChangedRange(editable, source, edit.text)
        setSelection(
            edit.selectionStart.coerceIn(0, editable.length),
            edit.selectionEnd.coerceIn(0, editable.length)
        )
    }

    fun insertImage(description: String, path: String) {
        val editable = text ?: return
        onEditBoundary?.invoke()
        val source = editable.toString()
        val edit = insertMarkdownImage(
            source,
            selectionStart.coerceAtLeast(0),
            selectionEnd.coerceAtLeast(0),
            description,
            path
        )
        replaceChangedRange(editable, source, edit.text)
        setSelection(edit.selectionStart)
    }

    /** Applies a source replacement as one undoable change, preserving selection outside it. */
    fun replaceSource(source: String) {
        val editable = text ?: return
        if (editable.toString() == source) return
        onEditBoundary?.invoke()
        replaceChangedRange(editable, editable.toString(), source)
        resetInputMethod()
    }

    /** Inserts at the caret, or replaces the selected source as one undoable action. */
    fun insertText(value: String) {
        val editable = text ?: return
        onEditBoundary?.invoke()
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, editable.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, editable.length)
        editable.replace(start, end, value)
        setSelection(start + value.length)
        resetInputMethod()
    }

    fun insertNoteEmbed(markup: String) {
        val source = text ?: return
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, source.length)
        val afterBlankLine = start >= 2 && source[start - 2] == '\n' && source[start - 1] == '\n'
        val before = when {
            start == 0 || afterBlankLine -> ""
            source[start - 1] == '\n' -> "\n"
            else -> "\n\n"
        }
        val after = when {
            end == source.length || source[end] == '\n' -> "\n"
            else -> "\n\n"
        }
        insertText(before + markup + after)
    }

    internal fun pasteClipboardUrlAsMarkdownLink(): Boolean {
        val url = clipboardWebUrlProvider() ?: return false
        val source = text?.toString() ?: return false
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, source.length)
        val expectedAttachmentGeneration = attachmentGeneration
        linkTitleTaskExecutor.execute {
            val fetched = runCatching { loadLinkTitle(url) }
            viewThread.post {
                if (
                    attachmentGeneration != expectedAttachmentGeneration ||
                    text?.toString() != source
                ) {
                    return@post
                }
                fetched.onSuccess { link ->
                    val editable = text ?: return@onSuccess
                    onEditBoundary?.invoke()
                    val replacement = markdownLink(link.title, link.url)
                    editable.replace(start, end, replacement)
                    setSelection(start + replacement.length)
                    resetInputMethod()
                }.onFailure {
                    Toast.makeText(
                        context,
                        R.string.paste_markdown_link_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        return true
    }

    /**
     * Tells the input method to read the editor again, after the text moved underneath whatever it
     * was composing.
     */
    fun resetInputMethod() {
        inputMethodManager()?.restartInput(this)
    }

    fun scrollVerticallyTo(value: Int) {
        scrollTo(scrollX, value.coerceIn(0, verticalScrollRange()))
    }

    fun optimizeForLargeDocument() {
        inputType = inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val control = event.metaState and KeyEvent.META_CTRL_ON != 0
        if (event.actionMasked == MotionEvent.ACTION_DOWN && control &&
            onOpenNoteEmbed != null
        ) {
            controlClickEmbed = embedAt(getOffsetForPosition(event.x, event.y))
            if (controlClickEmbed != null) return true
        } else if (controlClickEmbed != null) {
            val target = controlClickEmbed
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    controlClickEmbed = null
                    if (control &&
                        target == embedAt(getOffsetForPosition(event.x, event.y))
                    ) {
                        target?.let { onOpenNoteEmbed?.invoke(it) }
                    }
                }
                MotionEvent.ACTION_CANCEL -> controlClickEmbed = null
            }
            return true
        }
        flingDetector.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        attachmentGeneration++
        super.onDetachedFromWindow()
    }

    override fun computeScroll() {
        super.computeScroll()
        if (verticalFling.computeScrollOffset()) {
            scrollTo(scrollX, verticalFling.currY)
            postInvalidateOnAnimation()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        reportVerticalScroll()
    }

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        reportVerticalScroll()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelectionChanged?.invoke(selStart, selEnd)
    }

    private fun inputMethodManager() =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private fun readClipboardWebUrl(): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount != 1) return null
        return clip.getItemAt(0).text?.toString()?.let(::canonicalSafeWebUrl)
    }

    private fun reportVerticalScroll() {
        onVerticalScrollChanged?.invoke(scrollY, verticalScrollRange())
    }

    private fun verticalScrollRange(): Int {
        val textLayout = layout ?: return 0
        val contentBottom = textLayout.getLineBottom(textLayout.lineCount - 1)
        return (contentBottom + totalPaddingTop + totalPaddingBottom - height).coerceAtLeast(0)
    }

    private companion object {
        val linkTitleExecutor = Executors.newFixedThreadPool(2)
    }
}

internal fun replaceChangedRange(target: Editable, before: String, after: String) {
    if (before == after) return
    val shortest = minOf(before.length, after.length)
    var prefix = 0
    while (prefix < shortest && before[prefix] == after[prefix]) prefix++
    var suffix = 0
    while (
        suffix < shortest - prefix &&
        before[before.length - 1 - suffix] == after[after.length - 1 - suffix]
    ) {
        suffix++
    }
    target.replace(prefix, before.length - suffix, after.substring(prefix, after.length - suffix))
}

class MarkdownEditorBinding(
    context: Context,
    private val editText: MarkdownEditText,
    private val onHistoryChanged: (canUndo: Boolean, canRedo: Boolean) -> Unit = { _, _ -> },
    noteEmbedsEnabled: Boolean = true,
    onSourceChanged: (String) -> Unit
) : AutoCloseable {
    private val history = TextEditHistory()
    private var replaying = false
    private var replaced = ""
    private val markwon =
        Markwon.builder(context)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(context))
            .usePlugin(TaskListPlugin.create(context))
            .build()

    // Full-document span updates are prohibitively expensive for large editable text. Preserve
    // responsive, exact source editing there instead of letting decoration block input.
    val sourceHighlightingEnabled = supportsMarkdownSourceHighlighting(editText.length())
    private val highlightWatcher = if (sourceHighlightingEnabled) {
        MarkwonEditorTextWatcher.withPreRender(
            MarkwonEditor.create(markwon),
            highlightExecutor,
            editText
        )
    } else {
        null
    }
    private val sourceWatcher =
        object : TextWatcher {
            override fun beforeTextChanged(
                source: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) = Unit

            override fun onTextChanged(source: CharSequence?, start: Int, before: Int, count: Int) {
                onSourceChanged(source?.toString().orEmpty())
            }

            override fun afterTextChanged(source: Editable?) = Unit
        }
    private val listContinuationWatcher = ListContinuationWatcher(editText)
    private val supplementalSyntaxWatcher = if (sourceHighlightingEnabled) {
        SupplementalSyntaxWatcher(editText, delayedSupplementalHighlightExecutor, noteEmbedsEnabled)
    } else {
        null
    }

    /**
     * Records what the writer changes. Highlighting only adds spans, which does not reach a
     * `TextWatcher`, so the history sees genuine text changes and nothing else.
     */
    private val historyWatcher =
        object : TextWatcher {
            override fun beforeTextChanged(
                source: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {
                if (!replaying) replaced = source.textAt(start, count)
            }

            override fun onTextChanged(source: CharSequence?, start: Int, before: Int, count: Int) {
                if (replaying) return
                history.record(TextEdit(start, replaced, source.textAt(start, count)))
                publishHistory()
            }

            override fun afterTextChanged(source: Editable?) = Unit
        }

    val canUndo: Boolean get() = history.canUndo

    val canRedo: Boolean get() = history.canRedo

    fun refreshSupplementalHighlighting() {
        supplementalSyntaxWatcher?.afterTextChanged(editText.text)
    }

    init {
        if (!sourceHighlightingEnabled) editText.optimizeForLargeDocument()
        // Recorded before the other watchers run, so the history holds the change even if
        // highlighting a pathological note fails.
        editText.addTextChangedListener(historyWatcher)
        editText.addTextChangedListener(listContinuationWatcher)
        highlightWatcher?.let(editText::addTextChangedListener)
        editText.addTextChangedListener(sourceWatcher)
        supplementalSyntaxWatcher?.let(editText::addTextChangedListener)
        editText.onEditBoundary = history::breakGroup
        // The app populates the view before attaching this binding, so the watchers do not see
        // that initial change. Highlight the existing source without creating an undo entry or
        // reporting it as a user edit.
        highlightWatcher?.afterTextChanged(editText.text)
        supplementalSyntaxWatcher?.afterTextChanged(editText.text)
        publishHistory()
    }

    /** Reverses the last change, and reports whether there was one. */
    fun undo(): Boolean {
        val edit = history.undo() ?: return false
        return replay(edit.start, edit.after, edit.before)
    }

    /** Reapplies the last reversed change, and reports whether there was one. */
    fun redo(): Boolean {
        val edit = history.redo() ?: return false
        return replay(edit.start, edit.before, edit.after)
    }

    override fun close() {
        editText.onEditBoundary = null
        editText.removeTextChangedListener(historyWatcher)
        editText.removeTextChangedListener(listContinuationWatcher)
        editText.removeTextChangedListener(sourceWatcher)
        highlightWatcher?.let(editText::removeTextChangedListener)
        supplementalSyntaxWatcher?.let(editText::removeTextChangedListener)
        supplementalSyntaxWatcher?.close()
    }

    private fun replay(start: Int, remove: String, insert: String): Boolean {
        val editable = editText.text ?: return false
        val end = start + remove.length
        if (start < 0 || end > editable.length || editable.textAt(start, remove.length) != remove) {
            // The text no longer holds what the history says was there, and replacing a range that
            // now contains something else would destroy content. Forget the history instead.
            history.clear()
            publishHistory()
            return false
        }
        replaying = true
        try {
            // An input method composing over the replaced range would otherwise go on composing
            // over text that is no longer there.
            BaseInputConnection.removeComposingSpans(editable)
            editable.replace(start, end, insert)
            editText.setSelection((start + insert.length).coerceIn(0, editText.length()))
        } finally {
            replaying = false
        }
        editText.resetInputMethod()
        publishHistory()
        return true
    }

    private fun publishHistory() = onHistoryChanged(history.canUndo, history.canRedo)

    private fun CharSequence?.textAt(start: Int, count: Int): String {
        this ?: return ""
        val from = start.coerceIn(0, length)
        return subSequence(from, (from + count).coerceIn(from, length)).toString()
    }

    private companion object {
        val highlightExecutor = Executors.newFixedThreadPool(2)
        val supplementalHighlightExecutor = Executors.newSingleThreadScheduledExecutor()
        val delayedSupplementalHighlightExecutor = Executor { task ->
            supplementalHighlightExecutor.schedule(task, 250, TimeUnit.MILLISECONDS)
        }
    }
}

// Link- and task-heavy notes around 60 KiB already make full-document span updates stall input.
// Use the plain-source drawing path before reaching that size, not only for 100 KiB notes.
private const val MAX_HIGHLIGHTED_SOURCE_LENGTH = 32 * 1024

private class ListContinuationWatcher(private val editText: MarkdownEditText) : TextWatcher {
    private var newlineOffset: Int? = null
    private var applying = false

    override fun beforeTextChanged(source: CharSequence?, start: Int, count: Int, after: Int) = Unit

    override fun onTextChanged(source: CharSequence?, start: Int, before: Int, count: Int) {
        newlineOffset =
            if (!applying && before == 0 && count == 1 && source?.getOrNull(start) == '\n') {
                start
            } else {
                null
            }
    }

    override fun afterTextChanged(source: Editable?) {
        source ?: return
        val offset = newlineOffset ?: return
        newlineOffset = null
        val edit = applyMarkdownNewline(source.toString(), offset) ?: return
        applying = true
        try {
            replaceChangedRange(source, source.toString(), edit.text)
            editText.setSelection(edit.selectionStart, edit.selectionEnd)
            // Some input methods update the selection after TextWatchers return, using the
            // position where they inserted Return. Restore the caret after that update so a
            // second Return acts on the continued empty item rather than before its marker.
            if (editText.isAttachedToWindow) {
                editText.post {
                    if (editText.text?.toString() == edit.text) {
                        editText.setSelection(edit.selectionStart, edit.selectionEnd)
                    }
                }
            }
        } finally {
            applying = false
        }
    }
}

internal enum class MarkdownSyntax {
    HEADING,
    EMPHASIS,
    STRIKETHROUGH,
    LIST,
    TASK,
    BLOCKQUOTE,
    CODE,
    LINK,
    IMAGE,
    TABLE,
    WIKI_LINK,
    NOTE_EMBED,
    MATH,
    FRONTMATTER,
    COMMENT
}

internal class SupplementalSyntaxSpan(val syntax: MarkdownSyntax, broken: Boolean = false) :
    ForegroundColorSpan(if (broken) Color.rgb(190, 67, 67) else Color.rgb(92, 107, 192))

internal data class SupplementalSyntaxRange(
    val syntax: MarkdownSyntax,
    val start: Int,
    val end: Int,
    val embedLink: InternalNoteLink? = null
)

private val supplementalSyntaxPatterns = listOf(
    MarkdownSyntax.FRONTMATTER to
        Regex("\\A---(?:\\r?\\n)[\\s\\S]*?(?:\\r?\\n)---(?=\\r?\\n|$)"),
    MarkdownSyntax.COMMENT to Regex("<!--[\\s\\S]*?-->"),
    MarkdownSyntax.WIKI_LINK to Regex("(?<!!)\\[\\[[^]\\r\\n]+]]"),
    MarkdownSyntax.HEADING to Regex("(?m)^ {0,3}(?:#{1,6}(?=\\s)|(?:=+|-+)\\s*$)"),
    MarkdownSyntax.EMPHASIS to
        Regex(
            "(?<!\\*)\\*{1,3}(?=\\S)|(?<=\\S)\\*{1,3}(?!\\*)|" +
                "(?<!_)_{1,3}(?=\\S)|(?<=\\S)_{1,3}(?!_)"
        ),
    MarkdownSyntax.STRIKETHROUGH to Regex("~~"),
    MarkdownSyntax.LIST to Regex("(?m)^\\s*(?:[-+*]|\\d+[.)])(?=\\s)"),
    MarkdownSyntax.TASK to Regex("\\[[ xX-]]"),
    MarkdownSyntax.BLOCKQUOTE to Regex("(?m)^\\s*>+"),
    MarkdownSyntax.CODE to Regex("(?m)^\\s*(?:`{3,}|~{3,})[^\\r\\n]*|`+[^`\\r\\n]+`+"),
    MarkdownSyntax.IMAGE to Regex("!\\[[^]\\r\\n]*]\\([^\\s)]+(?:\\s+[^)]*)?\\)"),
    MarkdownSyntax.LINK to
        Regex(
            "(?<!!)\\[[^]\\r\\n]*]\\([^\\s)]+(?:\\s+[^)]*)?\\)|" +
                "(?<!]\\()(?<![\\w@/])(?:" +
                "(?:https?://|www\\.)[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?(?::\\d+)?" +
                "(?:/[^\\s<>()]*)?|" +
                "(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}(?::\\d+)?" +
                "(?:/[^\\s<>()]*)?)" +
                "(?<![.,!?;:'\"])",
            RegexOption.IGNORE_CASE
        ),
    MarkdownSyntax.TABLE to Regex("(?m)^\\s*\\|.*\\|\\s*$")
)

internal fun findSupplementalSyntax(
    source: String,
    noteEmbedsEnabled: Boolean = true
): List<SupplementalSyntaxRange> {
    val base = supplementalSyntaxPatterns.flatMap { (syntax, pattern) ->
        pattern.findAll(source).map { match ->
            SupplementalSyntaxRange(syntax, match.range.first, match.range.last + 1)
        }
    } + mathSyntax(source).map { SupplementalSyntaxRange(MarkdownSyntax.MATH, it.start, it.end) }
    if (!noteEmbedsEnabled) return base
    return base + noteEmbedSyntax(source).map {
        SupplementalSyntaxRange(
            MarkdownSyntax.NOTE_EMBED,
            it.range.first,
            it.range.last + 1,
            it.link
        )
    }
}

internal class SupplementalSyntaxWatcher(
    private val editText: MarkdownEditText,
    private val executor: Executor,
    private val noteEmbedsEnabled: Boolean = true
) : TextWatcher,
    AutoCloseable {
    private val generation = AtomicInteger()
    private val viewHandler = Handler(Looper.getMainLooper())

    override fun beforeTextChanged(source: CharSequence?, start: Int, count: Int, after: Int) = Unit

    override fun onTextChanged(source: CharSequence?, start: Int, before: Int, count: Int) = Unit

    override fun afterTextChanged(source: Editable?) {
        source ?: return
        val snapshot = source.toString()
        val requestedGeneration = generation.incrementAndGet()
        executor.execute {
            if (requestedGeneration != generation.get()) return@execute
            val ranges = findSupplementalSyntax(snapshot, noteEmbedsEnabled)
            if (requestedGeneration != generation.get()) return@execute
            viewHandler.post {
                val editable = editText.text ?: return@post
                if (requestedGeneration != generation.get()) return@post
                editText.beginBatchEdit()
                try {
                    editable.getSpans(0, editable.length, SupplementalSyntaxSpan::class.java)
                        .forEach(editable::removeSpan)
                    ranges.forEach { range ->
                        val broken = range.embedLink?.let { link ->
                            editText.resolveNoteEmbed?.let { it(link) == null }
                        } == true
                        editable.setSpan(
                            SupplementalSyntaxSpan(range.syntax, broken),
                            range.start,
                            range.end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                } finally {
                    editText.endBatchEdit()
                }
            }
        }
    }

    override fun close() {
        generation.incrementAndGet()
    }
}
