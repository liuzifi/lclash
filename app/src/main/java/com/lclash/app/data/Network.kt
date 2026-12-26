package com.lclash.app.data

import android.util.Base64
import com.lclash.service.GlobalState
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class HttpResult(
    val code: Int,
    val body: ByteArray,
    val headers: Map<String, String>,
)

/** Small HttpURLConnection wrapper (no OkHttp dependency). */
object HttpClient {
    private const val MAX_REDIRECTS = 5
    private const val MAX_BODY_BYTES = 32 * 1024 * 1024

    fun request(
        method: String,
        urlString: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
    ): HttpResult {
        var current = urlString
        var currentMethod = method.uppercase()
        var currentBody = body
        repeat(MAX_REDIRECTS + 1) { index ->
            val requestBody = currentBody
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = currentMethod
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                useCaches = false
                headers.forEach { (key, value) ->
                    if (key.equals("Host", ignoreCase = true).not()) setRequestProperty(key, value)
                }
                if (requestBody != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(requestBody.size)
                }
            }
            try {
                if (requestBody != null) {
                    connection.outputStream.use { it.write(requestBody) }
                }
                val code = connection.responseCode
                if (code in setOf(301, 302, 303, 307, 308) && index < MAX_REDIRECTS) {
                    val location = connection.getHeaderField("Location")
                    if (!location.isNullOrBlank()) {
                        current = URL(URL(current), location).toString()
                        if (code == 303 || ((code == 301 || code == 302) && currentMethod == "POST")) {
                            currentMethod = "GET"
                            currentBody = null
                        }
                        connection.disconnect()
                        return@repeat
                    }
                }
                val stream: InputStream? = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val responseBody = stream?.use { it.readLimited() } ?: ByteArray(0)
                val responseHeaders = buildMap {
                    connection.headerFields.forEach { (key, values) ->
                        if (key != null && values.isNotEmpty()) {
                            put(key.lowercase(), values.joinToString(","))
                        }
                    }
                }
                return HttpResult(code, responseBody, responseHeaders)
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects for $urlString")
    }

    private fun InputStream.readLimited(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_BODY_BYTES) error("响应体过大（超过 32MB）")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    fun fetchText(
        url: String,
        userAgent: String,
        etag: String? = null,
        lastModified: String? = null,
        timeoutMs: Int = 30_000,
    ): HttpResult {
        val headers = buildMap {
            put("User-Agent", userAgent)
            put("Accept", "*/*")
            if (!etag.isNullOrBlank()) put("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) put("If-Modified-Since", lastModified)
        }
        return request("GET", url, headers, readTimeoutMs = timeoutMs)
    }
}

/**
 * Minimal WebDAV client for backup/restore. Uses Basic auth and works with
 * Nextcloud, Nutstore, OwnCloud and similar providers.
 */
class WebDavClient(
    baseUrl: String,
    username: String,
    password: String,
    private val remotePath: String,
) {
    private val base = baseUrl.trim().trimEnd('/')
    private val authHeader: String? = if (username.isNotBlank() || password.isNotBlank()) {
        val raw = "$username:$password"
        "Basic " + Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    } else {
        null
    }

    private fun headers(): MutableMap<String, String> = mutableMapOf<String, String>().apply {
        authHeader?.let { put("Authorization", it) }
        put("User-Agent", "Lclash/0.2.0")
    }

    private fun targetUrl(): String {
        val baseLooksLikeFile = base.matches(Regex(".*\\.[A-Za-z0-9]{1,6}$"))
        val path = remotePath.trim().trimStart('/')
        if (baseLooksLikeFile || path.isEmpty()) return base
        val encoded = path.split('/').filter { it.isNotBlank() }.joinToString("/") {
            java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        return "$base/$encoded"
    }

    private fun ensureParentCollections() {
        val target = targetUrl()
        val path = remotePath.trim().trimStart('/')
        val baseLooksLikeFile = base.matches(Regex(".*\\.[A-Za-z0-9]{1,6}$"))
        if (baseLooksLikeFile || !path.contains('/')) return
        val segments = path.split('/').filter { it.isNotBlank() }.dropLast(1)
        var current = base
        for (segment in segments) {
            current += "/" + java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            when (val result = HttpClient.request("MKCOL", current, headers(), readTimeoutMs = 15_000).code) {
                201, 200, 204, 405, 301, 409 -> Unit
                401, 403 -> error("WebDAV 认证失败（$result）")
                else -> GlobalState.log("WebDAV MKCOL $current -> $result")
            }
        }
        GlobalState.log("WebDAV target prepared: ${target.substringBefore('?')}")
    }

    /** Mirrors FlClash's ping: an authenticated OPTIONS request to the server root. */
    fun ping(): Boolean {
        if (base.isBlank()) return false
        return runCatching {
            val result = HttpClient.request(
                "OPTIONS",
                base,
                headers(),
                connectTimeoutMs = 8_000,
                readTimeoutMs = 8_000,
            )
            result.code in 200..299
        }.getOrDefault(false)
    }

    fun upload(bytes: ByteArray) {
        if (base.isBlank()) error("请先在设置中填写 WebDAV 地址")
        ensureParentCollections()
        val headers = headers().apply {
            put("Content-Type", "application/zip")
            put("Overwrite", "T")
        }
        val result = HttpClient.request("PUT", targetUrl(), headers, bytes, readTimeoutMs = 60_000)
        if (result.code !in 200..299) {
            error("WebDAV 上传失败（HTTP ${result.code}）")
        }
    }

    fun download(): ByteArray {
        if (base.isBlank()) error("请先在设置中填写 WebDAV 地址")
        val result = HttpClient.request("GET", targetUrl(), headers(), readTimeoutMs = 60_000)
        if (result.code !in 200..299) {
            error("WebDAV 下载失败（HTTP ${result.code}）")
        }
        return result.body
    }
}
