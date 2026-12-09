package com.ilyk.agent

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AgentViewModel : ViewModel() {

    private var service: AgentForegroundService? = null
    private var appContext: Context? = null
    private var engine: AgentEngine? = null

    // Core Lists
    var providers by mutableStateOf<List<ProviderItem>>(emptyList())
    var roles by mutableStateOf<List<RoleItem>>(emptyList())
    var projects by mutableStateOf<List<ProjectItem>>(emptyList())
    var conversations by mutableStateOf<List<ConvSummary>>(emptyList())
    var convTotal by mutableIntStateOf(0)
    var convSearchQuery by mutableStateOf("")

    // Active Chat State
    var projectId by mutableStateOf("default")
    var convId by mutableStateOf<String?>(null)
    var convTitle by mutableStateOf("新聊天")
    var titleManual by mutableStateOf(false)
    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
    var modelSel by mutableStateOf<ModelSelection?>(null)
    var roleId by mutableStateOf<String?>(null)
    var thinkLevel by mutableIntStateOf(1) // 0=关闭,1=自动,2=低,3=中等,4=高,5=超高
    var webSearchOn by mutableStateOf(false)
    var imgGenOn by mutableStateOf(false)
    var inputText by mutableStateOf("")
    var pendingAttachments by mutableStateOf<List<AttachmentItem>>(emptyList())
    var editMsgIndex by mutableStateOf<Int?>(null)
    var isStreaming by mutableStateOf(false)

    // Settings
    var themeMode by mutableStateOf("auto") // light | dark | auto
    var agentCfg by mutableStateOf(AgentConfig())
    var webSearchCfg by mutableStateOf(WebSearchConfig())
    var visionModels by mutableStateOf<Set<String>>(emptySet())
    var visionProxy by mutableStateOf<ModelSelection?>(null)
    var visionConfigured by mutableStateOf(false)
    var titleModel by mutableStateOf<ModelSelection?>(null)
    var autoTitle by mutableStateOf(true)

    // Linux & Workspace UI State
    var linuxStatus by mutableStateOf(LinuxStatusUi())
    var terminalLog by mutableStateOf("ilykAgent Alpine Linux 终端 (/workspace)\n输入命令按回车执行，例如: ls -la, python3 --version, node -v\n")
    var terminalRunning by mutableStateOf(false)
    var browsePath by mutableStateOf("")
    var fileEntries by mutableStateOf<List<FileEntryItem>>(emptyList())
    var editingFilePath by mutableStateOf<String?>(null)
    var editingFileContent by mutableStateOf("")

    // Danger Confirm State
    var pendingDanger by mutableStateOf<PendingDangerConfirm?>(null)
    private var dangerDeferred: CompletableDeferred<Boolean>? = null

    // Lightbox & HTML Preview
    var lightboxSource by mutableStateOf<String?>(null) // absPath or dataUrl or httpUrl
    var htmlPreviewCode by mutableStateOf<String?>(null)

    private var activeJob: Job? = null
    private var linuxPollJob: Job? = null

    fun attachService(ctx: Context, svc: AgentForegroundService) {
        appContext = ctx.applicationContext
        ImageLoader.init(ctx.applicationContext.filesDir)
        if (service === svc) return
        service = svc
        engine = AgentEngine(svc.toolExecutor, svc.searchEngine)
        loadAllInitial()
    }

    private fun loadAllInitial() {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val allSet = svc.db.getAllSettings()
            val savedTheme = allSet.optString("themeMode", "auto").ifBlank { "auto" }
            val savedProj = allSet.optString("lastProjectId", "default").ifBlank { "default" }
            val savedAgent = AgentConfig.fromJson(allSet.optJSONObject("agentCfg"))
            val savedWs = WebSearchConfig.fromJson(allSet.optJSONObject("websearch"))
            val savedVis = allSet.optJSONObject("vision")
            val visSet = mutableSetOf<String>()
            savedVis?.optJSONArray("visionModels")?.let { arr ->
                for (i in 0 until arr.length()) visSet.add(arr.optString(i))
            }
            val savedVisProxy = ModelSelection.fromJson(savedVis?.optJSONObject("visionProxy"))
            val savedTitle = allSet.optJSONObject("title")
            val savedTitleModel = ModelSelection.fromJson(savedTitle?.optJSONObject("titleModel"))
            val savedAutoTitle = savedTitle?.optBoolean("autoTitle", true) ?: true
            val savedModelSel = ModelSelection.fromJson(allSet.optJSONObject("modelSel"))

            withContext(Dispatchers.Main) {
                themeMode = savedTheme
                projectId = savedProj
                agentCfg = savedAgent
                webSearchCfg = savedWs
                visionModels = visSet
                visionProxy = savedVisProxy
                visionConfigured = savedVis != null
                titleModel = savedTitleModel
                autoTitle = savedAutoTitle
                modelSel = savedModelSel
            }

            refreshProviders()
            refreshRoles()
            refreshProjects()
            refreshConversations()
            refreshLinuxStatus()

            delay(2500)
            refreshLinuxStatus()
        }
    }

    fun currentProvider(): ProviderItem? {
        val sel = modelSel ?: return null
        return providers.find { it.id == sel.providerId }
    }

    fun currentProject(): ProjectItem =
        projects.find { it.id == projectId } ?: ProjectItem("default", "默认工作区")

    fun currentRole(): RoleItem? =
        roleId?.let { id -> roles.find { it.id == id } }

    fun setTheme(mode: String) {
        themeMode = mode
        viewModelScope.launch(Dispatchers.IO) { service?.db?.setSetting("themeMode", mode) }
    }

    // ---------------- Providers ----------------
    fun refreshProviders() {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val arr = svc.db.listProviders()
            val list = buildList { for (i in 0 until arr.length()) add(ProviderItem.fromJson(arr.getJSONObject(i))) }
            withContext(Dispatchers.Main) {
                providers = list
                val valid = modelSel != null && list.any { it.id == modelSel!!.providerId && modelSel!!.model in it.models }
                if (!valid) {
                    val first = list.firstOrNull { it.format != "image" && it.models.isNotEmpty() }
                    modelSel = first?.let { ModelSelection(it.id, it.models.first()) }
                }
            }
        }
    }

    fun saveProvider(item: ProviderItem) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.saveProvider(item.toJson())
            refreshProviders()
        }
    }

    fun deleteProvider(id: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.deleteProvider(id)
            refreshProviders()
        }
    }

    suspend fun fetchModelsForProvider(item: ProviderItem): Result<List<String>> {
        val eng = engine ?: return Result.failure(IllegalStateException("引擎未就绪"))
        return try {
            Result.success(eng.fetchProviderModels(item))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun selectModel(providerId: String, model: String) {
        val sel = ModelSelection(providerId, model)
        modelSel = sel
        viewModelScope.launch(Dispatchers.IO) { service?.db?.setSetting("modelSel", sel.toJson()) }
    }

    // ---------------- Roles ----------------
    fun refreshRoles() {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val arr = svc.db.listRoles()
            val list = buildList { for (i in 0 until arr.length()) add(RoleItem.fromJson(arr.getJSONObject(i))) }
            withContext(Dispatchers.Main) { roles = list }
        }
    }

    fun saveRole(item: RoleItem) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.saveRole(item.toJson())
            refreshRoles()
        }
    }

    fun deleteRole(id: String) {
        val svc = service ?: return
        if (roleId == id) roleId = null
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.deleteRole(id)
            refreshRoles()
        }
    }

    // ---------------- Projects & Files ----------------
    fun refreshProjects() {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val arr = svc.db.listProjects()
            val list = buildList { for (i in 0 until arr.length()) add(ProjectItem.fromJson(arr.getJSONObject(i))) }
            withContext(Dispatchers.Main) {
                projects = list
                if (list.none { it.id == projectId }) projectId = "default"
            }
            refreshFiles()
        }
    }

    fun selectProject(id: String) {
        projectId = id
        browsePath = ""
        viewModelScope.launch(Dispatchers.IO) {
            service?.db?.setSetting("lastProjectId", id)
            service?.projectManager?.ensureProjectDir(id)
            refreshFiles("")
        }
    }

    fun createProject(name: String, desc: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val saved = svc.db.saveProject(JSONObject().put("name", name).put("description", desc))
            val newId = saved.getString("id")
            svc.projectManager.ensureProjectDir(newId)
            refreshProjects()
            withContext(Dispatchers.Main) { selectProject(newId) }
        }
    }

    fun deleteProject(id: String) {
        val svc = service ?: return
        if (id == "default") return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.deleteProject(id)
            svc.projectManager.deleteProjectDir(id)
            if (projectId == id) {
                withContext(Dispatchers.Main) { projectId = "default"; browsePath = "" }
            }
            refreshProjects()
        }
    }

    fun refreshFiles(path: String = browsePath) {
        val svc = service ?: return
        browsePath = path
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = svc.projectManager.listDir(projectId, path, false)
                val arr = res.optJSONArray("entries") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(FileEntryItem(o.optString("name"), o.optString("path"), o.optBoolean("isDir"), o.optLong("size"), o.optLong("mtime")))
                    }
                }
                withContext(Dispatchers.Main) { fileEntries = list }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { fileEntries = emptyList() }
            }
        }
    }

    fun openProjectFile(relPath: String) {
        val svc = service ?: return
        val lower = relPath.lowercase()
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".gif")) {
            val f = svc.projectManager.resolveSafe(projectId, relPath)
            lightboxSource = f.absolutePath
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val r = svc.projectManager.readFile(projectId, relPath)
                if (r.optBoolean("isBinary", false)) {
                    withContext(Dispatchers.Main) { toast("二进制文件，请点击导出到手机查看") }
                } else {
                    withContext(Dispatchers.Main) {
                        editingFilePath = relPath
                        editingFileContent = r.optString("content", "")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("读取失败: ${e.message}") }
            }
        }
    }

    fun saveEditingFile() {
        val svc = service ?: return
        val path = editingFilePath ?: return
        val content = editingFileContent
        viewModelScope.launch(Dispatchers.IO) {
            svc.projectManager.writeFile(projectId, path, content)
            refreshFiles()
            withContext(Dispatchers.Main) { toast("文件已保存") }
        }
    }

    fun createNewFile(name: String) {
        val svc = service ?: return
        val rel = if (browsePath.isBlank()) name.trim() else "$browsePath/${name.trim()}"
        viewModelScope.launch(Dispatchers.IO) {
            svc.projectManager.writeFile(projectId, rel, "")
            refreshFiles()
            withContext(Dispatchers.Main) { openProjectFile(rel) }
        }
    }

    fun createNewFolder(name: String) {
        val svc = service ?: return
        val rel = if (browsePath.isBlank()) name.trim() else "$browsePath/${name.trim()}"
        viewModelScope.launch(Dispatchers.IO) {
            svc.projectManager.mkdir(projectId, rel)
            refreshFiles()
        }
    }

    fun deleteProjectFile(relPath: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.projectManager.deleteFile(projectId, relPath)
            refreshFiles()
            withContext(Dispatchers.Main) { toast("已删除") }
        }
    }

    fun exportProjectFile(relPath: String, name: String) {
        val svc = service ?: return
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val f = svc.projectManager.resolveSafe(projectId, relPath)
                val bytes = f.readBytes()
                withContext(Dispatchers.Main) {
                    FileUtils.saveBytesToDownloads(ctx, name, bytes, FileUtils.guessMimeFromName(name))
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("导出失败: ${e.message}") }
            }
        }
    }

    fun importFilesIntoProject(uris: List<Uri>) {
        val svc = service ?: return
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            var okCount = 0
            for (u in uris) {
                val (name, _, bytes) = FileUtils.readUriFile(ctx, u) ?: continue
                val rel = if (browsePath.isBlank()) name else "$browsePath/$name"
                val target = svc.projectManager.resolveSafe(projectId, rel)
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
                okCount++
            }
            refreshFiles()
            withContext(Dispatchers.Main) { if (okCount > 0) toast("已导入 $okCount 个文件") }
        }
    }

    // ---------------- Linux VM ----------------
    fun refreshLinuxStatus() {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val st = svc.linuxRuntime.getInstallStatus()
            val s = st.optJSONObject("status") ?: svc.linuxRuntime.getStatus()
            val toolsObj = s.optJSONObject("tools") ?: JSONObject()
            val toolsMap = linkedMapOf<String, Boolean>()
            val keys = toolsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                toolsMap[k] = toolsObj.optBoolean(k, false)
            }
            val arr = s.optJSONArray("installedList") ?: JSONArray()
            val instList = buildList { for (i in 0 until arr.length()) add(arr.optString(i)) }
            val ui = LinuxStatusUi(
                alpineReady = s.optBoolean("alpineReady", false),
                mirror = s.optString("mirror", "aliyun"),
                installing = st.optBoolean("installing", false),
                installStep = st.optString("step", ""),
                installLogs = st.optString("logs", ""),
                tools = toolsMap,
                installedList = instList
            )
            withContext(Dispatchers.Main) { linuxStatus = ui }
        }
    }

    fun setLinuxMirror(mirror: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.linuxRuntime.applyMirror(mirror)
            refreshLinuxStatus()
            withContext(Dispatchers.Main) { toast("已切换镜像源: $mirror") }
        }
    }

    fun installLinuxPreset(preset: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val dir = svc.projectManager.ensureProjectDir(projectId)
            val r = svc.linuxRuntime.startPresetInstall(preset, dir)
            if (r.has("error")) {
                withContext(Dispatchers.Main) { toast(r.optString("error")) }
                return@launch
            }
            svc.updateNotification("正在安装 Linux 工具包 ($preset)...")
            withContext(Dispatchers.Main) { startLinuxInstallPolling() }
        }
    }

    private fun startLinuxInstallPolling() {
        linuxPollJob?.cancel()
        linuxPollJob = viewModelScope.launch {
            while (isActive) {
                refreshLinuxStatus()
                delay(1000)
                if (!linuxStatus.installing && linuxStatus.installLogs.isNotEmpty()) {
                    service?.updateNotification("本地 Agent 引擎运行中")
                    break
                }
            }
        }
    }

    fun runTerminalCommand(cmd: String) {
        val clean = cmd.trim()
        if (clean.isEmpty() || terminalRunning) return
        val svc = service ?: return
        terminalRunning = true
        terminalLog += "\n$ $clean\n"
        viewModelScope.launch(Dispatchers.IO) {
            val dir = svc.projectManager.ensureProjectDir(projectId)
            val res = svc.linuxRuntime.exec(clean, dir, 120)
            val out = buildString {
                if (res.stdout.isNotBlank()) append(res.stdout).append("\n")
                if (res.stderr.isNotBlank()) append("[stderr] ").append(res.stderr).append("\n")
                append("[exit ${res.exitCode} · ${res.mode} · ${res.durationMs}ms]\n")
            }
            withContext(Dispatchers.Main) {
                terminalLog += out
                terminalRunning = false
            }
            refreshLinuxStatus()
        }
    }

    // ---------------- Settings ----------------
    fun saveAgentConfig(cfg: AgentConfig) {
        agentCfg = cfg
        viewModelScope.launch(Dispatchers.IO) { service?.db?.setSetting("agentCfg", cfg.toJson()) }
    }

    fun toggleAgentMode() {
        saveAgentConfig(agentCfg.copy(enabled = !agentCfg.enabled))
        toast(if (agentCfg.enabled) "已开启 Agent 工具模式" else "已切换为纯对话模式")
    }

    fun saveWebSearchConfig(cfg: WebSearchConfig, enabledForChat: Boolean) {
        webSearchCfg = cfg
        webSearchOn = enabledForChat
        viewModelScope.launch(Dispatchers.IO) { service?.db?.setSetting("websearch", cfg.toJson()) }
    }

    fun saveVisionSettings(models: Set<String>, proxy: ModelSelection?) {
        visionModels = models
        visionProxy = proxy
        visionConfigured = true
        viewModelScope.launch(Dispatchers.IO) {
            val obj = JSONObject().put("visionModels", JSONArray(models.toList()))
                .put("visionProxy", proxy?.toJson() ?: JSONObject.NULL)
            service?.db?.setSetting("vision", obj)
        }
    }

    fun saveTitleSettings(model: ModelSelection?, auto: Boolean) {
        titleModel = model
        autoTitle = auto
        viewModelScope.launch(Dispatchers.IO) {
            val obj = JSONObject().put("titleModel", model?.toJson() ?: JSONObject.NULL).put("autoTitle", auto)
            service?.db?.setSetting("title", obj)
        }
    }

    fun isVisionSupported(providerId: String, model: String): Boolean {
        val key = "$providerId|||$model"
        return if (visionConfigured) key in visionModels
        else Regex("vision|gpt-4o|gpt-4\\.1|gpt-5|o3|o4|claude-3|claude-4|claude-opus|claude-sonnet|claude-haiku|gemini|qwen-vl|qwen2\\.5-vl|glm-4v|glm-4\\.5v|pixtral", RegexOption.IGNORE_CASE)
            .containsMatchIn(model)
    }

    // ---------------- Conversations ----------------
    fun refreshConversations(query: String = convSearchQuery) {
        val svc = service ?: return
        convSearchQuery = query
        viewModelScope.launch(Dispatchers.IO) {
            val r = svc.db.listConversations(0, 60, query, null)
            val arr = r.optJSONArray("items") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(ConvSummary(o.optString("id"), o.optString("project_id", "default"), o.optString("title"), o.optLong("updated_at")))
                }
            }
            withContext(Dispatchers.Main) {
                conversations = list
                convTotal = r.optInt("total", list.size)
            }
        }
    }

    fun newChat() {
        stopGeneration()
        convId = null
        convTitle = "新聊天"
        titleManual = false
        messages = emptyList()
        editMsgIndex = null
        pendingAttachments = emptyList()
        refreshConversations()
    }

    fun openConversation(id: String) {
        stopGeneration()
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val c = svc.db.getConversation(id) ?: return@launch
            val data = c.optJSONObject("data") ?: JSONObject()
            val msgArr = data.optJSONArray("messages") ?: JSONArray()
            val loadedMsgs = buildList {
                for (i in 0 until msgArr.length()) msgArr.optJSONObject(i)?.let { add(ChatMessage.fromJson(it)) }
            }
            val savedSel = ModelSelection.fromJson(data.optJSONObject("modelSel"))
            val savedRole = data.optString("roleId").ifBlank { null }
            val savedThink = data.optInt("thinkLevel", thinkLevel)
            val savedWs = data.optBoolean("webSearch", false)
            val savedProj = c.optString("project_id", "default").ifBlank { "default" }
            withContext(Dispatchers.Main) {
                convId = c.getString("id")
                convTitle = c.optString("title", "新聊天")
                titleManual = false
                messages = loadedMsgs
                if (projects.any { it.id == savedProj }) projectId = savedProj
                if (savedSel != null && providers.any { it.id == savedSel.providerId }) modelSel = savedSel
                roleId = savedRole
                thinkLevel = savedThink
                webSearchOn = savedWs
                editMsgIndex = null
            }
        }
    }

    fun renameConversation(id: String, newTitle: String) {
        val t = newTitle.trim().ifBlank { return }
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.renameConversation(id, t)
            withContext(Dispatchers.Main) {
                if (convId == id) { convTitle = t; titleManual = true }
            }
            refreshConversations()
        }
    }

    fun deleteConversation(id: String) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            svc.db.deleteConversation(id)
            withContext(Dispatchers.Main) { if (convId == id) newChat() }
            refreshConversations()
        }
    }

    private suspend fun persistConversation() = withContext(Dispatchers.IO) {
        val svc = service ?: return@withContext
        val dataObj = JSONObject().apply {
            put("projectId", projectId)
            put("messages", JSONArray().apply { messages.filter { !it.isStreaming }.forEach { put(it.toJson()) } })
            put("modelSel", modelSel?.toJson() ?: JSONObject.NULL)
            put("roleId", roleId ?: JSONObject.NULL)
            put("thinkLevel", thinkLevel)
            put("webSearch", webSearchOn)
        }
        val body = JSONObject().apply {
            convId?.let { put("id", it) }
            put("project_id", projectId)
            put("title", convTitle)
            put("data", dataObj)
        }
        val savedId = svc.db.saveConversation(body)
        withContext(Dispatchers.Main) { if (convId == null) convId = savedId }
    }

    // ---------------- Attachments ----------------
    fun addAttachmentUris(uris: List<Uri>) {
        val svc = service ?: return
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val added = mutableListOf<AttachmentItem>()
            for (u in uris) {
                val (name, mime, bytes) = FileUtils.readUriFile(ctx, u) ?: continue
                // Save copy into /workspace/uploads/
                val safeName = name.replace(Regex("[/\\\\:*?\"<>|]"), "_")
                val target = svc.projectManager.resolveSafe(projectId, "uploads/$safeName")
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
                val wsPath = "/workspace/uploads/$safeName"

                when {
                    mime.startsWith("image/") -> added.add(
                        AttachmentItem("image", name, mime, dataUrl = FileUtils.toDataUrl(mime, bytes), workspacePath = wsPath, localAbsPath = target.absolutePath)
                    )
                    FileUtils.isTextLikeFile(name, mime) && bytes.size < 300_000 -> added.add(
                        AttachmentItem("file", name, "text/plain", text = String(bytes, StandardCharsets.UTF_8), workspacePath = wsPath, localAbsPath = target.absolutePath)
                    )
                    else -> added.add(
                        AttachmentItem("file", name, mime, dataUrl = if (mime == "application/pdf" && bytes.size < 6_000_000) FileUtils.toDataUrl(mime, bytes) else null, workspacePath = wsPath, localAbsPath = target.absolutePath)
                    )
                }
            }
            withContext(Dispatchers.Main) {
                pendingAttachments = pendingAttachments + added
                if (added.isNotEmpty()) toast("已添加 ${added.size} 个附件（并同步至 /workspace/uploads/）")
            }
        }
    }

    fun removePendingAttachment(index: Int) {
        pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index }
    }

    // ---------------- Danger Confirm ----------------
    fun resolveDangerConfirm(allow: Boolean) {
        dangerDeferred?.complete(allow)
        dangerDeferred = null
        pendingDanger = null
    }

    // ---------------- Send / Stop / Edit / Regenerate ----------------
    fun stopGeneration() {
        engine?.cancelActiveCall()
        dangerDeferred?.complete(false)
        dangerDeferred = null
        pendingDanger = null
        activeJob?.cancel()
        activeJob = null
        isStreaming = false
        service?.updateNotification("本地 Agent 引擎运行中")
    }

    fun sendMessage() {
        if (isStreaming) return
        val text = inputText.trim()
        if (text.isEmpty() && pendingAttachments.isEmpty()) return
        val sel = modelSel
        if (sel == null) {
            toast("请先添加并选择一个模型 API")
            return
        }

        if (imgGenOn) {
            runImageGeneration(text)
            return
        }

        val userMsg = ChatMessage(role = "user", text = text, attachments = pendingAttachments)
        val editIdx = editMsgIndex
        val baseList = if (editIdx != null && editIdx in messages.indices) messages.subList(0, editIdx) else messages
        messages = baseList + userMsg
        inputText = ""
        pendingAttachments = emptyList()
        editMsgIndex = null
        if (convTitle == "新聊天" && text.isNotEmpty()) convTitle = text.take(18)
        runCompletion()
    }

    fun startEditMessage(index: Int) {
        val m = messages.getOrNull(index) ?: return
        inputText = m.text
        pendingAttachments = m.attachments
        editMsgIndex = index
    }

    fun cancelEdit() {
        editMsgIndex = null
        inputText = ""
        pendingAttachments = emptyList()
    }

    fun deleteMessage(index: Int) {
        if (isStreaming) return
        messages = messages.filterIndexed { i, _ -> i != index }
        viewModelScope.launch { persistConversation() }
    }

    fun resendMessage(index: Int) {
        if (isStreaming) return
        messages = messages.take(index + 1)
        runCompletion()
    }

    fun regenerateMessage(index: Int) {
        if (isStreaming) return
        messages = messages.take(index)
        runCompletion()
    }

    private fun buildSystemPrompt(): String {
        val parts = mutableListOf<String>()
        currentRole()?.prompt?.takeIf { it.isNotBlank() }?.let { parts.add(it) }

        if (agentCfg.enabled && ToolRegistry.enabledTools(agentCfg).isNotEmpty()) {
            val installed = linuxStatus.installedList.ifEmpty { listOf("sh", "busybox") }.joinToString(", ")
            parts.add(
                "[本地安卓 AI Agent 环境]\n" +
                    "- 当前虚拟项目: ${currentProject().name} (ID: $projectId)\n" +
                    "- Linux 工作目录: /workspace（与项目虚拟文件夹一一对应，文件操作工具路径相对于 /workspace）\n" +
                    "- Linux 环境: ${if (linuxStatus.alpineReady) "Alpine Linux 3.21 (PRoot)" else "BusyBox Shell"}\n" +
                    "- 已检测到的常用命令: $installed（如缺少工具可调用 install_package 安装）\n" +
                    "- 内置无头浏览器: Android Chromium 引擎（支持完整 JS 渲染、元素点击/填表/滚动/JS执行/PNG截图）\n" +
                    "- 用户上传的附件会自动保存到 /workspace/uploads/，可直接用工具读取分析。\n" +
                    "- 遇到复杂任务先合理规划，优先调用工具验证真实结果，绝不编造工具输出。"
            )
        }
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", Locale.CHINA).format(Date())
        parts.add("[系统时间]\n当前真实时间: $nowStr（设备时钟已校准）")
        return parts.joinToString("\n\n")
    }

    private fun runCompletion() {
        val svc = service ?: return
        val eng = engine ?: return
        val sel = modelSel ?: return
        val provider = providers.find { it.id == sel.providerId } ?: run { toast("API 配置不存在"); return }

        val assistantId = java.util.UUID.randomUUID().toString()
        val placeholder = ChatMessage(id = assistantId, role = "assistant", model = sel.model, isStreaming = true, statusHint = "正在连接模型...")
        messages = messages + placeholder
        isStreaming = true
        svc.updateNotification("Agent 正在执行任务...")

        fun updateAssistant(fn: (ChatMessage) -> ChatMessage) {
            messages = messages.map { if (it.id == assistantId) fn(it) else it }
        }

        activeJob = viewModelScope.launch {
            var aborted = false
            try {
                // 1. Optional Pre-Send Web Search
                if (webSearchOn) {
                    val lastUserIdx = messages.indexOfLast { it.role == "user" }
                    val query = messages.getOrNull(lastUserIdx)?.text?.trim().orEmpty()
                    if (query.isNotEmpty()) {
                        val sStart = System.currentTimeMillis()
                        updateAssistant { it.copy(statusHint = "正在联网搜索...") }
                        var queries = listOf(query)
                        webSearchCfg.keywordModel?.let { km ->
                            val kp = providers.find { it.id == km.providerId }
                            if (kp != null) {
                                updateAssistant { it.copy(statusHint = "正在提炼搜索关键词...") }
                                try {
                                    val rawKw = eng.callTextOnce(
                                        kp, km.model,
                                        "你是搜索关键词提炼助手。将用户问题拆解为最多 ${webSearchCfg.maxQueries} 个适合搜索引擎的精准关键词，每行一个，不要编号和解释。",
                                        query
                                    )
                                    val parsed = rawKw.lines()
                                        .map { it.replace(Regex("^[0-9]+[.\\-、]\\s*"), "").replace(Regex("^[-*•]\\s*"), "").trim() }
                                        .filter { it.isNotEmpty() }.take(webSearchCfg.maxQueries)
                                    if (parsed.isNotEmpty()) queries = parsed
                                } catch (_: Exception) {}
                            }
                        }
                        updateAssistant { it.copy(statusHint = "正在搜索 (${queries.size} 个关键词)...") }
                        val merged = mutableListOf<JSONObject>()
                        val seen = mutableSetOf<String>()
                        withContext(Dispatchers.IO) {
                            for (q in queries) {
                                try {
                                    val r = svc.searchEngine.search(
                                        q, webSearchCfg.engine, webSearchCfg.customUrl,
                                        webSearchCfg.maxResults, webSearchCfg.deepFetch,
                                        webSearchCfg.deepFetchCount, webSearchCfg.deepFetchMaxLen
                                    )
                                    val arr = r.optJSONArray("results") ?: JSONArray()
                                    for (i in 0 until arr.length()) {
                                        val item = arr.getJSONObject(i)
                                        val u = item.optString("url")
                                        if (u.isEmpty() || seen.add(u)) merged.add(item)
                                    }
                                } catch (_: Exception) {}
                            }
                        }
                        val elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - sStart) / 1000.0)
                        val summary = buildString {
                            merged.forEachIndexed { idx, it ->
                                append("${idx + 1}. ${it.optString("title")}\n${it.optString("url")}\n${it.optString("snippet")}\n")
                                if (it.has("fullText")) append("[网页正文]\n${it.optString("fullText")}\n")
                                append("\n")
                            }
                        }.trim()
                        if (summary.isNotEmpty()) {
                            updateAssistant { it.copy(searchSummary = summary, searchMeta = "${webSearchCfg.engine} · ${merged.size}条 · ${elapsed}s") }
                            messages = messages.mapIndexed { idx, m -> if (idx == lastUserIdx) m.copy(webSearchCtx = summary) else m }
                        }
                    }
                }

                // 2. Optional Vision Proxy for non-vision models
                val lastUserIdx = messages.indexOfLast { it.role == "user" }
                val lastUser = messages.getOrNull(lastUserIdx)
                if (lastUser != null && !isVisionSupported(sel.providerId, sel.model)) {
                    val imgs = lastUser.attachments.filter { it.kind == "image" && !it.viaCaption }
                    val vp = visionProxy
                    val vpProv = vp?.let { p -> providers.find { it.id == p.providerId } }
                    if (imgs.isNotEmpty() && vp != null && vpProv != null) {
                        val vStart = System.currentTimeMillis()
                        updateAssistant { it.copy(statusHint = "正在使用识图代理识别图片...") }
                        val updatedAtts = lastUser.attachments.toMutableList()
                        val caps = mutableListOf<String>()
                        for (i in updatedAtts.indices) {
                            val a = updatedAtts[i]
                            if (a.kind == "image" && !a.viaCaption) {
                                val desc = eng.captionImage(vpProv, vp.model, a)
                                updatedAtts[i] = a.copy(viaCaption = true, captionText = desc)
                                caps.add("[${a.name}]\n$desc")
                            }
                        }
                        val vTime = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - vStart) / 1000.0)
                        messages = messages.mapIndexed { idx, m -> if (idx == lastUserIdx) m.copy(attachments = updatedAtts) else m }
                        updateAssistant { it.copy(visionCaption = caps.joinToString("\n\n"), visionMeta = "${vp.model} · ${vTime}s") }
                    }
                }

                // 3. Run Streaming LLM + Multi-step Agent Loop
                val historyToSend = messages.filter { !it.isStreaming }
                eng.runAgentConversation(
                    provider = provider,
                    model = sel.model,
                    history = historyToSend,
                    systemPrompt = buildSystemPrompt(),
                    thinkLevel = thinkLevel,
                    agentCfg = agentCfg,
                    projectId = projectId,
                    cb = object : AgentEngine.Callbacks {
                        override fun onUpdate(transform: (ChatMessage) -> ChatMessage) {
                            viewModelScope.launch(Dispatchers.Main) { updateAssistant(transform) }
                        }

                        override fun onNotifyStatus(text: String) {
                            svc.updateNotification(text)
                        }

                        override suspend fun confirmDanger(toolName: String, args: JSONObject): Boolean {
                            val deferred = CompletableDeferred<Boolean>()
                            withContext(Dispatchers.Main) {
                                dangerDeferred = deferred
                                pendingDanger = PendingDangerConfirm(toolName, args.toString(2))
                            }
                            return deferred.await()
                        }

                        override fun onLinuxPackagesChanged() {
                            refreshLinuxStatus()
                        }
                    }
                )
            } catch (_: CancellationException) {
                aborted = true
                updateAssistant { m ->
                    if (m.text.isEmpty() && m.toolSteps.isEmpty()) m.copy(text = "*(已停止生成)*") else m
                }
            } catch (e: Exception) {
                updateAssistant { m -> m.copy(text = (if (m.text.isNotEmpty()) m.text + "\n\n" else "") + "**[错误]** ${e.message}") }
            } finally {
                updateAssistant { m -> m.copy(isStreaming = false, statusHint = "", replyTime = eng.nowBeijingTime()) }
                isStreaming = false
                activeJob = null
                svc.updateNotification("本地 Agent 引擎运行中")
                persistConversation()
                refreshConversations()
                refreshFiles()

                // Auto summarize title after 1st completed turn
                if (!aborted && autoTitle && !titleManual && messages.count { it.role == "user" } == 1) {
                    launchTitleSummary()
                }
            }
        }
    }

    private fun launchTitleSummary() {
        val eng = engine ?: return
        val tm = titleModel ?: modelSel ?: return
        val p = providers.find { it.id == tm.providerId } ?: return
        val snippet = messages.take(2).joinToString("\n") { "${it.role}: ${it.text.take(300)}" }
        if (snippet.isBlank()) return
        viewModelScope.launch {
            try {
                val raw = eng.callTextOnce(
                    p, tm.model,
                    "将以下对话总结为一个简短标题（不超过12个字，与用户语言一致，不要标点引号，不要思考过程，直接输出标题）。",
                    snippet
                )
                val clean = raw.replace(Regex("[\r\n]+"), " ")
                    .trim().trim('"', '\'', '《', '》', '「', '」', '“', '”').take(20)
                if (clean.isNotEmpty() && !titleManual) {
                    convTitle = clean
                    persistConversation()
                    refreshConversations()
                }
            } catch (_: Exception) {}
        }
    }

    private fun runImageGeneration(prompt: String) {
        val eng = engine ?: return
        val imgProv = providers.firstOrNull { it.format == "image" } ?: currentProvider() ?: run { toast("请先添加生图 API"); return }
        val model = if (imgProv.format == "image") (imgProv.models.firstOrNull() ?: "dall-e-3") else (modelSel?.model ?: "dall-e-3")
        val userMsg = ChatMessage(role = "user", text = prompt)
        val aId = java.util.UUID.randomUUID().toString()
        val placeholder = ChatMessage(id = aId, role = "assistant", model = model, isStreaming = true, statusHint = "正在生成图片...")
        messages = messages + userMsg + placeholder
        inputText = ""
        isStreaming = true
        if (convTitle == "新聊天") convTitle = prompt.take(18)

        activeJob = viewModelScope.launch {
            try {
                val rawImgs = eng.generateImages(imgProv, model, prompt)
                val genDir = appContext?.let { File(it.filesDir, "generated_images") }
                val savedImgs = rawImgs.map { u ->
                    if (genDir != null && (u.startsWith("http://", true) || u.startsWith("https://", true))) {
                        ImageLoader.downloadToLocalFile(u, genDir) ?: u
                    } else u
                }
                messages = messages.map {
                    if (it.id == aId) it.copy(generatedImages = savedImgs, text = if (savedImgs.isEmpty()) "[未返回图片]" else "", isStreaming = false, statusHint = "", replyTime = eng.nowBeijingTime())
                    else it
                }
            } catch (e: Exception) {
                messages = messages.map {
                    if (it.id == aId) it.copy(text = "[生图失败] ${e.message}", isStreaming = false, statusHint = "", replyTime = eng.nowBeijingTime())
                    else it
                }
            } finally {
                isStreaming = false
                activeJob = null
                persistConversation()
                refreshConversations()
            }
        }
    }

    fun exportAllConfig(includeConversations: Boolean = false) {
        val svc = service ?: return
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject().apply {
                    put("app", "iLykAgent")
                    put("schemaVersion", 1)
                    put("exportedAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
                    put("providers", svc.db.listProviders())
                    put("roles", svc.db.listRoles())
                    put("projects", svc.db.listProjects())
                    put("settings", svc.db.getAllSettings().apply {
                        put("linuxMirror", linuxStatus.mirror)
                    })
                    if (includeConversations) {
                        put("conversations", svc.db.listAllConversationsFull())
                    }
                }
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
                val suffix = if (includeConversations) "full_backup" else "config"
                val fileName = "iLykAgent_${suffix}_$ts.json"
                withContext(Dispatchers.Main) {
                    FileUtils.saveTextToDownloads(ctx, fileName, root.toString(2), "application/json")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("导出配置失败: ${e.message}") }
            }
        }
    }

    fun importAllConfig(uri: Uri) {
        val svc = service ?: return
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (_, _, bytes) = FileUtils.readUriFile(ctx, uri)
                    ?: throw IllegalArgumentException("无法读取所选文件")
                val root = JSONObject(String(bytes, StandardCharsets.UTF_8))
                val appTag = root.optString("app")
                if (appTag != "iLykAgent" && appTag != "ilykAgent" && !root.has("providers") && !root.has("settings")) {
                    throw IllegalArgumentException("不是有效的 iLykAgent 配置文件")
                }
                var provCount = 0
                root.optJSONArray("providers")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { svc.db.saveProvider(it); provCount++ }
                    }
                }
                var roleCount = 0
                root.optJSONArray("roles")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { svc.db.saveRole(it); roleCount++ }
                    }
                }
                root.optJSONArray("projects")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { p ->
                            val saved = svc.db.saveProject(p)
                            svc.projectManager.ensureProjectDir(saved.getString("id"))
                        }
                    }
                }
                root.optJSONObject("settings")?.let { setObj ->
                    val keys = setObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = setObj.opt(k)
                        if (k == "linuxMirror" && v is String) {
                            svc.linuxRuntime.applyMirror(v)
                        } else if (v != null && v != JSONObject.NULL) {
                            svc.db.setSetting(k, v)
                        }
                    }
                }
                var convCount = 0
                root.optJSONArray("conversations")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { svc.db.saveConversation(it); convCount++ }
                    }
                }
                loadAllInitial()
                withContext(Dispatchers.Main) {
                    val extra = if (convCount > 0) "、$convCount 条对话" else ""
                    toast("导入成功：$provCount 个 API、$roleCount 个角色$extra")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("导入失败: ${e.message}") }
            }
        }
    }

    fun exportCurrentMarkdown() {
        val ctx = appContext ?: return
        if (messages.isEmpty()) { toast("当前对话暂无内容"); return }
        val md = buildString {
            append("# $convTitle\n\n")
            messages.forEach { m ->
                append("## ${if (m.role == "user") "用户" else m.model.ifBlank { "AI Agent" }}\n\n")
                if (m.reasoning.isNotBlank()) append("<details><summary>深度思考</summary>\n\n${m.reasoning}\n\n</details>\n\n")
                append(m.text).append("\n\n---\n\n")
            }
        }
        FileUtils.saveTextToDownloads(ctx, "${convTitle.take(30)}.md", md, "text/markdown")
    }

    private fun toast(msg: String) {
        appContext?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() }
    }
}
