package com.ilyk.agent

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ProviderItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val format: String = "openai", // openai | anthropic | google | image
    val baseUrl: String = "",
    val apiKey: String = "",
    val models: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("format", format)
        put("base_url", baseUrl)
        put("api_key", apiKey)
        put("models", JSONArray(models))
        put("created_at", createdAt)
        put("use_proxy", false)
    }

    companion object {
        fun fromJson(o: JSONObject): ProviderItem {
            val arr = o.optJSONArray("models") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val m = arr.optString(i).trim()
                    if (m.isNotEmpty()) add(m)
                }
            }
            return ProviderItem(
                id = o.optString("id"),
                name = o.optString("name"),
                format = o.optString("format", "openai"),
                baseUrl = o.optString("base_url"),
                apiKey = o.optString("api_key"),
                models = list,
                createdAt = o.optLong("created_at", 0L)
            )
        }
    }
}

data class RoleItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val prompt: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("prompt", prompt)
        put("created_at", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = RoleItem(
            id = o.optString("id"),
            name = o.optString("name"),
            prompt = o.optString("prompt"),
            createdAt = o.optLong("created_at", 0L)
        )
    }
}

data class ProjectItem(
    val id: String,
    val name: String,
    val description: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    companion object {
        fun fromJson(o: JSONObject) = ProjectItem(
            id = o.optString("id", "default"),
            name = o.optString("name", "默认工作区"),
            description = o.optString("description", ""),
            createdAt = o.optLong("created_at", 0L),
            updatedAt = o.optLong("updated_at", 0L)
        )
    }
}

data class ModelSelection(
    val providerId: String,
    val model: String
) {
    fun key(): String = "$providerId|||$model"
    fun toJson(): JSONObject = JSONObject().put("providerId", providerId).put("model", model)

    companion object {
        fun fromJson(o: JSONObject?): ModelSelection? {
            if (o == null) return null
            val pid = o.optString("providerId")
            val m = o.optString("model")
            return if (pid.isNotBlank() && m.isNotBlank()) ModelSelection(pid, m) else null
        }
    }
}

data class ConvSummary(
    val id: String,
    val projectId: String,
    val title: String,
    val updatedAt: Long
)

data class AttachmentItem(
    val kind: String, // image | file
    val name: String,
    val mediaType: String,
    val dataUrl: String? = null,
    val text: String? = null,
    val workspacePath: String? = null,
    val localAbsPath: String? = null,
    val viaCaption: Boolean = false,
    val captionText: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        put("name", name)
        put("mediaType", mediaType)
        if (dataUrl != null) put("dataUrl", dataUrl)
        if (text != null) put("text", text)
        if (workspacePath != null) put("workspacePath", workspacePath)
        if (localAbsPath != null) put("localAbsPath", localAbsPath)
        if (viaCaption) put("viaCaption", true)
        if (captionText != null) put("captionText", captionText)
    }

    companion object {
        fun fromJson(o: JSONObject) = AttachmentItem(
            kind = o.optString("kind", "file"),
            name = o.optString("name", "file"),
            mediaType = o.optString("mediaType", "application/octet-stream"),
            dataUrl = if (o.has("dataUrl") && !o.isNull("dataUrl")) o.optString("dataUrl") else null,
            text = if (o.has("text") && !o.isNull("text")) o.optString("text") else null,
            workspacePath = if (o.has("workspacePath") && !o.isNull("workspacePath")) o.optString("workspacePath") else null,
            localAbsPath = if (o.has("localAbsPath") && !o.isNull("localAbsPath")) o.optString("localAbsPath") else null,
            viaCaption = o.optBoolean("viaCaption", false),
            captionText = if (o.has("captionText") && !o.isNull("captionText")) o.optString("captionText") else null
        )
    }
}

data class ToolStepItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val argsJson: String,
    val summary: String,
    val status: String = "running", // running | done | error
    val durationSec: String = "0.0",
    val resultText: String = "",
    val errorText: String? = null,
    val screenshotAbsPath: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("argsJson", argsJson)
        put("summary", summary)
        put("status", status)
        put("durationSec", durationSec)
        put("resultText", resultText)
        if (errorText != null) put("errorText", errorText)
        if (screenshotAbsPath != null) put("screenshotAbsPath", screenshotAbsPath)
    }

    companion object {
        fun fromJson(o: JSONObject) = ToolStepItem(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name"),
            argsJson = o.optString("argsJson", "{}"),
            summary = o.optString("summary", ""),
            status = o.optString("status", "done"),
            durationSec = o.optString("durationSec", "0.0"),
            resultText = o.optString("resultText", ""),
            errorText = if (o.has("errorText") && !o.isNull("errorText")) o.optString("errorText") else null,
            screenshotAbsPath = if (o.has("screenshotAbsPath") && !o.isNull("screenshotAbsPath")) o.optString("screenshotAbsPath") else null
        )
    }
}

