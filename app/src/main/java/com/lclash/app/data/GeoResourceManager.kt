package com.lclash.app.data

import android.app.Application
import android.content.res.AssetManager
import com.lclash.app.CoreEvents
import com.lclash.core.CoreBridge
import com.lclash.service.GlobalState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Default GEO download locations, mirroring FlClash's defaultGeoXUrl. */
object GeoDefaults {
    const val GITHUB_BASE = "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest"
    const val JSDELIVR_BASE = "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@release"
    const val MMDB_URL = "$GITHUB_BASE/geoip.metadb"
    const val ASN_URL = "$GITHUB_BASE/GeoLite2-ASN.mmdb"
    const val GEOIP_URL = "$GITHUB_BASE/geoip.dat"
    const val GEOSITE_URL = "$GITHUB_BASE/geosite.dat"
    const val MMDB_JSDELIVR_URL = "$JSDELIVR_BASE/geoip.metadb"
    const val ASN_JSDELIVR_URL = "$JSDELIVR_BASE/GeoLite2-ASN.mmdb"
    const val GEOIP_JSDELIVR_URL = "$JSDELIVR_BASE/geoip.dat"
    const val GEOSITE_JSDELIVR_URL = "$JSDELIVR_BASE/geosite.dat"
}

/**
 * GEO resources matching FlClash's GeoResource enum: order, config keys,
 * core update names and target file names all follow the reference app.
 */
enum class GeoResource(
    val configKey: String,
    val coreType: String,
    val fileName: String,
    val defaultUrl: String,
    val bundled: Boolean,
) {
    MMDB("mmdb", "MMDB", "GEOIP.metadb", GeoDefaults.MMDB_URL, true),
    ASN("asn", "ASN", "ASN.mmdb", GeoDefaults.ASN_URL, true),
    GEOIP("geoip", "GEOIP", "GEOIP.dat", GeoDefaults.GEOIP_URL, true),
    GEOSITE("geosite", "GEOSITE", "GEOSITE.dat", GeoDefaults.GEOSITE_URL, true);

    fun file(app: Application): File = File(app.filesDir, fileName)
}

data class GeoMirrorPreset(
    val id: String,
    val name: String,
    val urls: Map<GeoResource, String>,
)

val GEO_MIRROR_PRESETS: List<GeoMirrorPreset> = listOf(
    GeoMirrorPreset(
        id = "github",
        name = "GitHub",
        urls = GeoResource.entries.associateWith { it.defaultUrl },
    ),
    GeoMirrorPreset(
        id = "jsdelivr",
        name = "jsDelivr",
        urls = mapOf(
            GeoResource.MMDB to GeoDefaults.MMDB_JSDELIVR_URL,
            GeoResource.ASN to GeoDefaults.ASN_JSDELIVR_URL,
            GeoResource.GEOIP to GeoDefaults.GEOIP_JSDELIVR_URL,
            GeoResource.GEOSITE to GeoDefaults.GEOSITE_JSDELIVR_URL,
        ),
    ),
)

fun detectGeoMirrorPreset(urls: Map<GeoResource, String>): GeoMirrorPreset? =
    GEO_MIRROR_PRESETS.firstOrNull { preset ->
        preset.urls.all { (resource, url) -> urls[resource] == url }
    }

fun AppSettings.geoUrl(resource: GeoResource): String = when (resource) {
    GeoResource.MMDB -> geoMmdbUrl
    GeoResource.ASN -> geoAsnUrl
    GeoResource.GEOIP -> geoGeoipUrl
    GeoResource.GEOSITE -> geoGeositeUrl
}.trim().ifBlank { resource.defaultUrl }

fun AppSettings.geoUrls(): Map<GeoResource, String> =
    GeoResource.entries.associateWith { geoUrl(it) }

fun AppSettings.withGeoUrl(resource: GeoResource, url: String): AppSettings = when (resource) {
    GeoResource.MMDB -> copy(geoMmdbUrl = url)
    GeoResource.ASN -> copy(geoAsnUrl = url)
    GeoResource.GEOIP -> copy(geoGeoipUrl = url)
    GeoResource.GEOSITE -> copy(geoGeositeUrl = url)
}

