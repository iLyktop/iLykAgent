package com.ilyk.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AgentEngine(
    private val toolExecutor: ToolExecutor,
    private val searchEngine: WebSearchEngine
) {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var activeCall: Call? = null

    fun cancelActiveCall() {
        try { activeCall?.cancel() } catch (_: Exception) {}
        activeCall = null
    }

    private fun googleBase(baseUrl: String): String =
        baseUrl.trimEnd('/').replace(Regex("/v1beta$", RegexOption.IGNORE_CASE), "")

    suspend fun fetchProviderModels(provider: ProviderItem): List<String> = withContext(Dispatchers.IO) {
        val base = provider.baseUrl.trimEnd('/')
        val key = provider.apiKey.trim()
        val req = when (provider.format) {
            "google" -> Request.Builder()
                .url("${googleBase(base)}/v1beta/models?key=$key")
                .get().build()
            "anthropic" -> Request.Builder()
                .url("$base/models")
                .header("x-api-key", key)
                .header("anthropic-version", "2023-06-01")
                .get().build()
            else -> Request.Builder()
                .url("$base/models")
                .header("authorization", "Bearer $key")
                .get().build()
        }
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("HTTP ${res.code}: ${res.body?.string()?.take(200)}")
            val data = JSONObject(res.body?.string() ?: "{}")
            val out = mutableListOf<String>()
            if (provider.format == "google") {
                val arr = data.optJSONArray("models") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optString("name")?.removePrefix("models/") ?: ""
                    if (name.isNotBlank()) out.add(name)
                }
            } else {
                val arr = data.optJSONArray("data") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id") ?: ""
                    if (id.isNotBlank()) out.add(id)
                }
            }
            out.sorted()
        }
    }

    suspend fun callTextOnce(provider: ProviderItem, model: String, systemPrompt: String, userText: String): String =
        withContext(Dispatchers.IO) {
            val base = provider.baseUrl.trimEnd('/')
            val key = provider.apiKey.trim()
            val req = when (provider.format) {
                "anthropic" -> {
                    val body = JSONObject().apply {
                        put("model", model)
                        put("max_tokens", 1024)
                        if (systemPrompt.isNotBlank()) put("system", systemPrompt)
                        put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", userText)))
                    }
                    Request.Builder()
                        .url("$base/messages")
                        .header("x-api-key", key)
                        .header("anthropic-version", "2023-06-01")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }
                "google" -> {
                    val body = JSONObject().apply {
                        if (systemPrompt.isNotBlank()) {
                            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                        }
                        put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userText)))))
                    }
                    Request.Builder()
                        .url("${googleBase(base)}/v1beta/models/$model:generateContent?key=$key")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }
                else -> {
                    val msgs = JSONArray()
                    if (systemPrompt.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", systemPrompt))
                    msgs.put(JSONObject().put("role", "user").put("content", userText))
                    val body = JSONObject().apply {
                        put("model", model)
                        put("stream", false)
                        put("max_tokens", 1024)
                        put("thinking", JSONObject().put("type", "disabled"))
                        put("enable_thinking", false)
                        put("messages", msgs)
                    }
                    Request.Builder()
                        .url("$base/chat/completions")
                        .header("authorization", "Bearer $key")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }
            }

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw RuntimeException("HTTP ${res.code}")
                val data = JSONObject(res.body?.string() ?: "{}")
                val raw = when (provider.format) {
                    "anthropic" -> {
                        val blocks = data.optJSONArray("content") ?: JSONArray()
                        var ans = ""
                        for (i in 0 until blocks.length()) {
                            val b = blocks.optJSONObject(i)
                            if (b?.optString("type") == "text") { ans = b.optString("text"); break }
                        }
                        ans
                    }
                    "google" -> {
                        val parts = data.optJSONArray("candidates")?.optJSONObject(0)
                            ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                        var ans = ""
                        for (i in 0 until parts.length()) {
                            val pt = parts.optJSONObject(i)
                            if (pt != null && !pt.optBoolean("thought", false) && pt.has("text")) {
                                ans = pt.optString("text"); break
                            }
                        }
                        ans
                    }
                    else -> {
                        val msg = data.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                        msg?.optString("content").orEmpty()
                    }
                }
                stripThinkTags(raw)
            }
        }

    fun stripThinkTags(text: String): String {
        return text
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<thinking>[\\s\\S]*?</thinking>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<thinking>[\\s\\S]*$", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    suspend fun captionImage(provider: ProviderItem, model: String, att: AttachmentItem): String = withContext(Dispatchers.IO) {
        val base = provider.baseUrl.trimEnd('/')
        val key = provider.apiKey.trim()
        val dataUrl = att.dataUrl ?: return@withContext "(无图片数据)"
        val b64 = dataUrl.substringAfter(",", "")
        val prompt = "请详细客观地描述这张图片的内容，包含画面中的文字、物体、人物、布局与关键信息，直接输出描述内容。"

        val req = when (provider.format) {
            "anthropic" -> {
                val content = JSONArray()
                    .put(JSONObject().put("type", "image").put("source", JSONObject()
                        .put("type", "base64").put("media_type", att.mediaType).put("data", b64)))
                    .put(JSONObject().put("type", "text").put("text", prompt))
                val body = JSONObject().put("model", model).put("max_tokens", 1024)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
                Request.Builder().url("$base/messages")
                    .header("x-api-key", key).header("anthropic-version", "2023-06-01")
                    .post(body.toString().toRequestBody(jsonMedia)).build()
            }
            "google" -> {
                val parts = JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inlineData", JSONObject().put("mimeType", att.mediaType).put("data", b64)))
                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                Request.Builder().url("${googleBase(base)}/v1beta/models/$model:generateContent?key=$key")
                    .post(body.toString().toRequestBody(jsonMedia)).build()
            }
            else -> {
                val content = JSONArray()
                    .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", dataUrl)))
                    .put(JSONObject().put("type", "text").put("text", prompt))
                val body = JSONObject().put("model", model).put("stream", false)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
                Request.Builder().url("$base/chat/completions")
                    .header("authorization", "Bearer $key")
                    .post(body.toString().toRequestBody(jsonMedia)).build()
            }
        }
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("识图代理请求失败: HTTP ${res.code}")
            val data = JSONObject(res.body?.string() ?: "{}")
            when (provider.format) {
                "anthropic" -> data.optJSONArray("content")?.optJSONObject(0)?.optString("text") ?: ""
                "google" -> data.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text") ?: ""
                else -> data.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: ""
            }
        }
    }

    suspend fun generateImages(provider: ProviderItem, model: String, prompt: String): List<String> = withContext(Dispatchers.IO) {
        val base = provider.baseUrl.trimEnd('/')
        val body = JSONObject().apply {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            put("size", "1024x1024")
        }
        val req = Request.Builder()
            .url("$base/images/generations")
            .header("authorization", "Bearer ${provider.apiKey.trim()}")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        val call = client.newCall(req)
        activeCall = call
        call.execute().use { res ->
            val raw = res.body?.string() ?: "{}"
            if (!res.isSuccessful) throw RuntimeException("HTTP ${res.code}: ${raw.take(260)}")
            val arr = JSONObject(raw).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val d = arr.optJSONObject(i) ?: continue
                    val u = d.optString("url")
                    val b64 = d.optString("b64_json")
                    if (u.isNotBlank()) add(u)
                    else if (b64.isNotBlank()) add("data:image/png;base64,$b64")
                }
            }
        }
    }

    // Streaming <think>...</think> tag splitter matching _worker_(28).js logic
    private class ThinkSplitter(
        val onText: (String) -> Unit,
        val onReason: (String) -> Unit
    ) {
        private val openTags = listOf("<think>", "<thinking>")
        private val closeTags = listOf("</think>", "</thinking>")
        private var buf = ""
        var inThink = false
            private set

        private fun holdBackLen(s: String, tags: List<String>): Int {
            var hl = 0
            for (t in tags) {
                val maxL = minOf(t.length - 1, s.length)
                for (l in maxL downTo 1) {
                    if (s.endsWith(t.substring(0, l))) {
                        hl = maxOf(hl, l)
                        break
                    }
                }
            }
            return hl
        }

        fun feed(delta: String) {
            if (delta.isEmpty()) return
            buf += delta
            while (buf.isNotEmpty()) {
                if (!inThink) {
                    var idx = -1; var tag = ""
                    for (t in openTags) {
                        val i = buf.indexOf(t)
                        if (i != -1 && (idx == -1 || i < idx)) { idx = i; tag = t }
                    }
                    if (idx == -1) {
                        val hl = holdBackLen(buf, openTags)
                        val emit = buf.substring(0, buf.length - hl)
                        if (emit.isNotEmpty()) onText(emit)
                        buf = if (hl > 0) buf.substring(buf.length - hl) else ""
                    } else {
                        if (idx > 0) onText(buf.substring(0, idx))
                        buf = buf.substring(idx + tag.length)
                        inThink = true
                    }
                } else {
                    var idx = -1; var tag = ""
                    for (t in closeTags) {
                        val i = buf.indexOf(t)
                        if (i != -1 && (idx == -1 || i < idx)) { idx = i; tag = t }
                    }
                    if (idx == -1) {
                        val hl = holdBackLen(buf, closeTags)
                        val emit = buf.substring(0, buf.length - hl)
                        if (emit.isNotEmpty()) onReason(emit)
                        buf = if (hl > 0) buf.substring(buf.length - hl) else ""
                    } else {
                        if (idx > 0) onReason(buf.substring(0, idx))
                        buf = buf.substring(idx + tag.length)
                        inThink = false
                    }
                }
            }
        }

        fun flush() {
            if (buf.isNotEmpty()) {
                if (inThink) onReason(buf) else onText(buf)
                buf = ""
            }
        }
    }

    interface Callbacks {
        fun onUpdate(transform: (ChatMessage) -> ChatMessage)
        fun onNotifyStatus(text: String)
        suspend fun confirmDanger(toolName: String, args: JSONObject): Boolean
        fun onLinuxPackagesChanged()
    }

    suspend fun runAgentConversation(
        provider: ProviderItem,
        model: String,
        history: List<ChatMessage>,
        systemPrompt: String,
        thinkLevel: Int,
        agentCfg: AgentConfig,
        projectId: String,
        cb: Callbacks
    ) = withContext(Dispatchers.IO) {
        when (provider.format) {
            "anthropic" -> runAnthropicLoop(provider, model, history, systemPrompt, thinkLevel, agentCfg, projectId, cb)
            "google" -> runGoogleLoop(provider, model, history, systemPrompt, agentCfg, projectId, cb)
            else -> runOpenAILoop(provider, model, history, systemPrompt, thinkLevel, agentCfg, projectId, cb)
        }
    }

    private suspend fun readSseStream(req: Request, onEvent: (JSONObject) -> Unit) {
        val call = client.newCall(req)
        activeCall = call
        call.execute().use { res ->
            if (!res.isSuccessful) {
                val errBody = res.body?.string()?.take(500) ?: ""
                throw RuntimeException("HTTP ${res.code}: $errBody")
            }
            val stream = res.body?.byteStream() ?: return
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val rawLine = br.readLine() ?: break
                    val line = rawLine.trim()
                    if (line.isEmpty() || line.startsWith("event:") || line.startsWith(":")) continue
                    val payload = if (line.startsWith("data:")) line.substring(5).trim() else line
                    if (payload == "[DONE]") break
                    try {
                        onEvent(JSONObject(payload))
                    } catch (_: Exception) {}
                }
            }
        }
    }

    private suspend fun executeToolStep(
        toolName: String,
        args: JSONObject,
        agentCfg: AgentConfig,
        projectId: String,
        cb: Callbacks
    ): JSONObject {
        val stepId = java.util.UUID.randomUUID().toString()
        val summary = ToolRegistry.summarizeArgs(toolName, args)
        val startMs = System.currentTimeMillis()
        cb.onNotifyStatus("Agent 正在调用 $toolName...")
        cb.onUpdate { msg ->
            msg.copy(
                statusHint = "正在调用 $toolName...",
                toolSteps = msg.toolSteps + ToolStepItem(
                    id = stepId,
                    name = toolName,
                    argsJson = args.toString(2),
                    summary = summary,
                    status = "running"
                )
            )
        }

        if (ToolRegistry.isDangerous(toolName, args, agentCfg)) {
            val allowed = cb.confirmDanger(toolName, args)
            if (!allowed) {
                val dur = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - startMs) / 1000.0)
                cb.onUpdate { msg ->
                    msg.copy(
                        toolSteps = msg.toolSteps.map {
                            if (it.id == stepId) it.copy(status = "error", durationSec = dur, errorText = "用户拒绝执行高危命令") else it
                        }
                    )
                }
                return JSONObject().put("ok", false).put("error", "User denied execution of dangerous command.")
            }
        }

        val resp = withContext(Dispatchers.IO) { toolExecutor.execute(toolName, args, projectId) }
        val dur = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - startMs) / 1000.0)
        val ok = resp.optBoolean("ok", false)
        val resultObj = resp.optJSONObject("result")
        val shotPath = if (ok && toolName == "browser_screenshot") resultObj?.optString("absPath")?.ifBlank { null } else null

        var newTodos: List<TodoEntry>? = null
        if (ok && toolName == "todo_write") {
            val arr = resultObj?.optJSONArray("todos")
            if (arr != null) {
                newTodos = buildList {
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(TodoEntry.fromJson(it)) }
                }
            }
        }
        if (toolName == "install_package") cb.onLinuxPackagesChanged()

        cb.onUpdate { msg ->
            msg.copy(
                todos = newTodos ?: msg.todos,
                toolSteps = msg.toolSteps.map {
                    if (it.id == stepId) {
                        it.copy(
                            status = if (ok) "done" else "error",
                            durationSec = dur,
                            resultText = if (ok) (resultObj?.toString(2) ?: resp.toString(2)).take(5000) else "",
                            errorText = if (!ok) resp.optString("error", "工具执行失败") else null,
                            screenshotAbsPath = shotPath
                        )
                    } else it
                }
            )
        }
        return resp
    }

    private fun trimToolResponse(resp: JSONObject): String {
        val s = resp.toString()
        return if (s.length <= 18000) s else s.take(18000) + "...(truncated)"
    }

    // ---------------- OpenAI Compatible Loop ----------------
    private suspend fun runOpenAILoop(
        provider: ProviderItem,
        model: String,
        history: List<ChatMessage>,
        systemPrompt: String,
        thinkLevel: Int,
        agentCfg: AgentConfig,
        projectId: String,
        cb: Callbacks
    ) {
        val msgs = JSONArray()
        if (systemPrompt.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", systemPrompt))
        for (m in history) {
            if (m.isStreaming) continue
            if (m.role == "user") {
                val parts = JSONArray()
                val extra = StringBuilder()
                for (a in m.attachments) {
                    val wp = a.workspacePath?.let { " (已保存到 Linux 路径: $it)" } ?: ""
                    when {
                        a.kind == "image" && a.viaCaption ->
                            extra.append("\n\n[图片描述 ${a.name}$wp]\n${a.captionText.orEmpty()}")
                        a.kind == "image" && a.dataUrl != null -> {
                            parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", a.dataUrl)))
                            if (wp.isNotEmpty()) extra.append("\n[图片: ${a.name}$wp]")
                        }
                        a.text != null -> extra.append("\n\n[文件: ${a.name}$wp]\n${a.text}")
                        else -> extra.append("\n\n[上传文件: ${a.name}$wp — 可用 Linux/Python 直接读取处理]")
                    }
                }
                val fullText = buildString {
                    append(m.text)
                    append(extra)
                    if (m.webSearchCtx.isNotBlank()) append("\n\n[联网搜索参考资料]\n${m.webSearchCtx}")
                }
                if (parts.length() > 0) {
                    if (fullText.isNotEmpty()) {
                        val combined = JSONArray().put(JSONObject().put("type", "text").put("text", fullText))
                        for (i in 0 until parts.length()) combined.put(parts.get(i))
                        msgs.put(JSONObject().put("role", "user").put("content", combined))
                    } else {
                        msgs.put(JSONObject().put("role", "user").put("content", parts))
                    }
                } else {
                    msgs.put(JSONObject().put("role", "user").put("content", fullText))
                }
            } else {
                msgs.put(JSONObject().put("role", "assistant").put("content", m.text))
            }
        }

        val toolsArr = ToolRegistry.toOpenAIArray(agentCfg)
        val maxSteps = when {
            toolsArr.length() == 0 -> 1
            agentCfg.unlimitedSteps -> Int.MAX_VALUE
            else -> agentCfg.maxSteps
        }
        val base = provider.baseUrl.trimEnd('/')
        var thinkStartMs = 0L

        var step = 0
        while (step < maxSteps) {
            currentCoroutineContext().ensureActive()
            val body = JSONObject().apply {
                put("model", model)
                put("messages", msgs)
                put("stream", true)
                if (toolsArr.length() > 0) {
                    put("tools", toolsArr)
                    put("tool_choice", "auto")
                }
                when (thinkLevel) {
                    0 -> { put("enable_thinking", false); put("thinking", JSONObject().put("type", "disabled")) }
                    2 -> put("reasoning_effort", "low")
                    3 -> put("reasoning_effort", "medium")
                    4, 5 -> put("reasoning_effort", "high")
                }
            }
            val req = Request.Builder()
                .url("$base/chat/completions")
                .header("authorization", "Bearer ${provider.apiKey.trim()}")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()

            val turnText = StringBuilder()
            val tcMap = sortedMapOf<Int, MutableMap<String, String>>()
            val splitter = ThinkSplitter(
                onText = { t ->
                    cb.onUpdate { m ->
                        val rTime = if (thinkStartMs > 0 && m.reasoningTime.isEmpty()) {
                            String.format(Locale.US, "%.1f", (System.currentTimeMillis() - thinkStartMs) / 1000.0)
                        } else m.reasoningTime
                        m.copy(text = m.text + t, reasoningTime = rTime, statusHint = "")
                    }
                },
                onReason = { r ->
                    if (thinkStartMs == 0L) thinkStartMs = System.currentTimeMillis()
                    cb.onUpdate { m -> m.copy(reasoning = m.reasoning + r, statusHint = "深度思考中...") }
                }
            )

            readSseStream(req) { obj ->
                val d = obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: return@readSseStream
                val rDelta = d.optString("reasoning_content").ifEmpty { d.optString("reasoning") }
                if (rDelta.isNotEmpty()) {
                    if (thinkStartMs == 0L) thinkStartMs = System.currentTimeMillis()
                    cb.onUpdate { m -> m.copy(reasoning = m.reasoning + rDelta, statusHint = "深度思考中...") }
                }
                if (d.has("content") && !d.isNull("content")) {
                    val cDelta = d.optString("content")
                    if (cDelta.isNotEmpty()) {
                        turnText.append(cDelta)
                        splitter.feed(cDelta)
                    }
                }
                val tcs = d.optJSONArray("tool_calls")
                if (tcs != null) {
                    for (i in 0 until tcs.length()) {
                        val tc = tcs.optJSONObject(i) ?: continue
                        val idx = tc.optInt("index", 0)
                        val entry = tcMap.getOrPut(idx) {
                            mutableMapOf("id" to "call_${step}_$idx", "name" to "", "args" to "")
                        }
                        tc.optString("id").takeIf { it.isNotEmpty() }?.let { entry["id"] = it }
                        val fn = tc.optJSONObject("function")
                        if (fn != null) {
                            fn.optString("name").takeIf { it.isNotEmpty() }?.let { entry["name"] = entry["name"] + it }
                            fn.optString("arguments").takeIf { it.isNotEmpty() }?.let { entry["args"] = entry["args"] + it }
                        }
                    }
                }
            }
            splitter.flush()

            val validCalls = tcMap.values.filter { !it["name"].isNullOrBlank() }
            if (validCalls.isEmpty()) break

            val tcJsonArr = JSONArray()
            validCalls.forEach { tc ->
                tcJsonArr.put(JSONObject().apply {
                    put("id", tc["id"])
                    put("type", "function")
                    put("function", JSONObject().put("name", tc["name"]).put("arguments", tc["args"]))
                })
            }
            msgs.put(JSONObject().apply {
                put("role", "assistant")
                put("content", if (turnText.isNotEmpty()) turnText.toString() else JSONObject.NULL)
                put("tool_calls", tcJsonArr)
            })
            cb.onUpdate { m -> if (m.text.isNotEmpty() && !m.text.endsWith("\n\n")) m.copy(text = m.text + "\n\n") else m }

            for (tc in validCalls) {
                val name = tc["name"]!!
                val argsObj = try { JSONObject(tc["args"].orEmpty().ifBlank { "{}" }) } catch (_: Exception) { JSONObject().put("raw", tc["args"]) }
                val resp = executeToolStep(name, argsObj, agentCfg, projectId, cb)
                msgs.put(JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", tc["id"])
                    put("content", trimToolResponse(resp))
                })
            }
            step++
        }
    }

    // ---------------- Anthropic Compatible Loop ----------------
    private suspend fun runAnthropicLoop(
        provider: ProviderItem,
        model: String,
        history: List<ChatMessage>,
        systemPrompt: String,
        thinkLevel: Int,
        agentCfg: AgentConfig,
        projectId: String,
        cb: Callbacks
    ) {
        val msgs = JSONArray()
        for (m in history) {
            if (m.isStreaming) continue
            val parts = JSONArray()
            for (a in m.attachments) {
                val wp = a.workspacePath?.let { " (已保存到 Linux 路径: $it)" } ?: ""
                when {
                    a.kind == "image" && a.viaCaption ->
                        parts.put(JSONObject().put("type", "text").put("text", "[图片描述 ${a.name}$wp]\n${a.captionText.orEmpty()}"))
                    a.kind == "image" && a.dataUrl != null -> {
                        parts.put(JSONObject().put("type", "image").put("source", JSONObject()
                            .put("type", "base64").put("media_type", a.mediaType).put("data", a.dataUrl.substringAfter(","))))
                        if (wp.isNotEmpty()) parts.put(JSONObject().put("type", "text").put("text", "[图片: ${a.name}$wp]"))
                    }
                    a.text != null -> parts.put(JSONObject().put("type", "text").put("text", "[文件: ${a.name}$wp]\n${a.text}"))
                    a.dataUrl != null && a.mediaType == "application/pdf" ->
                        parts.put(JSONObject().put("type", "document").put("source", JSONObject()
                            .put("type", "base64").put("media_type", "application/pdf").put("data", a.dataUrl.substringAfter(","))))
                    else -> parts.put(JSONObject().put("type", "text").put("text", "[上传文件: ${a.name}$wp — 可用 Linux/Python 直接读取处理]"))
                }
            }
            if (m.text.isNotEmpty()) parts.put(JSONObject().put("type", "text").put("text", m.text))
            if (m.webSearchCtx.isNotBlank()) parts.put(JSONObject().put("type", "text").put("text", "[联网搜索参考资料]\n${m.webSearchCtx}"))
            if (parts.length() == 0) parts.put(JSONObject().put("type", "text").put("text", " "))
            msgs.put(JSONObject().put("role", m.role).put("content", parts))
        }

        val toolsArr = ToolRegistry.toAnthropicArray(agentCfg)
        val maxSteps = when {
            toolsArr.length() == 0 -> 1
            agentCfg.unlimitedSteps -> Int.MAX_VALUE
            else -> agentCfg.maxSteps
        }
        val base = provider.baseUrl.trimEnd('/')
        var thinkStartMs = 0L

        var step = 0
        while (step < maxSteps) {
            currentCoroutineContext().ensureActive()
            val body = JSONObject().apply {
                put("model", model)
                var maxTok = 8192
                if (thinkLevel >= 2) {
                    val bt = when (thinkLevel) { 2 -> 2048; 3 -> 6000; 4 -> 12000; else -> 24000 }
                    maxTok = maxOf(maxTok, bt + 4096)
                    put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", bt))
                }
                put("max_tokens", maxTok)
                if (systemPrompt.isNotBlank()) put("system", systemPrompt)
                if (toolsArr.length() > 0) put("tools", toolsArr)
                put("messages", msgs)
                put("stream", true)
            }
            val req = Request.Builder()
                .url("$base/messages")
                .header("x-api-key", provider.apiKey.trim())
                .header("anthropic-version", "2023-06-01")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()

            data class Block(
                val type: String,
                var id: String = "",
                var name: String = "",
                val text: StringBuilder = StringBuilder(),
                val thinking: StringBuilder = StringBuilder(),
                val signature: StringBuilder = StringBuilder(),
                val inputJson: StringBuilder = StringBuilder()
            )
            val blocks = sortedMapOf<Int, Block>()
            val splitter = ThinkSplitter(
                onText = { t ->
                    cb.onUpdate { m ->
                        val rTime = if (thinkStartMs > 0 && m.reasoningTime.isEmpty()) {
                            String.format(Locale.US, "%.1f", (System.currentTimeMillis() - thinkStartMs) / 1000.0)
                        } else m.reasoningTime
                        m.copy(text = m.text + t, reasoningTime = rTime, statusHint = "")
                    }
                },
                onReason = { r ->
                    if (thinkStartMs == 0L) thinkStartMs = System.currentTimeMillis()
                    cb.onUpdate { m -> m.copy(reasoning = m.reasoning + r, statusHint = "深度思考中...") }
                }
            )

            readSseStream(req) { obj ->
                when (obj.optString("type")) {
                    "content_block_start" -> {
                        val idx = obj.optInt("index", 0)
                        val cbObj = obj.optJSONObject("content_block") ?: return@readSseStream
                        val t = cbObj.optString("type")
                        blocks[idx] = Block(
                            type = t,
                            id = cbObj.optString("id", "tu_${step}_$idx"),
                            name = cbObj.optString("name", "")
                        ).apply {
                            if (t == "text") text.append(cbObj.optString("text", ""))
                            if (t == "thinking") {
                                thinking.append(cbObj.optString("thinking", ""))
                                signature.append(cbObj.optString("signature", ""))
                            }
                        }
                    }
                    "content_block_delta" -> {
                        val idx = obj.optInt("index", 0)
                        val b = blocks[idx] ?: return@readSseStream
                        val delta = obj.optJSONObject("delta") ?: return@readSseStream
                        when (delta.optString("type")) {
                            "thinking_delta" -> {
                                val th = delta.optString("thinking")
                                if (th.isNotEmpty()) {
                                    if (thinkStartMs == 0L) thinkStartMs = System.currentTimeMillis()
                                    b.thinking.append(th)
                                    cb.onUpdate { m -> m.copy(reasoning = m.reasoning + th, statusHint = "深度思考中...") }
                                }
                            }
                            "signature_delta" -> b.signature.append(delta.optString("signature"))
                            "text_delta" -> {
                                val tx = delta.optString("text")
                                if (tx.isNotEmpty()) {
                                    b.text.append(tx)
                                    splitter.feed(tx)
                                }
                            }
                            "input_json_delta" -> b.inputJson.append(delta.optString("partial_json"))
                        }
                    }
                }
            }
            splitter.flush()

            val ordered = blocks.values.toList()
            val toolUses = ordered.filter { it.type == "tool_use" && it.name.isNotBlank() }
            if (toolUses.isEmpty()) break

            val assistantContent = JSONArray()
            val parsedMap = mutableMapOf<String, JSONObject>()
            ordered.forEach { b ->
                when (b.type) {
                    "thinking" -> assistantContent.put(JSONObject().put("type", "thinking")
                        .put("thinking", b.thinking.toString()).put("signature", b.signature.toString()))
                    "text" -> if (b.text.isNotEmpty()) assistantContent.put(JSONObject().put("type", "text").put("text", b.text.toString()))
                    "tool_use" -> {
                        val parsed = try { JSONObject(b.inputJson.toString().ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                        parsedMap[b.id] = parsed
                        assistantContent.put(JSONObject().put("type", "tool_use")
                            .put("id", b.id).put("name", b.name).put("input", parsed))
                    }
                }
            }
            msgs.put(JSONObject().put("role", "assistant").put("content", assistantContent))
            cb.onUpdate { m -> if (m.text.isNotEmpty() && !m.text.endsWith("\n\n")) m.copy(text = m.text + "\n\n") else m }

            val resultsArr = JSONArray()
            for (tu in toolUses) {
                val resp = executeToolStep(tu.name, parsedMap[tu.id] ?: JSONObject(), agentCfg, projectId, cb)
                resultsArr.put(JSONObject().apply {
                    put("type", "tool_result")
                    put("tool_use_id", tu.id)
                    put("content", trimToolResponse(resp))
                })
            }
            msgs.put(JSONObject().put("role", "user").put("content", resultsArr))
            step++
        }
    }

    // ---------------- Google Gemini Loop ----------------
    private suspend fun runGoogleLoop(
        provider: ProviderItem,
        model: String,
        history: List<ChatMessage>,
        systemPrompt: String,
        agentCfg: AgentConfig,
        projectId: String,
        cb: Callbacks
    ) {
        val contents = JSONArray()
        for (m in history) {
            if (m.isStreaming) continue
            if (m.role == "user") {
                val parts = JSONArray()
                val sb = StringBuilder(m.text)
                for (a in m.attachments) {
                    val wp = a.workspacePath?.let { " (已保存到 $it)" } ?: ""
                    when {
                        a.kind == "image" && a.viaCaption -> sb.append("\n\n[图片描述: ${a.captionText}]")
                        a.kind == "image" && a.dataUrl != null -> {
                            parts.put(JSONObject().put("inlineData", JSONObject()
                                .put("mimeType", a.mediaType).put("data", a.dataUrl.substringAfter(","))))
                            if (wp.isNotEmpty()) sb.append("\n[图片: ${a.name}$wp]")
                        }
                        a.text != null -> sb.append("\n\n[文件: ${a.name}$wp]\n${a.text}")
                        else -> sb.append("\n\n[文件: ${a.name}$wp]")
                    }
                }
                if (m.webSearchCtx.isNotBlank()) sb.append("\n\n[联网搜索参考资料]\n${m.webSearchCtx}")
                if (sb.isNotEmpty()) {
                    val merged = JSONArray().put(JSONObject().put("text", sb.toString()))
                    for (i in 0 until parts.length()) merged.put(parts.get(i))
                    contents.put(JSONObject().put("role", "user").put("parts", merged))
                } else if (parts.length() > 0) {
                    contents.put(JSONObject().put("role", "user").put("parts", parts))
                }
            } else if (m.text.isNotEmpty()) {
                contents.put(JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", m.text))))
            }
        }

        val toolsArr = if (ToolRegistry.enabledTools(agentCfg).isNotEmpty()) ToolRegistry.toGoogleArray(agentCfg) else null
        val maxSteps = when {
            toolsArr == null -> 1
            agentCfg.unlimitedSteps -> Int.MAX_VALUE
            else -> agentCfg.maxSteps
        }
        val base = googleBase(provider.baseUrl)

        var step = 0
        while (step < maxSteps) {
            currentCoroutineContext().ensureActive()
            val body = JSONObject().apply {
                put("contents", contents)
                if (systemPrompt.isNotBlank()) {
                    put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                }
                if (toolsArr != null) put("tools", toolsArr)
            }
            val req = Request.Builder()
                .url("$base/v1beta/models/$model:streamGenerateContent?alt=sse&key=${provider.apiKey.trim()}")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()

            val fnCalls = mutableListOf<JSONObject>()
            val turnText = StringBuilder()
            readSseStream(req) { obj ->
                val parts = obj.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: return@readSseStream
                for (i in 0 until parts.length()) {
                    val pt = parts.optJSONObject(i) ?: continue
                    val fc = pt.optJSONObject("functionCall")
                    if (fc != null) { fnCalls.add(fc); continue }
                    val tx = pt.optString("text")
                    if (tx.isEmpty()) continue
                    if (pt.optBoolean("thought", false)) {
                        cb.onUpdate { m -> m.copy(reasoning = m.reasoning + tx, statusHint = "深度思考中...") }
                    } else {
                        turnText.append(tx)
                        cb.onUpdate { m -> m.copy(text = m.text + tx, statusHint = "") }
                    }
                }
            }

            if (fnCalls.isEmpty()) break
            val modelParts = JSONArray()
            if (turnText.isNotEmpty()) modelParts.put(JSONObject().put("text", turnText.toString()))
            fnCalls.forEach { modelParts.put(JSONObject().put("functionCall", it)) }
            contents.put(JSONObject().put("role", "model").put("parts", modelParts))

            val respParts = JSONArray()
            for (fc in fnCalls) {
                val name = fc.optString("name")
                val args = fc.optJSONObject("args") ?: JSONObject()
                val resp = executeToolStep(name, args, agentCfg, projectId, cb)
                respParts.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", resp)))
            }
            contents.put(JSONObject().put("role", "user").put("parts", respParts))
            step++
        }
    }

    fun nowBeijingTime(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        return sdf.format(Date())
    }
}
