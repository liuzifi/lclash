package com.lclash.app.service

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.VpnService as SystemVpnService
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.lclash.app.AppGraph
import com.lclash.app.MainActivity
import com.lclash.core.Core
import com.lclash.core.CoreBridge
import com.lclash.service.GlobalState
import com.lclash.service.ServiceConfig
import com.lclash.service.VpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class RunState {
    STOPPED,
    STARTING,
    STARTED,
    STOPPING,
}

/**
 * Owns the VPN lifecycle:
 *  1. Build the effective config and feed it to the Go core via quickSetup.
 *  2. Bind to the in-process [VpnService] and start TUN / foreground modules.
 *
 * State transitions are serialized so a quick double click on the dashboard
 * cannot start two TUN devices or leave an orphaned binding.
 */
class ServiceController(private val app: Application) {
    private val stateMutex = Mutex()
    private val lifetimeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()
    private val _runState = MutableStateFlow(RunState.STOPPED)
    val runState = _runState.asStateFlow()
    private val _modeChanging = MutableStateFlow(false)
    val modeChanging = _modeChanging.asStateFlow()

    /** Mode changes do not rebuild providers, DNS, rules or the TUN device. */
    fun switchOutboundMode(mode: String) {
        if (mode !in setOf("rule", "global", "direct") || !_modeChanging.compareAndSet(false, true)) return
        lifetimeScope.launch {
            try {
                stateMutex.withLock {
                    val repository = AppGraph.repository
                    val previous = repository.settings.value.outboundMode
                    if (previous == mode) return@withLock
                    check(_runState.value != RunState.STARTING && _runState.value != RunState.STOPPING) {
                        "VPN 正在切换状态，请稍后重试"
                    }
                    if (_runState.value == RunState.STARTED) {
                        val raw = withTimeout(10_000L) {
                            CoreBridge.invoke("updateConfig", JSONObject().put("mode", mode))
                        } ?: error("核心未响应模式切换")
                        val response = JSONObject(raw)
                        response.optJSONObject("error")?.let { error(it.optString("message", "模式切换失败")) }
                        check(response.has("result") && response.optString("result").isBlank()) {
                            response.optString("result", "模式切换失败")
                        }
                    }
                    repository.updateSettings { it.copy(outboundMode = mode) }
                    _configRevision.value += 1L
                }
            } catch (error: Exception) {
                AppGraph.repository.postMessage("模式切换失败: ${error.message ?: error.javaClass.simpleName}")
                return@launch
            } finally {
                _modeChanging.value = false
            }
            // These are follow-up work, not prerequisites for the next selection.
            if (_runState.value == RunState.STARTED) {
                launch { withTimeoutOrNull(3_000L) { cleanupConnections() } }
                launch {
                    runCatching { withTimeoutOrNull(3_000L) { AppGraph.repository.refreshNotificationParams() } }
                        .onFailure { GlobalState.log("Mode notification refresh failed: ${it.javaClass.simpleName}") }
                }
            }
        }
    }

    /** Increments whenever the core finishes applying a new effective config. */
    private val _configRevision = MutableStateFlow(0L)
    val configRevision = _configRevision.asStateFlow()

    private val _startedAt = MutableStateFlow(0L)
    val startedAt: kotlinx.coroutines.flow.StateFlow<Long> = _startedAt.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError = _lastError.asStateFlow()

    @Volatile
    private var boundService: VpnService? = null

    @Volatile
    private var connection: ServiceConnection? = null

    /**
     * Tracks the most recent quickSetup call. Go's applyConfig holds runLock
     * while parsing the config (including GEO downloads and rule providers), so
     * when a caller times out we must wait for and/or share that same call
     * instead of launching a duplicate that simply queues behind the lock.
     */
    private class QuickSetupInFlight(val signature: String) {
        val startedAt = SystemClock.elapsedRealtime()
        val result = CompletableDeferred<String?>()
    }

