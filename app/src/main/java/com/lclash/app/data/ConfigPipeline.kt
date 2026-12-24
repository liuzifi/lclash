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
            indicatorIndent = 2
            isIndentWithIndicator = true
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

    fun applySettings(
        config: MutableMap<String, Any?>,
        settings: AppSettings,
    ): MutableMap<String, Any?> {
        config["mixed-port"] = settings.mixedPort
        config["allow-lan"] = settings.allowLan
        config["ipv6"] = settings.ipv6
        // Disable other inbound listeners; Lclash exposes only the mixed port.
        config["port"] = 0
        config["socks-port"] = 0
        config["redir-port"] = 0
        config["tproxy-port"] = 0
        if (config["mode"] !is String || (config["mode"] as String).isBlank()) {
            config["mode"] = "rule"
        }
        if (config["log-level"] !is String || (config["log-level"] as String).isBlank()) {
            config["log-level"] = "info"
        }
        // The app talks to the core via JNI. Never leave a profile-provided
        // controller exposed on a public interface.
        config.remove("external-controller")
        config.remove("external-controller-tls")
        config.remove("external-ui")
        config.remove("secret")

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
        return config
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
