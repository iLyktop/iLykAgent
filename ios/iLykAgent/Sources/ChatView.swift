import SwiftUI
import PhotosUI
import UniformTypeIdentifiers

struct ChatView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.ilykPalette) private var palette

    @State private var selectedPhotos: [PhotosPickerItem] = []
    @State private var showFileImporter = false
    @State private var editingMessage: ChatMessage? = nil
    @State private var editDraft: String = ""
    @FocusState private var isInputFocused: Bool

    private func closeKeyboard() {
        isInputFocused = false
        dismissKeyboard()
    }

    var body: some View {
        VStack(spacing: 0) {
            topBar

            if let err = vm.errorMessage {
                HStack(spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundColor(palette.danger)
                        .font(.system(size: 12))
                    Text(err)
                        .font(.system(size: 12))
                        .foregroundColor(palette.danger)
                        .lineLimit(2)
                    Spacer()
                    Button { vm.errorMessage = nil } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 11))
                            .foregroundColor(palette.textMuted)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(palette.danger.opacity(0.08))
            }

            // Messages or Welcome
            if let conv = vm.activeConversation, !conv.messages.isEmpty {
                messagesScroll(conv: conv)
            } else {
                welcomeView
            }

            if let status = vm.statusBanner {
                HStack(spacing: 8) {
                    ProgressView().scaleEffect(0.75)
                    Text(status)
                        .font(.system(size: 12))
                        .foregroundColor(palette.textSecondary)
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 6)
                .background(palette.surfaceVariant.opacity(0.7))
            }

            inputBar
        }
        .background(palette.bg)
        .onChange(of: selectedPhotos) { items in
            Task {
                for item in items {
                    if let data = try? await item.loadTransferable(type: Data.self) {
                        await MainActor.run {
                            vm.addImageAttachment(data: data, name: "photo_\(Int(Date().timeIntervalSince1970)).jpg")
                        }
                    }
                }
                await MainActor.run { selectedPhotos.removeAll() }
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.data, .text, .sourceCode, .json, .image],
            allowsMultipleSelection: true
        ) { result in
            if case .success(let urls) = result {
                for url in urls { vm.addFileAttachment(url: url) }
            }
        }
        .sheet(item: $editingMessage) { msg in
            NavigationStack {
                VStack(spacing: 12) {
                    Text("编辑后会清除该消息之后的回复，并用新内容重新发送：")
                        .font(.caption)
                        .foregroundColor(palette.textMuted)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    TextEditor(text: $editDraft)
                        .font(.system(size: 15))
                        .padding(8)
                        .background(palette.surfaceVariant)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }
                .padding()
                .navigationTitle("编辑并重发消息")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("取消") { editingMessage = nil }
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存重发") {
                            let id = msg.id
                            let txt = editDraft
                            editingMessage = nil
                            vm.editAndResendMessage(messageId: id, newText: txt)
                        }
                        .fontWeight(.semibold)
                        .disabled(editDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    private var topBar: some View {
        HStack(spacing: 10) {
            Button {
                closeKeyboard()
                withAnimation(.easeInOut(duration: 0.22)) { vm.showSidebar.toggle() }
            } label: {
                Image(systemName: "line.3.horizontal")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundColor(palette.textPrimary)
                    .padding(6)
            }

            Menu {
                if !vm.localModels.isEmpty {
                    Section("本地 GGUF 模型（离线 Metal 加速）") {
                        ForEach(vm.localModels) { file in
                            let isSel = vm.config.selectedModel?.isLocalGGUF == true && vm.config.selectedModel?.model == file.fileName
                            Button {
                                vm.config.selectedModel = ModelSelection(providerId: ModelSelection.localGGUFProviderId, model: file.fileName)
                                vm.saveConfig()
                            } label: {
                                HStack {
                                    Text("本地 · \(file.fileName) (\(file.sizeDisplay))")
                                    if isSel { Image(systemName: "checkmark") }
                                }
                            }
                        }
                    }
                }
                if !vm.availableModels.isEmpty {
                    Section("云端 API 模型") {
                        ForEach(Array(vm.availableModels.enumerated()), id: \.offset) { _, item in
                            let isSel = vm.config.selectedModel?.providerId == item.provider.id && vm.config.selectedModel?.model == item.model
                            Button {
                                vm.config.selectedModel = ModelSelection(providerId: item.provider.id, model: item.model)
                                vm.saveConfig()
                            } label: {
                                HStack {
                                    Text("\(item.model) (\(item.provider.name))")
                                    if isSel { Image(systemName: "checkmark") }
                                }
                            }
                        }
                    }
                }
                Divider()
                Button("导入/管理本地 GGUF 模型...") { closeKeyboard(); vm.activeSheet = .localModels }
                Button("管理云端 API 模型...") { closeKeyboard(); vm.activeSheet = .models }
            } label: {
                HStack(spacing: 4) {
                    if vm.isUsingLocalModel {
                        Image(systemName: "memorychip")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundColor(palette.ok)
                    }
                    Text(vm.selectedModelDisplayName)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundColor(palette.textPrimary)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundColor(palette.textMuted)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(palette.surfaceVariant)
                .clipShape(Capsule())
            }

            Spacer()

            Button { closeKeyboard(); vm.activeSheet = .localModels } label: {
                Image(systemName: "memorychip")
                    .font(.system(size: 16))
                    .foregroundColor(vm.isUsingLocalModel ? palette.ok : palette.textSecondary)
                    .padding(5)
            }
            Button { closeKeyboard(); vm.activeSheet = .browser } label: {
                Image(systemName: "globe")
                    .font(.system(size: 16))
                    .foregroundColor(palette.textSecondary)
                    .padding(5)
            }
            Button { closeKeyboard(); vm.createNewConversation() } label: {
                Image(systemName: "square.and.pencil")
                    .font(.system(size: 16))
                    .foregroundColor(palette.accent)
                    .padding(5)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(palette.surface)
        .contentShape(Rectangle())
        .simultaneousGesture(TapGesture().onEnded { closeKeyboard() })
        .overlay(Divider().background(palette.border), alignment: .bottom)
    }

    private func messagesScroll(conv: Conversation) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if !vm.lastContextBadge.isEmpty {
                        HStack(spacing: 8) {
                            Image(systemName: "gauge.medium")
                                .font(.system(size: 11))
                                .foregroundColor(palette.accent)
                            Text("上下文 \(vm.lastContextBadge)")
                                .font(.system(size: 11.5, weight: .medium))
                                .foregroundColor(palette.textSecondary)
                            Spacer()
                            Button {
                                closeKeyboard()
                                Task {
                                    let res = await vm.compressActiveConversationNow()
                                    vm.statusBanner = res
                                    try? await Task.sleep(nanoseconds: 2_000_000_000)
                                    if !vm.isRunning { vm.statusBanner = nil }
                                }
                            } label: {
                                Text("压缩上下文")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundColor(palette.accent)
                            }
                            .disabled(vm.isRunning)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(palette.surfaceVariant.opacity(0.85))
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                    if !conv.compressedSummary.isEmpty {
                        CompressedSummaryCard(summary: conv.compressedSummary, count: conv.compressedUpToCount)
                    }
                    if !conv.planSteps.isEmpty {
                        planCard(steps: conv.planSteps)
                    }
                    ForEach(conv.messages.filter { $0.role != "tool" }) { msg in
                        MessageRowView(
                            message: msg,
                            isBusy: vm.isRunning,
                            onEdit: {
                                closeKeyboard()
                                editDraft = msg.content
                                editingMessage = msg
                            },
                            onRegenerate: {
                                closeKeyboard()
                                vm.regenerateFromAssistantMessage(messageId: msg.id)
                            }
                        )
                        .id(msg.id)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 12)
            }
            .scrollDismissesKeyboard(.interactively)
            .contentShape(Rectangle())
            .simultaneousGesture(TapGesture().onEnded { closeKeyboard() })
            .onChange(of: conv.messages.last?.content) { _ in
                if let lastId = conv.messages.last(where: { $0.role != "tool" })?.id {
                    proxy.scrollTo(lastId, anchor: .bottom)
                }
            }
            .onChange(of: conv.messages.count) { _ in
                if let lastId = conv.messages.last(where: { $0.role != "tool" })?.id {
                    withAnimation { proxy.scrollTo(lastId, anchor: .bottom) }
                }
            }
        }
    }

    private func planCard(steps: [PlanStep]) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: "checklist")
                    .foregroundColor(palette.accent)
                Text("任务计划")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(palette.textPrimary)
            }
            ForEach(steps) { s in
                HStack(spacing: 6) {
                    Image(systemName: s.status == "done" ? "checkmark.circle.fill" : (s.status == "in_progress" ? "circle.dotted" : "circle"))
                        .font(.system(size: 12))
                        .foregroundColor(s.status == "done" ? palette.ok : palette.textMuted)
                    Text(s.title)
                        .font(.system(size: 12))
                        .foregroundColor(palette.textSecondary)
                }
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(palette.surface)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.border, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private var welcomeView: some View {
        ScrollView {
            VStack(spacing: 16) {
                ZStack {
                    RoundedRectangle(cornerRadius: 20)
                        .fill(LinearGradient(colors: [Color(hex: 0xC85B64), Color(hex: 0x8B323A)], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 68, height: 68)
                    Image(systemName: "terminal.fill")
                        .font(.system(size: 30))
                        .foregroundColor(.white)
                }
                .padding(.top, 36)

                Text("iLykAgent Studio")
                    .font(.system(size: 22, weight: .bold))
                    .foregroundColor(palette.textPrimary)
                Text("iOS 原生本地 AI Agent · \(vm.activeProject.name)")
                    .font(.system(size: 13))
                    .foregroundColor(palette.textMuted)

                VStack(spacing: 10) {
                    suggestionChip("介绍你的内置工具与工作区环境")
                    suggestionChip("用 JavaScript 生成 20 条测试 JSON 数据并保存到工作区")
                    suggestionChip("在 SQLite 中建一张待办表，插入示例数据并查询")
                    suggestionChip("打开浏览器访问 www.iLyk.top 并总结内容")
                }
                .padding(.horizontal, 20)
                .padding(.top, 6)

                HStack(spacing: 10) {
                    Button { closeKeyboard(); vm.activeSheet = .localModels } label: {
                        Label("本地 GGUF 模型", systemImage: "memorychip")
                            .font(.system(size: 13, weight: .medium))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(palette.accent)
                            .foregroundColor(.white)
                            .clipShape(Capsule())
                    }
                    Button { closeKeyboard(); vm.activeSheet = .models } label: {
                        Label("配置云端 API", systemImage: "cpu")
                            .font(.system(size: 13, weight: .medium))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(palette.surfaceVariant)
                            .foregroundColor(palette.textPrimary)
                            .clipShape(Capsule())
                    }
                }
                .padding(.top, 8)
                .padding(.bottom, 28)
            }
            .frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .contentShape(Rectangle())
        .simultaneousGesture(TapGesture().onEnded { closeKeyboard() })
    }

    private func suggestionChip(_ text: String) -> some View {
        Button {
            vm.draftInput = text
        } label: {
            HStack {
                Text(text)
                    .font(.system(size: 13))
                    .foregroundColor(palette.textSecondary)
                    .multilineTextAlignment(.leading)
                Spacer()
                Image(systemName: "arrow.up.left")
                    .font(.system(size: 11))
                    .foregroundColor(palette.textMuted)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .background(palette.surface)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 12))
        }
    }

    private var thinkingShortLabel: String {
        switch vm.config.thinkingLevel {
        case "off": return "思考: 关"
        case "low": return "思考: 低"
        case "high": return "思考: 高"
        default: return "思考: 中"
        }
    }

    private var searchShortLabel: String {
        switch vm.config.contextOpt.searchEngine {
        case "baidu": return "搜索: 百度"
        case "google": return "搜索: 谷歌"
        case "duckduckgo": return "搜索: DDG"
        case "auto": return "搜索: 自动"
        default: return "搜索: 必应"
        }
    }

    private var visionShortLabel: String {
        switch vm.config.localLLM.visionMode {
        case "on_demand": return "视觉: 按需"
        case "always_on": return "视觉: 常驻"
        default: return "视觉: 关"
        }
    }

    private var inputBar: some View {
        VStack(spacing: 6) {
            // Compact 1-tap quick controls: Thinking level, Search engine, Tools switch, Local Vision
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    Menu {
                        Button("关闭思考 (Off)") { vm.config.thinkingLevel = "off"; vm.saveConfig() }
                        Button("低深度思考 (Low)") { vm.config.thinkingLevel = "low"; vm.saveConfig() }
                        Button("中深度思考 (Medium)") { vm.config.thinkingLevel = "medium"; vm.saveConfig() }
                        Button("高深度思考 (High)") { vm.config.thinkingLevel = "high"; vm.saveConfig() }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "brain.head.profile")
                                .font(.system(size: 10.5))
                            Text(thinkingShortLabel)
                                .font(.system(size: 11, weight: .medium))
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .background(vm.config.thinkingLevel == "off" ? palette.surfaceVariant : palette.accentSoft)
                        .foregroundColor(vm.config.thinkingLevel == "off" ? palette.textMuted : palette.accent)
                        .clipShape(Capsule())
                    }

                    Menu {
                        Button("必应 Bing（国内直连推荐）") { vm.config.contextOpt.searchEngine = "bing"; vm.saveConfig() }
                        Button("百度 Baidu（国内直连）") { vm.config.contextOpt.searchEngine = "baidu"; vm.saveConfig() }
                        Button("谷歌 Google（需代理）") { vm.config.contextOpt.searchEngine = "google"; vm.saveConfig() }
                        Button("DuckDuckGo") { vm.config.contextOpt.searchEngine = "duckduckgo"; vm.saveConfig() }
                        Button("自动回退（必应→百度→DDG）") { vm.config.contextOpt.searchEngine = "auto"; vm.saveConfig() }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "magnifyingglass")
                                .font(.system(size: 10.5))
                            Text(searchShortLabel)
                                .font(.system(size: 11, weight: .medium))
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .background(palette.surfaceVariant)
                        .foregroundColor(palette.textSecondary)
                        .clipShape(Capsule())
                    }

                    if vm.isUsingLocalModel {
                        Menu {
                            Button("关闭视觉（0 内存占用）") {
                                vm.config.localLLM.visionMode = "off"
                                LocalLLMEngine.shared.unloadVision()
                                vm.saveConfig()
                            }
                            Button("按需加载（推荐·编完即释放）") {
                                vm.config.localLLM.visionMode = "on_demand"
                                LocalLLMEngine.shared.unloadVision()
                                vm.saveConfig()
                            }
                            Button("常驻内存（连发图最快）") {
                                vm.config.localLLM.visionMode = "always_on"
                                vm.saveConfig()
                            }
                            Divider()
                            Button("管理 mmproj 视觉文件...") {
                                closeKeyboard()
                                vm.activeSheet = .localModels
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: vm.config.localLLM.visionMode == "off" ? "eye.slash" : "eye")
                                    .font(.system(size: 10.5))
                                Text(visionShortLabel)
                                    .font(.system(size: 11, weight: .medium))
                            }
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(vm.config.localLLM.visionMode == "off" ? palette.surfaceVariant : palette.accentSoft)
                            .foregroundColor(vm.config.localLLM.visionMode == "off" ? palette.textMuted : palette.accent)
                            .clipShape(Capsule())
                        }
                    }

                    Button {
                        vm.config.enableTools.toggle()
                        vm.saveConfig()
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "wrench.and.screwdriver")
                                .font(.system(size: 10.5))
                            Text(vm.config.enableTools ? "工具: 开" : "工具: 关")
                                .font(.system(size: 11, weight: .medium))
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .background(vm.config.enableTools ? palette.okSoft : palette.surfaceVariant)
                        .foregroundColor(vm.config.enableTools ? palette.ok : palette.textMuted)
                        .clipShape(Capsule())
                    }
                }
                .padding(.horizontal, 12)
            }

            if !vm.pendingAttachments.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(vm.pendingAttachments) { att in
                            HStack(spacing: 6) {
                                Image(systemName: att.kind == "image" ? "photo" : "doc.text")
                                    .font(.system(size: 11))
                                    .foregroundColor(palette.accent)
                                Text(att.name)
                                    .font(.system(size: 11))
                                    .foregroundColor(palette.textPrimary)
                                    .lineLimit(1)
                                Button {
                                    vm.removePendingAttachment(att.id)
                                } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .font(.system(size: 12))
                                        .foregroundColor(palette.textMuted)
                                }
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 5)
                            .background(palette.surfaceVariant)
                            .clipShape(Capsule())
                        }
                    }
                    .padding(.horizontal, 12)
                }
            }

            HStack(alignment: .bottom, spacing: 8) {
                PhotosPicker(selection: $selectedPhotos, maxSelectionCount: 4, matching: .images) {
                    Image(systemName: "photo")
                        .font(.system(size: 18))
                        .foregroundColor(palette.textSecondary)
                        .padding(8)
                }

                Button { closeKeyboard(); showFileImporter = true } label: {
                    Image(systemName: "paperclip")
                        .font(.system(size: 18))
                        .foregroundColor(palette.textSecondary)
                        .padding(8)
                }

                TextField("给 iLykAgent 发消息...", text: $vm.draftInput, axis: .vertical)
                    .focused($isInputFocused)
                    .font(.system(size: 15))
                    .lineLimit(1...5)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(palette.surfaceVariant)
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                    .toolbar {
                        ToolbarItemGroup(placement: .keyboard) {
                            Spacer()
                            Button {
                                closeKeyboard()
                            } label: {
                                Label("收起键盘", systemImage: "keyboard.chevron.compact.down")
                                    .font(.system(size: 14, weight: .medium))
                            }
                        }
                    }

                if vm.isRunning {
                    Button { vm.stopGeneration() } label: {
                        Image(systemName: "stop.circle.fill")
                            .font(.system(size: 30))
                            .foregroundColor(palette.danger)
                    }
                } else {
                    Button {
                        closeKeyboard()
                        vm.sendMessage()
                    } label: {
                        Image(systemName: "arrow.up.circle.fill")
                            .font(.system(size: 30))
                            .foregroundColor(vm.draftInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && vm.pendingAttachments.isEmpty ? palette.textMuted.opacity(0.45) : palette.accent)
                    }
                }
            }
            .padding(.horizontal, 10)
            .padding(.bottom, 8)
        }
        .padding(.top, 7)
        .background(palette.surface)
        .overlay(Divider().background(palette.border), alignment: .top)
    }
}

