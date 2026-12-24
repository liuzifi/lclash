package com.lclash.service.models

import com.lclash.core.Core
import com.lclash.service.GlobalState
import org.json.JSONObject

data class Traffic(
    val up: Long = 0L,
    val down: Long = 0L,
)

private val Long.formatBytes: String
    get() {
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) {
            "${value.toLong()}${units[unit]}"
        } else {
            String.format("%.1f%s", value, units[unit])
        }
    }

val Traffic.upText: String get() = up.formatBytes
val Traffic.downText: String get() = down.formatBytes

val Traffic.speedText: String
    get() = "${up.formatBytes}/s ↑  ${down.formatBytes}/s ↓"

fun Traffic.totalText(): String = "↑ ${up.formatBytes}   ↓ ${down.formatBytes}"

fun requestCoreTraffic(total: Boolean = false, onlyStatisticsProxy: Boolean = false): Traffic =
    runCatching {
        val raw = if (total) {
            Core.getTotalTraffic(onlyStatisticsProxy)
        } else {
            Core.getTraffic(onlyStatisticsProxy)
        }
        val json = JSONObject(raw)
        Traffic(up = json.optLong("up"), down = json.optLong("down"))
    }.onFailure { error ->
        GlobalState.log("Unable to read traffic: $error")
    }.getOrDefault(Traffic())