fun AppSettings.withGeoUrls(urls: Map<GeoResource, String>): AppSettings = copy(
    geoMmdbUrl = urls[GeoResource.MMDB] ?: geoMmdbUrl,
    geoAsnUrl = urls[GeoResource.ASN] ?: geoAsnUrl,
    geoGeoipUrl = urls[GeoResource.GEOIP] ?: geoGeoipUrl,
    geoGeositeUrl = urls[GeoResource.GEOSITE] ?: geoGeositeUrl,
)

data class GeoFileInfo(
    val exists: Boolean = false,
    val size: Long = 0L,
    val lastModified: Long? = null,
)

data class GeoUpdateEvent(
    val id: Long,
    val resource: GeoResource,
    val skipped: Boolean = false,
    val error: String? = null,
    val completedAt: Long = 0L,
)

data class GeoStatus(
    val ready: Boolean = false,
    val bundled: List<String> = emptyList(),
    val optional: List<String> = emptyList(),
    val busy: Boolean = false,
    val updating: Set<GeoResource> = emptySet(),
    val updatingAll: Boolean = false,
    val files: Map<GeoResource, GeoFileInfo> = emptyMap(),
    val revision: Long = 0L,
    val lastEvent: GeoUpdateEvent? = null,
    val message: String = "",
    val error: String? = null,
)

/**
 * GEO resources:
 *  - All four resources (GEOIP.metadb, ASN.mmdb, GEOIP.dat, GEOSITE.dat) are
 *    bundled in assets and copied on startup like FlClash. The core parses
 *    GEOIP rules through GEOIP.metadb by default (geodata-mode is off), so a
 *    missing metadb triggers a blocking download during quickSetup.
 *  - All four resources can also be refreshed through the core's updateGeoData
 *    method, which uses the geox-url entries written into the effective config.
 */
class GeoResourceManager(private val app: Application) {
    private val initMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pending = ConcurrentHashMap<GeoResource, CompletableDeferred<GeoUpdateEvent>>()
    private val eventIds = AtomicLong(0L)
    private val claimLock = Any()
    private val _status = MutableStateFlow(GeoStatus(files = snapshotFiles()))
    val status = _status.asStateFlow()

    /** Emits when the core reports a GEO resource has started updating. */
    private val _updatingEvents = MutableSharedFlow<GeoResource>(extraBufferCapacity = 16)
    val updatingEvents = _updatingEvents.asSharedFlow()

    /**
     * Completion events that were not requested through [update] (e.g. the
     * core's scheduled geo-auto-update). Requested updates return/emit through
     * their caller instead so UI messages are not posted twice.
     */
    private val _completedEvents = MutableSharedFlow<GeoUpdateEvent>(extraBufferCapacity = 16)
    val completedEvents = _completedEvents.asSharedFlow()

    init {
        scope.launch {
            CoreEvents.geoUpdates.collect { data -> handleGeoUpdate(data) }
        }
    }

    fun fileInfo(resource: GeoResource): GeoFileInfo = snapshotFiles()[resource] ?: GeoFileInfo()

    /** Re-reads GEO file metadata (size / modification time) from disk. */
    fun refresh() {
        val files = snapshotFiles()
        val bundled = GeoResource.entries.filter { it.bundled }
        _status.update { current ->
            current.copy(
                ready = bundled.all { files[it]?.exists == true },
                bundled = bundled.filter { files[it]?.exists == true }.map { it.fileName },
                optional = GeoResource.entries
                    .filter { !it.bundled && files[it]?.exists == true }
                    .map { it.fileName },
                files = files,
                revision = current.revision + 1,
            )
        }
    }

    private fun snapshotFiles(): Map<GeoResource, GeoFileInfo> =
        GeoResource.entries.associateWith { resource ->
            val file = resource.file(app)
            if (file.exists()) {
                GeoFileInfo(
                    exists = true,
                    size = file.length(),
                    lastModified = file.lastModified().takeIf { it > 0L },
                )
            } else {
                GeoFileInfo()
            }
        }

