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
    val palette: String = "blue",
    val language: String = "system",
    val fontScale: Float = 1f,
    val vpnEnable: Boolean = true,
    val autoRun: Boolean = false,
    val silentLaunch: Boolean = false,
    val closeConnections: Boolean = true,
    val tabAnimation: Boolean = true,
    val logcat: Boolean = true,
    val autoCheckUpdate: Boolean = true,
    val crashlytics: Boolean = true,
    val lightMode: Boolean = false,
    val lightModeDelayMinutes: Int = 5,
    val excludeFromVpn: Boolean = false,
    val mixedPort: Int = 7890,
    val externalControllerEnabled: Boolean = false,
    val externalControllerPort: Int = ExternalControl.DEFAULT_PORT,
    val externalControllerSecret: String = "",
    val dashboardPanel: String = ExternalControl.ZASHBOARD,
    val dashboardPanelHttps: Boolean = true,
    val outboundMode: String = "rule",
    val dashboardCards: List<String> = listOf("profile", "add", "speed", "mode", "network", "traffic", "lan"),
    val proxyStyle: String = "tab",
    val proxySort: String = "default",
    val proxyLayout: String = "standard",
    val proxySize: String = "expand",
    val proxyIcons: String = "standard",
    val favoriteGroups: List<String> = emptyList(),
    val favoriteNodes: List<String> = emptyList(),
    val favoriteSettings: List<String> = emptyList(),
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
    val accessControlSort: String = "none",
    val accessControlFilterSystem: Boolean = true,
    val accessControlFilterNonInternet: Boolean = true,
    val testUrl: String = "http://www.gstatic.com/generate_204",
    val selectedMap: Map<String, String> = emptyMap(),
    val onlyStatisticsProxy: Boolean = false,
    val userAgentPreset: String = UserAgentPresets.DEFAULT,
    val customUserAgent: String = "",
    val autoUpdate: Boolean = false,
    val webdavProfiles: List<WebDavProfile> = emptyList(),
    val selectedWebDavProfileId: String = "",
    val geoMmdbUrl: String = GeoDefaults.MMDB_URL,
    val geoAsnUrl: String = GeoDefaults.ASN_URL,
    val geoGeoipUrl: String = GeoDefaults.GEOIP_URL,
    val geoGeositeUrl: String = GeoDefaults.GEOSITE_URL,
    val geoAutoUpdate: Boolean = false,
    val geoAutoUpdateInterval: Int = 24,
    val geodataLoader: String = "memconservative",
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

