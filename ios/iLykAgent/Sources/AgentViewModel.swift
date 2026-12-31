import Foundation
import SwiftUI
import UIKit

@MainActor
final class AgentViewModel: ObservableObject {
    @Published var config: AppConfig
    @Published var projects: [ProjectItem]
    @Published var conversations: [Conversation]
    @Published var memories: [MemoryEntry]
    @Published var activeConversationId: String?

    @Published var draftInput: String = ""
    @Published var pendingAttachments: [AttachmentItem] = []
    @Published var isRunning: Bool = false
    @Published var statusBanner: String? = nil
    @Published var errorMessage: String? = nil

    // Navigation & Sheets
    @Published var showSidebar: Bool = false
    @Published var activeSheet: ActiveSheet? = nil

    enum ActiveSheet: String, Identifiable {
        case models
        case settings
        case workspace
        case environment
        case browser
        var id: String { rawValue }
    }

    private var runTask: Task<Void, Never>?

    init() {
        let storage = StorageManager.shared
        self.config = storage.loadConfig()
        self.projects = storage.loadProjects()
        self.conversations = storage.loadConversations()
        self.memories = storage.loadMemories()

        if !self.projects.contains(where: { $0.id == config.activeProjectId }) {
            self.config.activeProjectId = self.projects.first?.id ?? "default"
        }
        self.activeConversationId = self.conversations.first?.id
        applyIdleTimer()
    }

    var activeProject: ProjectItem {
        projects.first(where: { $0.id == config.activeProjectId }) ?? .defaultProject
    }

    var activeConversationIndex: Int? {
        guard let id = activeConversationId else { return nil }
        return conversations.firstIndex(where: { $0.id == id })
    }

    var activeConversation: Conversation? {
        guard let idx = activeConversationIndex else { return nil }
        return conversations[idx]
    }

    var availableModels: [(provider: ProviderItem, model: String)] {
        var list: [(ProviderItem, String)] = []
        for p in config.providers where p.format != "image" {
            for m in p.models {
                list.append((p, m))
            }
        }
        return list
    }

    var availableImageModels: [(provider: ProviderItem, model: String)] {
        var list: [(ProviderItem, String)] = []
        for p in config.providers {
            if p.format == "image" {
                for m in p.models { list.append((p, m)) }
            }
        }
        return list
    }

    var selectedModelDisplayName: String {
        guard let sel = config.selectedModel,
              config.providers.contains(where: { $0.id == sel.providerId }) else {
            return "未选择模型"
        }
        return sel.model
    }

    func applyIdleTimer() {
        UIApplication.shared.isIdleTimerDisabled = isRunning && config.keepScreenAwake
    }

    func saveConfig() {
        StorageManager.shared.saveConfig(config)
        applyIdleTimer()
    }

    func saveConversations() {
        StorageManager.shared.saveConversations(conversations)
    }

    func saveProjects() {
        StorageManager.shared.saveProjects(projects)
    }

    // MARK: - Conversations
    func createNewConversation() {
        let conv = Conversation(projectId: config.activeProjectId, title: "新对话")
        conversations.insert(conv, at: 0)
        activeConversationId = conv.id
        saveConversations()
        showSidebar = false
    }

    func selectConversation(_ id: String) {
        activeConversationId = id
        if let c = conversations.first(where: { $0.id == id }),
           projects.contains(where: { $0.id == c.projectId }) {
            config.activeProjectId = c.projectId
            saveConfig()
        }
        showSidebar = false
    }

    func deleteConversation(_ id: String) {
        conversations.removeAll { $0.id == id }
        if activeConversationId == id {
            activeConversationId = conversations.first?.id
        }
        saveConversations()
    }

    // MARK: - Projects
    func createProject(name: String, description: String = "") {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let id = StorageManager.shared.sanitizeId("proj_\(Int(Date().timeIntervalSince1970))")
        let item = ProjectItem(id: id, name: trimmed, description: description)
        _ = StorageManager.shared.projectDir(for: id)
        projects.append(item)
        config.activeProjectId = id
        saveProjects()
        saveConfig()
    }

    func selectProject(_ id: String) {
        guard projects.contains(where: { $0.id == id }) else { return }
        config.activeProjectId = id
        saveConfig()
    }

    func deleteProject(_ id: String) {
        guard id != "default" else { return }
        projects.removeAll { $0.id == id }
        StorageManager.shared.deleteProjectDir(for: id)
        if config.activeProjectId == id {
            config.activeProjectId = projects.first?.id ?? "default"
            saveConfig()
        }
        saveProjects()
    }

