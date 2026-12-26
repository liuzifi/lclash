package com.lclash.app.ui.screens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spannable
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText

internal data class EditorColors(val ink: Int, val muted: Int, val key: Int, val value: Int,
    val gutter: Int, val line: Int, val hit: Int, val active: Int)

/** One logical line per layout line. Paint only the viewport, even for long rule lists. */
internal class YamlCodeView(context: Context, editable: Boolean, initial: String,
    private val changed: (String) -> Unit) : EditText(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val unit = resources.displayMetrics.density
    private val tokens = Regex("""#[^\n]*|"[^"\n]*"|'[^'\n]*'|(?<![\w.-])[\w.-]+(?=:(?:\s|$))|\b(?:true|false|null|\d+)\b""", RegexOption.MULTILINE)
    private val handler = Handler(Looper.getMainLooper())
    private var colors: EditorColors? = null
    private var hits: List<IntRange> = emptyList()
    private var current = -1
    private val spans = mutableListOf<ForegroundColorSpan>()
    // Spans are only applied around the viewport (with overscan), so scrolling
    // inside that window does not touch the text buffer or trigger relayouts.
    private var styledGeneration = -1
    private var styledFirstLine = -1
    private var styledLastLine = -1
    private var styledWidth = -1
    private var documentGeneration = 0
    private var rehighlightPending = false
    private var internalChange = false
    private var wrap = false
    private var totalLines = 1
    private var lineNumberDigits = 1
    private var newlineOffsets = IntArray(0)

    private val rehighlightTask = Runnable {
        if (rehighlightPending) {
            rehighlightPending = false
            invalidate()
        }
    }

    init {
        isSaveEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        typeface = Typeface.MONOSPACE
        textSize = 14f
        setHorizontallyScrolling(true)
        setPadding((52 * unit).toInt(), (6 * unit).toInt(), (8 * unit).toInt(), (8 * unit).toInt())
        isVerticalScrollBarEnabled = true
        setText(initial)
        rebuildLineIndex(initial)
        if (!editable) {
            keyListener = null
            setTextIsSelectable(true)
        } else {
            addTextChangedListener(object : TextWatcher {
                private var newline = -1
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    newline = if (!internalChange && count == 1 && s[start] == '\n') start else -1
                    updateLineIndex(s, start, before, count)
                }
                override fun afterTextChanged(s: Editable) {
                    if (internalChange) return
                    if (newline >= 0) {
                        val indent = indentation(s, newline)
                        if (indent.isNotEmpty()) {
                            internalChange = true
                            try { s.insert(newline + 1, indent) } finally { internalChange = false }
                        }
                    }
                    hits = emptyList()
                    current = -1
                    markDocumentChanged()
                    changed(s.toString())
                }
            })
        }
    }

    /** Toggles soft wrapping. When off, long lines scroll horizontally. */
    fun setWrapEnabled(enabled: Boolean) {
        if (wrap == enabled) return
        wrap = enabled
        setHorizontallyScrolling(!enabled)
        isHorizontalScrollBarEnabled = !enabled
        if (enabled) {
            breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        }
        scrollTo(0, scrollY)
        invalidateHighlight()
        requestLayout()
        invalidate()
    }

    fun applyStyle(palette: EditorColors, matches: List<IntRange>, selected: Int) {
        if (palette != colors) {
            colors = palette
            setTextColor(palette.ink)
            invalidateHighlight()
            invalidate()
        }
        if (matches !== hits || current != selected) {
            hits = matches
            current = selected
            invalidate()
        }
    }

    fun reveal(start: Int, end: Int = start) {
        if (start !in 0..length() || end !in start..length()) return
        setSelection(start, end)
        post {
            if (start <= length() && layout != null) {
                bringPointIntoView(start)
                val top = layout.getLineTop(layout.getLineForOffset(start))
                scrollTo(scrollX, (top - height / 3).coerceIn(0, (layout.height + paddingBottom + paddingTop - height).coerceAtLeast(0)))
            }
        }
    }

    fun replaceDocument(value: String, cursor: Int) {
        internalChange = true
        beginBatchEdit()
        try {
            editableText.replace(0, length(), value)
            setSelection(cursor.coerceIn(0, length()))
        } finally {
            endBatchEdit()
            internalChange = false
        }
        rebuildLineIndex(editableText)
        hits = emptyList()
        current = -1
        documentGeneration++
        rehighlightPending = false
        handler.removeCallbacks(rehighlightTask)
        invalidateHighlight()
        invalidate()
        changed(editableText.toString())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (rehighlightPending) {
            handler.removeCallbacks(rehighlightTask)
            handler.postDelayed(rehighlightTask, HIGHLIGHT_DEBOUNCE_MS)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(rehighlightTask)
        super.onDetachedFromWindow()
    }

    private fun invalidateHighlight() {
        styledGeneration = -1
        styledFirstLine = -1
        styledLastLine = -1
        styledWidth = -1
    }

    private fun markDocumentChanged() {
        documentGeneration++
        rehighlightPending = true
        handler.removeCallbacks(rehighlightTask)
        handler.postDelayed(rehighlightTask, HIGHLIGHT_DEBOUNCE_MS)
        invalidate()
    }

    private fun setNewlineOffsets(offsets: IntArray) {
        newlineOffsets = offsets
        totalLines = offsets.size + 1
        var n = totalLines
        var digits = 1
        while (n >= 10) {
            digits++
            n /= 10
        }
        lineNumberDigits = digits
    }

    private fun rebuildLineIndex(s: CharSequence) {
        var count = 0
        for (i in 0 until s.length) if (s[i] == '\n') count++
        val offsets = IntArray(count)
        if (count > 0) {
            var at = 0
            for (i in 0 until s.length) if (s[i] == '\n') offsets[at++] = i
        }
        setNewlineOffsets(offsets)
    }

    /** Incrementally shifts stored newline positions for one text edit. */
    private fun updateLineIndex(s: CharSequence, start: Int, before: Int, count: Int) {
        val old = newlineOffsets
        var low = 0
        var high = old.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (old[mid] < start) low = mid + 1 else high = mid
        }
        val lo = low
        val oldEnd = start + before
        low = lo
        high = old.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (old[mid] < oldEnd) low = mid + 1 else high = mid
        }
        val hi = low
        val newEnd = start + count
        var added = 0
        for (i in start until newEnd) if (s[i] == '\n') added++
        val delta = count - before
        val next = IntArray(old.size - (hi - lo) + added)
        if (lo > 0) System.arraycopy(old, 0, next, 0, lo)
        var at = lo
        for (i in start until newEnd) if (s[i] == '\n') next[at++] = i
        for (i in hi until old.size) next[at++] = old[i] + delta
        setNewlineOffsets(next)
    }

    private fun newlineCountBefore(offset: Int): Int {
        val offsets = newlineOffsets
        var low = 0
        var high = offsets.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (offsets[mid] < offset) low = mid + 1 else high = mid
        }
        return low
    }

    private fun highlightChunk(l: Layout, first: Int, last: Int, c: EditorColors) {
        val fromLine = (first - HIGHLIGHT_OVERSCAN_LINES).coerceAtLeast(0)
        val toLine = (last + HIGHLIGHT_OVERSCAN_LINES).coerceAtMost(l.lineCount - 1)
        if (styledGeneration == documentGeneration && styledWidth == l.width &&
            fromLine == styledFirstLine && toLine == styledLastLine) return
        val doc = text as? Spannable ?: return
        val from = l.getLineStart(fromLine)
        val to = l.getLineEnd(toLine).coerceAtMost(length())
        styledGeneration = documentGeneration
        styledWidth = l.width
        styledFirstLine = fromLine
        styledLastLine = toLine
        for (span in spans) doc.removeSpan(span)
        spans.clear()
        val slice = TextUtils.substring(doc, from, to)
        for (token in tokens.findAll(slice)) {
            val start = from + token.range.first
            val end = from + token.range.last + 1
            if (start < 0 || end > length()) continue
            val color = when {
                token.value.startsWith('#') -> c.muted
                slice.getOrNull(token.range.last + 1) == ':' -> c.key
                else -> c.value
            }
            val span = ForegroundColorSpan(color)
            doc.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            spans.add(span)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return super.onDraw(canvas)
        val c = colors ?: return super.onDraw(canvas)
        val doc = text ?: ""
        val first = l.getLineForVertical((scrollY - paddingTop).coerceAtLeast(0)).coerceIn(0, l.lineCount - 1)
        val last = l.getLineForVertical((scrollY + height).coerceAtLeast(0)).coerceIn(0, l.lineCount - 1)
        if (!rehighlightPending &&
            (styledGeneration != documentGeneration || styledWidth != l.width ||
                first < styledFirstLine || last > styledLastLine)) {
            highlightChunk(l, first, last, c)
        }
        val from = l.getLineStart(first)
        val to = l.getLineEnd(last).coerceAtMost(length())

        fun logicalStart(line: Int): Boolean = line == 0 || doc.getOrNull(l.getLineStart(line) - 1) == '\n'
        val selection = selectionStart.coerceIn(0, length())
        val selectionLine = l.getLineForOffset(selection)
        var activeStart = selectionLine
        while (activeStart > 0 && !logicalStart(activeStart)) activeStart--
        var activeEnd = selectionLine
        while (activeEnd + 1 < l.lineCount && !logicalStart(activeEnd + 1)) activeEnd++
        fun y(line: Int) = (paddingTop + l.getLineTop(line)).toFloat()
        pen.color = c.line
        for (line in maxOf(first, activeStart)..minOf(last, activeEnd)) {
            canvas.drawRect(scrollX.toFloat(), y(line), (scrollX + width).toFloat(), y(line + 1), pen)
        }
        val firstNumber = newlineCountBefore(l.getLineStart(first)) + 1
        var index = hits.binarySearchBy(from) { it.first }.let { if (it < 0) (-it - 2).coerceAtLeast(0) else it }
        while (index < hits.size) {
            val range = hits[index]
            if (range.first > to) break
            pen.color = if (current == index) c.active else c.hit
            index++
            if (range.last + 1 < from || range.last >= length()) continue
            for (line in maxOf(first, l.getLineForOffset(range.first))..minOf(last, l.getLineForOffset(range.last + 1))) {
                val x = paddingLeft + l.getPrimaryHorizontal(maxOf(range.first, l.getLineStart(line)))
                val end = if (range.last + 1 >= l.getLineEnd(line)) l.getLineRight(line) else l.getPrimaryHorizontal(range.last + 1)
                canvas.drawRect(x, y(line), maxOf(x + 2 * unit, paddingLeft + end), y(line + 1), pen)
            }
        }
        super.onDraw(canvas)
        pen.color = c.gutter
        canvas.drawRect(scrollX.toFloat(), scrollY.toFloat(), scrollX + paddingLeft - 4 * unit, (scrollY + height).toFloat(), pen)
        pen.typeface = Typeface.MONOSPACE
        pen.textAlign = Paint.Align.RIGHT
        pen.textSize = minOf(textSize * .85f, 63 * unit / lineNumberDigits)
        var number = firstNumber
        for (line in first..last) {
            if (line > first && logicalStart(line)) number++
            if (!logicalStart(line)) continue
            pen.color = if (line in activeStart..activeEnd) c.key else c.muted
            canvas.drawText(number.toString(), scrollX + paddingLeft - 9 * unit, (paddingTop + l.getLineBaseline(line)).toFloat(), pen)
        }
    }

    companion object {
        private const val HIGHLIGHT_OVERSCAN_LINES = 150
        private const val HIGHLIGHT_DEBOUNCE_MS = 140L
    }
}
