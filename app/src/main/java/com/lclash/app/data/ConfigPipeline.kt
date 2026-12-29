package com.lclash.app.data

import com.lclash.service.GlobalState
import org.json.JSONObject
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.util.Date

/**
 * Transforms a subscription / local Clash YAML profile into the effective
 * configuration handed to mihomo. Mirrors the FlClash pipeline:
 * raw profile -> app settings -> custom rules -> JS override (main(config)).
 */
object ConfigPipeline {

    fun parseYaml(text: String): MutableMap<String, Any?> {
        require(text.isNotBlank()) { "配置内容为空" }
        val loaderOptions = LoaderOptions().apply {
            isAllowDuplicateKeys = false
            maxAliasesForCollections = 50
            nestingDepthLimit = 100
            codePointLimit = 32 * 1024 * 1024
        }
        val yaml = Yaml(SafeConstructor(loaderOptions))
        val loaded = yaml.load<Any?>(text) ?: error("配置内容不是有效的 YAML 对象")
        val map = deepMutable(loaded) as? MutableMap<String, Any?>
            ?: error("配置根节点必须是对象（map）")
        return map
    }

    fun dumpYaml(config: Map<String, Any?>): String {
        val options = DumperOptions().apply {
            defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
            isPrettyFlow = true
            indent = 2
            indicatorIndent = 0
            width = 4096
            lineBreak = DumperOptions.LineBreak.UNIX
        }
        val yaml = Yaml(options)
        return yaml.dump(deepMutable(config))
    }

    fun validateRaw(text: String) {
        val map = parseYaml(text)
        require(map.isNotEmpty()) { "配置内容为空" }
    }

    fun effectiveMode(settings: AppSettings): String =
        settings.outboundMode.takeIf { it in OUTBOUND_MODES } ?: "rule"

