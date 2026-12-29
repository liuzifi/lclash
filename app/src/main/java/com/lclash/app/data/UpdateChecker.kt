package com.lclash.app.data

import com.lclash.app.BuildConfig
import org.json.JSONObject

/** Project links and GitHub release update check for the About page. */
object UpdateChecker {
    const val REPO_URL = "https://github.com/liuzifi/lclash"
    const val RELEASES_URL = "https://github.com/liuzifi/lclash/releases"
    const val ISSUES_URL = "https://github.com/liuzifi/lclash/issues"
    const val FLCLASH_URL = "https://github.com/chen08209/FlClash"
    const val MIHOMO_URL = "https://github.com/MetaCubeX/mihomo"

    /** Returns the latest release tag (without a leading "v"), or null on failure. */
    suspend fun latestVersion(): String? {
        val response = runCatching {
            HttpClient.request(
                "GET",
                "https://api.github.com/repos/liuzifi/lclash/releases/latest",
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "Lclash/${BuildConfig.VERSION_NAME}",
                ),
                connectTimeoutMs = 5000,
                readTimeoutMs = 5000,
            )
        }.getOrNull() ?: return null
        if (response.code !in 200..299) return null
        return runCatching {
            JSONObject(String(response.body, Charsets.UTF_8))
                .optString("tag_name")
                .removePrefix("v")
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun isNewer(latest: String, current: String = BuildConfig.VERSION_NAME): Boolean {
        fun version(value: String) = value.split('.', '-', '+').take(4).map { it.toIntOrNull() ?: 0 }
        val newest = version(latest)
        val installed = version(current)
        for (index in 0..3) {
            val difference = newest.getOrElse(index) { 0 } - installed.getOrElse(index) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }
}
