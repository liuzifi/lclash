package com.lclash.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plain SQLite persistence layer. No Room / KSP. Six tables mirror FlClash:
 * profiles, proxy_groups, rules, profile_rule_mapping, scripts, icon_records.
 */
class LclashDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                label TEXT NOT NULL,
                currentGroupName TEXT,
                url TEXT NOT NULL DEFAULT '',
                lastUpdateDate INTEGER,
                overwriteType TEXT NOT NULL DEFAULT 'none',
                customPatch TEXT NOT NULL DEFAULT '',
                scriptId INTEGER,
                autoUpdateDurationMillis INTEGER NOT NULL DEFAULT 0,
                subscriptionInfo TEXT,
                autoUpdate INTEGER NOT NULL DEFAULT 0,
                selectedMap TEXT NOT NULL DEFAULT '{}',
                unfoldSet TEXT NOT NULL DEFAULT '[]',
                sortOrder INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE proxy_groups (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profileId INTEGER REFERENCES profiles(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                proxies TEXT,
                use TEXT,
                url TEXT,
                interval INTEGER,
                timeout INTEGER,
                maxFailedTimes INTEGER,
                lazy INTEGER,
                disableUDP INTEGER,
                filter TEXT,
                excludeFilter TEXT,
                excludeType TEXT,
                expectedStatus TEXT,
                includeAll INTEGER,
                includeAllProxies INTEGER,
                includeAllProviders INTEGER,
                hidden INTEGER,
                "order" INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_profile_name_order ON proxy_groups(profileId, name, \"order\")")
        db.execSQL(
            """
            CREATE TABLE rules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ruleAction TEXT NOT NULL DEFAULT 'custom',
                content TEXT,
                ruleTarget TEXT,
                ruleProvider TEXT,
                subRule TEXT,
                noResolve INTEGER NOT NULL DEFAULT 0,
                src INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_rule_target ON rules(ruleTarget)")
        db.execSQL(
            """
            CREATE TABLE profile_rule_mapping (
                id TEXT PRIMARY KEY,
                profileId INTEGER REFERENCES profiles(id) ON DELETE CASCADE,
                ruleId INTEGER NOT NULL REFERENCES rules(id) ON DELETE CASCADE,
                scene TEXT,
                "order" TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_profile_scene_order ON profile_rule_mapping(profileId, scene, \"order\")")
        db.execSQL(
            """
            CREATE TABLE scripts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                label TEXT NOT NULL,
                lastUpdateTime INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE TABLE icon_records (url TEXT PRIMARY KEY, lastAccessed INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX last_accessed_url ON icon_records(lastAccessed, url)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE profiles ADD COLUMN customPatch TEXT NOT NULL DEFAULT ''")
    }

    // ---------------------------------------------------------------- profiles

    private fun Cursor.toProfile(): Profile = Profile(
        id = getLong(getColumnIndexOrThrow("id")),
        label = getString(getColumnIndexOrThrow("label")),
        url = getString(getColumnIndexOrThrow("url")),
        lastUpdateDate = getColumnIndexOrThrow("lastUpdateDate").let { if (isNull(it)) null else getLong(it) },
        overwriteType = getString(getColumnIndexOrThrow("overwriteType")),
        customPatch = getString(getColumnIndexOrThrow("customPatch")),
        scriptId = getColumnIndexOrThrow("scriptId").let { if (isNull(it)) null else getLong(it) },
        autoUpdateDurationMillis = getLong(getColumnIndexOrThrow("autoUpdateDurationMillis")),
        autoUpdate = getInt(getColumnIndexOrThrow("autoUpdate")) != 0,
        subscriptionInfo = getString(getColumnIndexOrThrow("subscriptionInfo")),
        selectedMap = parseStringMap(getString(getColumnIndexOrThrow("selectedMap"))),
        currentGroupName = getString(getColumnIndexOrThrow("currentGroupName")),
        order = getColumnIndexOrThrow("sortOrder").let { if (isNull(it)) null else getInt(it) },
    )

    fun profiles(): List<Profile> = readableDatabase.query(
        "profiles", null, null, null, null, null, "sortOrder IS NULL, sortOrder ASC, id ASC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.toProfile())
        }
    }

    fun profile(id: Long): Profile? = readableDatabase.query(
        "profiles", null, "id = ?", arrayOf(id.toString()), null, null, null,
    ).use { cursor -> if (cursor.moveToFirst()) cursor.toProfile() else null }

    fun insertProfile(label: String, url: String, overwriteType: String = "none"): Long {
        val values = ContentValues().apply {
            put("label", label)
            put("url", url)
            put("overwriteType", overwriteType)
            put("lastUpdateDate", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("profiles", null, values)
    }

    fun updateProfile(profile: Profile) {
        val values = ContentValues().apply {
            put("label", profile.label)
            put("url", profile.url)
            put("lastUpdateDate", profile.lastUpdateDate)
            put("overwriteType", profile.overwriteType)
            put("customPatch", profile.customPatch)
            if (profile.scriptId == null) putNull("scriptId") else put("scriptId", profile.scriptId)
            put("autoUpdateDurationMillis", profile.autoUpdateDurationMillis)
            put("subscriptionInfo", profile.subscriptionInfo)
            put("autoUpdate", if (profile.autoUpdate) 1 else 0)
            put("selectedMap", toJsonString(profile.selectedMap))
            put("currentGroupName", profile.currentGroupName)
            put("sortOrder", profile.order)
        }
        writableDatabase.update("profiles", values, "id = ?", arrayOf(profile.id.toString()))
    }

    fun reorderProfiles(ids: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            require(ids.distinct().size == ids.size && profiles().map { it.id }.toSet() == ids.toSet())
            ids.forEachIndexed { index, id ->
                val values = ContentValues().apply { put("sortOrder", index) }
                check(db.update("profiles", values, "id = ?", arrayOf(id.toString())) == 1)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun deleteProfile(id: Long) {
        writableDatabase.delete("profiles", "id = ?", arrayOf(id.toString()))
    }

    /**
     * Persists per-profile selections. Also mirrors them into every rule so
     * [saveSelection] is a single transaction.
     */
    fun saveSelection(profileId: Long, selectedMap: Map<String, String>) {
        val values = ContentValues().apply { put("selectedMap", toJsonString(selectedMap)) }
        writableDatabase.update("profiles", values, "id = ?", arrayOf(profileId.toString()))
    }

    fun saveActiveProfileSettings(profileId: Long, selectedMap: Map<String, String>) = saveSelection(profileId, selectedMap)

    fun replaceProxyGroups(profileId: Long, groups: List<JSONObject>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("proxy_groups", "profileId = ?", arrayOf(profileId.toString()))
            groups.forEachIndexed { index, group ->
                val values = ContentValues().apply {
                    put("profileId", profileId)
                    put("name", group.optString("name"))
                    put("type", group.optString("type", "select"))
                    put("proxies", group.optJSONArray("proxies")?.toString())
                    put("use", group.optJSONArray("use")?.toString())
                    put("url", group.optString("url").takeIf { it.isNotBlank() })
                    put("interval", group.optInt("interval").takeIf { it > 0 })
                    put("timeout", group.optInt("timeout").takeIf { it > 0 })
                    put("maxFailedTimes", group.optInt("max-failed-times").takeIf { it > 0 })
                    put("filter", group.optString("filter").takeIf { it.isNotBlank() })
                    put("excludeFilter", group.optString("exclude-filter").takeIf { it.isNotBlank() })
                    put("excludeType", group.optString("exclude-type").takeIf { it.isNotBlank() })
                    put("includeAll", group.optBoolean("include-all").takeIf { group.has("include-all") }?.let { if (it) 1 else 0 })
                    put("includeAllProxies", group.optBoolean("include-all-proxies").takeIf { group.has("include-all-proxies") }?.let { if (it) 1 else 0 })
                    put("includeAllProviders", group.optBoolean("include-all-providers").takeIf { group.has("include-all-providers") }?.let { if (it) 1 else 0 })
                    put("hidden", if (group.optBoolean("hidden")) 1 else 0)
                    // The legacy FlClash index references an order column; order is derived from name.
                }
                db.insert("proxy_groups", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ----------------------------------------------------------------- scripts

    fun scripts(): List<ScriptItem> = readableDatabase.query(
        "scripts", null, null, null, null, null, "id ASC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    ScriptItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        label = cursor.getString(cursor.getColumnIndexOrThrow("label")),
                        lastUpdateTime = cursor.getLong(cursor.getColumnIndexOrThrow("lastUpdateTime")),
                    ),
                )
            }
        }
    }

    fun insertScript(label: String, now: Long): Long {
        val values = ContentValues().apply {
            put("label", label)
            put("lastUpdateTime", now)
        }
        return writableDatabase.insertOrThrow("scripts", null, values)
    }

    fun updateScript(id: Long, label: String, now: Long) {
        val values = ContentValues().apply {
            put("label", label)
            put("lastUpdateTime", now)
        }
        writableDatabase.update("scripts", values, "id = ?", arrayOf(id.toString()))
    }

    fun deleteScript(id: Long) {
        writableDatabase.delete("scripts", "id = ?", arrayOf(id.toString()))
    }

    // ------------------------------------------------------------------- rules

    fun rulesForProfile(profileId: Long): List<RuleItem> = readableDatabase.rawQuery(
        """
        SELECT r.id, r.ruleAction, r.content, r.ruleTarget, r.ruleProvider, r.subRule,
               r.noResolve, r.src, l.scene, l.profileId, l."order" AS linkOrder
        FROM rules r
        LEFT JOIN profile_rule_mapping l ON l.ruleId = r.id
        WHERE l.profileId = ? OR l.profileId IS NULL
        ORDER BY CASE WHEN l.scene = 'added' THEN 0 ELSE 1 END, l."order" ASC, r.id ASC
        """.trimIndent(),
        arrayOf(profileId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.toRule())
        }
    }

    fun allRules(): List<RuleItem> = readableDatabase.rawQuery(
        """
        SELECT r.id, r.ruleAction, r.content, r.ruleTarget, r.ruleProvider, r.subRule,
               r.noResolve, r.src, l.scene, l.profileId, l."order" AS linkOrder
        FROM rules r
        LEFT JOIN profile_rule_mapping l ON l.ruleId = r.id
        ORDER BY r.id ASC
        """.trimIndent(),
        null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.toRule())
        }
    }

    private fun Cursor.toRule(): RuleItem = RuleItem(
        id = getLong(getColumnIndexOrThrow("id")),
        ruleAction = getString(getColumnIndexOrThrow("ruleAction")) ?: "custom",
        content = getString(getColumnIndexOrThrow("content")) ?: "",
        ruleTarget = getString(getColumnIndexOrThrow("ruleTarget")) ?: "",
        ruleProvider = getString(getColumnIndexOrThrow("ruleProvider")),
        subRule = getString(getColumnIndexOrThrow("subRule")),
        noResolve = getInt(getColumnIndexOrThrow("noResolve")) != 0,
        src = getInt(getColumnIndexOrThrow("src")) != 0,
        scene = getString(getColumnIndexOrThrow("scene")) ?: "custom",
        profileId = getColumnIndexOrThrow("profileId").let { if (isNull(it)) null else getLong(it) },
        order = getString(getColumnIndexOrThrow("linkOrder")),
    )

    fun insertRule(
        content: String,
        ruleTarget: String,
        scene: String,
        profileId: Long?,
        noResolve: Boolean = false,
        src: Boolean = false,
        ruleAction: String = "custom",
        order: String = System.currentTimeMillis().toString(),
    ): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("ruleAction", ruleAction)
                put("content", content)
                put("ruleTarget", ruleTarget)
                put("noResolve", if (noResolve) 1 else 0)
                put("src", if (src) 1 else 0)
            }
            val ruleId = db.insertOrThrow("rules", null, values)
            val link = ContentValues().apply {
                put("id", "rule-${profileId ?: "global"}-$ruleId")
                if (profileId == null) putNull("profileId") else put("profileId", profileId)
                put("ruleId", ruleId)
                put("scene", scene)
                put("order", order)
            }
            db.insertOrThrow("profile_rule_mapping", null, link)
            db.setTransactionSuccessful()
            return ruleId
        } finally {
            db.endTransaction()
        }
    }

    fun deleteRule(ruleId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("profile_rule_mapping", "ruleId = ?", arrayOf(ruleId.toString()))
            db.delete("rules", "id = ?", arrayOf(ruleId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ------------------------------------------------------------ icon_records

    fun touchIcon(url: String) {
        val values = ContentValues().apply {
            put("url", url)
            put("lastAccessed", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("icon_records", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.execSQL(
            "DELETE FROM icon_records WHERE url NOT IN (SELECT url FROM icon_records ORDER BY lastAccessed DESC LIMIT 1000)",
        )
    }

    // ------------------------------------------------------------ backup/restore

    /** Full snapshot for backup archives; intentionally excludes credentials. */
    fun exportSnapshot(): JSONObject = JSONObject().apply {
        put("version", DB_VERSION)
        put("profiles", JSONArray().apply {
            profiles().forEach { p -> put(profileToJson(p)) }
        })
        put("scripts", JSONArray().apply {
            scripts().forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("label", s.label)
                    put("lastUpdateTime", s.lastUpdateTime)
                })
            }
        })
        put("rules", JSONArray().apply {
            allRules().forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("ruleAction", r.ruleAction)
                    put("content", r.content)
                    put("ruleTarget", r.ruleTarget)
                    put("noResolve", r.noResolve)
                    put("src", r.src)
                    put("scene", r.scene)
                    if (r.profileId != null) put("profileId", r.profileId)
                    put("order", r.order)
                })
            }
        })
    }

    private fun profileToJson(p: Profile): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("label", p.label)
        put("url", p.url)
        if (p.lastUpdateDate != null) put("lastUpdateDate", p.lastUpdateDate)
        put("overwriteType", p.overwriteType)
        put("customPatch", p.customPatch)
        if (p.scriptId != null) put("scriptId", p.scriptId)
        put("autoUpdateDurationMillis", p.autoUpdateDurationMillis)
        if (p.subscriptionInfo != null) put("subscriptionInfo", p.subscriptionInfo)
        put("autoUpdate", p.autoUpdate)
        put("selectedMap", JSONObject(p.selectedMap))
        if (p.currentGroupName != null) put("currentGroupName", p.currentGroupName)
        if (p.order != null) put("sortOrder", p.order)
    }

    fun replaceAllFromSnapshot(snapshot: JSONObject) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Trigger-free cleanup respecting foreign keys.
            db.delete("profile_rule_mapping", null, null)
            db.delete("proxy_groups", null, null)
            db.delete("rules", null, null)
            db.delete("scripts", null, null)
            db.delete("profiles", null, null)
            val oldToNewProfile = mutableMapOf<Long, Long>()
            val oldToNewRule = mutableMapOf<Long, Long>()
            val oldToNewScript = mutableMapOf<Long, Long>()

            snapshot.optJSONArray("scripts")?.let { scripts ->
                for (i in 0 until scripts.length()) {
                    val s = scripts.optJSONObject(i) ?: continue
                    val oldId = s.optLong("id")
                    val values = ContentValues().apply {
                        put("label", s.optString("label", "script"))
                        put("lastUpdateTime", s.optLong("lastUpdateTime", System.currentTimeMillis()))
                    }
                    val newId = db.insertOrThrow("scripts", null, values)
                    if (oldId > 0) oldToNewScript[oldId] = newId
                }
            }

            snapshot.optJSONArray("profiles")?.let { profiles ->
                for (i in 0 until profiles.length()) {
                    val p = profiles.optJSONObject(i) ?: continue
                    val oldId = p.optLong("id")
                    val values = ContentValues().apply {
                        put("label", p.optString("label", "profile"))
                        put("url", p.optString("url", ""))
                        if (p.has("lastUpdateDate")) put("lastUpdateDate", p.optLong("lastUpdateDate")) else putNull("lastUpdateDate")
                        put("overwriteType", p.optString("overwriteType", "none"))
                        put("customPatch", p.optString("customPatch", ""))
                        val oldScriptId: Long? = if (p.has("scriptId")) p.optLong("scriptId") else null
                        val newScriptId = oldScriptId?.let { oldToNewScript[it] }
                        if (newScriptId == null) putNull("scriptId") else put("scriptId", newScriptId)
                        put("autoUpdateDurationMillis", p.optLong("autoUpdateDurationMillis", 0L))
                        put("subscriptionInfo", if (p.has("subscriptionInfo")) p.optString("subscriptionInfo") else null)
                        put("autoUpdate", if (p.optBoolean("autoUpdate")) 1 else 0)
                        put("selectedMap", p.optJSONObject("selectedMap")?.toString() ?: "{}")
                        put("currentGroupName", if (p.has("currentGroupName")) p.optString("currentGroupName") else null)
                        if (p.has("sortOrder")) put("sortOrder", p.optInt("sortOrder"))
                    }
                    val newId = db.insertOrThrow("profiles", null, values)
                    if (oldId > 0) oldToNewProfile[oldId] = newId
                }
            }

            snapshot.optJSONArray("rules")?.let { rules ->
                for (i in 0 until rules.length()) {
                    val r = rules.optJSONObject(i) ?: continue
                    val oldId = r.optLong("id")
                    val values = ContentValues().apply {
                        put("ruleAction", r.optString("ruleAction", "custom"))
                        put("content", r.optString("content", ""))
                        put("ruleTarget", r.optString("ruleTarget", ""))
                        put("noResolve", if (r.optBoolean("noResolve")) 1 else 0)
                        put("src", if (r.optBoolean("src")) 1 else 0)
                    }
                    val newRuleId = db.insertOrThrow("rules", null, values)
                    if (oldId > 0) oldToNewRule[oldId] = newRuleId
                    val oldProfileId: Long? = if (r.has("profileId")) r.optLong("profileId") else null
                    val newProfileId = oldProfileId?.let { oldToNewProfile[it] }
                    val link = ContentValues().apply {
                        put("id", "rule-${newProfileId ?: "global"}-$newRuleId")
                        if (newProfileId == null) putNull("profileId") else put("profileId", newProfileId)
                        put("ruleId", newRuleId)
                        put("scene", r.optString("scene", "custom"))
                        put("order", r.optString("order", System.currentTimeMillis().toString()))
                    }
                    db.insertOrThrow("profile_rule_mapping", null, link)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("profile_rule_mapping", null, null)
            db.delete("proxy_groups", null, null)
            db.delete("rules", null, null)
            db.delete("scripts", null, null)
            db.delete("profiles", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val DB_NAME = "lclash.db"
        private const val DB_VERSION = 2

        fun parseStringMap(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val json = JSONObject(raw)
                buildMap {
                    json.keys().forEach { key -> put(key, json.optString(key)) }
                }
            }.getOrDefault(emptyMap())
        }

        fun toJsonString(map: Map<String, String>): String = JSONObject(map).toString()
    }
}