struct MessageRowView: View {
    let message: ChatMessage
    let isBusy: Bool
    let onEdit: () -> Void
    let onRegenerate: () -> Void
    @State private var showThinking = false
    @State private var copied = false
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        if message.role == "user" {
            VStack(alignment: .trailing, spacing: 4) {
                HStack {
                    Spacer(minLength: 42)
                    VStack(alignment: .trailing, spacing: 6) {
                        if !message.attachments.isEmpty {
                            ForEach(message.attachments) { att in
                                if att.kind == "image", let url = att.dataUrl {
                                    ChatImageView(alt: att.name, urlString: url)
                                } else {
                                    Label(att.name, systemImage: "doc.text")
                                        .font(.caption)
                                        .foregroundColor(palette.textSecondary)
                                }
                            }
                        }
                        if !message.content.isEmpty {
                            Text(message.content)
                                .font(.system(size: 15))
                                .foregroundColor(palette.textPrimary)
                                .textSelection(.enabled)
                        }
                    }
                    .padding(.horizontal, 13)
                    .padding(.vertical, 10)
                    .background(palette.userBubble)
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                }

                HStack(spacing: 12) {
                    Spacer()
                    Button {
                        UIPasteboard.general.string = message.content
                        copied = true
                        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { copied = false }
                    } label: {
                        Label(copied ? "已复制" : "复制", systemImage: copied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 11))
                            .foregroundColor(palette.textMuted)
                    }
                    Button(action: onEdit) {
                        Label("编辑重发", systemImage: "pencil")
                            .font(.system(size: 11))
                            .foregroundColor(palette.textMuted)
                    }
                    .disabled(isBusy)
                }
                .padding(.trailing, 4)
            }
        } else {
            VStack(alignment: .leading, spacing: 8) {
                if let think = message.thinking, !think.isEmpty {
                    DisclosureGroup(isExpanded: $showThinking) {
                        Text(think)
                            .font(.system(size: 12.5))
                            .foregroundColor(palette.textSecondary)
                            .textSelection(.enabled)
                            .padding(.top, 4)
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "brain.head.profile")
                                .font(.system(size: 12))
                                .foregroundColor(palette.accent)
                            if let sec = message.thinkingDurationSec, sec > 0 {
                                Text(String(format: "已思考 %.1f 秒 · %d 字", sec, think.count))
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundColor(palette.textSecondary)
                            } else {
                                Text("思考过程 (\(think.count) 字)")
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundColor(palette.textSecondary)
                            }
                        }
                    }
                    .padding(10)
                    .background(palette.thinkBg)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }

                if !message.content.isEmpty {
                    MarkdownView(text: message.content)
                }

                if !message.toolCalls.isEmpty {
                    ForEach(message.toolCalls) { tc in
                        ToolCallCardView(record: tc)
                    }
                }

                if !isBusy && (!message.content.isEmpty || !message.toolCalls.isEmpty) {
                    HStack(spacing: 14) {
                        if !message.content.isEmpty {
                            Button {
                                UIPasteboard.general.string = message.content
                                copied = true
                                DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { copied = false }
                            } label: {
                                Label(copied ? "已复制" : "复制", systemImage: copied ? "checkmark" : "doc.on.doc")
                                    .font(.system(size: 11))
                                    .foregroundColor(palette.textMuted)
                            }
                        }
                        Button(action: onRegenerate) {
                            Label("重新生成", systemImage: "arrow.clockwise")
                                .font(.system(size: 11))
                                .foregroundColor(palette.textMuted)
                        }
                        Spacer()
                    }
                    .padding(.top, 2)
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(palette.assistantBubble)
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 16))
        }
    }
}

