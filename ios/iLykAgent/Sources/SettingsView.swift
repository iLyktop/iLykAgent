import SwiftUI
import UniformTypeIdentifiers

struct ModelsManagerView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette

    @State private var editingProvider: ProviderItem? = nil
    @State private var showEditor = false

    var body: some View {
        NavigationStack {
            List {
                if vm.config.providers.isEmpty {
                    Section {
                        Text("还没有配置任何 API 服务商，点击右上角「+ 添加」开始。")
                            .font(.subheadline)
                            .foregroundColor(palette.textMuted)
                    }
                } else {
                    Section("已配置的服务商") {
                        ForEach(vm.config.providers) { p in
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: 6) {
                                        Text(p.name.isEmpty ? p.format.uppercased() : p.name)
                                            .font(.system(size: 15, weight: .semibold))
                                        Text(p.format.uppercased())
                                            .font(.system(size: 10, weight: .bold))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(palette.accentSoft)
                                            .foregroundColor(palette.accent)
                                            .clipShape(Capsule())
                                    }
                                    Text(p.models.joined(separator: ", "))
                                        .font(.caption)
                                        .foregroundColor(palette.textMuted)
                                        .lineLimit(2)
                                }
                                Spacer()
                                Button("编辑") {
                                    editingProvider = p
                                    showEditor = true
                                }
                                .font(.caption)
                            }
                            .swipeActions {
                                Button(role: .destructive) {
                                    vm.deleteProvider(p.id)
                                } label: {
                                    Label("删除", systemImage: "trash")
                                }
                            }
                        }
                    }
                }

                if !vm.availableImageModels.isEmpty {
                    Section("绘图模型") {
                        ForEach(Array(vm.availableImageModels.enumerated()), id: \.offset) { _, item in
                            let isSel = vm.config.imageModel?.providerId == item.provider.id && vm.config.imageModel?.model == item.model
                            Button {
                                vm.config.imageModel = ModelSelection(providerId: item.provider.id, model: item.model)
                                vm.saveConfig()
                            } label: {
                                HStack {
                                    Text("\(item.model) (\(item.provider.name))")
                                        .foregroundColor(palette.textPrimary)
                                    Spacer()
                                    if isSel { Image(systemName: "checkmark").foregroundColor(palette.accent) }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("模型与 API 管理")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        editingProvider = ProviderItem(name: "", format: "openai", baseUrl: "https://api.openai.com/v1", apiKey: "", models: ["gpt-4o"])
                        showEditor = true
                    } label: {
                        Label("添加", systemImage: "plus")
                    }
                }
            }
            .sheet(isPresented: $showEditor) {
                if let p = editingProvider {
                    ProviderEditorSheet(initial: p) { saved in
                        vm.upsertProvider(saved)
                    }
                }
            }
        }
    }
}

struct ProviderEditorSheet: View {
    let initial: ProviderItem
    let onSave: (ProviderItem) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name: String = ""
    @State private var format: String = "openai"
    @State private var baseUrl: String = ""
    @State private var apiKey: String = ""
    @State private var modelsText: String = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("基本信息") {
                    TextField("名称（如 Claude / DeepSeek）", text: $name)
                    Picker("接口协议", selection: $format) {
                        Text("OpenAI 兼容").tag("openai")
                        Text("Anthropic (Claude)").tag("anthropic")
                        Text("绘图模型 (Images)").tag("image")
                    }
                    TextField("Base URL", text: $baseUrl)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                    SecureField("API Key", text: $apiKey)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
                Section("模型列表（逗号或换行分隔）") {
                    TextEditor(text: $modelsText)
                        .font(.system(size: 13, design: .monospaced))
                        .frame(height: 110)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
            }
            .navigationTitle("编辑服务商")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存") {
                        let models = modelsText
                            .components(separatedBy: CharacterSet(charactersIn: ",\n"))
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        var updated = initial
                        updated.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        updated.format = format
                        updated.baseUrl = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
                        updated.apiKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
                        updated.models = models
                        onSave(updated)
                        dismiss()
                    }
                }
            }
            .onAppear {
                name = initial.name
                format = initial.format
                baseUrl = initial.baseUrl
                apiKey = initial.apiKey
                modelsText = initial.models.joined(separator: "\n")
            }
        }
    }
}

