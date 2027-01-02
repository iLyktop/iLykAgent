import Foundation
import SwiftUI
import UIKit

@MainActor
final class AgentViewModel: ObservableObject {
    @Published var config: AppConfig
    @Published var projects: [ProjectItem]
    @Published var conversations: [Conversation]
    @Published var memories: [MemoryEntry]
    @Published var localModels: [LocalModelFile] = []
    @Published var localVisionProjectors: [LocalModelFile] = []
    @Published var activeConversationId: String?

    @Published var draftInput: String = ""
    @Published var pendingAttachments: [AttachmentItem] = []
    @Published var isRunning: Bool = false
    @Published var statusBanner: String? = nil
    @Published var errorMessage: String? = nil
    @Published var lastContextBadge: String = ""

    // Navigation & Sheets
    @Published var showSidebar: Bool = false
    @Published var activeSheet: ActiveSheet? = nil

    enum ActiveSheet: String, Identifiable {
        case models
        case localModels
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
        let allLocal = storage.listLocalModels()
        self.localModels = allLocal.filter { !$0.isVisionProjector }
        self.localVisionProjectors = allLocal.filter { $0.isVisionProjector }

        if !self.projects.contains(where: { $0.id == config.activeProjectId }) {
            self.config.activeProjectId = self.projects.first?.id ?? "default"
        }
        self.activeConversationId = self.conversations.first?.id
        applyIdleTimer()
        updateContextBadge()
    }

    func refreshLocalModels() {
        let allLocal = StorageManager.shared.listLocalModels()
        localModels = allLocal.filter { !$0.isVisionProjector }
        localVisionProjectors = allLocal.filter { $0.isVisionProjector }
    }

    /// Resolves the active mmproj vision projector for a main GGUF model (manual selection or best name match).
    func resolvedMmprojFile(for mainModel: LocalModelFile) -> LocalModelFile? {
        guard !localVisionProjectors.isEmpty else { return nil }
        let manual = config.localLLM.selectedMmprojFile.trimmingCharacters(in: .whitespacesAndNewlines)
        if !manual.isEmpty, let exact = localVisionProjectors.first(where: { $0.fileName == manual }) {
            return exact
        }
        // Auto-match by overlapping model family/size tokens (e.g., gemma, 4, e2b)
        let mainTokens = Set(
            mainModel.fileName.lowercased()
                .replacingOccurrences(of: ".gguf", with: "")
                .components(separatedBy: CharacterSet.alphanumerics.inverted)
                .filter { $0.count >= 2 && !["gguf", "q4", "q5", "q6", "q8", "bf16", "f16", "km", "ks", "xl", "ud", "qat"].contains($0) }
        )
        var best: LocalModelFile? = nil
        var bestScore = 0
        for p in localVisionProjectors {
            let pLower = p.fileName.lowercased()
            let score = mainTokens.filter { pLower.contains($0) }.count
            if score > bestScore {
                bestScore = score
                best = p
            }
        }
        if let matched = best, bestScore > 0 {
            return matched
        }
        // If there is only a single mmproj file in models/, use it automatically
        return localVisionProjectors.count == 1 ? localVisionProjectors.first : localVisionProjectors.first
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
        guard let sel = config.selectedModel else { return "未选择模型" }
        if sel.isLocalGGUF {
            let short = sel.model.replacingOccurrences(of: ".gguf", with: "", options: .caseInsensitive)
            return "本地 · \(short)"
        }
        guard config.providers.contains(where: { $0.id == sel.providerId }) else {
            return "未选择模型"
        }
        return sel.model
    }

    var isUsingLocalModel: Bool {
        config.selectedModel?.isLocalGGUF == true
    }

    func applyIdleTimer() {
        UIApplication.shared.isIdleTimerDisabled = isRunning && config.keepScreenAwake
    }

    func saveConfig() {
        StorageManager.shared.saveConfig(config)
        applyIdleTimer()
        updateContextBadge()
    }

    func saveConversations() {
        StorageManager.shared.saveConversations(conversations)
        updateContextBadge()
    }

    func saveProjects() {
        StorageManager.shared.saveProjects(projects)
    }

