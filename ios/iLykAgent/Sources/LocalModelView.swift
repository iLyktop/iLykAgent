import SwiftUI
import UIKit
import UniformTypeIdentifiers

@MainActor
final class ModelDownloadManager: NSObject, ObservableObject, URLSessionDownloadDelegate {
    @Published var isDownloading = false
    @Published var progress: Double = 0
    @Published var statusText: String = ""
    @Published var errorText: String? = nil

    private var downloadTask: URLSessionDownloadTask?
    private let nameLock = NSLock()
    private nonisolated(unsafe) var _targetFileName: String = "model.gguf"
    private var onComplete: (() -> Void)?

    private nonisolated func getTargetName() -> String {
        nameLock.lock()
        defer { nameLock.unlock() }
        return _targetFileName
    }

    private func setTargetName(_ name: String) {
        nameLock.lock()
        defer { nameLock.unlock() }
        _targetFileName = name
    }

    func startDownload(urlString: String, customName: String, onComplete: @escaping () -> Void) {
        let trimmed = urlString.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed), trimmed.hasPrefix("http") else {
            errorText = "请输入有效的 http/https GGUF 下载直链"
            return
        }
        var name = customName.trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty {
            name = url.lastPathComponent
        }
        if !name.lowercased().hasSuffix(".gguf") {
            name += ".gguf"
        }
        setTargetName(name)
        self.onComplete = onComplete
        self.errorText = nil
        self.progress = 0
        self.isDownloading = true
        self.statusText = "正在连接下载 \(name)..."

        let session = URLSession(configuration: .default, delegate: self, delegateQueue: .main)
        let task = session.downloadTask(with: url)
        self.downloadTask = task
        task.resume()
    }

    func cancel() {
        downloadTask?.cancel()
        downloadTask = nil
        isDownloading = false
        statusText = "已取消下载"
    }

    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64, totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        Task { @MainActor in
            if totalBytesExpectedToWrite > 0 {
                let p = Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)
                self.progress = p
                let mbDone = Double(totalBytesWritten) / (1024 * 1024)
                let mbAll = Double(totalBytesExpectedToWrite) / (1024 * 1024)
                self.statusText = String(format: "正在下载 %.0f / %.0f MB (%.0f%%)", mbDone, mbAll, p * 100)
            } else {
                let mbDone = Double(totalBytesWritten) / (1024 * 1024)
                self.statusText = String(format: "已下载 %.0f MB...", mbDone)
            }
        }
    }

    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let fileName = getTargetName()
        let dest = StorageManager.shared.modelsRootURL.appendingPathComponent(fileName)
        do {
            if FileManager.default.fileExists(atPath: dest.path) {
                try FileManager.default.removeItem(at: dest)
            }
            try FileManager.default.moveItem(at: location, to: dest)
            Task { @MainActor in
                self.isDownloading = false
                self.progress = 1.0
                self.statusText = "下载完成：\(fileName)"
                self.onComplete?()
            }
        } catch {
            Task { @MainActor in
                self.isDownloading = false
                self.errorText = "保存模型失败：\(error.localizedDescription)"
            }
        }
    }

    nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let error = error else { return }
        Task { @MainActor in
            self.isDownloading = false
            if (error as NSError).code != NSURLErrorCancelled {
                self.errorText = "下载失败：\(error.localizedDescription)"
            }
        }
    }
}

struct GGUFDocumentPicker: UIViewControllerRepresentable {
    let onPick: (URL) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onPick: onPick)
    }

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        var types: [UTType] = []
        if let custom = UTType("top.ilyk.gguf") { types.append(custom) }
        if let ext = UTType(filenameExtension: "gguf") { types.append(ext) }
        types.append(contentsOf: [.data, .content, .item])
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: false)
        picker.allowsMultipleSelection = false
        picker.shouldShowFileExtensions = true
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let onPick: (URL) -> Void
        init(onPick: @escaping (URL) -> Void) { self.onPick = onPick }

        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            if let first = urls.first {
                onPick(first)
            }
        }
    }
}