data class TodoEntry(
    val content: String,
    val status: String // pending | in_progress | completed
) {
    fun toJson(): JSONObject = JSONObject().put("content", content).put("status", status)
    companion object {
        fun fromJson(o: JSONObject) = TodoEntry(o.optString("content"), o.optString("status", "pending"))
    }
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // user | assistant
    val text: String = "",
    val reasoning: String = "",
    val reasoningTime: String = "",
    val model: String = "",
    val replyTime: String = "",
    val attachments: List<AttachmentItem> = emptyList(),
    val toolSteps: List<ToolStepItem> = emptyList(),
    val todos: List<TodoEntry> = emptyList(),
    val generatedImages: List<String> = emptyList(),
    val searchSummary: String = "",
    val searchMeta: String = "",
    val visionCaption: String = "",
    val visionMeta: String = "",
    val webSearchCtx: String = "",
    val isStreaming: Boolean = false,
    val statusHint: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("role", role)
        put("text", text)
        put("reasoning", reasoning)
        put("reasoningTime", reasoningTime)
        put("model", model)
        put("replyTime", replyTime)
        put("attachments", JSONArray().apply { attachments.forEach { put(it.toJson()) } })
        put("toolSteps", JSONArray().apply { toolSteps.forEach { put(it.toJson()) } })
        put("todos", JSONArray().apply { todos.forEach { put(it.toJson()) } })
        put("images", JSONArray(generatedImages))
        if (searchSummary.isNotEmpty()) put("searchSummaryText", searchSummary)
        if (searchMeta.isNotEmpty()) put("searchMeta", searchMeta)
        if (visionCaption.isNotEmpty()) put("visionCaption", visionCaption)
        if (visionMeta.isNotEmpty()) put("visionMeta", visionMeta)
    }

    companion object {
        fun fromJson(o: JSONObject): ChatMessage {
            val attArr = o.optJSONArray("attachments") ?: JSONArray()
            val atts = buildList { for (i in 0 until attArr.length()) attArr.optJSONObject(i)?.let { add(AttachmentItem.fromJson(it)) } }
            val stepArr = o.optJSONArray("toolSteps") ?: JSONArray()
            val steps = buildList { for (i in 0 until stepArr.length()) stepArr.optJSONObject(i)?.let { add(ToolStepItem.fromJson(it)) } }
            val todoArr = o.optJSONArray("todos") ?: JSONArray()
            val todos = buildList { for (i in 0 until todoArr.length()) todoArr.optJSONObject(i)?.let { add(TodoEntry.fromJson(it)) } }
            val imgArr = o.optJSONArray("images") ?: JSONArray()
            val imgs = buildList { for (i in 0 until imgArr.length()) { val s = imgArr.optString(i); if (s.isNotEmpty()) add(s) } }
            return ChatMessage(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                role = o.optString("role", "user"),
                text = o.optString("text", ""),
                reasoning = o.optString("reasoning", ""),
                reasoningTime = o.optString("reasoningTime", ""),
                model = o.optString("model", ""),
                replyTime = o.optString("replyTime", ""),
                attachments = atts,
                toolSteps = steps,
                todos = todos,
                generatedImages = imgs,
                searchSummary = o.optString("searchSummaryText", ""),
                searchMeta = o.optString("searchMeta", ""),
                visionCaption = o.optString("visionCaption", ""),
                visionMeta = o.optString("visionMeta", "")
            )
        }
    }
}

data class AgentConfig(
    val enabled: Boolean = true,
    val linux: Boolean = true,
    val files: Boolean = true,
    val browser: Boolean = true,
    val web: Boolean = true,
    val todo: Boolean = true,
    val confirmDanger: Boolean = true,
    val unlimitedSteps: Boolean = false,
    val maxSteps: Int = 20
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("linux", linux)
        put("files", files)
        put("browser", browser)
        put("web", web)
        put("todo", todo)
        put("confirmDanger", confirmDanger)
        put("unlimitedSteps", unlimitedSteps)
        put("maxSteps", maxSteps)
    }

    companion object {
        fun fromJson(o: JSONObject?): AgentConfig {
            if (o == null) return AgentConfig()
            return AgentConfig(
                enabled = o.optBoolean("enabled", true),
                linux = o.optBoolean("linux", true),
                files = o.optBoolean("files", true),
                browser = o.optBoolean("browser", true),
                web = o.optBoolean("web", true),
                todo = o.optBoolean("todo", true),
                confirmDanger = o.optBoolean("confirmDanger", true),
                unlimitedSteps = o.optBoolean("unlimitedSteps", false),
                maxSteps = o.optInt("maxSteps", 20).coerceIn(3, 100)
            )
        }
    }
}

data class WebSearchConfig(
    val engine: String = "bing",
    val customUrl: String = "",
    val maxResults: Int = 5,
    val deepFetch: Boolean = false,
    val deepFetchCount: Int = 2,
    val deepFetchMaxLen: Int = 3000,
    val keywordModel: ModelSelection? = null,
    val maxQueries: Int = 3
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("engine", engine)
        put("customUrl", customUrl)
        put("maxResults", maxResults)
        put("deepFetch", deepFetch)
        put("deepFetchCount", deepFetchCount)
        put("deepFetchMaxLen", deepFetchMaxLen)
        put("keywordModel", keywordModel?.toJson() ?: JSONObject.NULL)
        put("maxQueries", maxQueries)
    }

    companion object {
        fun fromJson(o: JSONObject?): WebSearchConfig {
            if (o == null) return WebSearchConfig()
            return WebSearchConfig(
                engine = o.optString("engine", "bing"),
                customUrl = o.optString("customUrl", ""),
                maxResults = o.optInt("maxResults", 5).coerceIn(1, 10),
                deepFetch = o.optBoolean("deepFetch", false),
                deepFetchCount = o.optInt("deepFetchCount", 2).coerceIn(1, 5),
                deepFetchMaxLen = o.optInt("deepFetchMaxLen", 3000).coerceIn(500, 8000),
                keywordModel = ModelSelection.fromJson(o.optJSONObject("keywordModel")),
                maxQueries = o.optInt("maxQueries", 3).coerceIn(1, 6)
            )
        }
    }
}

data class LinuxStatusUi(
    val alpineReady: Boolean = false,
    val mirror: String = "aliyun",
    val installing: Boolean = false,
    val installStep: String = "",
    val installLogs: String = "",
    val tools: Map<String, Boolean> = emptyMap(),
    val installedList: List<String> = emptyList()
)

data class FileEntryItem(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long
)

data class PendingDangerConfirm(
    val toolName: String,
    val commandPreview: String
)
