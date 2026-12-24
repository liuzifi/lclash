package com.lclash.app.data

import com.lclash.service.GlobalState
import java.lang.reflect.InvocationTargetException

/**
 * Executes user override scripts with the same contract as FlClash:
 *
 * ```js
 * function main(config) {
 *   config['mixed-port'] = 7890;
 *   return config;
 * }
 * ```
 *
 * QuickJS is invoked reflectively so that a missing native library on an
 * unsupported ABI degrades to a clear runtime error instead of breaking class
 * loading for the rest of the app. The dependency is bundled and kept by R8.
 */
object JsOverrideEngine {
    private const val QUICKJS_CLASS = "app.cash.quickjs.QuickJs"
    private const val CONSOLE_SHIM =
        "var console = { log: function(){}, info: function(){}, warn: function(){}, error: function(){} };\n"

    fun isAvailable(): Boolean = runCatching {
        Class.forName(QUICKJS_CLASS).getMethod("create")
    }.isSuccess

    fun apply(script: String, config: Map<String, Any?>): Map<String, Any?> {
        val configJson = JsonUtils.toJson(config)
        val wrapped = buildString {
            append(CONSOLE_SHIM)
            append("var __lclash_config = ").append(configJson).append(";\n")
            append(script).append("\n")
            append(
                ";(function(){ if (typeof main === 'function') { " +
                    "var __result = main(__lclash_config); " +
                    "return JSON.stringify(__result === undefined ? __lclash_config : __result); " +
                    "} return JSON.stringify(__lclash_config); })()",
            )
        }
        val result = evaluate(wrapped)
            ?: error("QuickJS 未返回结果")
        val parsed = JsonUtils.parse(result) as? Map<*, *>
            ?: error("JS 脚本返回了非法配置")
        return parsed.entries.associate { it.key.toString() to it.value }
    }

    private fun evaluate(script: String): String? {
        try {
            val clazz = Class.forName(QUICKJS_CLASS)
            val instance = clazz.getMethod("create").invoke(null)
                ?: error("QuickJS 初始化失败")
            try {
                val evaluate = clazz.getMethod("evaluate", String::class.java)
                return evaluate.invoke(instance, script) as? String
            } finally {
                runCatching { clazz.getMethod("close").invoke(instance) }
            }
        } catch (error: InvocationTargetException) {
            val cause = error.targetException ?: error
            throw IllegalStateException(cause.message ?: cause.javaClass.simpleName, cause)
        } catch (error: ClassNotFoundException) {
            GlobalState.log("QuickJS unavailable: $error")
            throw IllegalStateException("当前设备缺少 QuickJS 运行库，无法执行 JS 覆写", error)
        }
    }

    fun sampleScript(): String = """
        function main(config) {
          // config 是完整的 Clash 配置对象，可直接修改后返回。
          // 例如：config['allow-lan'] = false;
          return config;
        }
    """.trimIndent()
}
