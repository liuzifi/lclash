package com.lclash.app.data

import android.app.Application
import android.content.res.AssetManager
import com.lclash.app.AppGraph
import com.lclash.service.GlobalState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class GeoStatus(
    val ready: Boolean = false,
    val bundled: List<String> = emptyList(),
    val optional: List<String> = emptyList(),
    val busy: Boolean = false,
    val message: String = "未初始化",
    val error: String? = null,
)

/**
 * GEO strategy:
 *  - GEOIP.dat + GEOSITE.dat are bundled in assets (required for rule matching).
 *  - ASN.mmdb + GEOIP.metadb are downloaded on demand to keep the APK smaller.
 *
 * All files are copied to filesDir, which is also the mihomo home directory.
 */
class GeoResourceManager(private val app: Application) {
    private val initMutex = Mutex()
    private val _status = MutableStateFlow(GeoStatus())
    val status = _status.asStateFlow()

    private val bundledFiles = listOf(BUNDLED_GEOIP, BUNDLED_GEOSITE)
    private val optionalFiles = listOf(
        OPTIONAL_ASN to "GeoLite2-ASN.mmdb",
        OPTIONAL_METADB to "geoip.metadb",
    )

    fun installedFile(name: String): File = File(app.filesDir, name)

    suspend fun ensure(autoDownload: Boolean = true, force: Boolean = false) = withContext(Dispatchers.IO) {
        initMutex.withLock {
            _status.value = _status.value.copy(busy = true, error = null, message = "正在准备 GEO 资源…")
            try {
                val assets: AssetManager = app.assets
                val assetList = runCatching { assets.list("data")?.toSet() ?: emptySet() }.getOrDefault(emptySet())
                val copiedBundled = mutableListOf<String>()
                for (name in bundledFiles) {
                    val dest = installedFile(name)
                    if (force && dest.exists()) dest.delete()
                    if (!dest.exists() || dest.length() < 1024L) {
                        if (name in assetList) {
                            writeAsset(name, dest)
                            copiedBundled.add(name)
                        } else {
                            GlobalState.log("Bundled GEO asset missing: $name")
                        }
                    }
                }
                val presentOptional = optionalFiles.map { it.first }.filter { installedFile(it).exists() }
                _status.value = GeoStatus(
                    ready = bundledFiles.all { installedFile(it).exists() },
                    bundled = bundledFiles.filter { installedFile(it).exists() },
                    optional = presentOptional,
                    busy = autoDownload,
                    message = if (autoDownload) "正在检查可选 GEO 资源…" else "就绪",
                )
                if (autoDownload) {
                    val baseUrl = currentBaseUrl()
                    for ((localName, remoteName) in optionalFiles) {
                        val dest = installedFile(localName)
                        if (dest.exists() && !force) continue
                        if (baseUrl.isBlank()) continue
                        val url = baseUrl.trimEnd('/') + "/" + remoteName
                        _status.value = _status.value.copy(message = "正在下载 $localName…")
                        runCatching { downloadTo(url, dest, localName) }
                            .onFailure { error -> GlobalState.log("Optional GEO download failed ($localName): $error") }
                    }
                    val installedOptional = optionalFiles.map { it.first }.filter { installedFile(it).exists() }
                    _status.value = GeoStatus(
                        ready = bundledFiles.all { installedFile(it).exists() },
                        bundled = bundledFiles.filter { installedFile(it).exists() },
                        optional = installedOptional,
                        busy = false,
                        message = if (installedOptional.size == optionalFiles.size) "全部 GEO 资源就绪" else "基础 GEO 就绪，可选资源可按需下载",
                    )
                }
            } catch (error: Throwable) {
                GlobalState.log("GEO initialization failed: $error")
                _status.value = GeoStatus(
                    ready = bundledFiles.any { installedFile(it).exists() },
                    bundled = bundledFiles.filter { installedFile(it).exists() },
                    optional = optionalFiles.map { it.first }.filter { installedFile(it).exists() },
                    busy = false,
                    message = "GEO 初始化失败",
                    error = error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    private fun currentBaseUrl(): String = AppGraph.repository.settings.value.geoBaseUrl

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

    private fun downloadTo(url: String, dest: File, label: String) {
        val result = HttpClient.request(
            "GET", url, mapOf("User-Agent" to "Lclash/0.2.0"), readTimeoutMs = 60_000,
        )
        if (result.code != 200) error("HTTP ${result.code}")
        if (result.body.size < 1024) error("文件内容异常")
        val temp = File(dest.parentFile, "_$label.tmp")
        temp.writeBytes(result.body)
        if (!temp.renameTo(dest)) {
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        }
        GlobalState.log("GEO downloaded: $label (${result.body.size} bytes)")
    }

    companion object {
        const val BUNDLED_GEOIP = "GEOIP.dat"
        const val BUNDLED_GEOSITE = "GEOSITE.dat"
        const val OPTIONAL_ASN = "ASN.mmdb"
        const val OPTIONAL_METADB = "GEOIP.metadb"
    }
}

