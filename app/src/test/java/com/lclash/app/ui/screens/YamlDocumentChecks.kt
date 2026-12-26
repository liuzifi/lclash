package com.lclash.app.ui.screens

// Standalone JVM checks; no Android runtime or network needed.
fun main() {
    val doc = "port: 80\r\nproxies:\r\n  - {name: 'HK, 1', type: ss}\r\n  - type: ss\n    name: JP # note\nproxy-groups:\n- name: Select\n  proxies:\n    - JP\nrules:\n- MATCH,Select"
    val items = yamlOutline(doc)
    check(items.map { it.title } == listOf("proxies", "HK, 1", "JP", "proxy-groups", "Select", "rules", "MATCH,Select"))
    check(items.all { lineOffset(doc, it.line) == it.offset })
    check(yamlOutline(doc, false).first().title == "port")
    check(yamlOutline("dns:\n  enable: true\n  # note").last().title == "enable")
    check(lineOffset(doc, 123) == null)
    val literal = FindOptions("a.", false, false)
    check(literal.matches("A. ab a.") == listOf(0..1, 6..7))
    check(literal.copy(exact = true).matches("A.").isEmpty())
    check(literal.replace("A. ab a.", "$1", null) == "$1 ab $1")
    check(literal.replace("A. ab a.", "", 6..7) == "A. ab ")
    val regex = FindOptions("^code: (\\d+)", true, true)
    check(regex.replace("code: 12\ncode: 34", "[$1]", null) == "[12]\n[34]")
    check(regex.replace("code: 12\ncode: 34", "[$1]", 9..16) == "code: 12\n[34]")
    check(runCatching { regex.copy(query = "[").matches(doc) }.isFailure)
    check(indentation("  dns:", 6) == "    ")
    val large = "rules:\n" + (1..10_000).joinToString("\n") { "  - RULE,$it,Select" }
    val rules = yamlOutline(large)
    check(rules.size == 10_001 && large.substring(rules.last().offset) == "  - RULE,10000,Select")
    val find = FindOptions("Select", true, false)
    check(find.matches(large).size == 10_000)
    check(find.replace(large, "Direct", null).count { it == '\n' } == 10_000)
    check(FindOptions("^", true, true).matches("a\nb") == listOf(0 until 0, 2 until 2))
    println("YAML editor checks passed")
}
