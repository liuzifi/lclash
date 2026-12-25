package com.lclash.app.data

import android.content.Context
import com.lclash.app.BuildConfig
import com.lclash.service.AccessControlMode
import com.lclash.service.models.AccessControlProps
import com.lclash.service.models.VpnOptions
import org.json.JSONArray
import org.json.JSONObject

/**
 * Subscription / core User-Agent presets mirroring FlClash's UA dialog
 * (default FlClash-style UA, preset strings, plus a custom entry).
 */
object UserAgentPresets {
    const val DEFAULT = "default"
    const val FLCLASH = "flclash"
    const val CLASH_VERGE = "clash-verge/v2.4.2"
    const val CLASH_FOR_WINDOWS = "ClashforWindows/0.19.23"
    const val CLASH_META = "clash.meta"
    const val CUSTOM = "custom"
    const val LEGACY_DEFAULT = "clash.meta/Lclash/0.2.0"

    val options: List<String> = listOf(DEFAULT, FLCLASH, CLASH_VERGE, CLASH_FOR_WINDOWS, CLASH_META, CUSTOM)

    fun defaultLclashUa(): String = "Lclash/v${BuildConfig.VERSION_NAME} clash-verge Platform/android"

    fun flclashUa(): String = "FlClash/v0.8.95 clash-verge Platform/android"

    fun valueFor(preset: String): String = when (preset) {
        FLCLASH -> flclashUa()
        CLASH_VERGE -> CLASH_VERGE
        CLASH_FOR_WINDOWS -> CLASH_FOR_WINDOWS
        CLASH_META -> CLASH_META
        else -> defaultLclashUa()
    }

    fun effective(preset: String, custom: String): String = when (preset) {
        CUSTOM -> custom.trim().ifBlank { defaultLclashUa() }
        DEFAULT, FLCLASH, CLASH_VERGE, CLASH_FOR_WINDOWS, CLASH_META -> valueFor(preset)
        else -> if (preset.isBlank()) defaultLclashUa() else preset.trim()
    }
}