struct ToolCallCardView: View {
    let record: ToolCallRecord
    @State private var expanded = false
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        DisclosureGroup(isExpanded: $expanded) {
            VStack(alignment: .leading, spacing: 6) {
                Text("参数:")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(palette.textMuted)
                Text(record.argumentsJson)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundColor(palette.textSecondary)
                    .textSelection(.enabled)

                if let res = record.result {
                    Text("输出（共 \(res.count) 字）:")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundColor(palette.textMuted)
                        .padding(.top, 2)
                    Text(res.count > 8000 ? String(res.prefix(8000)) + "\n...(界面预览已截断，完整内容共 \(res.count) 字)" : res)
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(record.isError ? palette.danger : palette.textPrimary)
                        .textSelection(.enabled)
                }
            }
            .padding(.top, 4)
        } label: {
            HStack(spacing: 6) {
                if record.isRunning {
                    ProgressView().scaleEffect(0.65)
                } else {
                    Image(systemName: record.isError ? "xmark.circle.fill" : "checkmark.circle.fill")
                        .font(.system(size: 12))
                        .foregroundColor(record.isError ? palette.danger : palette.ok)
                }
                Text(record.name)
                    .font(.system(size: 12, weight: .semibold, design: .monospaced))
                    .foregroundColor(palette.textPrimary)
                Spacer()
                if let ms = record.durationMs {
                    Text("\(ms)ms")
                        .font(.system(size: 10.5))
                        .foregroundColor(palette.textMuted)
                }
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 7)
        .background(palette.surfaceVariant)
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

struct CompressedSummaryCard: View {
    let summary: String
    let count: Int
    @State private var expanded = false
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        DisclosureGroup(isExpanded: $expanded) {
            Text(summary)
                .font(.system(size: 12))
                .foregroundColor(palette.textSecondary)
                .textSelection(.enabled)
                .padding(.top, 4)
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "arrow.triangle.2.circlepath")
                    .font(.system(size: 11.5))
                    .foregroundColor(palette.ok)
                Text("已压缩前 \(count) 条历史消息为摘要")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(palette.textSecondary)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(palette.okSoft.opacity(0.65))
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