    /** Copies the bundled GEO assets into the core working directory. */
    suspend fun prepareBundled(force: Boolean = false) = withContext(Dispatchers.IO) {
        initMutex.withLock {
            _status.update { it.copy(busy = true, error = null) }
            try {
                val assets: AssetManager = app.assets
                val assetList = runCatching { assets.list("data")?.toSet() ?: emptySet() }.getOrDefault(emptySet())
                for (resource in GeoResource.entries.filter { it.bundled }) {
                    val dest = resource.file(app)
                    if (force && dest.exists()) dest.delete()
                    if (!dest.exists() || dest.length() < 1024L) {
                        if (resource.fileName in assetList) {
                            writeAsset(resource.fileName, dest)
                        } else {
                            GlobalState.log("Bundled GEO asset missing: ${resource.fileName}")
                        }
                    }
                }
            } catch (error: Throwable) {
                GlobalState.log("GEO initialization failed: $error")
                _status.update { it.copy(error = error.message ?: error.javaClass.simpleName) }
            } finally {
                val files = snapshotFiles()
                val bundled = GeoResource.entries.filter { it.bundled }
                _status.update { current ->
                    current.copy(
                        ready = bundled.all { files[it]?.exists == true },
                        bundled = bundled.filter { files[it]?.exists == true }.map { it.fileName },
                        optional = GeoResource.entries
                            .filter { !it.bundled && files[it]?.exists == true }
                            .map { it.fileName },
                        busy = current.updating.isNotEmpty() || current.updatingAll,
                        files = files,
                        revision = current.revision + 1,
                    )
                }
            }
        }
    }