    func updateContextBadge() {
        guard let conv = activeConversation, !conv.messages.isEmpty else {
            lastContextBadge = ""
            return
        }
        let sys = buildSystemPrompt(config: config, projectId: config.activeProjectId, isLocal: isUsingLocalModel)
        let prep = ContextCompressor.shared.prepare(
            conversation: conv,
            systemPrompt: sys,
            isLocal: isUsingLocalModel,
            localContextLength: config.localLLM.contextLength,
            opt: config.contextOpt
        )
        let usedStr = prep.estimatedTokens >= 1000
            ? String(format: "%.1fk", Double(prep.estimatedTokens) / 1000.0)
            : "\(prep.estimatedTokens)"
        let budgetStr = prep.tokenBudget >= 1000
            ? String(format: "%.1fk", Double(prep.tokenBudget) / 1000.0)
            : "\(prep.tokenBudget)"
        lastContextBadge = "~\(usedStr)/\(budgetStr) tok"
    }

    // MARK: - Manual Context Compression
    func compressActiveConversationNow() async -> String {
        guard let idx = activeConversationIndex else { return "当前没有活动对话。" }
        let conv = conversations[idx]
        let keepRecent = max(2, config.contextOpt.keepRecentMessages)
        let startIdx = min(conv.compressedUpToCount, conv.messages.count)
        let tail = Array(conv.messages[startIdx...])
        guard tail.count > keepRecent else {
            return "当前对话消息较少（\(tail.count) 条），无需压缩。"
        }
        var cut = tail.count - keepRecent
        while cut < tail.count && tail[cut].role == "tool" { cut += 1 }
        guard cut > 0 && cut < tail.count else {
            return "当前轮次已是最简状态。"
        }
        let toSummarize = Array(tail[0..<cut])
        let newSummary = await generateCompressedSummary(
            existingSummary: conv.compressedSummary,
            messages: toSummarize,
            config: config
        )
        conversations[idx].compressedSummary = newSummary
        conversations[idx].compressedUpToCount = startIdx + cut
        saveConversations()
        return "已将较早的 \(cut) 条消息压缩为前情摘要（\(newSummary.count) 字），大幅释放了上下文空间。"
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
        updateContextBadge()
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

    // MARK: - Send, Edit & Resend, Regenerate (Unified Cloud + Local GGUF)
    func sendMessage() {
        let text = draftInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty || !pendingAttachments.isEmpty else { return }
        guard !isRunning else { return }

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

        runAgentLoop(convId: convId, isFirstMsg: isFirstMsg, firstUserText: text)
    }

    func editAndResendMessage(messageId: String, newText: String) {
        let trimmed = newText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if isRunning { stopGeneration() }
        guard let convId = activeConversationId,
              let convIdx = conversations.firstIndex(where: { $0.id == convId }),
              let msgIdx = conversations[convIdx].messages.firstIndex(where: { $0.id == messageId }) else { return }

        // Keep up to and including the edited user message, truncate everything after it
        conversations[convIdx].messages[msgIdx].content = trimmed
        conversations[convIdx].messages[msgIdx].timestamp = Date().timeIntervalSince1970 * 1000
        conversations[convIdx].messages = Array(conversations[convIdx].messages[...msgIdx])
        if conversations[convIdx].compressedUpToCount > msgIdx {
            conversations[convIdx].compressedSummary = ""
            conversations[convIdx].compressedUpToCount = 0
        }
        conversations[convIdx].updatedAt = Date().timeIntervalSince1970 * 1000
        if msgIdx == 0 {
            conversations[convIdx].title = String(trimmed.prefix(18))
        }
        saveConversations()

        runAgentLoop(convId: convId, isFirstMsg: msgIdx == 0, firstUserText: trimmed)
    }

    func regenerateFromAssistantMessage(messageId: String) {
        if isRunning { stopGeneration() }
        guard let convId = activeConversationId,
              let convIdx = conversations.firstIndex(where: { $0.id == convId }),
              let msgIdx = conversations[convIdx].messages.firstIndex(where: { $0.id == messageId }) else { return }

        // Walk back to the preceding user message so multi-step tool chains regenerate cleanly
        var keepEnd = msgIdx - 1
        while keepEnd >= 0 && conversations[convIdx].messages[keepEnd].role != "user" {
            keepEnd -= 1
        }
        guard keepEnd >= 0 else { return }
        conversations[convIdx].messages = Array(conversations[convIdx].messages[...keepEnd])
        if conversations[convIdx].compressedUpToCount > keepEnd {
            conversations[convIdx].compressedSummary = ""
            conversations[convIdx].compressedUpToCount = 0
        }
        conversations[convIdx].updatedAt = Date().timeIntervalSince1970 * 1000
        saveConversations()

        let userText = conversations[convIdx].messages[keepEnd].content
        runAgentLoop(convId: convId, isFirstMsg: false, firstUserText: userText)
    }

    private func runAgentLoop(convId: String, isFirstMsg: Bool, firstUserText: String) {
        guard let sel = config.selectedModel else {
            errorMessage = "请先选择云端模型或导入本地 GGUF 模型。"
            activeSheet = .models
            return
        }

        var cloudProvider: ProviderItem? = nil
        var localModelFile: LocalModelFile? = nil

        if sel.isLocalGGUF {
            refreshLocalModels()
            guard let found = localModels.first(where: { $0.fileName == sel.model }) else {
                errorMessage = "未找到本地模型 \(sel.model)，请在「本地 GGUF」重新扫描或选择。"
                activeSheet = .localModels
                return
            }
            localModelFile = found
        } else {
            guard let p = config.providers.first(where: { $0.id == sel.providerId }) else {
                errorMessage = "当前模型所属服务商不存在，请重新选择。"
                activeSheet = .models
                return
            }
            cloudProvider = p
        }

        errorMessage = nil
        isRunning = true
        applyIdleTimer()

        let currentProjectId = config.activeProjectId
        let currentConfig = config
        let isLocal = sel.isLocalGGUF

        runTask = Task { [weak self] in
            defer {
                Task { @MainActor in
                    self?.isRunning = false
                    self?.statusBanner = nil
                    self?.applyIdleTimer()
                    self?.updateContextBadge()
                }
            }

            if isFirstMsg && !firstUserText.isEmpty, let provider = cloudProvider {
                Task { [weak self] in
                    let title = await ApiClient.shared.generateTitle(provider: provider, model: sel.model, userPrompt: firstUserText)
                    await MainActor.run {
                        if let i = self?.conversations.firstIndex(where: { $0.id == convId }) {
                            self?.conversations[i].title = title
                            self?.saveConversations()
                        }
                    }
                }
            }

            let baseSystemPrompt = self?.buildSystemPrompt(config: currentConfig, projectId: currentProjectId, isLocal: isLocal) ?? ""
            let maxSteps = currentConfig.maxToolSteps <= 0 ? Int.max : currentConfig.maxToolSteps
            var step = 0

            while step < maxSteps {
                if Task.isCancelled { break }
                step += 1

                guard let idx = self?.conversations.firstIndex(where: { $0.id == convId }),
                      let convSnapshot = self?.conversations[idx] else { break }

                let effLocalCtx = isLocal
                    ? (localModelFile.map { LocalLLMEngine.shared.effectiveConfig(for: $0, userConfig: currentConfig.localLLM).contextLength } ?? currentConfig.localLLM.contextLength)
                    : currentConfig.localLLM.contextLength

                var prepared = ContextCompressor.shared.prepare(
                    conversation: convSnapshot,
                    systemPrompt: baseSystemPrompt,
                    isLocal: isLocal,
                    localContextLength: effLocalCtx,
                    opt: currentConfig.contextOpt
                )

                if prepared.needsLLMSummary && !prepared.messagesToSummarize.isEmpty {
                    self?.statusBanner = "上下文接近上限，正在压缩前情摘要..."
                    let summary = await self?.generateCompressedSummary(
                        existingSummary: prepared.summaryPrefix,
                        messages: prepared.messagesToSummarize,
                        config: currentConfig
                    ) ?? prepared.summaryPrefix

                    if let ci = self?.conversations.firstIndex(where: { $0.id == convId }) {
                        self?.conversations[ci].compressedSummary = summary
                        self?.conversations[ci].compressedUpToCount = prepared.nextCompressedUpToCount
                        self?.saveConversations()
                        prepared = ContextCompressor.shared.prepare(
                            conversation: self!.conversations[ci],
                            systemPrompt: baseSystemPrompt,
                            isLocal: isLocal,
                            localContextLength: effLocalCtx,
                            opt: currentConfig.contextOpt
                        )
                    }
                } else if prepared.compressedOldCount > 0 {
                    if let ci = self?.conversations.firstIndex(where: { $0.id == convId }) {
                        self?.conversations[ci].compressedSummary = prepared.summaryPrefix
                        self?.conversations[ci].compressedUpToCount = prepared.nextCompressedUpToCount
                        self?.saveConversations()
                    }
                }

                let finalSystemPrompt = prepared.summaryPrefix.isEmpty
                    ? baseSystemPrompt
                    : "\(baseSystemPrompt)\n\n【前情对话压缩摘要】\n\(prepared.summaryPrefix)"

                guard let idx2 = self?.conversations.firstIndex(where: { $0.id == convId }) else { break }
                let assistantId = UUID().uuidString
                self?.conversations[idx2].messages.append(ChatMessage(id: assistantId, role: "assistant", content: ""))
                self?.statusBanner = isLocal
                    ? (step == 1 ? "本地 Metal 引擎推理中..." : "本地第 \(step) 步推理中...")
                    : (step == 1 ? "正在思考..." : "第 \(step) 步执行中...")

                var thinkingStart: Date? = nil
                var thinkingLockedSec: Double? = nil

                let updateLiveThinking: @MainActor (String, String, Double?) -> Void = { [weak self] rawText, rawThinking, tps in
                    guard let self = self,
                          let ci = self.conversations.firstIndex(where: { $0.id == convId }),
                          let mi = self.conversations[ci].messages.firstIndex(where: { $0.id == assistantId }) else { return }
                    let parsed = Self.extractThinkTags(rawText, existingThinking: rawThinking)
                    self.conversations[ci].messages[mi].content = parsed.content
                    self.conversations[ci].messages[mi].thinking = parsed.thinking.isEmpty ? nil : parsed.thinking

                    if !parsed.thinking.isEmpty {
                        if thinkingStart == nil { thinkingStart = Date() }
                        if parsed.isThinkingOpen || parsed.content.isEmpty {
                            let sec = Date().timeIntervalSince(thinkingStart ?? Date())
                            self.conversations[ci].messages[mi].thinkingDurationSec = sec
                            if let tps = tps {
                                self.statusBanner = String(format: "思考中 %.1fs · %.1f tok/s", sec, tps)
                            } else {
                                self.statusBanner = String(format: "思考中 %.1fs...", sec)
                            }
                            return
                        } else if thinkingLockedSec == nil, let start = thinkingStart {
                            thinkingLockedSec = Date().timeIntervalSince(start)
                            self.conversations[ci].messages[mi].thinkingDurationSec = thinkingLockedSec
                        }
                    }
                    if let tps = tps {
                        self.statusBanner = String(format: "本地 Metal 生成中 · %.1f tok/s", tps)
                    }
                }

                do {
                    let result: StreamResult
                    if let modelFile = localModelFile {
                        let mmprojFile: LocalModelFile? = (currentConfig.localLLM.visionMode != "off")
                            ? self?.resolvedMmprojFile(for: modelFile)
                            : nil
                        result = try await LocalLLMEngine.shared.streamGenerate(
                            modelFile: modelFile,
                            mmprojFile: mmprojFile,
                            messages: prepared.messages,
                            systemPrompt: finalSystemPrompt,
                            enableTools: currentConfig.enableTools,
                            localToolMode: currentConfig.contextOpt.localToolMode,
                            thinkingLevel: currentConfig.thinkingLevel,
                            userConfig: currentConfig.localLLM
                        ) { rawText, rawThinking, tps in
                            updateLiveThinking(rawText, rawThinking, tps)
                        }
                    } else if let provider = cloudProvider {
                        result = try await ApiClient.shared.streamCompletion(
                            provider: provider,
                            model: sel.model,
                            messages: prepared.messages,
                            systemPrompt: finalSystemPrompt,
                            enableTools: currentConfig.enableTools,
                            thinkingLevel: currentConfig.thinkingLevel
                        ) { rawText, rawThinking in
                            updateLiveThinking(rawText, rawThinking, nil)
                        }
                    } else {
                        break
                    }

                    guard let ci = self?.conversations.firstIndex(where: { $0.id == convId }),
                          let mi = self?.conversations[ci].messages.firstIndex(where: { $0.id == assistantId }) else { break }

                    let parsed = Self.extractThinkTags(result.text, existingThinking: result.thinking)
                    let finalContent: String
                    if parsed.content.isEmpty && parsed.thinking.isEmpty && result.toolCalls.isEmpty {
                        finalContent = "（本次未生成内容，可点击下方「重新生成」重试）"
                    } else {
                        finalContent = parsed.content
                    }
                    self?.conversations[ci].messages[mi].content = finalContent
                    self?.conversations[ci].messages[mi].thinking = parsed.thinking.isEmpty ? nil : parsed.thinking
                    if !parsed.thinking.isEmpty {
                        let finalSec = thinkingLockedSec ?? (thinkingStart.map { Date().timeIntervalSince($0) })
                        if let s = finalSec {
                            self?.conversations[ci].messages[mi].thinkingDurationSec = max(0.1, s)
                        }
                    }
                    self?.conversations[ci].messages[mi].toolCalls = result.toolCalls.map {
                        ToolCallRecord(id: $0.id, name: $0.name, argumentsJson: $0.argumentsJson, isRunning: true)
                    }
                    self?.conversations[ci].updatedAt = Date().timeIntervalSince1970 * 1000
                    self?.saveConversations()

                    if result.toolCalls.isEmpty || !currentConfig.enableTools {
                        break
                    }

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
                        let trimmedOutput = ToolEngine.truncateOutput(outcome.output, maxChars: currentConfig.contextOpt.toolOutputMaxChars)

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
                                content: trimmedOutput,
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
                        self?.conversations[ci].messages[mi].content = "⚠️ 推理失败：\(error.localizedDescription)"
                    }
                    self?.saveConversations()
                    break
                }
            }
        }
    }

