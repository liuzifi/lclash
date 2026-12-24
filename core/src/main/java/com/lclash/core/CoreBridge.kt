package com.lclash.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class CoreProbe(
    val loaded: Boolean,
    val isInit: Boolean?,
    val error: String?,
) {
    val summary: String
        get() = when {
            !loaded -> "原生库未加载：$error"
            error != null -> "原生库已加载，核心调用失败：$error"
            else -> "原生库已加载，isInit=$isInit"
        }
}

object CoreBridge {
    suspend fun probe(): CoreProbe = withContext(Dispatchers.IO) {
        try {
            val raw = invoke("getIsInit")
            val isInit = runCatching { JSONObject(raw.orEmpty()).optBoolean("result") }.getOrNull()
            CoreProbe(loaded = true, isInit = isInit, error = null)
        } catch (error: UnsatisfiedLinkError) {
            CoreProbe(loaded = false, isInit = null, error = error.describe())
        } catch (error: ExceptionInInitializerError) {
            CoreProbe(loaded = false, isInit = null, error = error.describe())
        } catch (error: NoClassDefFoundError) {
            CoreProbe(loaded = false, isInit = null, error = error.describe())
        } catch (error: Throwable) {
            CoreProbe(loaded = true, isInit = null, error = error.describe())
        }
    }

    suspend fun invoke(method: String, arguments: Any? = null): String? =
        suspendCancellableCoroutine { continuation ->
            val payload = JSONObject().apply {
                put("id", "req-${System.nanoTime()}")
                put("method", method)
                if (arguments != null) {
                    put("arguments", arguments)
                }
            }
            try {
                Core.invokeMethod(payload.toString()) { result ->
                    if (continuation.isActive) {
                        continuation.resume(result)
                    }
                }
            } catch (error: Throwable) {
                if (continuation.isActive) {
                    continuation.resumeWithException(error)
                }
            }
        }

    private fun Throwable.describe(): String = "${javaClass.simpleName}: ${message.orEmpty()}"
}
