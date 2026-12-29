package com.lclash.app.ui.screens

import android.animation.ValueAnimator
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
import android.util.TypedValue
import android.view.Gravity
import android.view.GestureDetector
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.OverScroller
import kotlin.math.abs

internal data class EditorColors(val ink: Int, val muted: Int, val key: Int, val value: Int,
    val gutter: Int, val line: Int, val hit: Int, val active: Int, val flash: Int)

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
    private var wrap = true
    private var appFontScale = 1f
    private var totalLines = 1
    private var lineNumberDigits = 1
    private var newlineOffsets = IntArray(0)
    private var notifyPending = false
    private var scrolling = false
    private var scrollAnimator: ValueAnimator? = null
    private val momentum = OverScroller(context).apply {
        setFriction(ViewConfiguration.getScrollFriction() * 0.65f)
    }
    private var dragStartY = 0
    private var singlePointer = false
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            // Let EditText handle taps, horizontal pans and selection drags.
            if (!singlePointer || hasSelection() || scrollY == dragStartY || abs(velocityY) <= abs(velocityX)) return false
            val speed = (-velocityY * 1.2f).toInt()
            if (!canScrollVertically(speed)) return false
            momentum.fling(0, scrollY, 0, speed, 0, 0, 0, maxScrollY())
            postInvalidateOnAnimation()
            return true
        }
    })
    private var flashAnimator: ValueAnimator? = null
    private var flashStart = -1
    private var flashEnd = -1
    private var flashAlpha = 0f

    private val rehighlightTask = Runnable {
        if (rehighlightPending) {
            rehighlightPending = false
            invalidate()
        }
    }

    private val notifyTask = Runnable {
        if (notifyPending) {
            notifyPending = false
            changed(text?.toString().orEmpty())
        }
    }

    // Defer syntax-span rebuilds until scrolling settles so flings stay smooth.
    private val scrollSettleTask = Runnable {
        scrolling = false
        invalidate()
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
        configureWrap(true)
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
                    momentum.forceFinished(true)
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
                    notifyPending = true
                    handler.removeCallbacks(notifyTask)
                    handler.postDelayed(notifyTask, CHANGE_DEBOUNCE_MS)
                }
            })
        }
        setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) flushChanges()
        }
    }

    private fun configureWrap(enabled: Boolean) {
        wrap = enabled
        setHorizontallyScrolling(!enabled)
        isHorizontalScrollBarEnabled = !enabled
        if (enabled) {
            breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        }
    }

    /** Toggles soft wrapping. When off, long lines scroll horizontally. */
    fun setWrapEnabled(enabled: Boolean) {
        if (wrap == enabled) return
        val topOffset = layout?.let { l ->
            val first = l.getLineForVertical((scrollY - paddingTop).coerceAtLeast(0))
                .coerceIn(0, l.lineCount - 1)
            l.getLineStart(first)
        }
        cancelScrollAnimation()
        configureWrap(enabled)
        if (enabled) scrollTo(0, scrollY)
        invalidateHighlight()
        requestLayout()
        invalidate()
        if (topOffset != null) afterLayout {
            val l = layout ?: return@afterLayout
            val line = l.getLineForOffset(topOffset.coerceIn(0, length()))
            scrollTo(0, (paddingTop + l.getLineTop(line)).coerceIn(0, maxScrollY()))
        }
    }

    /** Follows the app font-scale setting while keeping the system scale from TextView. */
    fun setFontScale(scale: Float) {
        val clamped = scale.takeIf { it.isFinite() }?.coerceIn(0.8f, 1.4f) ?: 1f
        if (abs(clamped - appFontScale) < 0.001f) return
        appFontScale = clamped
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * clamped)
        invalidateHighlight()
        requestLayout()
        invalidate()
    }

    /** Delivers any pending text change immediately so save/search/outline see fresh data. */
    fun flushChanges() {
        handler.removeCallbacks(notifyTask)
        if (notifyPending) {
            notifyPending = false
            changed(text?.toString().orEmpty())
        }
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

    fun reveal(start: Int, end: Int = start, flash: Boolean = false) {
        val len = length()
        if (start !in 0..len || end !in start..len) return
        cancelScrollAnimation()
        setSelection(start, end)
        if (flash) startFlash(start, end)
        ensureLaidOut { scrollToRange(start, end) }
    }

    /** Selects the complete logical line containing [offset] and flashes it. */
    fun revealLine(offset: Int, selectLine: Boolean = true, flash: Boolean = true) {
        val doc = text?.toString() ?: return
        if (offset !in 0..doc.length) return
        var start = offset
        var end = offset
        if (selectLine) {
            while (start > 0 && doc[start - 1] != '\n') start--
            while (end < doc.length && doc[end] != '\n') end++
        }
        reveal(start, end, flash)
    }

    fun replaceDocument(value: String, cursor: Int) {
        cancelScrollAnimation()
        flashAnimator?.cancel()
        flashAnimator = null
        flashAlpha = 0f
        flashStart = -1
        flashEnd = -1
        notifyPending = false
        handler.removeCallbacks(notifyTask)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelScrollAnimation()
                dragStartY = scrollY
                singlePointer = true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> singlePointer = false
        }
        val handled = super.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return handled
    }

    override fun computeScroll() {
        super.computeScroll()
        if (momentum.computeScrollOffset()) {
            scrollTo(scrollX, momentum.currY.coerceIn(0, maxScrollY()))
            postInvalidateOnAnimation()
        }
    }

    override fun onScrollChanged(horizontal: Int, vertical: Int, oldHorizontal: Int, oldVertical: Int) {
        super.onScrollChanged(horizontal, vertical, oldHorizontal, oldVertical)
        if (layout != null && (horizontal != oldHorizontal || vertical != oldVertical)) {
            scrolling = true
            handler.removeCallbacks(scrollSettleTask)
            handler.postDelayed(scrollSettleTask, SCROLL_SETTLE_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (rehighlightPending) {
            handler.removeCallbacks(rehighlightTask)
            handler.postDelayed(rehighlightTask, HIGHLIGHT_DEBOUNCE_MS)
        }
        if (notifyPending) {
            handler.removeCallbacks(notifyTask)
            handler.postDelayed(notifyTask, CHANGE_DEBOUNCE_MS)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(rehighlightTask)
        handler.removeCallbacks(notifyTask)
        handler.removeCallbacks(scrollSettleTask)
        cancelScrollAnimation()
        scrolling = false
        flashAnimator?.cancel()
        flashAnimator = null
        super.onDetachedFromWindow()
    }

    private fun afterLayout(action: () -> Unit) {
        if (!isAttachedToWindow) return
        viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                viewTreeObserver.removeOnGlobalLayoutListener(this)
                action()
            }
        })
    }

    private fun ensureLaidOut(action: () -> Unit) {
        if (layout != null) {
            action()
        } else {
            afterLayout(action)
        }
    }

    private fun maxScrollY(): Int {
        val l = layout ?: return 0
        return (l.height + paddingTop + paddingBottom - height).coerceAtLeast(0)
    }

    private fun cancelScrollAnimation() {
        momentum.forceFinished(true)
        scrollAnimator?.cancel()
        scrollAnimator = null
    }

    private fun animateScrollTo(target: Int) {
        cancelScrollAnimation()
        val end = target.coerceIn(0, maxScrollY())
        if (end == scrollY) return
        val distance = abs(end - scrollY)
        val duration = (160L + distance * 140L / height.coerceAtLeast(1)).coerceIn(170L, 380L)
        scrollAnimator = ValueAnimator.ofInt(scrollY, end).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator(1.7f)
            addUpdateListener { animation -> scrollTo(scrollX, animation.animatedValue as Int) }
            start()
        }
    }

    private fun scrollToRange(start: Int, end: Int) {
        val l = layout ?: return
        if (height <= 0) return
        val len = length()
        val startLine = l.getLineForOffset(start.coerceIn(0, len))
        val top = paddingTop + l.getLineTop(startLine)
        animateScrollTo(top - height / 3)
    }

    private fun startFlash(start: Int, end: Int) {
        flashAnimator?.cancel()
        flashStart = start
        flashEnd = end.coerceAtLeast(start)
        flashAlpha = 1f
        flashAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 1100L
            interpolator = DecelerateInterpolator(1.3f)
            addUpdateListener {
                flashAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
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
        if (added == hi - lo) {
            // Ordinary typing does not add/remove line breaks: update in place.
            var at = lo
            for (i in start until newEnd) if (s[i] == '\n') old[at++] = i
            if (delta != 0) for (i in hi until old.size) old[i] = old[i] + delta
            return
        }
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
        if (!rehighlightPending && !scrolling &&
            (styledGeneration != documentGeneration || styledWidth != l.width ||
                first < styledFirstLine || last > styledLastLine)) {
            highlightChunk(l, first, last, c)
        }
        val from = l.getLineStart(first)
        val to = l.getLineEnd(last).coerceAtMost(length())

        fun logicalStart(line: Int): Boolean = line == 0 || doc.getOrNull(l.getLineStart(line) - 1) == '\n'
        val selection = selectionStart.coerceIn(0, length())
        // Use the newline index even when one logical line wraps over thousands of rows.
        val active = newlineCountBefore(selection)
        val activeFrom = if (active == 0) 0 else newlineOffsets[active - 1] + 1
        val activeTo = newlineOffsets.getOrNull(active) ?: length()
        fun y(line: Int) = (paddingTop + l.getLineTop(line)).toFloat()
        if (activeTo >= from && activeFrom <= to) {
            val start = maxOf(first, l.getLineForOffset(activeFrom))
            val end = minOf(last, l.getLineForOffset(activeTo))
            pen.color = c.line
            if (start <= end) canvas.drawRect(scrollX.toFloat(), y(start), (scrollX + width).toFloat(), y(end + 1), pen)
        }
        if (flashAlpha > 0f && flashStart in 0..length()) {
            val flashFrom = l.getLineForOffset(flashStart.coerceIn(0, length()))
            val flashTo = l.getLineForOffset(flashEnd.coerceIn(0, length()))
            val drawFrom = maxOf(first, flashFrom)
            val drawTo = minOf(last, flashTo)
            if (drawFrom <= drawTo) {
                val baseAlpha = (c.flash ushr 24) and 0xFF
                pen.color = c.flash
                pen.alpha = (baseAlpha * flashAlpha).toInt().coerceIn(0, 255)
                canvas.drawRect(scrollX.toFloat(), y(drawFrom), (scrollX + width).toFloat(), y(drawTo + 1), pen)
                pen.color = c.key
                pen.alpha = (255 * flashAlpha).toInt().coerceIn(0, 255)
                canvas.drawRect(scrollX.toFloat(), y(drawFrom), scrollX + 3f * unit, y(drawTo + 1), pen)
                pen.alpha = 255
            }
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
            if (!logicalStart(line)) continue
            if (line > first) number++
            pen.color = if (number == active + 1) c.key else c.muted
            canvas.drawText(number.toString(), scrollX + paddingLeft - 9 * unit, (paddingTop + l.getLineBaseline(line)).toFloat(), pen)
        }
    }

    companion object {
        private const val HIGHLIGHT_OVERSCAN_LINES = 120
        private const val HIGHLIGHT_DEBOUNCE_MS = 140L
        private const val CHANGE_DEBOUNCE_MS = 90L
        private const val SCROLL_SETTLE_MS = 80L
    }
}