    fun applySettings(
        config: MutableMap<String, Any?>,
        settings: AppSettings,
        externalUiPath: String? = null,
    ): MutableMap<String, Any?> {
        config["mixed-port"] = settings.mixedPort
        config["allow-lan"] = settings.allowLan
        config["ipv6"] = settings.ipv6
        // Disable other inbound listeners; Lclash exposes only the mixed port.
        config["port"] = 0
        config["socks-port"] = 0
        config["redir-port"] = 0
        config["tproxy-port"] = 0
        // Outbound mode is always owned by app settings (default: rule); a
        // profile-provided `mode` (e.g. direct) must never override the UI choice.
        config["mode"] = effectiveMode(settings)
        val logLevel = settings.logLevel.lowercase()
        config["log-level"] = if (logLevel in LOG_LEVELS) logLevel else "info"
        config["unified-delay"] = settings.unifiedDelay
        config["tcp-concurrent"] = settings.tcpConcurrent
        config["keep-alive-interval"] = settings.keepAliveInterval.coerceIn(0, 3600)
        config["global-ua"] = settings.effectiveUserAgent()

        // GEO resources: FlClash applies these through RawConfig fields
        // (geox-url / geodata-loader / geo-auto-update / geo-update-interval).
        val geoUrls = settings.geoUrls()
        config["geox-url"] = linkedMapOf(
            "mmdb" to geoUrls.getValue(GeoResource.MMDB),
            "asn" to geoUrls.getValue(GeoResource.ASN),
            "geoip" to geoUrls.getValue(GeoResource.GEOIP),
            "geosite" to geoUrls.getValue(GeoResource.GEOSITE),
        )
        config["geodata-loader"] = if (settings.geodataLoader == "standard") "standard" else "memconservative"
        config["geo-auto-update"] = settings.geoAutoUpdate
        config["geo-update-interval"] = settings.geoAutoUpdateInterval.coerceAtLeast(1)

        // Never inherit a profile-provided controller. When external control is
        // enabled by the user, expose only our loopback/LAN-with-secret endpoint.
        config.remove("external-controller")
        config.remove("external-controller-tls")
        config.remove("external-controller-unix")
        config.remove("external-controller-pipe")
        config.remove("external-controller-cors")
        config.remove("external-ui")
        config.remove("external-ui-url")
        config.remove("external-ui-name")
        config.remove("secret")
        if (settings.externalControllerEnabled) {
            val secret = settings.externalControllerSecret.trim()
            val host = if (settings.allowLan && secret.isNotEmpty()) "0.0.0.0" else "127.0.0.1"
            val port = settings.externalControllerPort.coerceIn(1, 65535)
            config["external-controller"] = "$host:$port"
            if (secret.isNotEmpty()) config["secret"] = secret
            if (!externalUiPath.isNullOrBlank()) config["external-ui"] = externalUiPath
        }

        val tun = (config["tun"] as? Map<*, *>)?.let { deepMutable(it) as? MutableMap<String, Any?> }
            ?: mutableMapOf()
        // Android VpnService owns the TUN device; mihomo only attaches to its fd.
        tun["enable"] = false
        config["tun"] = tun

        val profile = (config["profile"] as? Map<*, *>)?.let { deepMutable(it) as? MutableMap<String, Any?> }
            ?: mutableMapOf()
        profile["store-selected"] = false
        profile["store-fake-ip"] = true
        config["profile"] = profile

        // Hosts: profile entries are kept, custom "domain ip[,ip]" lines merge on top.
        val customHosts = parseHosts(settings.customHosts)
        if (customHosts.isNotEmpty()) {
            val hosts = (config["hosts"] as? Map<*, *>)?.let { deepMutable(it) as? MutableMap<String, Any?> }
                ?: linkedMapOf()
            customHosts.forEach { (domain, addresses) -> hosts[domain] = addresses }
            config["hosts"] = hosts
        }

        // DNS: mirror FlClash's overrideDns / appended system DNS behavior.
        val rawDns = (config["dns"] as? Map<*, *>)?.let { deepMutable(it) as? MutableMap<String, Any?> }
            ?: linkedMapOf()
        val profileDnsEnabled = rawDns["enable"] == true
        if (settings.overrideDns || !profileDnsEnabled) {
            val nameserver = settings.dnsNameserver.filter { it.isNotBlank() }.toMutableList()
            if (!settings.dnsEnable && "system://" !in nameserver) nameserver.add("system://")
            val enhancedMode = settings.dnsEnhancedMode.takeIf { it in DNS_MODES } ?: "fake-ip"
            val dns = linkedMapOf<String, Any?>(
                "enable" to settings.dnsEnable,
                "listen" to "0.0.0.0:1053",
                "ipv6" to settings.dnsIpv6,
                "prefer-h3" to settings.dnsPreferH3,
                "use-hosts" to settings.dnsUseHosts,
                "use-system-hosts" to settings.dnsUseSystemHosts,
                "respect-rules" to settings.dnsRespectRules,
                "enhanced-mode" to enhancedMode,
                "fake-ip-range" to settings.dnsFakeIpRange.trim().ifBlank { "198.18.0.1/16" },
                "fake-ip-filter" to settings.dnsFakeIpFilter.filter { it.isNotBlank() },
                "default-nameserver" to settings.dnsDefaultNameserver.filter { it.isNotBlank() },
                "nameserver" to nameserver,
                "fallback" to settings.dnsFallback.filter { it.isNotBlank() },
                "proxy-server-nameserver" to settings.dnsProxyServerNameserver.filter { it.isNotBlank() },
                "nameserver-policy" to linkedMapOf<String, Any?>(
                    "www.baidu.com" to "114.114.114.114",
                    "+.internal.crop.com" to "10.0.0.1",
                    "geosite:cn" to "https://doh.pub/dns-query",
                ),
            )
            config["dns"] = dns
        }
        if (settings.appendSystemDns) {
            val dns = (config["dns"] as? Map<*, *>)?.let { deepMutable(it) as? MutableMap<String, Any?> }
                ?: linkedMapOf()
            val nameserver = when (val current = dns["nameserver"]) {
                is List<*> -> current.map { it.toString() }.toMutableList()
                is String -> mutableListOf(current)
                else -> mutableListOf()
            }
            if ("system://" !in nameserver) nameserver.add("system://")
            dns["nameserver"] = nameserver
            config["dns"] = dns
        }
        return config
    }