    func stopGeneration() {
        LocalLLMEngine.shared.cancelCurrentGeneration()
        runTask?.cancel()
        runTask = nil
        isRunning = false
        statusBanner = nil
        applyIdleTimer()
    }

    private func generateCompressedSummary(
        existingSummary: String,
        messages: [ChatMessage],
        config: AppConfig
    ) async -> String {
        let prompt = ContextCompressor.shared.buildSummaryPrompt(existingSummary: existingSummary, messages: messages)
        let summaryMsg = ChatMessage(role: "user", content: prompt)

        if let sel = config.selectedModel {
            if sel.isLocalGGUF,
               let file = localModels.first(where: { $0.fileName == sel.model }) {
                var fastCfg = config.localLLM
                fastCfg.maxPredictTokens = 260
                fastCfg.temperature = 0.2
                if let res = try? await LocalLLMEngine.shared.streamGenerate(
                    modelFile: file,
                    messages: [summaryMsg],
                    systemPrompt: "你是高效的上下文压缩助手，只输出简明要点摘要。",
                    enableTools: false,
                    localToolMode: "off",
                    thinkingLevel: "off",
                    userConfig: fastCfg,
                    onDelta: { _, _, _ in }
                ) {
                    let parsed = Self.extractThinkTags(res.text, existingThinking: "")
                    if !parsed.content.isEmpty { return String(parsed.content.prefix(1200)) }
                }
            } else if let provider = config.providers.first(where: { $0.id == sel.providerId }) {
                if let res = try? await ApiClient.shared.streamCompletion(
                    provider: provider,
                    model: sel.model,
                    messages: [summaryMsg],
                    systemPrompt: "你是高效的上下文压缩助手，只输出简明要点摘要。",
                    enableTools: false,
                    thinkingLevel: "off",
                    onDelta: { _, _ in }
                ) {
                    let parsed = Self.extractThinkTags(res.text, existingThinking: "")
                    if !parsed.content.isEmpty { return String(parsed.content.prefix(1500)) }
                }
            }
        }
        return ContextCompressor.shared.buildRuleDigest(existingSummary: existingSummary, messages: messages)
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

    private func buildSystemPrompt(config: AppConfig, projectId: String, isLocal: Bool) -> String {
        var parts: [String] = []
        if isLocal {
            parts.append("""
            你是 iLykAgent（iOS 本地 Metal 引擎版）。当前项目目录: \(projectId)。
            查询实时资讯、产品参数或未知网址时，优先调用 web_search（支持必应/百度/谷歌），拿到准确链接后再按需用 fetch_url 抓取详情；需要读写文件或跑 JS/SQL 时调用对应工具，否则直接作答。
            """)
        } else {
            parts.append("""
            你是 iLykAgent（iOS 原生版），一个运行在用户 iPhone 本地的全功能 AI Agent。
            当前工作区项目 ID: \(projectId)（已与 iPhone「文件」App 共享）。
            你拥有以下本地能力：
            - 文件读写与正则搜索（list_files / read_file / write_file / edit_file / delete_file / search_files）
            - 内置 JavaScriptCore 引擎（run_js，支持 readFile/writeFile/listFiles/console.log）
            - 内置 SQLite3 数据库（run_sql）
            - 内置 WKWebView 浏览器（browser_*，遇到登录/验证码可提示用户点击右上角浏览器按钮手动接管）
            - 多引擎网络搜索与网页抓取（web_search 支持必应/百度/谷歌/DuckDuckGo，fetch_url 支持 offset 分段抓取）
            - AI 绘图（generate_image，直接输出 Markdown 图片语法 ![alt](url)）
            - 跨对话长期记忆（remember / recall）与任务计划（create_plan）
            - 若用户配置了远程 Linux 桥接，也可调用 run_command 执行 Shell 命令。
            回答简洁清晰，涉及代码使用 Markdown 代码块。
            """)
        }
        if !memories.isEmpty {
            let memTxt = memories.prefix(isLocal ? 6 : 20).map { "- \($0.key): \($0.value)" }.joined(separator: "\n")
            parts.append("【长期记忆】\n\(memTxt)")
        }
        let userSys = config.systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
        if !userSys.isEmpty {
            parts.append("【自定义提示词】\n\(userSys)")
        }
        return parts.joined(separator: "\n\n")
    }

    private static func extractThinkTags(_ raw: String, existingThinking: String) -> (content: String, thinking: String, isThinkingOpen: Bool) {
        var thinkParts: [String] = []
        let trimmedExisting = existingThinking.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedExisting.isEmpty { thinkParts.append(trimmedExisting) }

        var content = raw
        var isOpen = false

        // Support <think>...</think>, <thinking>...</thinking>, <thought>...</thought>, and Gemma 4 <|channel>thought\n...<channel|>
        let closedPatterns = [
            #"<think(?:ing)?>([\s\S]*?)</think(?:ing)?>"#,
            #"<thought>([\s\S]*?)</thought>"#,
            #"<\|thought\|>([\s\S]*?)</?\|thought\|>"#,
            #"<\|channel>thought\s*([\s\S]*?)<\|?channel\|>"#
        ]
        for pat in closedPatterns {
            if let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) {
                let ns = content as NSString
                let matches = regex.matches(in: content, range: NSRange(location: 0, length: ns.length))
                for m in matches {
                    if m.numberOfRanges > 1 {
                        let body = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
                        if !body.isEmpty { thinkParts.append(body) }
                    }
                }
                if !matches.isEmpty {
                    content = regex.stringByReplacingMatches(in: content, range: NSRange(location: 0, length: ns.length), withTemplate: "")
                }
            }
        }

        // Handle streaming unclosed tags
        for openMarker in ["<|channel>thought", "<|thought|>", "<think>", "<thinking>", "<thought>"] {
            if let openRange = content.range(of: openMarker, options: .caseInsensitive) {
                let tail = String(content[openRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                if !tail.isEmpty { thinkParts.append(tail) }
                content = String(content[..<openRange.lowerBound])
                isOpen = true
                break
            }
        }

        return (content.trimmingCharacters(in: .whitespacesAndNewlines), thinkParts.joined(separator: "\n\n"), isOpen)
    }
}