data class AppSettings(
    val activeProfileId: Long = 0L,
    val darkMode: String = "system",
    val language: String = "system",
    val vpnEnable: Boolean = true,
    val mixedPort: Int = 7890,
    val outboundMode: String = "",
    val dashboardCards: List<String> = listOf("profile", "speed", "mode", "network", "traffic", "lan"),
    val proxyStyle: String = "tab",
    val proxySort: String = "default",
    val proxyLayout: String = "standard",
    val proxySize: String = "expand",
    val proxyIcons: String = "standard",
    val favoriteGroups: List<String> = emptyList(),
    val allowLan: Boolean = false,
    val ipv6: Boolean = false,
    val systemProxy: Boolean = true,
    val allowBypass: Boolean = false,
    val bypassDomain: List<String> = VpnOptions.DEFAULT_BYPASS_DOMAIN,
    val dnsHijacking: Boolean = true,
    val stack: String = "mixed",
    val routeAddress: List<String> = VpnOptions.DEFAULT_ROUTE_ADDRESS,
    val accessControlEnable: Boolean = false,
    val accessControlMode: String = AccessControlMode.ACCEPT_SELECTED.wireValue,
    val acceptList: List<String> = emptyList(),
    val rejectList: List<String> = emptyList(),
    val testUrl: String = "http://www.gstatic.com/generate_204",
    val selectedMap: Map<String, String> = emptyMap(),
    val onlyStatisticsProxy: Boolean = false,
    val userAgentPreset: String = UserAgentPresets.DEFAULT,
    val customUserAgent: String = "",
    val autoUpdate: Boolean = false,
    val webdavUrl: String = "",
    val webdavUser: String = "",
    val webdavPassword: String = "",
    val webdavPath: String = "lclash/backup.zip",
    val geoAutoDownload: Boolean = true,
    val geoBaseUrl: String = "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/",
    // Core config overrides (FlClash general / DNS settings).
    val logLevel: String = "info",
    val unifiedDelay: Boolean = false,
    val tcpConcurrent: Boolean = true,
    val keepAliveInterval: Int = 30,
    val customHosts: String = "",
    val appendSystemDns: Boolean = false,
    val overrideDns: Boolean = false,
    val dnsEnable: Boolean = true,
    val dnsIpv6: Boolean = false,
    val dnsPreferH3: Boolean = false,
    val dnsUseHosts: Boolean = true,
    val dnsUseSystemHosts: Boolean = true,
    val dnsRespectRules: Boolean = false,
    val dnsEnhancedMode: String = "fake-ip",
    val dnsFakeIpRange: String = "198.18.0.1/16",
    val dnsNameserver: List<String> = listOf("https://doh.pub/dns-query", "https://dns.alidns.com/dns-query"),
    val dnsDefaultNameserver: List<String> = listOf("223.5.5.5"),
    val dnsFallback: List<String> = listOf("tls://8.8.4.4", "tls://1.1.1.1"),
    val dnsProxyServerNameserver: List<String> = listOf("https://doh.pub/dns-query"),
    val dnsFakeIpFilter: List<String> = listOf("*.lan", "localhost.ptlogin2.qq.com"),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { decode(JSONObject(raw)) }.getOrDefault(AppSettings())
    }

    fun save(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, encode(settings).toString()).apply()
    }

    fun encode(s: AppSettings): JSONObject = JSONObject().apply {
        put("activeProfileId", s.activeProfileId)
        put("darkMode", s.darkMode)
        put("language", s.language)
        put("vpnEnable", s.vpnEnable)
        put("mixedPort", s.mixedPort)
        put("outboundMode", s.outboundMode)
        put("dashboardCards", JSONArray(s.dashboardCards))
        put("proxyStyle", s.proxyStyle)
        put("proxySort", s.proxySort)
        put("proxyLayout", s.proxyLayout)
        put("proxySize", s.proxySize)
        put("proxyIcons", s.proxyIcons)
        put("favoriteGroups", JSONArray(s.favoriteGroups))
        put("allowLan", s.allowLan)
        put("ipv6", s.ipv6)
        put("systemProxy", s.systemProxy)
        put("allowBypass", s.allowBypass)
        put("bypassDomain", JSONArray(s.bypassDomain))
        put("dnsHijacking", s.dnsHijacking)
        put("stack", s.stack)
        put("routeAddress", JSONArray(s.routeAddress))
        put("accessControlEnable", s.accessControlEnable)
        put("accessControlMode", s.accessControlMode)
        put("acceptList", JSONArray(s.acceptList))
        put("rejectList", JSONArray(s.rejectList))
        put("testUrl", s.testUrl)
        put("selectedMap", JSONObject(s.selectedMap))
        put("onlyStatisticsProxy", s.onlyStatisticsProxy)
        put("userAgentPreset", s.userAgentPreset)
        put("customUserAgent", s.customUserAgent)
        put("logLevel", s.logLevel)
        put("unifiedDelay", s.unifiedDelay)
        put("tcpConcurrent", s.tcpConcurrent)
        put("keepAliveInterval", s.keepAliveInterval)
        put("customHosts", s.customHosts)
        put("appendSystemDns", s.appendSystemDns)
        put("overrideDns", s.overrideDns)
        put("dnsEnable", s.dnsEnable)
        put("dnsIpv6", s.dnsIpv6)
        put("dnsPreferH3", s.dnsPreferH3)
        put("dnsUseHosts", s.dnsUseHosts)
        put("dnsUseSystemHosts", s.dnsUseSystemHosts)
        put("dnsRespectRules", s.dnsRespectRules)
        put("dnsEnhancedMode", s.dnsEnhancedMode)
        put("dnsFakeIpRange", s.dnsFakeIpRange)
        put("dnsNameserver", JSONArray(s.dnsNameserver))
        put("dnsDefaultNameserver", JSONArray(s.dnsDefaultNameserver))
        put("dnsFallback", JSONArray(s.dnsFallback))
        put("dnsProxyServerNameserver", JSONArray(s.dnsProxyServerNameserver))
        put("dnsFakeIpFilter", JSONArray(s.dnsFakeIpFilter))
        put("autoUpdate", s.autoUpdate)
        put("webdavUrl", s.webdavUrl)
        put("webdavUser", s.webdavUser)
        put("webdavPassword", s.webdavPassword)
        put("webdavPath", s.webdavPath)
        put("geoAutoDownload", s.geoAutoDownload)
        put("geoBaseUrl", s.geoBaseUrl)
    }

    fun decode(json: JSONObject): AppSettings {
        val defaults = AppSettings()
        val storedPreset = json.optString("userAgentPreset", "")
        val storedCustom = json.optString("customUserAgent", "")
        val userAgentPreset = storedPreset.ifBlank {
            if (storedCustom.isBlank() || storedCustom == UserAgentPresets.LEGACY_DEFAULT) {
                UserAgentPresets.DEFAULT
            } else {
                UserAgentPresets.CUSTOM
            }
        }
        val customUserAgent = if (storedPreset.isBlank() && userAgentPreset == UserAgentPresets.DEFAULT) {
            ""
        } else {
            storedCustom
        }
        return AppSettings(
            activeProfileId = json.optLong("activeProfileId", defaults.activeProfileId),
            darkMode = json.optString("darkMode", defaults.darkMode),
            language = json.optString("language", defaults.language),
            vpnEnable = json.optBoolean("vpnEnable", defaults.vpnEnable),
            mixedPort = json.optInt("mixedPort", defaults.mixedPort).coerceIn(1, 65535),
            outboundMode = json.optString("outboundMode", "").takeIf { it in listOf("rule", "global", "direct") }.orEmpty(),
            dashboardCards = json.optJSONArray("dashboardCards")?.toStringList()?.distinct()
                ?.filter { it in defaults.dashboardCards || it in listOf("memory", "quick", "vpn", "add", "wideMode", "favorites") }
                ?.takeUnless { !json.has("proxyStyle") && it == listOf("profile", "speed", "mode", "traffic", "memory", "quick") }
                ?.ifEmpty { defaults.dashboardCards } ?: defaults.dashboardCards,
            proxyStyle = json.optString("proxyStyle", defaults.proxyStyle),
            proxySort = json.optString("proxySort", defaults.proxySort),
            proxyLayout = json.optString("proxyLayout", defaults.proxyLayout),
            proxySize = json.optString("proxySize", defaults.proxySize),
            proxyIcons = json.optString("proxyIcons", defaults.proxyIcons),
            favoriteGroups = json.optJSONArray("favoriteGroups")?.toStringList().orEmpty(),
            allowLan = json.optBoolean("allowLan", defaults.allowLan),
            ipv6 = json.optBoolean("ipv6", defaults.ipv6),
            systemProxy = json.optBoolean("systemProxy", defaults.systemProxy),
            allowBypass = json.optBoolean("allowBypass", defaults.allowBypass),
            bypassDomain = json.optJSONArray("bypassDomain")?.toStringList() ?: defaults.bypassDomain,
            dnsHijacking = json.optBoolean("dnsHijacking", defaults.dnsHijacking),
            stack = json.optString("stack", defaults.stack),
            routeAddress = json.optJSONArray("routeAddress")?.toStringList() ?: defaults.routeAddress,
            accessControlEnable = json.optBoolean("accessControlEnable", defaults.accessControlEnable),
            accessControlMode = json.optString("accessControlMode", defaults.accessControlMode),
            acceptList = json.optJSONArray("acceptList")?.toStringList() ?: defaults.acceptList,
            rejectList = json.optJSONArray("rejectList")?.toStringList() ?: defaults.rejectList,
            testUrl = json.optString("testUrl", defaults.testUrl),
            selectedMap = parseStringMap(json.optJSONObject("selectedMap")),
            onlyStatisticsProxy = json.optBoolean("onlyStatisticsProxy", defaults.onlyStatisticsProxy),
            userAgentPreset = userAgentPreset,
            customUserAgent = customUserAgent,
            logLevel = json.optString("logLevel", defaults.logLevel),
            unifiedDelay = json.optBoolean("unifiedDelay", defaults.unifiedDelay),
            tcpConcurrent = json.optBoolean("tcpConcurrent", defaults.tcpConcurrent),
            keepAliveInterval = json.optInt("keepAliveInterval", defaults.keepAliveInterval).coerceIn(0, 3600),
            customHosts = json.optString("customHosts", defaults.customHosts),
            appendSystemDns = json.optBoolean("appendSystemDns", defaults.appendSystemDns),
            overrideDns = json.optBoolean("overrideDns", defaults.overrideDns),
            dnsEnable = json.optBoolean("dnsEnable", defaults.dnsEnable),
            dnsIpv6 = json.optBoolean("dnsIpv6", defaults.dnsIpv6),
            dnsPreferH3 = json.optBoolean("dnsPreferH3", defaults.dnsPreferH3),
            dnsUseHosts = json.optBoolean("dnsUseHosts", defaults.dnsUseHosts),
            dnsUseSystemHosts = json.optBoolean("dnsUseSystemHosts", defaults.dnsUseSystemHosts),
            dnsRespectRules = json.optBoolean("dnsRespectRules", defaults.dnsRespectRules),
            dnsEnhancedMode = json.optString("dnsEnhancedMode", defaults.dnsEnhancedMode),
            dnsFakeIpRange = json.optString("dnsFakeIpRange", defaults.dnsFakeIpRange),
            dnsNameserver = json.optJSONArray("dnsNameserver")?.toStringList() ?: defaults.dnsNameserver,
            dnsDefaultNameserver = json.optJSONArray("dnsDefaultNameserver")?.toStringList() ?: defaults.dnsDefaultNameserver,
            dnsFallback = json.optJSONArray("dnsFallback")?.toStringList() ?: defaults.dnsFallback,
            dnsProxyServerNameserver = json.optJSONArray("dnsProxyServerNameserver")?.toStringList() ?: defaults.dnsProxyServerNameserver,
            dnsFakeIpFilter = json.optJSONArray("dnsFakeIpFilter")?.toStringList() ?: defaults.dnsFakeIpFilter,
            autoUpdate = json.optBoolean("autoUpdate", defaults.autoUpdate),
            webdavUrl = json.optString("webdavUrl", defaults.webdavUrl),
            webdavUser = json.optString("webdavUser", defaults.webdavUser),
            webdavPassword = json.optString("webdavPassword", defaults.webdavPassword),
            webdavPath = json.optString("webdavPath", defaults.webdavPath),
            geoAutoDownload = json.optBoolean("geoAutoDownload", defaults.geoAutoDownload),
            geoBaseUrl = json.optString("geoBaseUrl", defaults.geoBaseUrl),
        )
    }

    private fun JSONArray.toStringList(): List<String> = buildList {
        for (i in 0 until length()) {
            val value = optString(i)
            if (value.isNotBlank()) add(value)
        }
    }

    private fun parseStringMap(json: JSONObject?): Map<String, String> {
        if (json == null) return emptyMap()
        return buildMap {
            json.keys().forEach { key -> put(key, json.optString(key)) }
        }
    }

    companion object {
        private const val PREFS_NAME = "lclash_prefs"
        private const val KEY_SETTINGS = "settings_json"
    }
}

fun AppSettings.effectiveUserAgent(): String =
    UserAgentPresets.effective(userAgentPreset, customUserAgent)

fun AppSettings.vpnOptions(): VpnOptions = VpnOptions(
    enable = vpnEnable,
    port = mixedPort.coerceIn(1, 65535),
    ipv6 = ipv6,
    dnsHijacking = dnsHijacking,
    accessControlProps = AccessControlProps(
        enable = accessControlEnable,
        mode = AccessControlMode.fromWire(accessControlMode),
        acceptList = acceptList,
        rejectList = rejectList,
    ),
    allowBypass = allowBypass,
    systemProxy = systemProxy,
    bypassDomain = bypassDomain,
    stack = stack.ifBlank { "mixed" },
    routeAddress = routeAddress,
)