    private val LOG_LEVELS = setOf("debug", "info", "warning", "error", "silent")
    private val DNS_MODES = setOf("fake-ip", "redir-host")
    private val OUTBOUND_MODES = setOf("rule", "global", "direct")

    private fun parseHosts(text: String): Map<String, List<String>> {
        if (text.isBlank()) return emptyMap()
        val result = linkedMapOf<String, List<String>>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val normalized = line.replace('=', ' ').replace(',', ' ')
            val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.size < 2) return@forEach
            val domain = tokens.first().lowercase()
            val addresses = tokens.drop(1).filter { it.isNotBlank() }
            if (domain.isNotEmpty() && addresses.isNotEmpty()) result[domain] = addresses
        }
        return result
    }

    fun applyRules(config: MutableMap<String, Any?>, rules: List<RuleItem>) {
        if (rules.isEmpty()) return
        val existing = when (val raw = config["rules"]) {
            is List<*> -> raw.map { it.toString() }.toMutableList()
            else -> mutableListOf()
        }
        val extra = rules
            .filter { it.content.isNotBlank() && it.ruleTarget.isNotBlank() }
            .sortedBy { it.order ?: "" }
            .map { it.asRuleLine() }
        existing.addAll(0, extra)
        config["rules"] = existing
    }

    fun applyScript(
        config: MutableMap<String, Any?>,
        script: String?,
        failOnError: Boolean = true,
    ): MutableMap<String, Any?> {
        if (script.isNullOrBlank()) return config
        return try {
            val transformed = JsOverrideEngine.apply(script, config)
            deepMutable(transformed) as? MutableMap<String, Any?>
                ?: error("JS 脚本必须返回配置对象")
        } catch (error: Throwable) {
            GlobalState.log("JS override failed: $error")
            if (failOnError) throw IllegalStateException("JS 脚本执行失败: ${error.message ?: error.javaClass.simpleName}")
            config
        }
    }

    /** Extracts proxy-groups for persistence / recovery without breaking the config. */
    fun extractProxyGroups(config: Map<String, Any?>): List<JSONObject> {
        val groups = config["proxy-groups"] as? List<*> ?: return emptyList()
        return groups.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val name = map["name"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            JSONObject().apply {
                put("name", name)
                put("type", map["type"]?.toString() ?: "select")
                (map["proxies"] as? List<*>)?.let { put("proxies", org.json.JSONArray(it)) }
                (map["use"] as? List<*>)?.let { put("use", org.json.JSONArray(it)) }
                map["url"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("url", it) }
                (map["interval"] as? Number)?.toInt()?.let { put("interval", it) }
                (map["timeout"] as? Number)?.toInt()?.let { put("timeout", it) }
                (map["max-failed-times"] as? Number)?.toInt()?.let { put("max-failed-times", it) }
                map["filter"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("filter", it) }
                map["exclude-filter"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("exclude-filter", it) }
                map["exclude-type"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("exclude-type", it) }
                if (map.containsKey("include-all")) put("include-all", map["include-all"] == true)
                if (map.containsKey("include-all-proxies")) put("include-all-proxies", map["include-all-proxies"] == true)
                if (map.containsKey("include-all-providers")) put("include-all-providers", map["include-all-providers"] == true)
                if (map["hidden"] == true) put("hidden", true)
            }
        }
    }

    fun deepMutable(value: Any?): Any? = when (value) {
        null -> null
        is Map<*, *> -> LinkedHashMap<String, Any?>().apply {
            value.forEach { (k, v) -> put(k.toString(), deepMutable(v)) }
        }
        is Iterable<*> -> value.mapTo(ArrayList()) { deepMutable(it) }
        is Array<*> -> value.mapTo(ArrayList()) { deepMutable(it) }
        is Date -> value.toString()
        is String, is Number, is Boolean -> value
        else -> value.toString()
    }
}