    private val setupLock = Any()
    private var inFlightSetup: QuickSetupInFlight? = null

    /**
     * Entry point for notification actions, tiles and UI buttons. Requests
     * system VPN consent through MainActivity when it has not been granted
     * yet. Returns true when the request could be handled immediately.
     */
    fun requestStart(): Boolean {
        if (AppGraph.repository.profiles.value.isEmpty()) {
            AppGraph.repository.postMessage("尚未选择配置")
            return false
        }
        val prepare = SystemVpnService.prepare(app)
        if (prepare != null) {
            GlobalState.log("VPN permission required; opening MainActivity")
            val intent = Intent(app, MainActivity::class.java).apply {
                action = MainActivity.ACTION_REQUEST_VPN
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
            }
            runCatching { app.startActivity(intent) }
                .onFailure { GlobalState.log("Unable to open MainActivity: $it") }
            return false
        }
        GlobalState.launch { start() }
        return true
    }

    fun requestStop() {
        GlobalState.launch { stop() }
    }

    fun requestToggle() {
        val state = _runState.value
        if (state == RunState.STARTED || state == RunState.STARTING || state == RunState.STOPPING) {
            requestStop()
        } else {
            requestStart()
        }
    }

    /** Loads the config into the core without attaching a TUN device. */
    suspend fun warmUpCore() {
        stateMutex.withLock {
            if (_runState.value != RunState.STOPPED) return@withLock
            if (AppGraph.repository.profiles.value.isEmpty()) {
                _lastError.value = null
                return@withLock
            }
            try {
                applyCoreConfig()
                _lastError.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _lastError.value = error.message ?: error.javaClass.simpleName
            }
        }
    }

    /** Closes or resets live connections according to the closeConnections setting. */
    suspend fun cleanupConnections() {
        val close = AppGraph.repository.settings.value.closeConnections
        withContext(Dispatchers.IO) {
            runCatching {
                CoreBridge.invoke(if (close) "closeConnections" else "resetConnections")
            }.onFailure { GlobalState.log("Connection cleanup failed: $it") }
        }
    }

    /**
     * Switches the active profile from a process-wide scope so leaving the
     * profiles tab cannot cancel a slow reload (large profiles take seconds
     * to build and parse). Rolls back to the previous profile if the core
     * rejects the new config.
     */
    fun switchActiveProfile(profileId: Long) {
        lifetimeScope.launch {
            switchMutex.withLock {
                val previousId = AppGraph.repository.settings.value.activeProfileId
                val result = AppGraph.repository.setActiveProfile(profileId)
                if (result.isFailure) {
                    AppGraph.repository.postMessage(result.exceptionOrNull()?.message ?: "error")
                    return@withLock
                }
                if (!reloadConfig() && previousId > 0 &&
                    AppGraph.repository.settings.value.activeProfileId == profileId
                ) {
                    AppGraph.repository.setActiveProfile(previousId)
                    reloadConfig()
                }
            }
        }
    }

    /** Fire-and-forget reload that survives screen navigation. */
    fun reloadConfigAsync() {
        lifetimeScope.launch { reloadConfig() }
    }

    /** Re-applies the active profile/rules/scripts without restarting the TUN. */
    suspend fun reloadConfig(): Boolean = stateMutex.withLock {
        withContext(NonCancellable) {
            reloadConfigLocked()
        }
    }

