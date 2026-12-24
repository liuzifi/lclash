package com.lclash.app.data

import android.content.Context
import com.lclash.service.AccessControlMode
import com.lclash.service.models.AccessControlProps
import com.lclash.service.models.VpnOptions
import org.json.JSONArray
import org.json.JSONObject

data class AppSettings(
    val activeProfileId: Long = 0L,
    val darkMode: String = "system",
    val language: String = "system",
    val vpnEnable: Boolean = true,
    val mixedPort: Int = 7890,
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
    val customUserAgent: String = "clash.meta/Lclash/0.2.0",
    val autoUpdate: Boolean = false,
    val webdavUrl: String = "",
    val webdavUser: String = "",
    val webdavPassword: String = "",
    val webdavPath: String = "lclash/backup.zip",
    val geoAutoDownload: Boolean = true,
    val geoBaseUrl: String = "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/",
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
        put("customUserAgent", s.customUserAgent)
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
        return AppSettings(
            activeProfileId = json.optLong("activeProfileId", defaults.activeProfileId),
            darkMode = json.optString("darkMode", defaults.darkMode),
            language = json.optString("language", defaults.language),
            vpnEnable = json.optBoolean("vpnEnable", defaults.vpnEnable),
            mixedPort = json.optInt("mixedPort", defaults.mixedPort).coerceIn(1, 65535),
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
            customUserAgent = json.optString("customUserAgent", defaults.customUserAgent),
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

