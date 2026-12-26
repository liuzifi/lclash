package com.lclash.app.ui.screens

internal data class OutlineEntry(val line: Int, val offset: Int, val title: String, val top: Boolean)

private val mapping = Regex("""^("[^"]*"|'[^']*'|[^\s#{\[,][^,:]*?):(?:\s|$)""")
private val inlineName = Regex("""(?:^|[,{])\s*(?:name|"name"|'name'):\s*("[^"]*"|'[^']*'|[^,}]+)""")
private fun cleanLabel(value: String): String {
    val s = value.trim()
    return if (s.startsWith('"') || s.startsWith('\'')) s.drop(1).substringBefore(s.first())
    else s.substringBefore(" #").trimEnd()
}

// Scan incomplete YAML too: a malformed edit should not disable navigation.
internal fun yamlOutline(text: String, fromProxies: Boolean = true): List<OutlineEntry> {
    val lines = text.split('\n')
    val result = mutableListOf<OutlineEntry>()
    var offset = 0
    var childIndent = -1
    var section = false
    var ordinal = 0
    for ((i, raw) in lines.withIndex()) {
        val start = offset
        offset += raw.length + 1
        val line = raw.trimEnd()
        val body = line.trimStart()
        if (body.isEmpty() || body.startsWith('#')) continue
        val indent = line.length - body.length
        val list = body == "-" || body.startsWith("- ")
        if (indent == 0 && !list) {
            val key = mapping.find(body)?.groupValues?.get(1)
            section = key != null
            childIndent = -1
            ordinal = 0
            if (key != null) result += OutlineEntry(i + 1, start, cleanLabel(key), true)
            continue
        }
        if (!section) continue
        if (childIndent == -1) childIndent = indent
        if (indent != childIndent) continue
        val title = if (!list) {
            cleanLabel(mapping.find(body)?.groupValues?.get(1) ?: continue)
        } else {
            ordinal++
            val rest = body.drop(1).trimStart()
            val name = when {
                rest.startsWith('{') -> inlineName.find(rest)?.groupValues?.get(1)
                rest.startsWith("name:") -> rest.substringAfter(':')
                rest.isNotEmpty() && !mapping.containsMatchIn(rest) -> rest
                else -> {
                    val depth = indent + if (rest.isEmpty()) 2 else body.length - rest.length
                    var found: String? = null
                    for (j in i + 1..minOf(i + 40, lines.lastIndex)) {
                        val next = lines[j].trimStart()
                        if (next.isBlank() || next.startsWith('#')) continue
                        val spaces = lines[j].length - next.length
                        if (spaces < depth) break
                        if (spaces == depth && next.startsWith("name:")) {
                            found = next.substringAfter(':')
                            break
                        }
                    }
                    found
                }
            }
            cleanLabel(name.orEmpty()).ifEmpty { "#$ordinal" }
        }
        result += OutlineEntry(i + 1, start, title, false)
    }
    val first = if (fromProxies) result.indexOfFirst { it.top && it.title == "proxies" } else 0
    return result.drop(first.coerceAtLeast(0))
}

internal data class FindOptions(val query: String, val exact: Boolean, val regex: Boolean) {
    fun pattern(): Regex = Regex(if (regex) query else Regex.escape(query), buildSet {
        if (!exact) add(RegexOption.IGNORE_CASE)
        add(RegexOption.MULTILINE)
    })

    fun matches(text: String): List<IntRange> = if (query.isEmpty()) emptyList()
        else pattern().findAll(text).map { it.range }.toList()

    // Always operate on the original document, not progressively replaced matches.
    fun replace(text: String, value: String, only: IntRange?): String {
        if (query.isEmpty()) return text
        val replacement = if (regex) value else Regex.escapeReplacement(value)
        val matcher = pattern().toPattern().matcher(text)
        if (only == null) return matcher.replaceAll(replacement)
        while (matcher.find()) {
            if (matcher.start() != only.first || matcher.end() != only.last + 1) continue
            val buffer = StringBuffer()
            matcher.appendReplacement(buffer, replacement)
            return matcher.appendTail(buffer).toString()
        }
        return text
    }
}

internal fun lineOffset(text: String, line: Int): Int? {
    if (line < 1) return null
    var start = 0
    repeat(line - 1) {
        start = text.indexOf('\n', start) + 1
        if (start == 0) return null
    }
    return start
}

internal fun indentation(text: CharSequence, at: Int): String {
    val start = text.lastIndexOf('\n', at - 1) + 1
    val before = text.subSequence(start, at).toString().trimEnd()
    return before.takeWhile { it == ' ' } + if (before.endsWith(':') || before.trim() == "-") "  " else ""
}
