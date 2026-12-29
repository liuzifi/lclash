package com.lclash.app

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * Bridges events emitted by the Go core (delay results, logs, requests,
 * provider loads, GEO updates) into reactive state for the Compose UI.
 */
object CoreEvents {
    @Volatile private var logsEnabled = false
    private val _delays = MutableStateFlow<Map<String, Int>>(emptyMap())
    val delays = _delays.asStateFlow()

    /** Set after the user clears delay results so historical core delays stay hidden. */
    private val _historyCleared = MutableStateFlow(false)
    val historyCleared = _historyCleared.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs = _logs.asStateFlow()

    private val _messages = MutableSharedFlow<JSONObject>(extraBufferCapacity = 128)
    val messages = _messages.asSharedFlow()

    /** Parsed `geoUpdate` payloads: {type, updating, skipped?, error?}. */
    private val _geoUpdates = MutableSharedFlow<JSONObject>(extraBufferCapacity = 24)
    val geoUpdates = _geoUpdates.asSharedFlow()

    /** Called from the JNI callback thread; must never throw. */
    fun onRaw(raw: String?) {
        if (raw.isNullOrBlank()) return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        runCatching {
            if (json.optString("method") == "message") {
                val args = json.optJSONArray("arguments") ?: return
                for (index in 0 until args.length()) {
                    args.optJSONObject(index)?.let(::handleMessage)
                }
            } else if (json.has("type")) {
                handleMessage(json)
            }
        }
    }

    private fun handleMessage(message: JSONObject) {
        when (message.optString("type")) {
            "delay" -> {
                val data = message.optJSONObject("data") ?: return
                val name = data.optString("name")
                if (name.isNotBlank()) setDelay(name, data.optInt("value", -1))
            }
            "log" -> {
                if (!logsEnabled) return
                val data = message.optJSONObject("data")
                val level = data?.optString("type").orEmpty()
                val payload = data?.optString("payload").orEmpty()
                val line = buildString {
                    if (level.isNotBlank()) append("[").append(level).append("] ")
                    append(payload)
                }
                if (line.isNotBlank()) addLog(line)
            }
            "geoUpdate" -> message.optJSONObject("data")?.let { _geoUpdates.tryEmit(it) }
        }
        _messages.tryEmit(message)
    }

    fun setDelay(name: String, value: Int) {
        val normalized = if (value <= 0) -1 else value
        _delays.update { it + (name to normalized) }
    }

    fun clearDelays() {
        _delays.value = emptyMap()
        _historyCleared.value = true
    }

    private fun addLog(line: String) {
        _logs.update { (it + line).takeLast(300) }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun setLogsEnabled(enabled: Boolean) {
        logsEnabled = enabled
        if (!enabled) clearLogs()
    }
}