struct MoreSettingsView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette
    @Environment(\.openURL) private var openURL

    @State private var showImportSheet = false
    @State private var importJSONText = ""
    @State private var statusAlert: String? = nil

    var body: some View {
        NavigationStack {
            Form {
                Section("Agent 参数") {
                    Toggle("启用 Agent 工具调用", isOn: $vm.config.enableTools)
                    Toggle("执行任务时保持屏幕常亮", isOn: $vm.config.keepScreenAwake)
                    Picker("思考等级", selection: $vm.config.thinkingLevel) {
                        Text("关闭").tag("off")
                        Text("低").tag("low")
                        Text("中").tag("medium")
                        Text("高").tag("high")
                    }
                    Picker("最大工具调用步数", selection: $vm.config.maxToolSteps) {
                        Text("10 步").tag(10)
                        Text("20 步").tag(20)
                        Text("50 步").tag(50)
                        Text("不限制").tag(0)
                    }
                    Picker("外观主题", selection: $vm.config.themeMode) {
                        Text("跟随系统").tag("auto")
                        Text("浅色").tag("light")
                        Text("深色").tag("dark")
                    }
                }

                Section("搜索、网页抓取与上下文压缩") {
                    Picker("默认搜索引擎", selection: $vm.config.contextOpt.searchEngine) {
                        Text("必应 Bing（国内直连）").tag("bing")
                        Text("百度 Baidu（国内直连）").tag("baidu")
                        Text("谷歌 Google（需代理）").tag("google")
                        Text("DuckDuckGo").tag("duckduckgo")
                        Text("自动回退").tag("auto")
                    }
                    Picker("网页抓取最大字符 (fetch_url)", selection: $vm.config.contextOpt.fetchMaxChars) {
                        Text("1500 字").tag(1500)
                        Text("3000 字").tag(3000)
                        Text("6000 字（推荐）").tag(6000)
                        Text("12000 字").tag(12000)
                        Text("24000 字").tag(24000)
                        Text("50000 字").tag(50000)
                        Text("不限制").tag(0)
                    }
                    Toggle("多轮自动压缩上下文", isOn: $vm.config.contextOpt.autoCompress)
                    Toggle("自动折叠历史旧工具输出", isOn: $vm.config.contextOpt.foldOldToolOutputs)
                    Picker("压缩策略", selection: $vm.config.contextOpt.strategy) {
                        Text("智能折叠 + 滚动摘要").tag("hybrid_summary")
                        Text("极速规则裁剪（零推理）").tag("prune_tools")
                    }
                    Picker("单次工具传入模型上限", selection: $vm.config.contextOpt.toolOutputMaxChars) {
                        Text("600 字").tag(600)
                        Text("1200 字").tag(1200)
                        Text("2400 字（推荐）").tag(2400)
                        Text("4800 字").tag(4800)
                        Text("8000 字").tag(8000)
                        Text("16000 字").tag(16000)
                        Text("24000 字").tag(24000)
                        Text("不限制").tag(0)
                    }
                    Picker("云端上下文预算", selection: $vm.config.contextOpt.cloudContextBudget) {
                        Text("16K tokens").tag(16000)
                        Text("32K tokens").tag(32000)
                        Text("64K tokens").tag(64000)
                        Text("128K tokens").tag(128000)
                    }
                    Button {
                        vm.saveConfig()
                        dismiss()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
                            vm.activeSheet = .localModels
                        }
                    } label: {
                        Label("前往「本地 GGUF 与内存智能分配」", systemImage: "memorychip")
                    }
                }

                Section("自定义系统提示词") {
                    TextEditor(text: $vm.config.systemPrompt)
                        .frame(height: 90)
                        .font(.system(size: 13))
                }

                Section("配置一键备份与恢复（兼容安卓版 JSON）") {
                    Button("一键复制全部配置 JSON") {
                        UIPasteboard.general.string = vm.exportBackupJSON()
                        statusAlert = "已复制全部配置 JSON 到剪贴板。"
                    }
                    ShareLink(item: vm.exportBackupJSON(), preview: SharePreview("iLykAgent-config.json")) {
                        Label("导出配置 JSON 文件", systemImage: "square.and.arrow.up")
                    }
                    Button("导入配置 JSON") {
                        importJSONText = UIPasteboard.general.string ?? ""
                        showImportSheet = true
                    }
                }

                Section("关于 iLykAgent") {
                    HStack {
                        Text("版本")
                        Spacer()
                        Text("iOS v1.3.0 (SwiftUI + llama.cpp Metal + Vision)")
                            .foregroundColor(palette.textMuted)
                    }
                    Button {
                        if let u = URL(string: "https://www.iLyk.top") { openURL(u) }
                    } label: {
                        HStack {
                            Text("个人网站")
                                .foregroundColor(palette.textPrimary)
                            Spacer()
                            Text("https://www.iLyk.top")
                                .foregroundColor(palette.accent)
                        }
                    }
                    Button {
                        if let u = URL(string: "https://github.com/iLyktop") { openURL(u) }
                    } label: {
                        HStack {
                            Text("GitHub")
                                .foregroundColor(palette.textPrimary)
                            Spacer()
                            Text("@iLyktop")
                                .foregroundColor(palette.accent)
                        }
                    }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("更多设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") {
                        vm.saveConfig()
                        dismiss()
                    }
                }
            }
            .sheet(isPresented: $showImportSheet) {
                NavigationStack {
                    VStack(spacing: 12) {
                        Text("粘贴导出的 JSON 配置（支持 iOS 与安卓版 iLykAgent 导出格式）：")
                            .font(.caption)
                            .foregroundColor(palette.textMuted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        TextEditor(text: $importJSONText)
                            .font(.system(size: 12, design: .monospaced))
                            .padding(6)
                            .background(palette.surfaceVariant)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                    .padding()
                    .navigationTitle("导入配置 JSON")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .topBarLeading) {
                            Button("取消") { showImportSheet = false }
                        }
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("导入") {
                                let res = vm.importBackupJSON(importJSONText)
                                statusAlert = res.1
                                showImportSheet = false
                            }
                        }
                    }
                }
            }
            .alert("提示", isPresented: Binding(get: { statusAlert != nil }, set: { if !$0 { statusAlert = nil } })) {
                Button("好的", role: .cancel) {}
            } message: {
                Text(statusAlert ?? "")
            }
        }
    }
}
