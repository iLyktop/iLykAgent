package com.ilyk.agent

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class LocalDatabase(context: Context) : SQLiteOpenHelper(context, "ilyk_agent.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS providers (
                id TEXT PRIMARY KEY,
                name TEXT,
                format TEXT,
                base_url TEXT,
                api_key TEXT,
                models TEXT,
                created_at INTEGER,
                use_proxy INTEGER DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS roles (
                id TEXT PRIMARY KEY,
                name TEXT,
                prompt TEXT,
                created_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS projects (
                id TEXT PRIMARY KEY,
                name TEXT,
                description TEXT,
                created_at INTEGER,
                updated_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS conversations (
                id TEXT PRIMARY KEY,
                project_id TEXT DEFAULT 'default',
                title TEXT,
                data TEXT,
                created_at INTEGER,
                updated_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT,
                updated_at INTEGER
            )
            """.trimIndent()
        )

        val now = System.currentTimeMillis()
        // Seed default project
        db.insert(
            "projects", null,
            ContentValues().apply {
                put("id", "default")
                put("name", "默认工作区")
                put("description", "默认 Linux 虚拟项目空间 (/workspace)")
                put("created_at", now)
                put("updated_at", now)
            }
        )
        // Seed helpful starter roles
        db.insert(
            "roles", null,
            ContentValues().apply {
                put("id", "role-fullstack")
                put("name", "全栈开发 Agent")
                put("prompt", "你是一名经验丰富的全栈工程师与自动化 Agent。善于规划任务、编写高质量代码、使用 Linux 终端测试验证，并利用无头浏览器检查网页与抓取信息。")
                put("created_at", now)
            }
        )
        db.insert(
            "roles", null,
            ContentValues().apply {
                put("id", "role-research")
                put("name", "深度调研 Agent")
                put("prompt", "你是一名专业的信息检索与数据分析研究员。善于使用搜索工具与无头浏览器深入阅读原始网页，并用 Python 脚本整理分析数据、生成结构化报告。")
                put("created_at", now + 1)
            }
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations
    }

    // ---------------- Providers ----------------
    @Synchronized
    fun listProviders(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM providers ORDER BY created_at ASC", null).use { c ->
            while (c.moveToNext()) {
                val obj = JSONObject()
                obj.put("id", c.getString(0))
                obj.put("name", c.getString(1))
                obj.put("format", c.getString(2))
                obj.put("base_url", c.getString(3))
                obj.put("api_key", c.getString(4))
                obj.put("models", try { JSONArray(c.getString(5) ?: "[]") } catch (_: Exception) { JSONArray() })
                obj.put("created_at", c.getLong(6))
                obj.put("use_proxy", c.getInt(7) != 0)
                arr.put(obj)
            }
        }
        return arr
    }

    @Synchronized
    fun saveProvider(body: JSONObject): String {
        val id = body.optString("id").ifBlank { UUID.randomUUID().toString() }
        val apiKey = body.optString("api_key", "").replace(Regex("[^\\x20-\\x7E]"), "").trim()
        val models = body.optJSONArray("models") ?: JSONArray()
        val cv = ContentValues().apply {
            put("id", id)
            put("name", body.optString("name", ""))
            put("format", body.optString("format", "openai"))
            put("base_url", body.optString("base_url", "").trim().trimEnd('/'))
            put("api_key", apiKey)
            put("models", models.toString())
            put("created_at", body.optLong("created_at", System.currentTimeMillis()))
            put("use_proxy", if (body.optBoolean("use_proxy", true)) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("providers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return id
    }

    @Synchronized
    fun deleteProvider(id: String) {
        writableDatabase.delete("providers", "id=?", arrayOf(id))
    }

    // ---------------- Roles ----------------
    @Synchronized
    fun listRoles(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM roles ORDER BY created_at ASC", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getString(0))
                    put("name", c.getString(1))
                    put("prompt", c.getString(2))
                    put("created_at", c.getLong(3))
                })
            }
        }
        return arr
    }

    @Synchronized
    fun saveRole(body: JSONObject): String {
        val id = body.optString("id").ifBlank { UUID.randomUUID().toString() }
        val cv = ContentValues().apply {
            put("id", id)
            put("name", body.optString("name", ""))
            put("prompt", body.optString("prompt", ""))
            put("created_at", body.optLong("created_at", System.currentTimeMillis()))
        }
        writableDatabase.insertWithOnConflict("roles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return id
    }

    @Synchronized
    fun deleteRole(id: String) {
        writableDatabase.delete("roles", "id=?", arrayOf(id))
    }

    // ---------------- Projects ----------------
    @Synchronized
    fun listProjects(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM projects ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getString(0))
                    put("name", c.getString(1))
                    put("description", c.getString(2))
                    put("created_at", c.getLong(3))
                    put("updated_at", c.getLong(4))
                })
            }
        }
        return arr
    }

    @Synchronized
    fun getProject(id: String): JSONObject? {
        readableDatabase.rawQuery("SELECT * FROM projects WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) {
                return JSONObject().apply {
                    put("id", c.getString(0))
                    put("name", c.getString(1))
                    put("description", c.getString(2))
                    put("created_at", c.getLong(3))
                    put("updated_at", c.getLong(4))
                }
            }
        }
        return null
    }

    @Synchronized
    fun saveProject(body: JSONObject): JSONObject {
        val now = System.currentTimeMillis()
        val rawId = body.optString("id").trim()
        val id = if (rawId.isNotEmpty()) {
            rawId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)
        } else {
            "proj-" + UUID.randomUUID().toString().take(8)
        }
        val existing = getProject(id)
        val createdAt = existing?.optLong("created_at", now) ?: now
        val name = body.optString("name", "").trim().ifBlank { id }
        val desc = body.optString("description", "")
        val cv = ContentValues().apply {
            put("id", id)
            put("name", name)
            put("description", desc)
            put("created_at", createdAt)
            put("updated_at", now)
        }
        writableDatabase.insertWithOnConflict("projects", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return getProject(id)!!
    }

    @Synchronized
    fun deleteProject(id: String): Boolean {
        if (id == "default") return false
        writableDatabase.delete("projects", "id=?", arrayOf(id))
        // Move conversations referencing this project back to default
        val cv = ContentValues().apply { put("project_id", "default") }
        writableDatabase.update("conversations", cv, "project_id=?", arrayOf(id))
        return true
    }

    // ---------------- Conversations ----------------
    @Synchronized
    fun getConversation(id: String): JSONObject? {
        readableDatabase.rawQuery("SELECT id, project_id, title, data, created_at, updated_at FROM conversations WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) {
                return JSONObject().apply {
                    put("id", c.getString(0))
                    put("project_id", c.getString(1) ?: "default")
                    put("title", c.getString(2))
                    put("data", try { JSONObject(c.getString(3) ?: "{}") } catch (_: Exception) { JSONObject() })
                    put("created_at", c.getLong(4))
                    put("updated_at", c.getLong(5))
                }
            }
        }
        return null
    }

    @Synchronized
    fun listConversations(offset: Int, limit: Int, query: String, projectId: String?): JSONObject {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (query.isNotBlank()) {
            where.add("title LIKE ? ESCAPE '\\'")
            args.add("%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%")
        }
        if (!projectId.isNullOrBlank() && projectId != "all") {
            where.add("project_id=?")
            args.add(projectId)
        }
        val whereClause = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        var total = 0
        readableDatabase.rawQuery("SELECT COUNT(*) FROM conversations $whereClause", args.toTypedArray()).use { c ->
            if (c.moveToFirst()) total = c.getInt(0)
        }
        val items = JSONArray()
        val listArgs = args.toMutableList().apply {
            add(limit.toString())
            add(offset.toString())
        }
        readableDatabase.rawQuery(
            "SELECT id, project_id, title, updated_at FROM conversations $whereClause ORDER BY updated_at DESC LIMIT ? OFFSET ?",
            listArgs.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                items.put(JSONObject().apply {
                    put("id", c.getString(0))
                    put("project_id", c.getString(1) ?: "default")
                    put("title", c.getString(2))
                    put("updated_at", c.getLong(3))
                })
            }
        }
        return JSONObject().apply {
            put("items", items)
            put("total", total)
            put("hasMore", offset + items.length() < total)
            put("guestLimit", JSONObject.NULL)
        }
    }

    @Synchronized
    fun saveConversation(body: JSONObject): String {
        val id = body.optString("id").ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        val existing = getConversation(id)
        val createdAt = existing?.optLong("created_at", now) ?: now
        val dataObj = body.optJSONObject("data") ?: JSONObject()
        val projectId = body.optString("project_id").ifBlank {
            dataObj.optString("projectId").ifBlank { existing?.optString("project_id", "default") ?: "default" }
        }
        val cv = ContentValues().apply {
            put("id", id)
            put("project_id", projectId)
            put("title", body.optString("title", "新聊天"))
            put("data", dataObj.toString())
            put("created_at", createdAt)
            put("updated_at", now)
        }
        writableDatabase.insertWithOnConflict("conversations", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return id
    }

    @Synchronized
    fun renameConversation(id: String, title: String) {
        val cv = ContentValues().apply { put("title", title.ifBlank { "新聊天" }) }
        writableDatabase.update("conversations", cv, "id=?", arrayOf(id))
    }

    @Synchronized
    fun deleteConversation(id: String) {
        writableDatabase.delete("conversations", "id=?", arrayOf(id))
    }

    @Synchronized
    fun listAllConversationsFull(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery("SELECT id, project_id, title, data, created_at, updated_at FROM conversations ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getString(0))
                    put("project_id", c.getString(1) ?: "default")
                    put("title", c.getString(2))
                    put("data", try { JSONObject(c.getString(3) ?: "{}") } catch (_: Exception) { JSONObject() })
                    put("created_at", c.getLong(4))
                    put("updated_at", c.getLong(5))
                })
            }
        }
        return arr
    }

    // ---------------- Settings ----------------
    @Synchronized
    fun getSetting(key: String): Any? {
        readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) {
                val raw = c.getString(0) ?: return null
                return try {
                    val wrap = JSONObject(raw)
                    if (wrap.isNull("v")) null else wrap.get("v")
                } catch (_: Exception) {
                    raw
                }
            }
        }
        return null
    }

    @Synchronized
    fun getAllSettings(): JSONObject {
        val out = JSONObject()
        readableDatabase.rawQuery("SELECT key, value FROM settings", null).use { c ->
            while (c.moveToNext()) {
                val k = c.getString(0)
                val raw = c.getString(1) ?: continue
                try {
                    val wrap = JSONObject(raw)
                    out.put(k, if (wrap.isNull("v")) JSONObject.NULL else wrap.get("v"))
                } catch (_: Exception) {
                    out.put(k, raw)
                }
            }
        }
        return out
    }

    @Synchronized
    fun setSetting(key: String, value: Any?) {
        val wrap = JSONObject().put("v", value ?: JSONObject.NULL)
        val cv = ContentValues().apply {
            put("key", key)
            put("value", wrap.toString())
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
