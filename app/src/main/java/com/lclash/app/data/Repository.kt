package com.lclash.app.data

import android.app.Application
import android.net.Uri
import com.lclash.core.CoreBridge
import com.lclash.service.GlobalState
import com.lclash.service.models.NotificationParams
import com.lclash.service.models.VpnOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportSummary(
    val profiles: Int = 0,
    val scripts: Int = 0,
    val rules: Int = 0,
    val restored: Boolean = false,
    val message: String = "",
)

/**
 * Single source of truth for profiles, rules, scripts, settings and core
 * lifecycle files. All disk/network work runs on Dispatchers.IO.
 */
class AppRepository(private val app: Application) {
    private val db = LclashDatabase(app)
    private val settingsStore = SettingsStore(app)
    private val ready = CompletableDeferred<Unit>()

    private val profilesDir = File(app.filesDir, "profiles").apply { mkdirs() }
    private val scriptsDir = File(app.filesDir, "scripts").apply { mkdirs() }
    private val lastRestoreBackup = File(app.filesDir, "last_restore_backup.zip")
    private val localBackup = File(app.filesDir, "local_backup.zip")

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _scripts = MutableStateFlow<List<ScriptItem>>(emptyList())
    val scripts: StateFlow<List<ScriptItem>> = _scripts.asStateFlow()

    private val _rules = MutableStateFlow<List<RuleItem>>(emptyList())
    val rules: StateFlow<List<RuleItem>> = _rules.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    val geo = GeoResourceManager(app)

