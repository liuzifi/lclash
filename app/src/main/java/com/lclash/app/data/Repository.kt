package com.lclash.app.data

import android.app.Application
import android.net.Uri
import com.lclash.core.CoreBridge
import com.lclash.service.GlobalState
import com.lclash.service.ServiceConfig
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
                removeLegacyDefaultProfilesSync()
                fixActiveSelectionSync()
                reloadAllSync()
                runCatching { WebUiAssets.ensureExtracted(app) }
                    .onFailure { GlobalState.log("Web UI extraction skipped: ${it.javaClass.simpleName}") }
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
        _rules.value = when {
            _profiles.value.isEmpty() -> emptyList()
            activeId > 0 -> db.rulesForProfile(activeId)
            else -> db.allRules()
        }
    }

    /** Removes the placeholder profile auto-created by older releases. */
    private fun removeLegacyDefaultProfilesSync() {
        val legacy = db.profiles().filter { profile ->
            profile.label == DEFAULT_PROFILE_LABEL &&
                profile.url.isBlank() &&
                profileContent(profile.id).trim() == DEFAULT_CONFIG.trim()
        }
        if (legacy.isEmpty()) return
        legacy.forEach { profile ->
            db.deleteProfile(profile.id)
            profileFile(profile.id).delete()
        }
        _profiles.value = db.profiles()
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
        if (active == null) {
            if (currentId != 0L || _settings.value.selectedMap.isNotEmpty()) {
                _settings.value = _settings.value.copy(
                    activeProfileId = 0L,
                    selectedMap = emptyMap(),
                )
                settingsStore.save(_settings.value)
            }
            return
        }
        if (active.id != currentId || _settings.value.selectedMap != active.selectedMap) {
            _settings.value = _settings.value.copy(
                activeProfileId = active.id,
                selectedMap = active.selectedMap,
            )
            settingsStore.save(_settings.value)
        }
    }

    private fun shouldAutoActivateImport(): Boolean {
        val currentId = _settings.value.activeProfileId
        return currentId <= 0L || db.profile(currentId) == null
    }

    private fun activateImportedProfileSync(id: Long) {
        _settings.value = _settings.value.copy(
            activeProfileId = id,
            selectedMap = emptyMap(),
        )
        settingsStore.save(_settings.value)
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
            val profile = importTextSync(label, content, url, overwriteType, scriptId)
            if (!silent) postMessage("已导入配置: ${profile.label}")
            profile
        }
    }

    private fun importTextSync(
        label: String,
        content: String,
        url: String = "",
        overwriteType: String = "none",
        scriptId: Long? = null,
    ): Profile {
        val normalized = content.trim().removePrefix("\uFEFF").trim()
        ConfigPipeline.validateRaw(normalized)
        val autoActivate = shouldAutoActivateImport()
        val id = createProfileSync(label.trim(), url, normalized, overwriteType, scriptId)
        if (autoActivate) activateImportedProfileSync(id)
        refreshProfilesSync()
        if (_settings.value.activeProfileId == id) refreshRulesSync()
        return db.profile(id) ?: error("配置写入失败")
    }

    suspend fun importProfileFromUrl(url: String): Result<Profile> =
        withContext(Dispatchers.IO) {
            ready.await()
            runCatching { importUrlSync(url) }
        }

    private fun importUrlSync(rawUrl: String): Profile {
        val target = normalizeHttpUrl(rawUrl)
        val uri = Uri.parse(target)
        val fetched = fetchSubscription(target, previous = null)
        val body = (fetched.body ?: error("订阅内容为空")).trim().removePrefix("\uFEFF").trim()
        ConfigPipeline.validateRaw(body)
        val base = deriveRemoteLabel(uri, fetched)
        val used = db.profiles().map { it.label }.toSet()
        val label = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { it !in used }
        val autoActivate = shouldAutoActivateImport()
        val id = createProfileSync(label, target, body)
        val created = db.profile(id) ?: error("配置写入失败")
        db.updateProfile(created.copy(subscriptionInfo = fetched.info.toJson()))
        if (autoActivate) activateImportedProfileSync(id)
        refreshProfilesSync()
        refreshRulesSync()
        postMessage("订阅已导入: ${label.ifBlank { "未命名配置" }}")
        return db.profile(id) ?: created
    }

    private fun normalizeHttpUrl(rawUrl: String): String {
        val target = rawUrl.trim().trim('<', '>').trim('"', '\'').trimEnd('.', ',', ';')
        val uri = runCatching { Uri.parse(target) }.getOrNull() ?: error("订阅链接无效")
        val scheme = uri.scheme?.lowercase()
        require(
            scheme in HTTP_SCHEMES && !uri.host.isNullOrBlank() && target.none { it.isWhitespace() },
        ) { "仅支持 HTTP/HTTPS 订阅链接" }
        return if (uri.scheme == scheme) target else uri.buildUpon().scheme(scheme).build().toString()
    }

    private fun deriveRemoteLabel(uri: Uri, fetched: FetchedSubscription): String {
        val pathName = runCatching { uri.pathSegments?.lastOrNull { it.isNotBlank() } }.getOrNull()
            ?.trim()
            ?.takeIf { it.endsWith(".yaml", true) || it.endsWith(".yml", true) }
            ?.let(::stripConfigExtension)
        val fragment = uri.fragment?.trim()?.takeIf { it.isNotEmpty() }?.let(::stripConfigExtension)
        val candidates = listOf(
            uri.getQueryParameter("name")?.let(::stripConfigExtension),
            uri.getQueryParameter("title")?.let(::stripConfigExtension),
            uri.getQueryParameter("filename")?.let(::stripConfigExtension),
            fetched.title?.let(::stripConfigExtension),
            pathName,
            fragment,
            uri.host,
        )
        return candidates.filterNotNull().map { it.trim() }.firstOrNull {
            it.length in 1..80 && it.none { c -> c.isISOControl() || c in "/\\?&=#" }
        } ?: "订阅 ${System.currentTimeMillis()}"
    }

    private fun stripConfigExtension(name: String): String {
        val trimmed = name.trim()
        val dot = trimmed.lastIndexOf('.')
        if (dot > 0 && trimmed.substring(dot + 1).lowercase() in setOf("yaml", "yml")) {
            return trimmed.substring(0, dot).trim()
        }
        return trimmed
    }

    /** Imports clipboard text, a subscription link (including direct .yaml links), or raw YAML. */
    suspend fun importFromInput(raw: String, fallbackLabel: String): Result<Profile> =
        withContext(Dispatchers.IO) {
            ready.await()
            runCatching {
                val text = raw.trim().removePrefix("\uFEFF").trim()
                require(text.isNotEmpty()) { "请输入配置内容或链接" }
                val link = extractImportLink(text)
                if (link == null) {
                    if (isUnsupportedLink(text)) error("不支持的链接")
                    val profile = importTextSync(fallbackLabel, text)
                    postMessage("已导入配置: ${profile.label}")
                    return@runCatching profile
                }
                val remote = link.substringBefore("://", "").lowercase() in HTTP_SCHEMES
                val profile = importLinkSync(link, fallbackLabel)
                if (!remote) postMessage("已导入配置: ${profile.label}")
                profile
            }
        }

    private fun importLinkSync(link: String, fallbackLabel: String): Profile {
        val scheme = link.substringBefore("://", "").lowercase()
        return when (scheme) {
            in HTTP_SCHEMES -> importUrlSync(link)
            "file", "content", "" -> {
                val (name, content) = readLocalLink(link)
                importTextSync(stripConfigExtension(name.ifBlank { fallbackLabel }), content)
            }
            else -> error("不支持的链接")
        }
    }

    private fun readLocalLink(link: String): Pair<String, String> {
        val uri = runCatching { Uri.parse(link) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()
        if (scheme == "content" && uri != null) {
            val bytes = runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull() ?: error("无法读取所选文件")
            val name = runCatching {
                app.contentResolver.query(
                    uri,
                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty()
            return name to String(bytes, Charsets.UTF_8)
        }
        val path = (if (scheme == "file" && uri != null) fileUriPath(uri, link) else link).trim()
        val looksLikePath = path.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(path)
        require(looksLikePath) { "不支持的本地文件链接" }
        val file = File(path)
        require(file.isFile && file.canRead()) { "无法读取本地文件" }
        val content = runCatching { file.readText() }.getOrNull() ?: error("无法读取本地文件")
        return file.name to content
    }

    private fun fileUriPath(uri: Uri, fallback: String): String {
        val segments = runCatching { uri.pathSegments }.getOrNull()?.filter { it.isNotEmpty() }.orEmpty()
        if (segments.isEmpty() && uri.host.isNullOrBlank()) {
            return fallback.removePrefix("file://").substringBefore('?').trim()
        }
        when {
            segments.firstOrNull()?.contains(':') == true -> return segments.joinToString("/")
            !uri.host.isNullOrBlank() && !uri.host.equals("localhost", true) -> {
                val host = uri.host.orEmpty()
                return if (host.length == 1 && host[0].isLetter()) {
                    "$host:/${segments.joinToString("/")}"
                } else {
                    "//$host/${segments.joinToString("/")}"
                }
            }
            else -> return "/${segments.joinToString("/")}"
        }
    }

    private fun extractImportLink(raw: String): String? {
        val text = raw.trim().removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return null
        val scheme = text.substringBefore("://", "").lowercase()
        if ("://" in text && scheme in DEEP_LINK_SCHEMES) {
            val uri = runCatching { Uri.parse(text) }.getOrNull()
            val inner = uri?.let { parsed ->
                sequenceOf("url", "link", "config")
                    .mapNotNull { key -> parsed.getQueryParameter(key)?.trim() }
                    .firstOrNull { it.isNotEmpty() }
                    ?: parsed.path?.trim('/')?.takeIf {
                        it.startsWith("http://", true) || it.startsWith("https://", true) ||
                            it.startsWith("file://", true) || it.startsWith("content://", true)
                    }
            }
            if (!inner.isNullOrBlank()) {
                val innerText = inner.trim()
                val innerScheme = innerText.substringBefore("://", "").lowercase()
                return if (innerScheme in IMPORT_LINK_SCHEMES) {
                    trimLinkTail(innerText)
                } else {
                    extractImportLink(innerText) ?: innerText
                }
            }
        }
        if (isLocalConfigPath(text)) return trimLinkTail(text)
        if (text.none { it.isWhitespace() }) {
            val single = trimLinkTail(text)
            if (single.substringBefore("://", "").lowercase() in IMPORT_LINK_SCHEMES) return single
        }
        if (looksLikeYamlConfig(text)) return null
        val match = URL_IN_TEXT_REGEX.find(text) ?: return null
        return trimLinkTail(match.value)
    }

    private fun trimLinkTail(value: String): String =
        value.trim().trimEnd(*URL_TRAILING_CHARS).trim()

    private fun isLocalConfigPath(text: String): Boolean {
        if ('\n' in text || '\r' in text) return false
        if (!(text.endsWith(".yaml", true) || text.endsWith(".yml", true))) return false
        return text.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(text)
    }

    private fun isUnsupportedLink(text: String): Boolean {
        if ("://" !in text || text.any { it.isWhitespace() }) return false
        val scheme = text.substringBefore("://", "")
        return scheme.isNotEmpty() && scheme.all { it.isLetterOrDigit() || it in "+.-" }
    }

    private fun looksLikeYamlConfig(text: String): Boolean {
        val parsed = runCatching { ConfigPipeline.parseYaml(text) }.getOrNull()
        if (parsed != null) {
            return parsed.keys.any { it.trim().lowercase() in CLASH_CONFIG_KEYS }
        }
        if ('\n' !in text) return false
        return CLASH_CONFIG_KEY_LINE_REGEX.containsMatchIn(text)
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

    /**
     * Adds, overrides or removes a proxy-providers / rule-providers entry in
     * the active profile's custom override. Passing a null [definition] removes
     * the override entry (falling back to the profile's own definition, if any).
     */
    suspend fun saveProviderDefinition(
        profileId: Long,
        kind: String,
        name: String,
        definition: Map<String, Any?>?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ready.await()
        runCatching {
            require(kind == "proxy-providers" || kind == "rule-providers") { "不支持的 Provider 类型" }
            val safeName = name.trim()
            require(safeName.isNotEmpty()) { "Provider 名称不能为空" }
            val current = db.profile(profileId) ?: error("配置不存在")
            require(!(current.overwriteType == "script" && current.scriptId != null)) {
                "当前配置正在使用脚本覆写，请先在配置覆写中切换为标准模式后再管理 Provider"
            }
            val patch = if (current.customPatch.isNotBlank()) {
                ConfigPipeline.parseYaml(current.customPatch).toMutableMap()
            } else {
                linkedMapOf()
            }
            val providers = (patch[kind] as? Map<*, *>)
                ?.entries
                ?.associate { it.key.toString() to it.value }
                ?.toMutableMap()
                ?: linkedMapOf()
            if (definition == null) providers.remove(safeName) else providers[safeName] = definition
            if (providers.isEmpty()) patch.remove(kind) else patch[kind] = providers
            val nextPatch = if (patch.isEmpty()) "" else ConfigPipeline.dumpYaml(patch)
            val next = current.copy(
                overwriteType = if (nextPatch.isBlank() && current.overwriteType == "custom") "standard" else "custom",
                customPatch = nextPatch,
            )
            val rendered = render(next, profileContent(profileId))
            ConfigPipeline.validateRaw(rendered)
            val temp = File.createTempFile("_provider", ".yaml", profilesDir)
            try {
                temp.writeText(rendered)
                val message = kotlinx.coroutines.withTimeout(15000L) {
                    validateCoreConfig(temp.absolutePath).getOrThrow()
                }
                require(message.isBlank()) { message }
            } finally {
                temp.delete()
            }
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
            ConfigPipeline.applySettings(
                config,
                _settings.value,
                WebUiAssets.existingDirectory(app)?.absolutePath,
            )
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
        runCatching { WebUiAssets.ensureExtracted(app) }
            .onFailure { GlobalState.log("Web UI extraction skipped: ${it.javaClass.simpleName}") }
        val effective = buildEffectiveConfig(id)
        runCatching { normalizeSelectionsSync(id, effective) }
            .onFailure { GlobalState.log("Selection normalization failed: $it") }
        File(app.filesDir, "config.yaml").writeText(effective)
        effective
    }

    private data class SelectionGroup(
        val name: String,
        val type: String,
        val proxies: Set<String>,
        val dynamic: Boolean,
        val hidden: Boolean,
    )

    private fun normalizeGroupType(raw: String): String = when (raw.lowercase()) {
        "select", "selector" -> "selector"
        "url-test", "urltest" -> "urltest"
        "fallback" -> "fallback"
        "load-balance", "loadbalance" -> "loadbalance"
        else -> raw.lowercase()
    }

    /**
     * Aligns persisted selector overrides with the effective config so the
     * core never applies a stale group/node (ForceSet would silently fall
     * back to DIRECT). In global mode GLOBAL is given a usable target
     * instead of the built-in DIRECT default.
     */
    private fun normalizeSelectionsSync(profileId: Long, effective: String) {
        val config = ConfigPipeline.parseYaml(effective)
        val proxyNames = (config["proxies"] as? List<*>).orEmpty()
            .mapNotNull { (it as? Map<*, *>)?.get("name")?.toString()?.takeIf { name -> name.isNotBlank() } }
        val groups = (config["proxy-groups"] as? List<*>).orEmpty().mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val name = map["name"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val listed = (map["proxies"] as? List<*>).orEmpty()
                .mapNotNull { it?.toString()?.takeIf { name -> name.isNotBlank() } }
            val uses = (map["use"] as? List<*>).orEmpty().any { it?.toString()?.isNotBlank() == true }
            val includeAll = map["include-all"] == true
            val includeAllProxies = includeAll || map["include-all-proxies"] == true
            val includeAllProviders = includeAll || map["include-all-providers"] == true
            // Match core parsing: include-all-proxies appends every configured
            // proxy (optionally filtered by `filter` / repeated per backtick)
            // to the group's explicit list; include-all-providers / use pull
            // unknown proxy names from providers and need dynamic checks.
            val allowed = linkedSetOf<String>().apply { addAll(listed) }
            var filterUnsupported = false
            if (includeAllProxies) {
                val rawFilter = map["filter"]?.toString().orEmpty().trim()
                if (rawFilter.isEmpty()) {
                    allowed.addAll(proxyNames)
                } else {
                    val patterns = rawFilter.split("`").map { it.trim() }.filter { it.isNotEmpty() }
                    val regexes = patterns.map { runCatching { Regex(it) }.getOrNull() }
                    if (regexes.isEmpty() || regexes.any { it == null }) {
                        // regexp2 patterns cannot be mirrored perfectly here;
                        // treat the group as dynamic instead of dropping targets.
                        filterUnsupported = true
                        allowed.addAll(proxyNames)
                    } else {
                        proxyNames.filterTo(allowed) { name -> regexes.any { it!!.containsMatchIn(name) } }
                    }
                }
                if (allowed.isEmpty() && !uses && !includeAllProviders) {
                    allowed += (map["empty-fallback"]?.toString()?.takeIf { it.isNotBlank() } ?: "COMPATIBLE")
                }
            }
            SelectionGroup(
                name = name,
                type = normalizeGroupType(map["type"]?.toString().orEmpty()),
                proxies = allowed,
                dynamic = uses || includeAllProviders || filterUnsupported,
                hidden = map["hidden"] == true,
            )
        }
        val groupByName = groups.associateBy { it.name }
        // Built-ins that can actually appear in an auto-generated GLOBAL
        // selector: parseProxies only prepends DIRECT and REJECT to proxyList
        // (REJECT-DROP/COMPATIBLE/PASS/PASS-RULE are not listed there).
        val builtins = setOf("DIRECT", "REJECT", "REJECT-DROP", "COMPATIBLE", "PASS", "PASS-RULE")
        val computedTypes = setOf("urltest", "fallback")
        val autoGlobalAllowed = linkedSetOf<String>().apply {
            add("DIRECT")
            add("REJECT")
            addAll(proxyNames)
            addAll(groups.map { it.name })
            remove("GLOBAL")
        }
        val explicitGlobal = groupByName["GLOBAL"]
        fun validTarget(group: SelectionGroup, target: String): Boolean {
            // FlClash: URLTest/Fallback clear their manual override with "".
            if (target.isEmpty()) return group.type in computedTypes
            if (group.dynamic) return true
            return target in group.proxies
        }
        val current = mergedSelectedMap(profileId)
        val next = LinkedHashMap<String, String>()
        for ((groupName, target) in current) {
            if (groupName == "GLOBAL") {
                val valid = if (explicitGlobal != null) {
                    validTarget(explicitGlobal, target)
                } else {
                    target.isNotEmpty() && target in autoGlobalAllowed
                }
                if (valid) next[groupName] = target
                continue
            }
            val group = groupByName[groupName] ?: continue
            if (validTarget(group, target)) next[groupName] = target
        }
        val mode = ConfigPipeline.effectiveMode(_settings.value)
        if (mode == "global" && next["GLOBAL"].isNullOrEmpty()) {
            val picked = if (explicitGlobal != null) {
                // Only a selector GLOBAL needs a manual target; URLTest /
                // Fallback / LoadBalance pick their own proxy automatically.
                if (explicitGlobal.type == "selector") {
                    explicitGlobal.proxies.firstOrNull { it != "GLOBAL" && it !in builtins }
                        ?: explicitGlobal.proxies.firstOrNull { it != "GLOBAL" }
                } else {
                    null
                }
            } else {
                val selectable = groups.filter { it.name != "GLOBAL" }
                val defaultGroup = selectable.firstOrNull { it.type == "selector" && !it.hidden }
                    ?: selectable.firstOrNull { it.type == "selector" }
                    ?: selectable.firstOrNull { !it.hidden }
                    ?: selectable.firstOrNull()
                defaultGroup?.name ?: proxyNames.firstOrNull { it !in builtins }
            }
            if (!picked.isNullOrBlank()) next["GLOBAL"] = picked
        }
        val profile = db.profile(profileId)
        val profileSelection = profile?.selectedMap.orEmpty()
        if (profile != null && profileSelection != next) {
            db.saveSelection(profileId, next)
            _profiles.value = db.profiles()
        }
        val settings = _settings.value
        if (settings.selectedMap != next) {
            _settings.value = settings.copy(selectedMap = next)
            settingsStore.save(_settings.value)
        }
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

    /**
     * Builds the foreground notification title. Like FlClash, line 1 is the
     * active profile label and line 2 is the node currently selected in the
     * effective proxy group. NotificationModule splits the title on '\n' into
     * contentTitle/contentText, so switching nodes updates the second line.
     */
    suspend fun notificationParams(): NotificationParams = withContext(Dispatchers.IO) {
        val profileName = activeProfile()?.label?.trim().orEmpty()
        val nodeName = runCatching { currentProxyNodeName() }.getOrDefault("").trim()
        val title = when {
            profileName.isEmpty() -> nodeName
            nodeName.isEmpty() -> profileName
            else -> "$profileName\n$nodeName"
        }.ifEmpty { "Lclash" }
        NotificationParams(
            title = title,
            stopText = "STOP",
            onlyStatisticsProxy = _settings.value.onlyStatisticsProxy,
        )
    }

    /** Pushes the latest profile/node title into the running notification. */
    suspend fun refreshNotificationParams() {
        val params = runCatching { notificationParams() }.getOrNull() ?: return
        ServiceConfig.updateNotificationParams(params)
    }

    private data class NotificationProxyGroup(
        val name: String,
        val type: String,
        val now: String,
        val all: List<String>,
        val hidden: Boolean,
    )

    internal suspend fun currentProxyNodeName(): String {
        val mode = ConfigPipeline.effectiveMode(_settings.value)
        // In direct mode no proxy node is actually used for traffic.
        if (mode == "direct") return ""
        val groups = loadNotificationProxyGroups()
        if (groups.isEmpty()) return ""
        val id = activeProfileId()
        val selected = if (id > 0) mergedSelectedMap(id) else _settings.value.selectedMap
        return computeCurrentNodeName(groups, selected, mode)
    }

    private suspend fun loadNotificationProxyGroups(): List<NotificationProxyGroup> {
        val raw = CoreBridge.invoke("getProxies") ?: return emptyList()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        if (json.optJSONObject("error") != null) return emptyList()
        val result = json.optJSONObject("result") ?: return emptyList()
        val proxies = result.optJSONObject("proxies") ?: return emptyList()
        val names = LinkedHashSet<String>()
        fun collect(name: String) {
            if (name.isNotBlank() && proxies.optJSONObject(name)?.optJSONArray("all") != null) names.add(name)
        }
        result.optJSONArray("all")?.let { array ->
            for (index in 0 until array.length()) collect(array.optString(index))
        }
        val keys = proxies.keys()
        while (keys.hasNext()) collect(keys.next())
        return names.mapNotNull { name ->
            val obj = proxies.optJSONObject(name) ?: return@mapNotNull null
            val all = obj.optJSONArray("all") ?: return@mapNotNull null
            val options = buildList {
                for (index in 0 until all.length()) {
                    val option = all.optString(index)
                    if (option.isNotBlank()) add(option)
                }
            }
            NotificationProxyGroup(
                name = name,
                type = obj.optString("type").lowercase(),
                now = obj.optString("now").trim(),
                all = options,
                hidden = obj.optBoolean("hidden", false),
            )
        }
    }

    /**
     * Mirrors FlClash's computeCurrentNodeName: pick the effective group for
     * the current mode, walk nested groups using the core's `now` (falling
     * back to the persisted selectedMap), and hide built-in targets.
     */
    private fun computeCurrentNodeName(
        groups: List<NotificationProxyGroup>,
        selectedMap: Map<String, String>,
        mode: String,
    ): String {
        val effective = findEffectiveGroup(groups, mode) ?: return ""
        var current = effective.name
        val visited = HashSet<String>()
        while (visited.add(current)) {
            val group = groups.firstOrNull { it.name == current } ?: break
            val next = group.now.ifEmpty { selectedMap[group.name].orEmpty().trim() }
            if (next.isEmpty()) break
            current = next
        }
        return current.takeIf { it.isNotEmpty() && it !in BUILT_IN_PROXY_NAMES } ?: ""
    }

    private fun findEffectiveGroup(
        groups: List<NotificationProxyGroup>,
        mode: String,
    ): NotificationProxyGroup? {
        if (mode == "global") {
            groups.firstOrNull { it.name == "GLOBAL" }?.let { return it }
        }
        groups.firstOrNull { it.name == MANAGED_DEFAULT_GROUP_NAME && it.type == "selector" }?.let { return it }
        val childNames = HashSet<String>()
        for (group in groups) {
            if (group.name == "GLOBAL") continue
            childNames.addAll(group.all)
        }
        var firstSelector: NotificationProxyGroup? = null
        for (group in groups) {
            if (group.hidden || group.name == "GLOBAL" || group.type != "selector") continue
            if (firstSelector == null) firstSelector = group
            if (group.name !in childNames) return group
        }
        if (firstSelector != null) return firstSelector
        return groups.firstOrNull { !it.hidden && it.name != "GLOBAL" }
    }

    suspend fun saveProxySelection(groupName: String, proxyName: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val id = activeProfileId()
            if (id <= 0) return@withContext emptyMap()
            if (db.profile(id) == null) return@withContext emptyMap()
            val next = mergedSelectedMap(id) + (groupName to proxyName)
            db.saveSelection(id, next)
            _settings.value = _settings.value.copy(selectedMap = next)
            settingsStore.save(_settings.value)
            _profiles.value = db.profiles()
            refreshNotificationParams()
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
                val title = result.headers["profile-title"]?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                    if (raw.startsWith("base64:", true)) {
                        runCatching {
                            String(Base64.getDecoder().decode(raw.substringAfter(':').trim()), Charsets.UTF_8)
                        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                    } else {
                        (runCatching { Uri.decode(raw) }.getOrNull() ?: raw).trim().takeIf { it.isNotEmpty() }
                    }
                }
                val filename = extractDispositionFilename(result.headers["content-disposition"])
                FetchedSubscription(body = text, info = info, title = title ?: filename)
            }
            else -> error("订阅下载失败（HTTP ${result.code}）")
        }
    }

    private fun extractDispositionFilename(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        val extended = Regex("""(?i)(?:^|;)\s*filename\*\s*=\s*"?([^";]+)""").find(disposition)
        val plain = Regex("""(?i)(?:^|;)\s*filename\s*=\s*"?([^";]+)""").find(disposition)
        val raw = (extended ?: plain)?.groupValues?.getOrNull(1)?.trim()?.trim('"') ?: return null
        val encoded = if (extended != null) {
            val parts = raw.split('\'', limit = 3)
            if (parts.size == 3) parts[2] else raw
        } else {
            raw
        }
        val decoded = (runCatching { Uri.decode(encoded) }.getOrNull() ?: encoded).trim()
        val base = decoded.substringAfterLast('/').substringAfterLast('\\').trim()
        return base.takeIf { it.isNotEmpty() }?.let(::stripConfigExtension)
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

    suspend fun importFromDeepLink(rawUrl: String): Result<Profile> =
        importFromInput(rawUrl, "导入的配置")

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
        val link = extractImportLink(text)
        if (link != null) {
            val fallback = nameHint?.let(::stripConfigExtension)?.ifBlank { null } ?: "导入的配置"
            val result = importLinkSync(link, fallback)
            val remote = link.substringBefore("://", "").lowercase() in HTTP_SCHEMES
            return ImportSummary(
                profiles = 1,
                message = (if (remote) "已导入订阅: " else "已导入配置: ") + result.label,
            )
        }
        if (isUnsupportedLink(text)) error("不支持的链接")
        val label = nameHint?.let(::stripConfigExtension)?.ifBlank { null } ?: "导入的配置"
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
        val autoActivate = shouldAutoActivateImport()
        val importedIds = mutableListOf<Long>()
        var imported = 0
        entries.forEach { (name, content) ->
            val lower = name.lowercase()
            if (lower.endsWith(".yaml") || lower.endsWith(".yml")) {
                val text = String(content, Charsets.UTF_8).trim()
                if (text.isNotEmpty()) {
                    runCatching {
                        ConfigPipeline.validateRaw(text)
                        val label = name.substringAfterLast('/').substringBeforeLast('.')
                        importedIds += createProfileSync(label.ifBlank { "导入的配置" }, "", text)
                        imported++
                    }
                }
            }
        }
        if (imported == 0) error("压缩包中没有可导入的 Clash 配置")
        if (autoActivate && importedIds.isNotEmpty()) activateImportedProfileSync(importedIds.first())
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

    suspend fun checkWebDav(profile: WebDavProfile): Boolean = withContext(Dispatchers.IO) {
        WebDavClient(profile.url, profile.user, profile.password, profile.path).ping()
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
        private const val MANAGED_DEFAULT_GROUP_NAME = "默认代理"
        private val DEEP_LINK_SCHEMES = setOf("lclash", "clash", "clashmeta", "flclash")
        private val HTTP_SCHEMES = setOf("http", "https")
        private val IMPORT_LINK_SCHEMES = setOf("http", "https", "file", "content")
        private val URL_TRAILING_CHARS = charArrayOf(
            '.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '>',
            '，', '。', '；', '：', '！', '？', '）', '】', '》', '」', '』', '”', '’',
        )
        private val URL_IN_TEXT_REGEX = Regex(
            """(?i)(?:https?|file|content)://[^\s\p{Z}\p{Cf}<>"'`，。；：！？）】》]+""",
        )
        private val CLASH_CONFIG_KEYS = setOf(
            "port", "socks-port", "mixed-port", "redir-port", "tproxy-port",
            "allow-lan", "bind-address", "lan-allowed-ips", "lan-disallowed-ips",
            "mode", "log-level", "ipv6", "external-controller", "external-controller-tls",
            "external-controller-unix", "external-controller-pipe", "external-controller-cors",
            "external-ui", "external-ui-url", "external-ui-name", "secret",
            "authentication", "skip-auth-prefixes", "interface-name", "routing-mark",
            "proxies", "proxy-groups", "proxy-providers", "rule-providers", "rules",
            "sub-rules", "dns", "hosts", "tun", "sniffer", "profile", "ebpf",
            "listeners", "ntp", "experimental", "geodata-mode", "geodata-loader",
            "geo-auto-update", "geo-update-interval", "geox-url", "global-ua",
            "unified-delay", "tcp-concurrent", "keep-alive-interval", "find-process-mode",
            "global-client-fingerprint", "tls", "iptables",
        )
        private val CLASH_CONFIG_KEY_LINE_REGEX = Regex(
            "(?im)^\\s*(?:" + CLASH_CONFIG_KEYS.joinToString("|") { Regex.escape(it) } + ")\\s*:",
        )
        private val BUILT_IN_PROXY_NAMES = setOf(
            "DIRECT",
            "REJECT",
            "REJECT-DROP",
            "PASS",
            "COMPATIBLE",
            "GLOBAL",
        )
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