    /** Requests the core to update a single GEO resource and waits for its completion event. */
    suspend fun update(resource: GeoResource): GeoUpdateEvent {
        val deferred = CompletableDeferred<GeoUpdateEvent>()
        val claimed = synchronized(claimLock) {
            if (resource in _status.value.updating || pending.containsKey(resource)) {
                false
            } else {
                pending[resource] = deferred
                _status.update { current ->
                    current.copy(
                        updating = current.updating + resource,
                        busy = true,
                        error = null,
                        message = "updating",
                    )
                }
                true
            }
        }
        if (!claimed) {
            return GeoUpdateEvent(
                id = eventIds.incrementAndGet(),
                resource = resource,
                error = "busy",
                completedAt = System.currentTimeMillis(),
            )
        }
        try {
            val requestError = withContext(Dispatchers.IO) {
                try {
                    // updateGeoData returns {"result":""} immediately and streams
                    // progress via geoUpdate messages, so only an explicit error
                    // object (or a thrown JNI exception) is a failure here.
                    val raw = CoreBridge.invoke("updateGeoData", resource.coreType)
                    if (raw.isNullOrBlank()) {
                        null
                    } else {
                        val json = runCatching { JSONObject(raw) }.getOrNull()
                        val error = json?.optJSONObject("error")
                        if (error == null) {
                            null
                        } else {
                            error.optString("message").takeIf { it.isNotBlank() } ?: "core error"
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    error.message ?: error.javaClass.simpleName
                }
            }
            if (requestError != null) {
                val removed = (synchronized(claimLock) { pending.remove(resource) }) === deferred
                if (removed) return finishWithError(resource, requestError)
                return deferred.await()
            }
            val event = withTimeoutOrNull(UPDATE_TIMEOUT_MS) { deferred.await() }
            if (event != null) return event
            val removed = (synchronized(claimLock) { pending.remove(resource) }) === deferred
            if (!removed) {
                // A completion event claimed the deferred right at the timeout
                // boundary; wait for handleGeoUpdate to finish completing it.
                return deferred.await()
            }
            return finishWithError(resource, "timeout")
        } catch (cancelled: CancellationException) {
            // The caller left the screen while the download is still running.
            // Release the claim so the resource does not stay locked; a late
            // completion event is still applied to the status by the collector.
            val removed = (synchronized(claimLock) { pending.remove(resource) }) === deferred
            if (removed) finishCancelled(resource)
            throw cancelled
        }
    }

    /** Sequentially updates MMDB -> ASN -> GEOIP -> GEOSITE, like FlClash's update all. */
    suspend fun updateAll(onEvent: (GeoUpdateEvent) -> Unit = {}): List<GeoUpdateEvent> {
        val started = synchronized(claimLock) {
            if (_status.value.updatingAll || _status.value.updating.isNotEmpty()) {
                false
            } else {
                _status.update { it.copy(updatingAll = true, busy = true, error = null) }
                true
            }
        }
        if (!started) return emptyList()
        val events = ArrayList<GeoUpdateEvent>(GeoResource.entries.size)
        try {
            for (resource in GeoResource.entries) {
                val event = update(resource)
                events += event
                runCatching { onEvent(event) }
            }
        } finally {
            _status.update { current ->
                current.copy(
                    updatingAll = false,
                    busy = current.updating.isNotEmpty(),
                )
            }
        }
        return events
    }

    private fun handleGeoUpdate(data: JSONObject?) {
        if (data == null) return
        val type = data.optString("type")
        val resource = GeoResource.entries.firstOrNull { it.coreType.equals(type, ignoreCase = true) } ?: run {
            GlobalState.log("Unknown GEO update type: $type")
            return
        }
        val updating = data.optBoolean("updating", false)
        if (updating) {
            _status.update { current ->
                current.copy(
                    updating = current.updating + resource,
                    busy = true,
                    error = null,
                    message = "updating",
                )
            }
            runCatching { _updatingEvents.tryEmit(resource) }
            return
        }
        val skipped = data.optBoolean("skipped", false)
        // Go omits empty errors (omitempty) but tolerate explicit JSON null
        // or the string "null" from other JSON bridges.
        val error = data.opt("error")
            ?.takeUnless { it == JSONObject.NULL }
            ?.toString()
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val event = GeoUpdateEvent(
            id = eventIds.incrementAndGet(),
            resource = resource,
            skipped = skipped,
            error = error,
            completedAt = System.currentTimeMillis(),
        )
        val files = snapshotFiles()
        val bundled = GeoResource.entries.filter { it.bundled }
        _status.update { current ->
            val remaining = current.updating - resource
            current.copy(
                ready = bundled.all { files[it]?.exists == true },
                bundled = bundled.filter { files[it]?.exists == true }.map { it.fileName },
                optional = GeoResource.entries
                    .filter { !it.bundled && files[it]?.exists == true }
                    .map { it.fileName },
                updating = remaining,
                busy = current.updatingAll || remaining.isNotEmpty(),
                files = files,
                revision = current.revision + 1,
                lastEvent = event,
                error = error,
                message = when {
                    error != null -> "failed"
                    skipped -> "skipped"
                    else -> "updated"
                },
            )
        }
        val waiting = synchronized(claimLock) { pending.remove(resource) }
        if (waiting != null) {
            waiting.complete(event)
        } else {
            runCatching { _completedEvents.tryEmit(event) }
        }
    }

    private fun finishWithError(resource: GeoResource, message: String): GeoUpdateEvent {
        val event = GeoUpdateEvent(
            id = eventIds.incrementAndGet(),
            resource = resource,
            error = message,
            completedAt = System.currentTimeMillis(),
        )
        _status.update { current ->
            val remaining = current.updating - resource
            current.copy(
                updating = remaining,
                busy = current.updatingAll || remaining.isNotEmpty(),
                files = snapshotFiles(),
                revision = current.revision + 1,
                lastEvent = event,
                error = message,
                message = "failed",
            )
        }
        return event
    }

    private fun finishCancelled(resource: GeoResource) {
        _status.update { current ->
            val remaining = current.updating - resource
            current.copy(
                updating = remaining,
                busy = current.updatingAll || remaining.isNotEmpty(),
            )
        }
    }

    private fun writeAsset(name: String, dest: File) {
        val temp = File(dest.parentFile, "_$name.tmp")
        app.assets.open("data/$name").use { input ->
            temp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        }
        if (dest.exists()) dest.delete()
        if (!temp.renameTo(dest)) {
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        }
    }

    companion object {
        const val BUNDLED_METADB = "GEOIP.metadb"
        const val BUNDLED_ASN = "ASN.mmdb"
        const val BUNDLED_GEOIP = "GEOIP.dat"
        const val BUNDLED_GEOSITE = "GEOSITE.dat"
        private const val UPDATE_TIMEOUT_MS = 180_000L
    }
}