    // MARK: - Providers / Models
    func upsertProvider(_ provider: ProviderItem) {
        if let idx = config.providers.firstIndex(where: { $0.id == provider.id }) {
            config.providers[idx] = provider
        } else {
            config.providers.append(provider)
        }
        if config.selectedModel == nil && provider.format != "image", let first = provider.models.first {
            config.selectedModel = ModelSelection(providerId: provider.id, model: first)
        }
        if config.imageModel == nil && provider.format == "image", let first = provider.models.first {
            config.imageModel = ModelSelection(providerId: provider.id, model: first)
        }
        saveConfig()
    }

    func deleteProvider(_ id: String) {
        config.providers.removeAll { $0.id == id }
        if config.selectedModel?.providerId == id {
            if let first = availableModels.first {
                config.selectedModel = ModelSelection(providerId: first.provider.id, model: first.model)
            } else {
                config.selectedModel = nil
            }
        }
        if config.imageModel?.providerId == id {
            config.imageModel = nil
        }
        saveConfig()
    }

    // MARK: - Attachments
    func addImageAttachment(data: Data, name: String, mediaType: String = "image/jpeg") {
        let compressed: Data
        if let ui = UIImage(data: data), let jpeg = ui.jpegData(compressionQuality: 0.82) {
            compressed = jpeg
        } else {
            compressed = data
        }
        let b64 = compressed.base64EncodedString()
        let item = AttachmentItem(
            kind: "image",
            name: name,
            mediaType: "image/jpeg",
            dataUrl: "data:image/jpeg;base64,\(b64)"
        )
        pendingAttachments.append(item)
    }

    func addFileAttachment(url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let name = url.lastPathComponent
        guard let data = try? Data(contentsOf: url) else {
            toast("无法读取文件: \(name)")
            return
        }
        let lower = name.lowercased()
        if ["png", "jpg", "jpeg", "webp", "gif"].contains(where: { lower.hasSuffix($0) }) {
            addImageAttachment(data: data, name: name)
            return
        }
        // Save copy into active workspace too
        var relPath: String? = nil
        if let dest = StorageManager.shared.resolveSafeURL(in: config.activeProjectId, relativePath: name) {
            try? data.write(to: dest, options: .atomic)
            relPath = name
        }
        let text = String(data: data, encoding: .utf8).map { s in
            s.count > 16000 ? String(s.prefix(16000)) + "\n...(内容过长已截断)" : s
        }
        pendingAttachments.append(AttachmentItem(
            kind: "file",
            name: name,
            mediaType: "text/plain",
            text: text,
            workspacePath: relPath
        ))
    }

    func removePendingAttachment(_ id: String) {
        pendingAttachments.removeAll { $0.id == id }
    }

