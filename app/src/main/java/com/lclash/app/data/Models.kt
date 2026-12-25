package com.lclash.app.data

import org.json.JSONObject

data class SubscriptionInfo(
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expire: Long = 0L,
    val etag: String? = null,
    val lastModified: String? = null,
    val updateIntervalSeconds: Long = 0L,
) {
    val used: Long get() = upload + download
    val remaining: Long get() = (total - used).coerceAtLeast(0L)
    val expireAtMillis: Long get() = if (expire > 0) expire * 1000L else 0L

    fun toJson(): String = JSONObject().apply {
        put("upload", upload)
        put("download", download)
        put("total", total)
        put("expire", expire)
        if (etag != null) put("etag", etag)
        if (lastModified != null) put("lastModified", lastModified)
        put("updateIntervalSeconds", updateIntervalSeconds)
    }.toString()

    companion object {
        fun fromJson(raw: String?): SubscriptionInfo? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val json = JSONObject(raw)
                SubscriptionInfo(
                    upload = json.optLong("upload"),
                    download = json.optLong("download"),
                    total = json.optLong("total"),
                    expire = json.optLong("expire"),
                    etag = json.optString("etag").takeIf { it.isNotBlank() },
                    lastModified = json.optString("lastModified").takeIf { it.isNotBlank() },
                    updateIntervalSeconds = json.optLong("updateIntervalSeconds"),
                )
            }.getOrNull()
        }
    }
}

data class Profile(
    val id: Long,
    val label: String,
    val url: String = "",
    val lastUpdateDate: Long? = null,
    val overwriteType: String = "none",
    val customPatch: String = "",
    val scriptId: Long? = null,
    val autoUpdateDurationMillis: Long = 0L,
    val autoUpdate: Boolean = false,
    val subscriptionInfo: String? = null,
    val selectedMap: Map<String, String> = emptyMap(),
    val currentGroupName: String? = null,
    val order: Int? = null,
) {
    val subscription: SubscriptionInfo? get() = SubscriptionInfo.fromJson(subscriptionInfo)
    val isRemote: Boolean get() = url.isNotBlank()
}

data class ScriptItem(
    val id: Long,
    val label: String,
    val lastUpdateTime: Long,
    val content: String = "",
)

data class RuleItem(
    val id: Long,
    val ruleAction: String,
    val content: String,
    val ruleTarget: String,
    val ruleProvider: String? = null,
    val subRule: String? = null,
    val noResolve: Boolean = false,
    val src: Boolean = false,
    val scene: String = "custom",
    val profileId: Long? = null,
    val order: String? = null,
) {
    /** Wire format understood by mihomo, e.g. `DOMAIN-SUFFIX,google.com,Proxy`. */
    fun asRuleLine(): String = buildString {
        append(content.trim())
        if (ruleTarget.isNotBlank()) {
            append(',')
            append(ruleTarget.trim())
        }
        if (noResolve) append(",no-resolve")
        if (src) append(",src")
    }
}

data class ProxyNodeUi(
    val name: String,
    val type: String,
    val delay: Int? = null,
    val alive: Boolean = true,
    val isGroup: Boolean = false,
)

data class ProxyGroupUi(
    val name: String,
    val type: String,
    val now: String = "",
    val options: List<ProxyNodeUi> = emptyList(),
)

data class ConnectionUi(
    val id: String,
    val host: String,
    val destination: String,
    val network: String,
    val source: String = "",
    val rule: String,
    val chains: String,
    val upload: Long = 0L,
    val download: Long = 0L,
    val start: String = "",
    val startMillis: Long = 0L,
)
