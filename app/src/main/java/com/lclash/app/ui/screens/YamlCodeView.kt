package com.lclash.app.ui.screens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.*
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
    private var colors: EditorColors? = null
    private var hits: List<IntRange> = emptyList()
    private var current = -1
    private var styledStart = -1
    private var styledEnd = -1
    private val spans = mutableListOf<ForegroundColorSpan>()
    private var internalChange = false
    private var wrap = false
    private var totalLines = 1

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
        totalLines = 1 + initial.count { it == '\n' }
        if (!editable) {
            keyListener = null
            setTextIsSelectable(true)
        } else {
            addTextChangedListener(object : TextWatcher {
                private var newline = -1
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    newline = if (!internalChange && count == 1 && s[start] == '\n') start else -1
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
                    styledStart = -1
                    hits = emptyList()
                    totalLines = 1 + s.count { it == '\n' }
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
        requestLayout()
        invalidate()
    }

    fun applyStyle(palette: EditorColors, matches: List<IntRange>, selected: Int) {
        if (palette != colors) {
            colors = palette
            setTextColor(palette.ink)
            styledStart = -1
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
        styledStart = -1
        hits = emptyList()
        totalLines = 1 + value.count { it == '\n' }
        changed(editableText.toString())
    }

    private fun highlight(from: Int, to: Int, c: EditorColors) {
        if (from == styledStart && to == styledEnd) return
        styledStart = from
        styledEnd = to
        val doc = editableText ?: return
        spans.forEach { doc.removeSpan(it) }
        spans.clear()
        val slice = TextUtils.substring(doc, from, to)
        for (token in tokens.findAll(slice)) {
            val color = when {
                token.value.startsWith('#') -> c.muted
                slice.getOrNull(token.range.last + 1) == ':' -> c.key
                else -> c.value
            }
            val span = ForegroundColorSpan(color)
            doc.setSpan(span, from + token.range.first, from + token.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            spans.add(span)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return super.onDraw(canvas)
        val c = colors ?: return super.onDraw(canvas)
        val doc = text ?: ""
        val first = l.getLineForVertical((scrollY - paddingTop).coerceAtLeast(0))
        val last = l.getLineForVertical(scrollY + height)
        val from = l.getLineStart(first)
        val to = l.getLineEnd(last).coerceAtMost(length())
        highlight(from, to, c)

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
        var firstNumber = 1
        val firstStart = l.getLineStart(first)
        for (i in 0 until firstStart) if (doc[i] == '\n') firstNumber++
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
        pen.textSize = minOf(textSize * .85f, 63 * unit / totalLines.toString().length)
        var number = firstNumber
        for (line in first..last) {
            if (line > first && logicalStart(line)) number++
            if (!logicalStart(line)) continue
            pen.color = if (line in activeStart..activeEnd) c.key else c.muted
            canvas.drawText(number.toString(), scrollX + paddingLeft - 9 * unit, (paddingTop + l.getLineBaseline(line)).toFloat(), pen)
        }
    }
}