struct LocalModelView: View {
    @ObservedObject var vm: AgentViewModel
    @ObservedObject private var engine = LocalLLMEngine.shared
    @StateObject private var downloader = ModelDownloadManager()
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette
    @Environment(\.openURL) private var openURL

    private enum LocalModalSheet: String, Identifiable {
        case picker
        case download
        var id: String { rawValue }
    }

    @State private var activeModal: LocalModalSheet? = nil
    @State private var isImporting = false
    @State private var downloadURL = ""
    @State private var downloadName = ""
    @State private var alertMessage: String? = nil

    var body: some View {
        NavigationStack {
            List {
                if isImporting {
                    Section {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("正在导入 GGUF 模型，请稍候...")
                                .font(.subheadline)
                                .foregroundColor(palette.textSecondary)
                        }
                    }
                }
                memorySection
                modelsListSection
                visionSection
                memoryTuningSection
                contextCompressionSection
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("本地 GGUF 模型与内存优化")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("扫描刷新") {
                        vm.refreshLocalModels()
                        engine.refreshMemory()
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") {
                        vm.saveConfig()
                        dismiss()
                    }
                }
            }
            .sheet(item: $activeModal) { modal in
                switch modal {
                case .picker:
                    GGUFDocumentPicker { url in
                        activeModal = nil
                        isImporting = true
                        Task.detached(priority: .userInitiated) {
                            do {
                                let imported = try StorageManager.shared.importLocalModel(from: url)
                                await MainActor.run {
                                    isImporting = false
                                    vm.refreshLocalModels()
                                    if vm.config.localLLM.autoMemoryTuning {
                                        applySmartRecommendation(for: imported)
                                    }
                                    let modeNote = imported.isExternalReference ? "（原位零复制引用，不占双份空间）" : "（已保存到 iLykAgent/models）"
                                    alertMessage = "导入成功：\(imported.fileName)（\(imported.sizeDisplay)）\n\(modeNote)"
                                }
                            } catch {
                                await MainActor.run {
                                    isImporting = false
                                    alertMessage = "导入失败：\(error.localizedDescription)\n建议直接用「文件」App 把 .gguf 移动到「我的 iPhone → iLykAgent → models」后点「扫描刷新」。"
                                }
                            }
                        }
                    }
                case .download:
                    NavigationStack {
                        Form {
                            Section("粘贴 .gguf 下载直链（支持 HuggingFace / 魔搭镜像）") {
                                TextField("https://.../model.gguf", text: $downloadURL)
                                    .textInputAutocapitalization(.never)
                                    .autocorrectionDisabled()
                                    .keyboardType(.URL)
                                TextField("保存文件名（可留空自动识别）", text: $downloadName)
                                    .textInputAutocapitalization(.never)
                                    .autocorrectionDisabled()
                            }
                            Section("iPhone 14 Pro (6GB 内存) 推荐规格") {
                                Text("• 首选 1.5B ~ 3B Q4_K_M（约 1.0 ~ 2.0 GB）：可稳定 4096 上下文 + 全 GPU 加速\n• 进阶 4B Q4_K_M（约 2.5 GB）：需开启 Q4_0 KV 缓存 + 精简工具集")
                                    .font(.caption)
                                    .foregroundColor(palette.textMuted)
                            }
                            if downloader.isDownloading {
                                Section("下载进度") {
                                    ProgressView(value: downloader.progress)
                                    Text(downloader.statusText).font(.caption)
                                    Button("取消下载", role: .destructive) { downloader.cancel() }
                                }
                            }
                            if let err = downloader.errorText {
                                Section {
                                    Text(err).font(.caption).foregroundColor(palette.danger)
                                }
                            }
                        }
                        .navigationTitle("链接下载 GGUF")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar {
                            ToolbarItem(placement: .topBarLeading) {
                                Button("关闭") { activeModal = nil }
                            }
                            ToolbarItem(placement: .topBarTrailing) {
                                Button("开始下载") {
                                    downloader.startDownload(urlString: downloadURL, customName: downloadName) {
                                        vm.refreshLocalModels()
                                        alertMessage = "模型下载完成！"
                                        activeModal = nil
                                    }
                                }
                                .disabled(downloader.isDownloading || downloadURL.trimmingCharacters(in: .whitespaces).isEmpty)
                            }
                        }
                    }
                }
            }
            .alert("提示", isPresented: Binding(get: { alertMessage != nil }, set: { if !$0 { alertMessage = nil } })) {
                Button("好的", role: .cancel) {}
            } message: {
                Text(alertMessage ?? "")
            }
            .onAppear {
                vm.refreshLocalModels()
                engine.refreshMemory()
            }
        }
    }

    // MARK: - Section 1: Live Memory Gauge
    private var memorySection: some View {
        Section("实时设备内存监控（防 iOS Jetsam 闪退）") {
            let snap = engine.memorySnapshot
            let usedRatio = snap.jetsamCeilingMB > 0 ? min(1.0, snap.appUsedMB / snap.jetsamCeilingMB) : 0
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(String(format: "设备总内存: %.1f GB", snap.totalGB))
                        .font(.system(size: 13, weight: .semibold))
                    Spacer()
                    Text(String(format: "可用安全余量: %.0f MB", snap.availableMB))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(snap.availableMB < 500 ? palette.danger : palette.ok)
                }
                ProgressView(value: usedRatio)
                    .tint(usedRatio > 0.8 ? palette.danger : (usedRatio > 0.6 ? palette.warn : palette.accent))
                HStack {
                    Text(String(format: "当前 App 占用: %.0f MB", snap.appUsedMB))
                    Spacer()
                    Text(String(format: "系统分配上限约: %.0f MB", snap.jetsamCeilingMB))
                }
                .font(.caption2)
                .foregroundColor(palette.textMuted)

                HStack(spacing: 8) {
                    Image(systemName: engine.loadedModelName != nil ? "bolt.fill" : "moon.zzz")
                        .foregroundColor(engine.loadedModelName != nil ? palette.ok : palette.textMuted)
                        .font(.caption)
                    Text(engine.statusNote)
                        .font(.caption)
                        .foregroundColor(palette.textSecondary)
                    Spacer()
                    if engine.lastTokensPerSec > 0 {
                        Text(String(format: "%.1f tok/s", engine.lastTokensPerSec))
                            .font(.caption2.monospacedDigit())
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(palette.okSoft)
                            .foregroundColor(palette.ok)
                            .clipShape(Capsule())
                    }
                }
            }
            .padding(.vertical, 4)

            if engine.loadedModelName != nil {
                Button(role: .destructive) {
                    engine.unload()
                } label: {
                    Label("立即卸载当前模型释放内存", systemImage: "memorychip")
                }
            }
        }
    }

    // MARK: - Section 2: GGUF Models List
    private var modelsListSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    Button {
                        vm.refreshLocalModels()
                        engine.refreshMemory()
                        alertMessage = "已扫描 models 目录：发现 \(vm.localModels.count) 个主模型、\(vm.localVisionProjectors.count) 个视觉投影 (mmproj) 文件。"
                    } label: {
                        Label("扫描 models", systemImage: "arrow.clockwise")
                            .font(.system(size: 12.5, weight: .semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(palette.accent)
                            .foregroundColor(.white)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)

                    Button {
                        openModelsFolderInFiles()
                    } label: {
                        Label("打开文件App", systemImage: "folder")
                            .font(.system(size: 12.5, weight: .semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(palette.surfaceVariant)
                            .foregroundColor(palette.textPrimary)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                }

                HStack(spacing: 8) {
                    Button {
                        activeModal = .download
                    } label: {
                        Label("直链下载", systemImage: "arrow.down.circle")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 7)
                            .background(palette.surfaceVariant)
                            .foregroundColor(palette.textSecondary)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)

                    Button {
                        activeModal = .picker
                    } label: {
                        Label("系统选择导入", systemImage: "square.and.arrow.down")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 7)
                            .background(palette.surfaceVariant)
                            .foregroundColor(palette.textSecondary)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                }

                Text("推荐方式：直接在「文件 → 我的 iPhone → iLykAgent → models」放入 .gguf 后点「扫描 models」（自签证书最稳、免重复复制）。")
                    .font(.caption2)
                    .foregroundColor(palette.textMuted)
            }
            .padding(.vertical, 2)

            if vm.localModels.isEmpty {
                Text("当前 models 目录暂无 .gguf 模型。")
                    .font(.caption)
                    .foregroundColor(palette.textMuted)
                    .padding(.vertical, 6)
            } else {
                ForEach(vm.localModels) { file in
                    let isSelected = vm.config.selectedModel?.isLocalGGUF == true && vm.config.selectedModel?.model == file.fileName
                    let rec = engine.recommend(for: file.sizeBytes, snapshot: engine.memorySnapshot)
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(file.fileName)
                                    .font(.system(size: 14, weight: .semibold))
                                    .lineLimit(2)
                                HStack(spacing: 6) {
                                    Text(file.sizeDisplay)
                                        .font(.caption2)
                                        .foregroundColor(palette.textMuted)
                                    if file.sizeBytes < 1024 * 1024 {
                                        Text("文件不完整")
                                            .font(.system(size: 10, weight: .bold))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(palette.danger.opacity(0.14))
                                            .foregroundColor(palette.danger)
                                            .clipShape(Capsule())
                                    } else {
                                        riskBadge(rec.riskLevel)
                                    }
                                    if file.isExternalReference {
                                        Text("原位引用")
                                            .font(.system(size: 10))
                                            .padding(.horizontal, 5)
                                            .padding(.vertical, 1)
                                            .background(palette.surfaceVariant)
                                            .foregroundColor(palette.textSecondary)
                                            .clipShape(Capsule())
                                    }
                                    if engine.loadedModelName == file.fileName {
                                        Text("已驻留内存")
                                            .font(.caption2)
                                            .foregroundColor(palette.ok)
                                    }
                                }
                            }
                            Spacer()
                            Button(isSelected ? "当前使用" : "选用") {
                                vm.config.selectedModel = ModelSelection(
                                    providerId: ModelSelection.localGGUFProviderId,
                                    model: file.fileName
                                )
                                if vm.config.localLLM.autoMemoryTuning {
                                    applySmartRecommendation(for: file)
                                }
                                vm.saveConfig()
                            }
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(isSelected ? palette.okSoft : palette.accentSoft)
                            .foregroundColor(isSelected ? palette.ok : palette.accent)
                            .clipShape(Capsule())
                            .buttonStyle(.plain)
                        }

                        Text(rec.reason)
                            .font(.caption2)
                            .foregroundColor(palette.textMuted)

                        HStack(spacing: 12) {
                            Button("按内存智能配参") {
                                engine.refreshMemory()
                                applySmartRecommendation(for: file)
                                alertMessage = "已按当前设备余量为 \(file.fileName) 写入推荐参数：\n上下文 \(vm.config.localLLM.contextLength)，KV=\(vm.config.localLLM.kvCacheType.uppercased())，GPU层数=\(vm.config.localLLM.gpuLayers)"
                            }
                            .font(.caption)
                            .buttonStyle(.borderless)

                            Button("预加载测试") {
                                Task {
                                    do {
                                        try await engine.loadModel(file: file, userConfig: vm.config.localLLM)
                                        alertMessage = "加载成功！\n\(engine.loadedModelDesc)\n实际上下文：\(engine.loadedContextLength) tokens"
                                    } catch {
                                        alertMessage = "加载失败：\(error.localizedDescription)"
                                    }
                                }
                            }
                            .font(.caption)
                            .buttonStyle(.borderless)
                            .disabled(engine.isLoadingModel)
                        }
                    }
                    .padding(.vertical, 4)
                    .swipeActions {
                        Button(role: .destructive) {
                            if engine.loadedModelName == file.fileName { engine.unload() }
                            StorageManager.shared.deleteLocalModel(file)
                            if isSelected { vm.config.selectedModel = nil; vm.saveConfig() }
                            vm.refreshLocalModels()
                        } label: {
                            Label(file.isExternalReference ? "移除引用" : "删除", systemImage: "trash")
                        }
                    }
                }
            }
        } header: {
            Text("本地模型列表 (\(vm.localModels.count))")
        }
    }

    private func openModelsFolderInFiles() {
        let rawPath = StorageManager.shared.modelsRootURL.path
        if let encoded = rawPath.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
           let url = URL(string: "shareddocuments://\(encoded)") {
            openURL(url)
        } else if let fallback = URL(string: "shareddocuments://") {
            openURL(fallback)
        }
    }

    // MARK: - Section 2.5: Local Multimodal Vision (mmproj)
    private var visionSection: some View {
        Section {
            Picker("本地识图模式", selection: $vm.config.localLLM.visionMode) {
                Text("关闭（0 内存占用）").tag("off")
                Text("按需加载（推荐·编完即释放）").tag("on_demand")
                Text("常驻内存（连发图最快）").tag("always_on")
            }
            .onChange(of: vm.config.localLLM.visionMode) { newVal in
                if newVal != "always_on" {
                    engine.unloadVision()
                }
                vm.saveConfig()
            }

            if vm.localVisionProjectors.isEmpty {
                VStack(alignment: .leading, spacing: 5) {
                    Text("尚未在 models 目录检测到视觉投影文件（mmproj*.gguf）。")
                        .font(.caption)
                        .foregroundColor(palette.textSecondary)
                    Text("将与主模型同架构的 mmproj*.gguf（例如 Gemma 4 E2B 的 mmproj-gemma-4-E2B-it-Q8_0.gguf 或 vision-Q8_0.gguf）放入「文件 → 我的 iPhone → iLykAgent → models」后点「扫描 models」即可。量化精度可与主模型混搭。")
                        .font(.caption2)
                        .foregroundColor(palette.textMuted)
                }
                .padding(.vertical, 2)
            } else {
                Picker("视觉投影文件 (mmproj)", selection: $vm.config.localLLM.selectedMmprojFile) {
                    Text("自动匹配当前主模型").tag("")
                    ForEach(vm.localVisionProjectors) { proj in
                        Text("\(proj.fileName) (\(proj.sizeDisplay))").tag(proj.fileName)
                    }
                }
                .onChange(of: vm.config.localLLM.selectedMmprojFile) { _ in
                    engine.unloadVision()
                    vm.saveConfig()
                }

                ForEach(vm.localVisionProjectors) { proj in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Image(systemName: "eye.fill")
                                    .font(.caption2)
                                    .foregroundColor(palette.accent)
                                Text(proj.fileName)
                                    .font(.system(size: 13, weight: .medium))
                                    .lineLimit(1)
                            }
                            HStack(spacing: 6) {
                                Text(proj.sizeDisplay)
                                    .font(.caption2)
                                    .foregroundColor(palette.textMuted)
                                if engine.loadedVisionName == proj.fileName {
                                    Text("视觉已常驻内存")
                                        .font(.caption2)
                                        .foregroundColor(palette.ok)
                                }
                            }
                        }
                        Spacer()
                    }
                    .swipeActions {
                        Button(role: .destructive) {
                            if engine.loadedVisionName == proj.fileName { engine.unloadVision() }
                            StorageManager.shared.deleteLocalModel(proj)
                            if vm.config.localLLM.selectedMmprojFile == proj.fileName {
                                vm.config.localLLM.selectedMmprojFile = ""
                                vm.saveConfig()
                            }
                            vm.refreshLocalModels()
                        } label: {
                            Label("删除", systemImage: "trash")
                        }
                    }
                }
            }

            if vm.config.localLLM.visionMode != "off" {
                Toggle("视觉编码器使用 Metal GPU 加速", isOn: $vm.config.localLLM.visionUseGPU)
                    .onChange(of: vm.config.localLLM.visionUseGPU) { _ in vm.saveConfig() }

                Picker("单图最大视觉 Token", selection: $vm.config.localLLM.visionMaxImageTokens) {
                    Text("256 tok（最省内存）").tag(256)
                    Text("512 tok（推荐平衡）").tag(512)
                    Text("1024 tok（高细节）").tag(1024)
                    Text("模型默认").tag(0)
                }
                .onChange(of: vm.config.localLLM.visionMaxImageTokens) { _ in vm.saveConfig() }

                Picker("发送前图片缩放上限", selection: $vm.config.localLLM.visionMaxImageEdge) {
                    Text("512 px（极速）").tag(512)
                    Text("768 px").tag(768)
                    Text("896 px（Gemma 4 推荐）").tag(896)
                    Text("1024 px（高清）").tag(1024)
                    Text("不缩放（原图）").tag(0)
                }
                .onChange(of: vm.config.localLLM.visionMaxImageEdge) { _ in vm.saveConfig() }
            }

            if engine.loadedVisionName != nil {
                Button(role: .destructive) {
                    engine.unloadVision()
                } label: {
                    Label("仅卸载视觉模块释放内存（保留主模型）", systemImage: "eye.slash")
                }
            }
        } header: {
            Text("本地视觉识图 · mmproj (\(vm.localVisionProjectors.count))")
        } footer: {
            Text("「按需加载」模式下：平时纯文本聊天完全不占视觉内存；只有发图时才临时加载 mmproj，图片编码完成立刻释放，6GB 机型也能稳跑。")
        }
    }

    // MARK: - Section 3: Smart Memory & Inference Knobs (All Editable)
    private var memoryTuningSection: some View {
        Section {
            Toggle("加载时自动按实时内存分配参数", isOn: $vm.config.localLLM.autoMemoryTuning)
            Toggle("收到系统内存警告时自动卸载模型", isOn: $vm.config.localLLM.autoUnloadOnMemoryWarning)

            Picker("上下文窗口 (n_ctx)", selection: $vm.config.localLLM.contextLength) {
                Text("1024（极限省内存）").tag(1024)
                Text("2048（极稳）").tag(2048)
                Text("3072（6GB 进阶）").tag(3072)
                Text("4096（推荐均衡）").tag(4096)
                Text("6144").tag(6144)
                Text("8192（长上下文）").tag(8192)
                Text("12288").tag(12288)
                Text("16384（高内存机型）").tag(16384)
            }

            Picker("KV 缓存量化（省内存神器）", selection: $vm.config.localLLM.kvCacheType) {
                Text("Q4_0（省 ~75% KV 内存）").tag("q4_0")
                Text("Q8_0（省 ~50%，精度几乎无损）").tag("q8_0")
                Text("F16（原始高精度，占内存大）").tag("f16")
            }

            Toggle("开启 Flash Attention（提速 + 省显存）", isOn: $vm.config.localLLM.flashAttention)

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Metal GPU 卸载层数")
                    Spacer()
                    Text(vm.config.localLLM.gpuLayers >= 99 ? "全部层 (99)" : "\(vm.config.localLLM.gpuLayers) 层")
                        .foregroundColor(palette.accent)
                        .font(.caption.monospacedDigit())
                }
                Slider(
                    value: Binding(
                        get: { Double(vm.config.localLLM.gpuLayers) },
                        set: { vm.config.localLLM.gpuLayers = Int($0.rounded()) }
                    ),
                    in: 0...99,
                    step: 1
                )
                HStack(spacing: 8) {
                    gpuPresetButton("纯CPU(0)", 0)
                    gpuPresetButton("16层", 16)
                    gpuPresetButton("24层", 24)
                    gpuPresetButton("32层", 32)
                    gpuPresetButton("全GPU(99)", 99)
                }
            }

            Picker("批处理大小 (n_batch)", selection: $vm.config.localLLM.batchSize) {
                Text("64（最省瞬时内存）").tag(64)
                Text("128").tag(128)
                Text("256（推荐）").tag(256)
                Text("512（Prefill 最快）").tag(512)
            }

            Picker("CPU 线程数", selection: $vm.config.localLLM.threads) {
                Text("自动").tag(0)
                Text("2 线程").tag(2)
                Text("4 线程").tag(4)
                Text("6 线程").tag(6)
            }

            Picker("单次最大生成 Token", selection: $vm.config.localLLM.maxPredictTokens) {
                Text("256").tag(256)
                Text("512").tag(512)
                Text("1024（推荐）").tag(1024)
                Text("2048").tag(2048)
                Text("4096").tag(4096)
            }

            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text("Temperature（温度）")
                    Spacer()
                    Text(String(format: "%.2f", vm.config.localLLM.temperature))
                        .font(.caption.monospacedDigit())
                        .foregroundColor(palette.textMuted)
                }
                Slider(value: $vm.config.localLLM.temperature, in: 0.0...1.5, step: 0.05)
            }

            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text("Top-P")
                    Spacer()
                    Text(String(format: "%.2f", vm.config.localLLM.topP))
                        .font(.caption.monospacedDigit())
                        .foregroundColor(palette.textMuted)
                }
                Slider(value: $vm.config.localLLM.topP, in: 0.5...1.0, step: 0.05)
            }

            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text("重复惩罚 (Repeat Penalty)")
                    Spacer()
                    Text(String(format: "%.2f", vm.config.localLLM.repeatPenalty))
                        .font(.caption.monospacedDigit())
                        .foregroundColor(palette.textMuted)
                }
                Slider(value: $vm.config.localLLM.repeatPenalty, in: 1.0...1.3, step: 0.02)
            }
        } header: {
            Text("内存分配与推理参数（全部可手动微调）")
        } footer: {
            Text("提示：若关闭「自动按实时内存分配参数」，则完全按你下方手动调节的数值加载模型；修改参数后下次推理或点「预加载测试」即刻生效。")
        }
    }

    // MARK: - Section 4: Context Compression, Search & Fetch Knobs (All Editable)
    private var contextCompressionSection: some View {
        Section {
            Picker("深度思考 (Thinking) 开关与等级", selection: $vm.config.thinkingLevel) {
                Text("关闭 (Off)").tag("off")
                Text("低 (Low)").tag("low")
                Text("中 (Medium)").tag("medium")
                Text("高 (High)").tag("high")
            }

            Picker("默认搜索引擎", selection: $vm.config.contextOpt.searchEngine) {
                Text("必应 Bing（国内直连推荐）").tag("bing")
                Text("百度 Baidu（国内直连）").tag("baidu")
                Text("谷歌 Google（需代理）").tag("google")
                Text("DuckDuckGo").tag("duckduckgo")
                Text("自动回退（必应→百度→DDG）").tag("auto")
            }

            Picker("网页抓取最大字符 (fetch_url)", selection: $vm.config.contextOpt.fetchMaxChars) {
                Text("1500 字（极省）").tag(1500)
                Text("3000 字").tag(3000)
                Text("6000 字（推荐）").tag(6000)
                Text("12000 字").tag(12000)
                Text("24000 字（16K 上下文）").tag(24000)
                Text("50000 字").tag(50000)
                Text("不限制（整页正文）").tag(0)
            }

            Toggle("启用多轮上下文自动压缩", isOn: $vm.config.contextOpt.autoCompress)

            Picker("压缩策略", selection: $vm.config.contextOpt.strategy) {
                Text("智能折叠 + 滚动摘要（推荐）").tag("hybrid_summary")
                Text("极速规则裁剪（零额外推理）").tag("prune_tools")
            }

            Picker("本地模型工具集模式", selection: $vm.config.contextOpt.localToolMode) {
                Text("精简核心 8 工具（含搜索/抓取/JS/SQL）").tag("compact")
                Text("全量 22 工具（需大上下文）").tag("full")
                Text("关闭工具（纯离线聊天）").tag("off")
            }

            Toggle("自动折叠历史旧工具长输出", isOn: $vm.config.contextOpt.foldOldToolOutputs)

            Picker("单次工具传入模型上限", selection: $vm.config.contextOpt.toolOutputMaxChars) {
                Text("600 字（极省）").tag(600)
                Text("1200 字").tag(1200)
                Text("2400 字（均衡推荐）").tag(2400)
                Text("4800 字").tag(4800)
                Text("8000 字").tag(8000)
                Text("16000 字").tag(16000)
                Text("24000 字").tag(24000)
                Text("不限制").tag(0)
            }

            Stepper("保留最近完整消息条数: \(vm.config.contextOpt.keepRecentMessages)", value: $vm.config.contextOpt.keepRecentMessages, in: 2...16)

            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text("触发压缩阈值")
                    Spacer()
                    Text("\(Int(vm.config.contextOpt.compressThresholdRatio * 100))% 上下文")
                        .font(.caption.monospacedDigit())
                        .foregroundColor(palette.accent)
                }
                Slider(value: $vm.config.contextOpt.compressThresholdRatio, in: 0.45...0.90, step: 0.05)
            }

            if vm.activeConversation != nil {
                Button {
                    Task {
                        let msg = await vm.compressActiveConversationNow()
                        alertMessage = msg
                    }
                } label: {
                    Label("立即压缩当前对话上下文", systemImage: "arrow.triangle.2.circlepath")
                }
            }
        } header: {
            Text("搜索、网页抓取与上下文压缩（全部可调）")
        } footer: {
            Text("说明：「网页抓取最大字符」控制 fetch_url 从网页抓回多少正文；「单次工具传入模型上限」控制实际喂给大模型的最大字符数。开启 16K 上下文时可将这两项调高。")
        }
    }

    private func applySmartRecommendation(for file: LocalModelFile) {
        let rec = engine.recommend(for: file.sizeBytes)
        vm.config.localLLM.contextLength = rec.contextLength
        vm.config.localLLM.gpuLayers = rec.gpuLayers
        vm.config.localLLM.kvCacheType = rec.kvCacheType
        vm.config.localLLM.flashAttention = rec.flashAttention
        vm.config.localLLM.batchSize = rec.batchSize
        vm.config.localLLM.threads = rec.threads
        vm.config.contextOpt.localToolMode = rec.localToolMode
        vm.config.contextOpt.toolOutputMaxChars = rec.toolOutputMaxChars
        vm.saveConfig()
    }

    private func riskBadge(_ level: String) -> some View {
        let (txt, color): (String, Color) = {
            switch level {
            case "safe": return ("推荐", palette.ok)
            case "tight": return ("内存较紧", palette.warn)
            default: return ("易闪退", palette.danger)
            }
        }()
        return Text(txt)
            .font(.system(size: 10, weight: .bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(color.opacity(0.14))
            .foregroundColor(color)
            .clipShape(Capsule())
    }

    private func gpuPresetButton(_ title: String, _ layers: Int) -> some View {
        let active = vm.config.localLLM.gpuLayers == layers
        return Button(title) {
            vm.config.localLLM.gpuLayers = layers
            vm.config.localLLM.autoMemoryTuning = false
        }
        .font(.system(size: 10.5, weight: .medium))
        .padding(.horizontal, 7)
        .padding(.vertical, 4)
        .background(active ? palette.accent : palette.surfaceVariant)
        .foregroundColor(active ? .white : palette.textSecondary)
        .clipShape(Capsule())
        .buttonStyle(.plain)
    }
}