    private suspend fun reloadConfigLocked(): Boolean {
        val state = _runState.value
        if (state == RunState.STOPPING) return false
        if (AppGraph.repository.profiles.value.isEmpty()) return false
        val result = try {
            Result.success(applyCoreConfig())
        } catch (cancelled: CancellationException) {
            // The calling screen left the composition while reloading. Never
            // report that as a config failure or swallow the cancellation.
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
        result.onSuccess { _lastError.value = null }
            .onFailure {
                _lastError.value = it.message ?: it.javaClass.simpleName
                AppGraph.repository.postMessage("配置重载失败: ${it.message ?: it.javaClass.simpleName}")
            }
        if (result.isSuccess) {
            runCatching { AppGraph.repository.refreshNotificationParams() }
                .onFailure { GlobalState.log("Notification refresh failed: $it") }
        }
        return result.isSuccess
    }

    private suspend fun applyCoreConfig() = withContext(Dispatchers.IO) {
        val effective = AppGraph.repository.prepareCoreFiles()
        val initParams = JSONObject().apply {
            put("home-dir", app.filesDir.absolutePath)
            put("version", Build.VERSION.SDK_INT)
        }.toString()
        val setupParams = AppGraph.repository.setupParamsJson()
        val signature = "${effective.length}:${effective.hashCode()}:$initParams:$setupParams"
        val message = withTimeoutOrNull(INIT_TIMEOUT_MS) {
            quickSetupShared(initParams, setupParams, signature)
        } ?: error("核心初始化超时")
        if (message.isNotEmpty()) error("核心初始化失败：$message")
        _configRevision.value = _configRevision.value + 1L
    }

    /**
     * Runs quickSetup, sharing an in-flight call with other waiters when the
     * effective config is unchanged. After a timeout the Go call keeps running
     * and holds runLock; the next caller waits for that call (or retries once
     * it finishes for newer config) instead of stacking another queued setup.
     */
    private suspend fun quickSetupShared(initParams: String, setupParams: String, signature: String): String {
        while (true) {
            val (active, created) = synchronized(setupLock) {
                val current = inFlightSetup
                if (current != null && SystemClock.elapsedRealtime() - current.startedAt < SETUP_STALE_MS) {
                    current to false
                } else {
                    // No callback for this call (or it hung far beyond any
                    // reasonable parse); abandon it so future callers can retry.
                    current?.result?.completeExceptionally(IllegalStateException("核心初始化超时"))
                    QuickSetupInFlight(signature).also { inFlightSetup = it } to true
                }
            }
            if (created) {
                try {
                    Core.quickSetup(initParams, setupParams) { result ->
                        synchronized(setupLock) { if (inFlightSetup === active) inFlightSetup = null }
                        active.result.complete(result)
                    }
                } catch (error: Throwable) {
                    synchronized(setupLock) { if (inFlightSetup === active) inFlightSetup = null }
                    active.result.completeExceptionally(error)
                    throw error
                }
                val result = active.result.await()
                return result ?: throw IllegalStateException("核心初始化失败")
            }
            // Another setup is still running in the core. Wait for that exact
            // call; a timeout here only stops waiting, it does not cancel Go.
            val result = active.result.await()
            if (active.signature == signature) {
                return result ?: throw IllegalStateException("核心初始化失败")
            }
            // The config changed while the previous setup was running. Retry
            // with the latest files once the core lock has been released.
        }
    }

    suspend fun start(): Result<Unit> = stateMutex.withLock {
        when (_runState.value) {
            RunState.STARTED, RunState.STARTING -> return@withLock Result.success(Unit)
            else -> Unit
        }
        if (AppGraph.repository.profiles.value.isEmpty()) {
            _lastError.value = "尚未选择配置"
            AppGraph.repository.postMessage("尚未选择配置")
            return@withLock Result.failure(IllegalStateException("尚未选择配置"))
        }
        if (SystemVpnService.prepare(app) != null) {
            _lastError.value = "需要授予 VPN 权限"
            return@withLock Result.failure(IllegalStateException("需要授予 VPN 权限"))
        }
        _runState.value = RunState.STARTING
        _lastError.value = null
        try {
            applyCoreConfig()
            ServiceConfig.updateVpnOptions(AppGraph.repository.vpnOptions())
            AppGraph.repository.refreshNotificationParams()
            val service = bindVpnService()
            boundService = service
            withContext(Dispatchers.IO) { service.start() }
            _startedAt.value = SystemClock.elapsedRealtime()
            _runState.value = RunState.STARTED
            GlobalState.log("Lclash VPN started")
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            GlobalState.log("Start cancelled")
            runCatching { boundService?.stop() }
            boundService = null
            withContext(NonCancellable) { releaseConnection() }
            _startedAt.value = 0L
            _runState.value = RunState.STOPPED
            throw cancelled
        } catch (error: Throwable) {
            GlobalState.log("Start failed: ${error.javaClass.simpleName}")
            runCatching { boundService?.stop() }
            boundService = null
            releaseConnection()
            _startedAt.value = 0L
            _lastError.value = error.message ?: error.javaClass.simpleName
            _runState.value = RunState.STOPPED
            AppGraph.repository.postMessage(
                if (AppGraph.repository.settings.value.crashlytics) {
                    "启动失败: ${error.message ?: error.javaClass.simpleName}"
                } else "VPN 启动失败",
            )
            Result.failure(error)
        }
    }

    suspend fun stop(): Result<Unit> = stateMutex.withLock {
        when (_runState.value) {
            RunState.STOPPED, RunState.STOPPING -> return@withLock Result.success(Unit)
            else -> Unit
        }
        _runState.value = RunState.STOPPING
        val service = boundService
        try {
            withContext(Dispatchers.IO) { runCatching { service?.stop() } }
        } finally {
            boundService = null
            withContext(NonCancellable) { releaseConnection() }
            _startedAt.value = 0L
            _runState.value = RunState.STOPPED
            GlobalState.log("Lclash VPN stopped")
        }
        // Keep the core's proxy listeners alive so the proxy list stays browsable.
        if (AppGraph.repository.profiles.value.isNotEmpty()) {
            try {
                applyCoreConfig()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                GlobalState.log("Core re-warm after stop failed: $error")
            }
        }
        Result.success(Unit)
    }

    private suspend fun bindVpnService(): VpnService = withContext(Dispatchers.Main.immediate) {
        withTimeout(BIND_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                lateinit var conn: ServiceConnection
                conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val service = (binder as? VpnService.LocalBinder)?.service
                        if (service == null) {
                            runCatching { app.unbindService(conn) }
                            if (continuation.isActive) {
                                continuation.resumeWithException(IllegalStateException("无法连接 VPN 服务"))
                            }
                            return
                        }
                        connection = conn
                        if (continuation.isActive) continuation.resume(service)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        boundService = null
                        _startedAt.value = 0L
                        if (_runState.value == RunState.STARTED) _runState.value = RunState.STOPPED
                    }

                    override fun onBindingDied(name: ComponentName?) {
                        boundService = null
                        _startedAt.value = 0L
                        if (_runState.value == RunState.STARTED) _runState.value = RunState.STOPPED
                    }

                    override fun onNullBinding(name: ComponentName?) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException("VPN 服务绑定返回空"))
                        }
                    }
                }
                val intent = Intent(app, VpnService::class.java)
                val bound = runCatching { app.bindService(intent, conn, Context.BIND_AUTO_CREATE) }
                    .getOrDefault(false)
                if (!bound) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IllegalStateException("无法绑定 VPN 服务"))
                    }
                    return@suspendCancellableCoroutine
                }
                continuation.invokeOnCancellation {
                    runCatching { app.unbindService(conn) }
                }
            }
        }
    }

    private suspend fun releaseConnection() = withContext(Dispatchers.Main.immediate) {
        val conn = connection ?: return@withContext
        connection = null
        runCatching { app.unbindService(conn) }
            .onFailure { GlobalState.log("unbindService failed: $it") }
    }

    companion object {
        // First parse of the bundled GEO databases can take a few seconds on
        // slow devices; keep enough headroom for a cold core setup.
        private const val INIT_TIMEOUT_MS = 60_000L
        // A Go quickSetup call that never calls back must not block all later
        // config reloads forever.
        private const val SETUP_STALE_MS = 300_000L
        private const val BIND_TIMEOUT_MS = 5_000L
    }
}
