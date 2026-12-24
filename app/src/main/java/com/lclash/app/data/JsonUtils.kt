package com.lclash.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Minimal JSON bridge between org.json and plain Kotlin collections. */
object JsonUtils {
    fun toJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is String -> JSONObject.quote(value)
        is Number, is Boolean -> value.toString()
        is Map<*, *> -> value.entries.joinToString(separator = ",", prefix = "{", postfix = "}") { (k, v) ->
            "${JSONObject.quote(k.toString())}:${toJson(v)}"
        }
        is Iterable<*> -> value.joinToString(separator = ",", prefix = "[", postfix = "]") { toJson(it) }
        is Array<*> -> value.joinToString(separator = ",", prefix = "[", postfix = "]") { toJson(it) }
        is JSONObject -> value.keys().asSequence().joinToString(separator = ",", prefix = "{", postfix = "}") { key ->
            "${JSONObject.quote(key)}:${toJson(value.opt(key))}"
        }
        is JSONArray -> (0 until value.length()).joinToString(separator = ",", prefix = "[", postfix = "]") { index ->
            toJson(value.opt(index))
        }
        else -> JSONObject.quote(value.toString())
    }

    fun parse(text: String): Any? = JSONTokener(text).nextValue().let(::normalize)

    fun parseObject(text: String): Map<String, Any?> =
        (parse(text) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    fun normalize(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> buildMap {
            value.keys().forEach { key -> put(key, normalize(value.opt(key))) }
        }
        is JSONArray -> buildList {
            for (index in 0 until value.length()) add(normalize(value.opt(index)))
        }
        is Map<*, *> -> value.entries.associate { it.key.toString() to normalize(it.value) }
        is Iterable<*> -> value.map(::normalize)
        else -> value
    }
}