data class WebDavProfile(
    val id: String,
    val name: String,
    val url: String,
    val user: String = "",
    val password: String = "",
    val path: String = "lclash/backup.zip",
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
        put("palette", s.palette)
        put("language", s.language)
        put("fontScale", s.fontScale.toDouble())
        put("vpnEnable", s.vpnEnable)
        put("autoRun", s.autoRun)
        put("silentLaunch", s.silentLaunch)
        put("closeConnections", s.closeConnections)
        put("tabAnimation", s.tabAnimation)
        put("logcat", s.logcat)
        put("autoCheckUpdate", s.autoCheckUpdate)
        put("crashlytics", s.crashlytics)
        put("lightMode", s.lightMode)
        put("lightModeDelayMinutes", s.lightModeDelayMinutes)
        put("excludeFromVpn", s.excludeFromVpn)
        put("mixedPort", s.mixedPort)
        put("externalControllerEnabled", s.externalControllerEnabled)
        put("externalControllerPort", s.externalControllerPort)
        put("externalControllerSecret", s.externalControllerSecret)
        put("dashboardPanel", ExternalControl.normalizePanel(s.dashboardPanel))
        put("dashboardPanelHttps", s.dashboardPanelHttps)
        put("outboundMode", s.outboundMode)
        put("dashboardCards", JSONArray(s.dashboardCards))
        put("dashboardCardsVersion", 2)
        put("proxyStyle", s.proxyStyle)
        put("proxySort", s.proxySort)
        put("proxyLayout", s.proxyLayout)
        put("proxySize", s.proxySize)
        put("proxyIcons", s.proxyIcons)
        put("favoriteGroups", JSONArray(s.favoriteGroups))
        put("favoriteNodes", JSONArray(s.favoriteNodes))
        put("favoriteSettings", JSONArray(s.favoriteSettings))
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
        put("accessControlSort", s.accessControlSort)
        put("accessControlFilterSystem", s.accessControlFilterSystem)
        put("accessControlFilterNonInternet", s.accessControlFilterNonInternet)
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
        put("webdavProfiles", JSONArray().apply {
            s.webdavProfiles.forEach { profile ->
                put(JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("url", profile.url)
                    put("user", profile.user)
                    put("password", profile.password)
                    put("path", profile.path)
                })
            }
        })
        put("selectedWebDavProfileId", s.selectedWebDavProfileId)
        put("geoMmdbUrl", s.geoMmdbUrl)
        put("geoAsnUrl", s.geoAsnUrl)
        put("geoGeoipUrl", s.geoGeoipUrl)
        put("geoGeositeUrl", s.geoGeositeUrl)
        put("geoAutoUpdate", s.geoAutoUpdate)
        put("geoAutoUpdateInterval", s.geoAutoUpdateInterval)
        put("geodataLoader", s.geodataLoader)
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
        val storedWebDav = json.optJSONArray("webdavProfiles")?.let { array ->
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val url = item.optString("url").trim()
                    if (url.isBlank()) continue
                    add(WebDavProfile(
                        id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        name = item.optString("name").ifBlank { url.substringAfterLast('/').ifBlank { url } },
                        url = url,
                        user = item.optString("user"),
                        password = item.optString("password"),
                        path = item.optString("path", "lclash/backup.zip"),
                    ))
                }
            }
        } ?: emptyList()
        val webDavProfiles = if (storedWebDav.isNotEmpty()) storedWebDav else {
            val legacyUrl = json.optString("webdavUrl").trim()
            if (legacyUrl.isBlank()) emptyList() else listOf(WebDavProfile(
                id = "legacy-webdav",
                name = legacyUrl.substringAfterLast('/').ifBlank { legacyUrl },
                url = legacyUrl,
                user = json.optString("webdavUser"),
                password = json.optString("webdavPassword"),
                path = json.optString("webdavPath", "lclash/backup.zip"),
            ))
        }
        val requestedWebDavId = json.optString("selectedWebDavProfileId")
        val selectedWebDavId = requestedWebDavId.takeIf { id -> webDavProfiles.any { it.id == id } }
            ?: webDavProfiles.firstOrNull()?.id.orEmpty()
        return AppSettings(
            activeProfileId = json.optLong("activeProfileId", defaults.activeProfileId),
            darkMode = json.optString("darkMode", defaults.darkMode),
            palette = json.optString("palette", defaults.palette),
            language = json.optString("language", defaults.language),
            fontScale = json.optDouble("fontScale", defaults.fontScale.toDouble())
                .toFloat().takeIf { it.isFinite() }?.coerceIn(0.8f, 1.4f) ?: defaults.fontScale,
            vpnEnable = json.optBoolean("vpnEnable", defaults.vpnEnable),
            autoRun = json.optBoolean("autoRun", defaults.autoRun),
            silentLaunch = json.optBoolean("silentLaunch", defaults.silentLaunch),
            closeConnections = json.optBoolean("closeConnections", defaults.closeConnections),
            tabAnimation = json.optBoolean("tabAnimation", defaults.tabAnimation),
            logcat = json.optBoolean("logcat", defaults.logcat),
            autoCheckUpdate = json.optBoolean("autoCheckUpdate", defaults.autoCheckUpdate),
            crashlytics = json.optBoolean("crashlytics", defaults.crashlytics),
            lightMode = json.optBoolean("lightMode", defaults.lightMode),
            lightModeDelayMinutes = json.optInt("lightModeDelayMinutes", defaults.lightModeDelayMinutes)
                .coerceIn(1, 60),
            excludeFromVpn = json.optBoolean("excludeFromVpn", defaults.excludeFromVpn),
            mixedPort = json.optInt("mixedPort", defaults.mixedPort).coerceIn(1, 65535),
            externalControllerEnabled = json.optBoolean("externalControllerEnabled", defaults.externalControllerEnabled),
            externalControllerPort = json.optInt("externalControllerPort", defaults.externalControllerPort)
                .takeIf { it in 1..65535 } ?: defaults.externalControllerPort,
            externalControllerSecret = json.optString("externalControllerSecret", defaults.externalControllerSecret),
            dashboardPanel = ExternalControl.normalizePanel(
                json.optString("dashboardPanel", defaults.dashboardPanel),
            ),
            dashboardPanelHttps = json.optBoolean("dashboardPanelHttps", defaults.dashboardPanelHttps),
            outboundMode = json.optString("outboundMode", defaults.outboundMode)
                .takeIf { it in listOf("rule", "global", "direct") } ?: defaults.outboundMode,
            dashboardCards = run {
                val allowed = defaults.dashboardCards + listOf("memory", "quick", "vpn", "wideMode", "favorites")
                val stored = json.optJSONArray("dashboardCards")?.toStringList()
                    ?: return@run defaults.dashboardCards
                val list = stored.distinct().filter { it in allowed }.toMutableList()
                // v2: introduce the dashboard "add node" card right after the active profile card.
                if (json.optInt("dashboardCardsVersion", 1) < 2) {
                    if ("add" !in list) list.add(1.coerceAtMost(list.size), "add")
                    if (list.isEmpty()) list.addAll(defaults.dashboardCards)
                }
                list.ifEmpty { defaults.dashboardCards }
            },
            proxyStyle = json.optString("proxyStyle", defaults.proxyStyle),
            proxySort = json.optString("proxySort", defaults.proxySort),
            proxyLayout = json.optString("proxyLayout", defaults.proxyLayout),
            proxySize = json.optString("proxySize", defaults.proxySize),
            proxyIcons = json.optString("proxyIcons", defaults.proxyIcons),
            favoriteGroups = json.optJSONArray("favoriteGroups")?.toStringList().orEmpty(),
            favoriteNodes = json.optJSONArray("favoriteNodes")?.toStringList().orEmpty(),
            favoriteSettings = json.optJSONArray("favoriteSettings")?.toStringList().orEmpty().distinct(),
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
            accessControlSort = json.optString("accessControlSort", defaults.accessControlSort)
                .takeIf { it == "none" || it == "name" || it == "time" } ?: defaults.accessControlSort,
            accessControlFilterSystem = json.optBoolean("accessControlFilterSystem", defaults.accessControlFilterSystem),
            accessControlFilterNonInternet = json.optBoolean("accessControlFilterNonInternet", defaults.accessControlFilterNonInternet),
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
            webdavProfiles = webDavProfiles,
            selectedWebDavProfileId = selectedWebDavId,
            geoMmdbUrl = legacyGeoUrl(json, "geoMmdbUrl", "geoip.metadb", defaults.geoMmdbUrl),
            geoAsnUrl = legacyGeoUrl(json, "geoAsnUrl", "GeoLite2-ASN.mmdb", defaults.geoAsnUrl),
            geoGeoipUrl = legacyGeoUrl(json, "geoGeoipUrl", "geoip.dat", defaults.geoGeoipUrl),
            geoGeositeUrl = legacyGeoUrl(json, "geoGeositeUrl", "geosite.dat", defaults.geoGeositeUrl),
            geoAutoUpdate = json.optBoolean(
                "geoAutoUpdate",
                json.optBoolean("geoAutoDownload", defaults.geoAutoUpdate),
            ),
            geoAutoUpdateInterval = json.optInt("geoAutoUpdateInterval", defaults.geoAutoUpdateInterval)
                .takeIf { it > 0 } ?: defaults.geoAutoUpdateInterval,
            geodataLoader = json.optString("geodataLoader", defaults.geodataLoader)
                .takeIf { it == "standard" || it == "memconservative" } ?: defaults.geodataLoader,
        )
    }

    /** Migrates the pre-FlClash single `geoBaseUrl` setting into per-resource URLs. */
    private fun legacyGeoUrl(json: JSONObject, key: String, remoteName: String, default: String): String {
        val stored = json.optString(key).trim()
        if (stored.isNotEmpty()) return stored
        val legacyBase = json.optString("geoBaseUrl").trim().trimEnd('/')
        return if (legacyBase.isEmpty()) default else "$legacyBase/$remoteName"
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
    excludeSelfFromVpn = excludeFromVpn,
)