    // MARK: - Send & Agent Loop
    func sendMessage() {
        let text = draftInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty || !pendingAttachments.isEmpty else { return }
        guard !isRunning else { return }

        guard let sel = config.selectedModel,
              let provider = config.providers.first(where: { $0.id == sel.providerId }) else {
            errorMessage = "请先在侧边栏「模型管理」中添加并选择一个模型。"
            activeSheet = .models
            return
        }

        if activeConversationId == nil || activeConversationIndex == nil {
            createNewConversation()
        }
        guard let convId = activeConversationId,
              let convIdx = conversations.firstIndex(where: { $0.id == convId }) else { return }

        let attachments = pendingAttachments
        draftInput = ""
        pendingAttachments = []
        errorMessage = nil

        let userMsg = ChatMessage(role: "user", content: text, attachments: attachments)
        let isFirstMsg = conversations[convIdx].messages.isEmpty
        conversations[convIdx].messages.append(userMsg)
        conversations[convIdx].updatedAt = Date().timeIntervalSince1970 * 1000
        if isFirstMsg {
            conversations[convIdx].title = String((text.isEmpty ? "附件对话" : text).prefix(18))
        }
        saveConversations()

        isRunning = true
        applyIdleTimer()

        let currentProjectId = config.activeProjectId
        let currentConfig = config

        runTask = Task { [weak self] in
            defer {
                Task { @MainActor in
                    self?.isRunning = false
                    self?.statusBanner = nil
                    self?.applyIdleTimer()
                }
            }

            if isFirstMsg && !text.isEmpty {
                Task { [weak self] in
                    let title = await ApiClient.shared.generateTitle(provider: provider, model: sel.model, userPrompt: text)
                    await MainActor.run {
                        if let i = self?.conversations.firstIndex(where: { $0.id == convId }) {
                            self?.conversations[i].title = title
                            self?.saveConversations()
                        }
                    }
                }
            }

            let systemPrompt = self?.buildSystemPrompt(config: currentConfig, projectId: currentProjectId) ?? ""
            let maxSteps = currentConfig.maxToolSteps <= 0 ? Int.max : currentConfig.maxToolSteps
            var step = 0

            while step < maxSteps {
                if Task.isCancelled { break }
                step += 1

                guard let idx = self?.conversations.firstIndex(where: { $0.id == convId }) else { break }
                let historySnapshot = self?.conversations[idx].messages ?? []

                let assistantId = UUID().uuidString
                self?.conversations[idx].messages.append(ChatMessage(id: assistantId, role: "assistant", content: ""))
                self?.statusBanner = step == 1 ? "正在思考..." : "第 \(step) 步执行中..."

                do {
                    let result = try await ApiClient.shared.streamCompletion(
                        provider: provider,
                        model: sel.model,
                        messages: historySnapshot,
                        systemPrompt: systemPrompt,
                        enableTools: currentConfig.enableTools,
                        thinkingLevel: currentConfig.thinkingLevel
                    ) { [weak self] rawText, rawThinking in
                        guard let self = self,
                              let ci = self.conversations.firstIndex(where: { $0.id == convId }),
                              let mi = self.conversations[ci].messages.firstIndex(where: { $0.id == assistantId }) else { return }
                        let parsed = Self.extractThinkTags(rawText, existingThinking: rawThinking)
                        self.conversations[ci].messages[mi].content = parsed.content
                        self.conversations[ci].messages[mi].thinking = parsed.thinking.isEmpty ? nil : parsed.thinking
                    }

                    guard let ci = self?.conversations.firstIndex(where: { $0.id == convId }),
                          let mi = self?.conversations[ci].messages.firstIndex(where: { $0.id == assistantId }) else { break }

                    let parsed = Self.extractThinkTags(result.text, existingThinking: result.thinking)
                    self?.conversations[ci].messages[mi].content = parsed.content
                    self?.conversations[ci].messages[mi].thinking = parsed.thinking.isEmpty ? nil : parsed.thinking
                    self?.conversations[ci].messages[mi].toolCalls = result.toolCalls.map {
                        ToolCallRecord(id: $0.id, name: $0.name, argumentsJson: $0.argumentsJson, isRunning: true)
                    }
                    self?.conversations[ci].updatedAt = Date().timeIntervalSince1970 * 1000
                    self?.saveConversations()

                    if result.toolCalls.isEmpty || !currentConfig.enableTools {
                        break
                    }

                    // Execute tool calls sequentially
                    for tcIdx in result.toolCalls.indices {
                        if Task.isCancelled { break }
                        let rawCall = result.toolCalls[tcIdx]
                        self?.statusBanner = "调用工具: \(rawCall.name)..."
                        let t0 = Date()
                        let memSnapshot = self?.memories ?? []
                        let outcome = await ToolEngine.shared.execute(
                            call: rawCall,
                            projectId: currentProjectId,
                            config: currentConfig,
                            memories: memSnapshot
                        )
                        let ms = Int(Date().timeIntervalSince(t0) * 1000)

                        if let self = self,
                           let ci2 = self.conversations.firstIndex(where: { $0.id == convId }),
                           let mi2 = self.conversations[ci2].messages.firstIndex(where: { $0.id == assistantId }) {
                            if tcIdx < self.conversations[ci2].messages[mi2].toolCalls.count {
                                self.conversations[ci2].messages[mi2].toolCalls[tcIdx].result = outcome.output
                                self.conversations[ci2].messages[mi2].toolCalls[tcIdx].isError = outcome.isError
                                self.conversations[ci2].messages[mi2].toolCalls[tcIdx].isRunning = false
                                self.conversations[ci2].messages[mi2].toolCalls[tcIdx].durationMs = ms
                            }
                            if let plan = outcome.updatedPlan {
                                self.conversations[ci2].planSteps = plan
                            }
                            if let mems = outcome.updatedMemories {
                                self.memories = mems
                            }
                            self.conversations[ci2].messages.append(ChatMessage(
                                role: "tool",
                                content: outcome.output,
                                toolCallId: rawCall.id,
                                toolName: rawCall.name
                            ))
                            self.saveConversations()
                        }
                    }
                } catch is CancellationError {
                    break
                } catch {
                    self?.errorMessage = error.localizedDescription
                    if let ci = self?.conversations.firstIndex(where: { $0.id == convId }),
                       let mi = self?.conversations[ci].messages.firstIndex(where: { $0.id == assistantId }),
                       self?.conversations[ci].messages[mi].content.isEmpty == true {
                        self?.conversations[ci].messages[mi].content = "⚠️ 请求失败：\(error.localizedDescription)"
                    }
                    self?.saveConversations()
                    break
                }
            }
        }
    }