    fun postMessage(message: String) {
        _events.tryEmit(message)
    }

    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            try {
                reloadAllSync()
                if (_profiles.value.isEmpty()) {
                    createProfileSync(DEFAULT_PROFILE_LABEL, "", DEFAULT_CONFIG)
                }
                fixActiveSelectionSync()
                reloadAllSync()
                geo.prepareBundled()
            } catch (error: Throwable) {
                GlobalState.log("Repository initialization failed: $error")
                postMessage("初始化数据失败: ${error.message}")
            } finally {
                ready.complete(Unit)
            }
        }
    }

    suspend fun awaitInitialized() {
        ready.await()
    }

    // --------------------------------------------------------------- internals

    private fun profileFile(id: Long): File = File(profilesDir, "$id.yaml")
    private fun scriptFile(id: Long): File = File(scriptsDir, "$id.js")

    private fun reloadAllSync() {
        _profiles.value = db.profiles()
        _scripts.value = db.scripts().map { it.copy(content = readScriptContent(it.id)) }
        refreshRulesSync()
    }

    private fun refreshRulesSync() {
        val activeId = _settings.value.activeProfileId
        _rules.value = if (activeId > 0) db.rulesForProfile(activeId) else db.allRules()
    }

    private fun refreshProfilesSync() {
        _profiles.value = db.profiles()
    }

    private fun activeProfileId(): Long = _settings.value.activeProfileId

    private fun createProfileSync(
        label: String,
        url: String,
        content: String,
        overwriteType: String = "none",
        scriptId: Long? = null,
        selectedMap: Map<String, String> = emptyMap(),
    ): Long {
        val safeLabel = label.trim().ifBlank { "未命名配置" }
        val id = db.insertProfile(safeLabel, url.trim(), overwriteType)
        profileFile(id).writeText(content)
        val initial = db.profile(id) ?: error("无法创建配置记录")
        db.updateProfile(
            initial.copy(
                lastUpdateDate = System.currentTimeMillis(),
                scriptId = scriptId,
                overwriteType = overwriteType,
                selectedMap = selectedMap,
            ),
        )
        return id
    }

    private fun fixActiveSelectionSync() {
        val all = db.profiles()
        val currentId = _settings.value.activeProfileId
        val active = all.firstOrNull { it.id == currentId } ?: all.firstOrNull()
        if (active == null) return
        if (active.id != currentId || _settings.value.selectedMap != active.selectedMap) {
            _settings.value = _settings.value.copy(
                activeProfileId = active.id,
                selectedMap = active.selectedMap,
            )
            settingsStore.save(_settings.value)
        }
    }

    private fun readScriptContent(id: Long): String =
        scriptFile(id).takeIf { it.exists() }?.readText().orEmpty()

    fun activeProfile(): Profile? {
        val id = activeProfileId()
        return _profiles.value.firstOrNull { it.id == id }
            ?: _profiles.value.firstOrNull()
    }

    fun profileContent(id: Long): String =
        profileFile(id).takeIf { it.exists() }?.readText().orEmpty()

    @Synchronized
    fun updateSettings(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(_settings.value)
        _settings.value = next
        settingsStore.save(next)
        return next
    }

    /** Triggered when the user changes active profile or rule set while core is running. */
    suspend fun buildActiveConfig(): String = withContext(Dispatchers.IO) {
        val id = activeProfileId().takeIf { it > 0 } ?: error("尚未选择配置")
        buildEffectiveConfig(id)
    }

    private fun mergedSelectedMap(profileId: Long): Map<String, String> {
        val profile = db.profile(profileId)
        return _settings.value.selectedMap + (profile?.selectedMap ?: emptyMap())
    }

    // --------------------------------------------------------------- profiles

    suspend fun importProfileFromText(
        label: String,
        content: String,
        url: String = "",
        overwriteType: String = "none",
        scriptId: Long? = null,
        silent: Boolean = false,
    ): Result<Profile> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            ConfigPipeline.validateRaw(content)
            val id = createProfileSync(label, url, content, overwriteType, scriptId)
            val wasEmpty = _settings.value.activeProfileId <= 0L
            if (wasEmpty) {
                _settings.value = _settings.value.copy(activeProfileId = id, selectedMap = emptyMap())
                settingsStore.save(_settings.value)
            }
            refreshProfilesSync()
            if (_settings.value.activeProfileId == id) refreshRulesSync()
            if (!silent) postMessage("已导入配置: ${label.ifBlank { "未命名配置" }}")
            db.profile(id) ?: error("配置写入失败")
        }
    }

    suspend fun importProfileFromUrl(url: String): Result<Profile> =
        withContext(Dispatchers.IO) {
            ready.await()
            runCatching {
                val target = url.trim()
                val uri = Uri.parse(target)
                require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && target.none { it.isWhitespace() }) {
                    "仅支持 http/https 订阅地址"
                }
                val fetched = fetchSubscription(target, previous = null)
                val body = fetched.body ?: error("订阅内容为空")
                ConfigPipeline.validateRaw(body)
                val base = sequenceOf(uri.getQueryParameter("name"), uri.getQueryParameter("title"),
                    fetched.title, uri.fragment, uri.host).filterNotNull().map { it.trim() }
                    .firstOrNull { it.length in 1..80 && it.none { c -> c.isISOControl() || c in "/\\?&=#" } }
                    ?: "订阅 ${System.currentTimeMillis()}"
                val used = db.profiles().map { it.label }.toSet()
                val label = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { it !in used }
                val id = createProfileSync(label, target, body)
                val created = db.profile(id) ?: error("配置写入失败")
                db.updateProfile(created.copy(subscriptionInfo = fetched.info.toJson()))
                if (_settings.value.activeProfileId <= 0L) {
                    _settings.value = _settings.value.copy(activeProfileId = id)
                    settingsStore.save(_settings.value)
                }
                refreshProfilesSync()
                refreshRulesSync()
                postMessage("订阅已导入: ${label.ifBlank { "未命名配置" }}")
                db.profile(id) ?: created
            }
        }

    suspend fun updateProfile(id: Long): Result<Profile> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            val profile = db.profile(id) ?: error("配置不存在")
            require(profile.url.isNotBlank()) { "这是本地配置，无需远程更新" }
            val previous = profile.subscription ?: SubscriptionInfo()
            val fetched = fetchSubscription(profile.url, previous)
            val info = fetched.info
            if (fetched.body == null) {
                // 304 Not Modified
                val updated = profile.copy(
                    lastUpdateDate = System.currentTimeMillis(),
                    subscriptionInfo = info.toJson(),
                )
                db.updateProfile(updated)
                refreshProfilesSync()
                postMessage("订阅已是最新")
                return@runCatching updated
            }
            val latest = db.profile(id) ?: error("配置不存在")
            check(latest.url == profile.url)
            saveValidated(latest, fetched.body)
            val updated = latest.copy(
                lastUpdateDate = System.currentTimeMillis(),
                subscriptionInfo = info.toJson(),
            )
            db.updateProfile(updated)
            refreshProfilesSync()
            if (_settings.value.activeProfileId == id) {
                // Rebuild once to keep group metadata fresh (failures are non-fatal here).
                runCatching { buildEffectiveConfig(id) }
                    .onFailure { GlobalState.log("Post-update config build failed: $it") }
                refreshRulesSync()
            }
            postMessage("订阅已更新: ${profile.label}")
            updated
        }
    }

    suspend fun deleteProfile(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            db.deleteProfile(id)
            profileFile(id).delete()
            refreshProfilesSync()
            if (_profiles.value.isEmpty()) {
                createProfileSync(DEFAULT_PROFILE_LABEL, "", DEFAULT_CONFIG)
                refreshProfilesSync()
            }
            fixActiveSelectionSync()
            refreshRulesSync()
        }
    }

    suspend fun setActiveProfile(id: Long): Result<Profile> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            val profile = db.profile(id) ?: error("配置不存在")
            _settings.value = _settings.value.copy(
                activeProfileId = id,
                selectedMap = profile.selectedMap,
            )
            settingsStore.save(_settings.value)
            refreshRulesSync()
            profile
        }
    }

    suspend fun updateProfileDetails(profile: Profile): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val current = db.profile(profile.id) ?: error("配置不存在")
            val changed = current.url != profile.url
            val fetched = if (changed && profile.isRemote) fetchSubscription(profile.url, null) else null
            val next = current.copy(label = profile.label, url = profile.url,
                autoUpdate = profile.isRemote && profile.autoUpdate, autoUpdateDurationMillis = profile.autoUpdateDurationMillis,
                subscriptionInfo = if (changed) fetched?.info?.toJson() else current.subscriptionInfo,
                lastUpdateDate = if (fetched != null) System.currentTimeMillis() else current.lastUpdateDate)
            if (fetched != null) saveValidated(next, requireNotNull(fetched.body))
            db.updateProfile(next)
            refreshProfilesSync()
            Unit
        }
    }

    private suspend fun saveValidated(profile: Profile, content: String, expected: String? = null) {
        ConfigPipeline.validateRaw(content)
        val temp = File.createTempFile("_profile", ".yaml", profilesDir)
        try {
            temp.writeText(render(profile, content))
            val message = kotlinx.coroutines.withTimeout(15000L) { validateCoreConfig(temp.absolutePath).getOrThrow() }
            require(message.isBlank()) { message }
            temp.writeText(content)
            check(db.profile(profile.id) != null && (expected == null || profileContent(profile.id) == expected)) { "配置已变化，请重新打开" }
            check(temp.renameTo(profileFile(profile.id))) { "无法保存配置" }
        } finally { temp.delete() }
    }

    suspend fun updateProfileContent(id: Long, content: String, expected: String): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            val profile = db.profile(id) ?: error("配置不存在")
            saveValidated(profile, content, expected)
            db.updateProfile(profile.copy(lastUpdateDate = System.currentTimeMillis(), autoUpdate = false))
            refreshProfilesSync()
            Unit
        }
    }

    suspend fun reorderProfiles(ids: List<Long>): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            db.reorderProfiles(ids)
            refreshProfilesSync()
            Unit
        }
    }

    // ---------------------------------------------------------- config pipeline

    suspend fun setOverride(id: Long, mode: String, patch: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val current = db.profile(id) ?: error("配置不存在")
            require(mode in listOf("standard", "custom"))
            val next = current.copy(overwriteType = mode, scriptId = null, customPatch = patch)
            render(next, profileContent(id))
            db.updateProfile(next)
            refreshProfilesSync()
            Unit
        }
    }

    suspend fun profileRules(id: Long) = withContext(Dispatchers.IO) { db.rulesForProfile(id) }

    suspend fun buildEffectiveConfig(profileId: Long = activeProfileId(), preview: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val profile = db.profile(profileId) ?: error("配置不存在")
            render(profile, profileContent(profileId), !preview)
        }

    private fun render(profile: Profile, raw: String, indexGroups: Boolean = false): String {
            val profileId = profile.id
            var config = ConfigPipeline.parseYaml(raw)
            if (profile.overwriteType == "custom" && profile.customPatch.isNotBlank()) {
                val patch = ConfigPipeline.parseYaml(profile.customPatch)
                for ((key, value) in patch) {
                    when (key) {
                        "rules", "proxies", "proxy-groups" -> {
                            require(value is List<*>) { "$key: expected list" }
                            config[key] = value + (config[key] as? List<*>).orEmpty()
                        }
                        "proxy-providers", "rule-providers" -> {
                            require(value is Map<*, *>) { "$key: expected map" }
                            val merged = linkedMapOf<String, Any?>()
                            (config[key] as? Map<*, *>)?.forEach { (k, v) -> merged[k.toString()] = v }
                            value.forEach { (k, v) -> merged[k.toString()] = v }
                            config[key] = merged
                        }
                        else -> error("Unsupported override: $key")
                    }
                }
            }
            // FlClash order: JS script first, then app patch settings, then added rules.
            val script = profile.scriptId?.let { scriptId ->
                scriptFile(scriptId).takeIf { it.exists() }?.readText()
            }
            if (!script.isNullOrBlank() && profile.overwriteType != "rules") {
                config = ConfigPipeline.applyScript(config, script, failOnError = true)
            }
            ConfigPipeline.applySettings(config, _settings.value)
            ConfigPipeline.applyRules(config, db.rulesForProfile(profileId))
            val effective = ConfigPipeline.dumpYaml(config)
            if (indexGroups) runCatching {
                db.replaceProxyGroups(profileId, ConfigPipeline.extractProxyGroups(config))
            }
            return effective
        }

    /** Writes filesDir/config.yaml and returns the setup JSON for quickSetup. */
    suspend fun prepareCoreFiles(): String = withContext(Dispatchers.IO) {
        ready.await()
        val id = activeProfileId().takeIf { it > 0 } ?: error("尚未选择配置")
        val effective = buildEffectiveConfig(id)
        File(app.filesDir, "config.yaml").writeText(effective)
        effective
    }

    fun setupParamsJson(): String {
        val id = activeProfileId()
        val selected = if (id > 0) mergedSelectedMap(id) else _settings.value.selectedMap
        return JSONObject().apply {
            put("selected-map", JSONObject(selected))
            put("test-url", _settings.value.testUrl)
        }.toString()
    }

    fun vpnOptions(): VpnOptions = _settings.value.vpnOptions()

    fun notificationParams(): NotificationParams = NotificationParams(
        title = activeProfile()?.label ?: "Lclash",
        stopText = "STOP",
        onlyStatisticsProxy = _settings.value.onlyStatisticsProxy,
    )

    suspend fun saveProxySelection(groupName: String, proxyName: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val id = activeProfileId()
            if (id <= 0) return@withContext emptyMap()
            val profile = db.profile(id) ?: return@withContext emptyMap()
            val next = profile.selectedMap + (groupName to proxyName)
            db.saveSelection(id, next)
            _settings.value = _settings.value.copy(selectedMap = next)
            settingsStore.save(_settings.value)
            _profiles.value = db.profiles()
            next
        }

    // ----------------------------------------------------------------- scripts

    suspend fun saveScript(id: Long?, label: String, code: String): Result<ScriptItem> =
        withContext(Dispatchers.IO) {
            ready.await()
            runCatching {
                val safeLabel = label.trim().ifBlank { "脚本 ${System.currentTimeMillis()}" }
                val now = System.currentTimeMillis()
                val scriptId = if (id == null || id <= 0L) {
                    db.insertScript(safeLabel, now)
                } else {
                    db.updateScript(id, safeLabel, now)
                    id
                }
                scriptFile(scriptId).writeText(code)
                reloadAllSync()
                ScriptItem(scriptId, safeLabel, now, code)
            }
        }

    suspend fun deleteScript(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            // Detach from every profile referencing this script.
            db.profiles().forEach { profile ->
                if (profile.scriptId == id) {
                    db.updateProfile(profile.copy(scriptId = null, overwriteType = "none"))
                }
            }
            db.deleteScript(id)
            scriptFile(id).delete()
            reloadAllSync()
        }
    }

    suspend fun assignScriptToProfile(profileId: Long, scriptId: Long?): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val profile = db.profile(profileId) ?: error("配置不存在")
                db.updateProfile(
                    profile.copy(
                        scriptId = scriptId,
                        overwriteType = if (scriptId == null) "none" else "script",
                    ),
                )
                refreshProfilesSync()
            }
        }

    // ------------------------------------------------------------------- rules

    suspend fun addRule(
        content: String,
        target: String,
        scene: String = "custom",
        targetProfileId: Long = activeProfileId(),
        noResolve: Boolean = false,
        src: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            val ruleTarget = target.trim().ifBlank { "DIRECT" }
            val ruleContent = content.trim().trimEnd(',').ifBlank {
                error("规则内容不能为空，例如 DOMAIN-SUFFIX,google.com")
            }
            val profileId = targetProfileId.takeIf { db.profile(it) != null }
                ?: error("尚未选择配置")
            db.insertRule(
                content = ruleContent,
                ruleTarget = ruleTarget,
                scene = scene,
                profileId = profileId,
                noResolve = noResolve,
                src = src,
            )
            refreshRulesSync()
        }
    }

    suspend fun deleteRule(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            db.deleteRule(id)
            refreshRulesSync()
        }
    }

    // ------------------------------------------------------------- subscriptions

    private data class FetchedSubscription(
        val body: String?,
        val info: SubscriptionInfo,
        val title: String? = null,
    )

    private fun fetchSubscription(url: String, previous: SubscriptionInfo?): FetchedSubscription {
        val userAgent = _settings.value.effectiveUserAgent()
        val result = HttpClient.fetchText(
            url = url,
            userAgent = userAgent,
            etag = previous?.etag,
            lastModified = previous?.lastModified,
        )
        val headerInfo = result.headers["subscription-userinfo"]
        val updateIntervalHeader = result.headers["profile-update-interval"]?.toLongOrNull()
        val info = SubscriptionInfo(
            upload = previous?.upload ?: 0L,
            download = previous?.download ?: 0L,
            total = previous?.total ?: 0L,
            expire = previous?.expire ?: 0L,
            etag = result.headers["etag"] ?: previous?.etag,
            lastModified = result.headers["last-modified"] ?: previous?.lastModified,
            updateIntervalSeconds = (updateIntervalHeader?.times(3600L)) ?: previous?.updateIntervalSeconds ?: 0L,
        ).let { base ->
            if (headerInfo.isNullOrBlank()) base else parseUserInfo(headerInfo, base)
        }
        return when (result.code) {
            304 -> FetchedSubscription(body = null, info = info)
            in 200..299 -> {
                val text = String(result.body, Charsets.UTF_8).trim().removePrefix("\uFEFF")
                if (text.isBlank()) error("订阅服务器返回了空内容")
                val title = result.headers["profile-title"]?.let {
                    if (it.startsWith("base64:", true)) runCatching {
                        String(Base64.getDecoder().decode(it.substringAfter(':')), Charsets.UTF_8)
                    }.getOrNull() else Uri.decode(it)
                }
                val disposition = result.headers["content-disposition"].orEmpty()
                val filename = Regex("""(?i)filename\*?\s*=\s*"?(?:UTF-8'')?([^";]+)""").find(disposition)
                    ?.groupValues?.get(1)?.let { Uri.decode(it).removeSuffix(".yaml").removeSuffix(".yml") }
                FetchedSubscription(body = text, info = info, title = title?.takeIf { it.isNotBlank() } ?: filename)
            }
            else -> error("订阅下载失败（HTTP ${result.code}）")
        }
    }

    private fun parseUserInfo(header: String, base: SubscriptionInfo): SubscriptionInfo {
        var info = base
        header.split(';').forEach { part ->
            val pieces = part.trim().split('=', limit = 2)
            if (pieces.size != 2) return@forEach
            val value = pieces[1].trim().toLongOrNull() ?: return@forEach
            info = when (pieces[0].trim().lowercase()) {
                "upload" -> info.copy(upload = value)
                "download" -> info.copy(download = value)
                "total" -> info.copy(total = value)
                "expire" -> info.copy(expire = value)
                else -> info
            }
        }
        return info
    }

    // --------------------------------------------------------- deep link / import

    suspend fun importFromDeepLink(rawUrl: String): Result<Profile> {
        val url = rawUrl.trim()
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return importProfileFromUrl(url)
        }
        // Custom schemes such as lclash://install-config?url=<subscription>
        val target = runCatching { Uri.parse(url).getQueryParameter("url")?.trim().orEmpty() }.getOrDefault("")
        if (target.startsWith("http://") || target.startsWith("https://")) {
            return importProfileFromUrl(target)
        }
        return Result.failure(IllegalArgumentException("不支持的链接"))
    }

    suspend fun importFromUri(uri: Uri): Result<ImportSummary> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
            val name = runCatching {
                app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull()
            importBytes(bytes, name).getOrThrow()
        }
    }

    suspend fun importBytes(bytes: ByteArray, nameHint: String? = null): Result<ImportSummary> =
        withContext(Dispatchers.IO) {
            ready.await()
            runCatching {
                if (bytes.isEmpty()) error("文件为空")
                if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                    importZip(bytes)
                } else {
                    importPlain(bytes, nameHint)
                }
            }
        }

    private suspend fun importPlain(bytes: ByteArray, nameHint: String?): ImportSummary {
        val text = String(bytes, Charsets.UTF_8).trim().removePrefix("\uFEFF")
        if (text.isEmpty()) error("文件为空")
        if (text.startsWith("{")) {
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json != null && json.optString("format") == BACKUP_FORMAT) {
                restoreSnapshot(json)
                val count = _profiles.value.size
                return ImportSummary(profiles = count, restored = true, message = "已从备份恢复 $count 个配置")
            }
            if (json != null && json.has("database")) {
                restoreSnapshot(json)
                val count = _profiles.value.size
                return ImportSummary(profiles = count, restored = true, message = "已从备份恢复 $count 个配置")
            }
        }
        if (text.startsWith("http://") || text.startsWith("https://")) {
            val result = importProfileFromUrl(text).getOrThrow()
            return ImportSummary(profiles = 1, message = "已导入订阅: ${result.label}")
        }
        val label = nameHint?.substringBeforeLast('.')?.ifBlank { null } ?: "导入的配置"
        val profile = importProfileFromText(label, text, silent = true).getOrThrow()
        return ImportSummary(profiles = 1, message = "已导入配置: ${profile.label}")
    }

    private fun importZip(bytes: ByteArray): ImportSummary {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.contains("..")) continue
                val content = zip.readBytes()
                if (content.size > 32 * 1024 * 1024) continue
                entries[name] = content
            }
        }
        val snapshotBytes = entries["snapshot.json"] ?: entries["lclash-backup.json"]
        if (snapshotBytes != null) {
            val snapshot = JSONObject(String(snapshotBytes, Charsets.UTF_8))
            if (snapshot.optString("format") == BACKUP_FORMAT || snapshot.has("database")) {
                restoreSnapshot(snapshot, entries)
                return ImportSummary(
                    profiles = _profiles.value.size,
                    scripts = _scripts.value.size,
                    restored = true,
                    message = "已从备份恢复 ${_profiles.value.size} 个配置",
                )
            }
        }
        // Generic archive: import every YAML file as a separate profile (supports
        // FlClash export folders / subscription archives).
        var imported = 0
        entries.forEach { (name, content) ->
            val lower = name.lowercase()
            if (lower.endsWith(".yaml") || lower.endsWith(".yml")) {
                val text = String(content, Charsets.UTF_8).trim()
                if (text.isNotEmpty()) {
                    runCatching {
                        ConfigPipeline.validateRaw(text)
                        val label = name.substringAfterLast('/').substringBeforeLast('.')
                        createProfileSync(label.ifBlank { "导入的配置" }, "", text)
                        imported++
                    }
                }
            }
        }
        if (imported == 0) error("压缩包中没有可导入的 Clash 配置")
        refreshProfilesSync()
        fixActiveSelectionSync()
        refreshRulesSync()
        return ImportSummary(profiles = imported, message = "已导入 $imported 个配置")
    }

    // -------------------------------------------------------------- backup/restore

    suspend fun createBackup(): Result<ByteArray> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching { createBackupBytes() }
    }

    fun hasLocalBackup(): Boolean = localBackup.exists() && localBackup.length() > 0L

    suspend fun createLocalBackup(): Result<String> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            localBackup.writeBytes(createBackupBytes())
            "本地备份已保存 (${localBackup.length() / 1024} KB)"
        }
    }

    suspend fun restoreLocalBackup(): Result<String> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            require(hasLocalBackup()) { "没有本地备份" }
            importBytes(localBackup.readBytes(), "local-backup.zip").getOrThrow().message
        }
    }

    fun hasUndoBackup(): Boolean = lastRestoreBackup.exists() && lastRestoreBackup.length() > 0L

    suspend fun undoLastRestore(): Result<String> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            require(lastRestoreBackup.exists() && lastRestoreBackup.length() > 0L) { "没有可撤销的恢复记录" }
            val bytes = lastRestoreBackup.readBytes()
            val summary = importBytes(bytes, "undo-restore.zip").getOrThrow()
            "已撤销上次恢复：${summary.message}"
        }
    }

    private fun createBackupBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val snapshot = JSONObject().apply {
                put("format", BACKUP_FORMAT)
                put("createdAt", System.currentTimeMillis())
                put("database", db.exportSnapshot())
                val sanitized = _settings.value.copy(
                    webdavProfiles = emptyList(),
                    selectedWebDavProfileId = "",
                )
                put("settings", settingsStore.encode(sanitized))
            }
            zip.putNextEntry(ZipEntry("snapshot.json"))
            zip.write(snapshot.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            _profiles.value.forEach { profile ->
                val file = profileFile(profile.id)
                if (file.exists()) {
                    zip.putNextEntry(ZipEntry("profiles/${profile.id}.yaml"))
                    zip.write(file.readBytes())
                    zip.closeEntry()
                }
            }
            _scripts.value.forEach { script ->
                val file = scriptFile(script.id)
                if (file.exists()) {
                    zip.putNextEntry(ZipEntry("scripts/${script.id}.js"))
                    zip.write(file.readBytes())
                    zip.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    private fun restoreSnapshot(snapshot: JSONObject, zipEntries: Map<String, ByteArray>? = null) {
        // Keep a one-level undo copy of the current state before restoring.
        runCatching { lastRestoreBackup.writeBytes(createBackupBytes()) }
            .onFailure { GlobalState.log("Unable to store undo backup: $it") }
        val dbSnapshot = snapshot.optJSONObject("database") ?: snapshot
        db.clearAll()
        db.replaceAllFromSnapshot(dbSnapshot)
        // Remove stale files then restore from zip entries.
        profilesDir.listFiles()?.forEach { it.delete() }
        scriptsDir.listFiles()?.forEach { it.delete() }
        zipEntries?.forEach { (name, bytes) ->
            when {
                name.startsWith("profiles/") && name.endsWith(".yaml") -> {
                    val fileName = name.substringAfterLast('/')
                    if (fileName.matches(Regex("[0-9]+\\.yaml"))) {
                        File(profilesDir, fileName).writeBytes(bytes)
                    }
                }
                name.startsWith("scripts/") && name.endsWith(".js") -> {
                    val fileName = name.substringAfterLast('/')
                    if (fileName.matches(Regex("[0-9]+\\.js"))) {
                        File(scriptsDir, fileName).writeBytes(bytes)
                    }
                }
            }
        }
        snapshot.optJSONObject("settings")?.let { settingsJson ->
            val current = _settings.value
            val imported = settingsStore.decode(settingsJson)
            _settings.value = imported.copy(
                webdavProfiles = current.webdavProfiles,
                selectedWebDavProfileId = current.selectedWebDavProfileId,
            )
            settingsStore.save(_settings.value)
        }
        reloadAllSync()
        fixActiveSelectionSync()
        reloadAllSync()
    }

    suspend fun backupToWebDav(profile: WebDavProfile): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = createBackup().getOrThrow()
            val client = WebDavClient(profile.url, profile.user, profile.password, profile.path)
            client.upload(bytes)
            "已备份到 WebDAV：${profile.name} (${bytes.size / 1024} KB)"
        }
    }

    suspend fun restoreFromWebDav(profile: WebDavProfile): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val client = WebDavClient(profile.url, profile.user, profile.password, profile.path)
            val bytes = client.download()
            val summary = importBytes(bytes, "webdav-backup.zip").getOrThrow()
            summary.message
        }
    }

    // ------------------------------------------------------------------- core

    suspend fun validateCoreConfig(path: String): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            val raw = CoreBridge.invoke("validateConfig", path) ?: error("核心无响应")
            val json = JSONObject(raw)
            val error = json.optJSONObject("error")
            if (error != null) error(error.optString("message", "核心校验失败"))
            json.optString("result")
        }
    }

    suspend fun coreIsInit(): Boolean = runCatching {
        JSONObject(CoreBridge.invoke("getIsInit").orEmpty()).optBoolean("result")
    }.getOrDefault(false)

    fun resetSelectedMapForProfile(profileId: Long) {
        runCatching {
            db.saveSelection(profileId, emptyMap())
            if (_settings.value.activeProfileId == profileId) {
                _settings.value = _settings.value.copy(selectedMap = emptyMap())
                settingsStore.save(_settings.value)
            }
            refreshProfilesSync()
        }
    }

    companion object {
        const val BACKUP_FORMAT = "lclash-backup-v1"
        const val DEFAULT_PROFILE_LABEL = "默认配置"
        val DEFAULT_CONFIG = """
            mixed-port: 7890
            allow-lan: false
            mode: rule
            log-level: info
            ipv6: false
            rules:
              - MATCH,DIRECT
        """.trimIndent() + "\n"
    }
}