    func stopGeneration() {
        runTask?.cancel()
        runTask = nil
        isRunning = false
        statusBanner = nil
        applyIdleTimer()
    }

    // MARK: - Config Backup
    func exportBackupJSON() -> String {
        StorageManager.shared.exportConfigJSON(config: config)
    }

    func importBackupJSON(_ raw: String) -> (Bool, String) {
        do {
            let updated = try StorageManager.shared.importConfigJSON(raw, into: config)
            config = updated
            saveConfig()
            return (true, "导入成功，当前共 \(config.providers.count) 个服务商配置。")
        } catch {
            return (false, "导入失败: \(error.localizedDescription)")
        }
    }

    func toast(_ msg: String) {
        errorMessage = msg
    }

    private func buildSystemPrompt(config: AppConfig, projectId: String) -> String {
        var parts: [String] = []
        parts.append("""
        你是 iLykAgent（iOS 原生版），一个运行在用户 iPhone 本地的全功能 AI Agent。
        当前工作区项目 ID: \(projectId)（已与 iPhone「文件」App 共享）。
        你拥有以下本地能力：
        - 文件读写与正则搜索（list_files / read_file / write_file / edit_file / delete_file / search_files）
        - 内置 JavaScriptCore 引擎（run_js，支持 readFile/writeFile/listFiles/console.log）
        - 内置 SQLite3 数据库（run_sql）
        - 内置 WKWebView 浏览器（browser_*，遇到登录/验证码可提示用户点击右上角浏览器按钮手动接管）
        - 网络抓取与搜索（fetch_url / web_search）
        - AI 绘图（generate_image，直接输出 Markdown 图片语法 ![alt](url)）
        - 跨对话长期记忆（remember / recall）与任务计划（create_plan）
        - 若用户配置了远程 Linux 桥接，也可调用 run_command 执行 Shell 命令。
        回答简洁清晰，涉及代码使用 Markdown 代码块。
        """)
        if !memories.isEmpty {
            let memTxt = memories.prefix(20).map { "- \($0.key): \($0.value)" }.joined(separator: "\n")
            parts.append("【跨对话长期记忆】\n\(memTxt)")
        }
        let userSys = config.systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
        if !userSys.isEmpty {
            parts.append("【用户自定义系统提示词】\n\(userSys)")
        }
        return parts.joined(separator: "\n\n")
    }

    private static func extractThinkTags(_ raw: String, existingThinking: String) -> (content: String, thinking: String) {
        var thinkParts: [String] = []
        let trimmedExisting = existingThinking.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedExisting.isEmpty { thinkParts.append(trimmedExisting) }

        var content = raw
        if let regex = try? NSRegularExpression(pattern: "<think(ing)?>([\\s\\S]*?)</think(ing)?>", options: [.caseInsensitive]) {
            let ns = content as NSString
            let matches = regex.matches(in: content, range: NSRange(location: 0, length: ns.length))
            for m in matches {
                if m.numberOfRanges > 2 {
                    let body = ns.substring(with: m.range(at: 2)).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !body.isEmpty { thinkParts.append(body) }
                }
            }
            content = regex.stringByReplacingMatches(in: content, range: NSRange(location: 0, length: ns.length), withTemplate: "")
        }

        // Handle unclosed streaming <think> tag
        if let openRange = content.range(of: "<think>", options: .caseInsensitive) {
            let tail = String(content[openRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
            if !tail.isEmpty { thinkParts.append(tail) }
            content = String(content[..<openRange.lowerBound])
        }

        return (content.trimmingCharacters(in: .whitespacesAndNewlines), thinkParts.joined(separator: "\n\n"))
    }
}
