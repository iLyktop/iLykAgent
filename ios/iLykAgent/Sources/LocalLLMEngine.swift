import Foundation
import Darwin
import UIKit
import llama

@_silgen_name("os_proc_available_memory")
private func c_os_proc_available_memory() -> Int

struct DeviceMemorySnapshot {
    let totalBytes: UInt64
    let appUsedBytes: UInt64
    let availableHeadroomBytes: UInt64

    var totalGB: Double { Double(totalBytes) / (1024.0 * 1024.0 * 1024.0) }
    var appUsedMB: Double { Double(appUsedBytes) / (1024.0 * 1024.0) }
    var availableMB: Double { Double(availableHeadroomBytes) / (1024.0 * 1024.0) }
    var jetsamCeilingMB: Double { appUsedMB + availableMB }

    static func current() -> DeviceMemorySnapshot {
        let total = ProcessInfo.processInfo.physicalMemory
        let avail = UInt64(max(0, c_os_proc_available_memory()))

        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size) / 4
        let kerr: kern_return_t = withUnsafeMutablePointer(to: &info) { ptr in
            ptr.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { intPtr in
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), intPtr, &count)
            }
        }
        let used: UInt64 = (kerr == KERN_SUCCESS) ? info.phys_footprint : 0
        return DeviceMemorySnapshot(totalBytes: total, appUsedBytes: used, availableHeadroomBytes: avail)
    }
}

struct SmartMemoryRecommendation {
    let contextLength: Int
    let gpuLayers: Int
    let kvCacheType: String
    let flashAttention: Bool
    let batchSize: Int
    let threads: Int
    let localToolMode: String
    let toolOutputMaxChars: Int
    let riskLevel: String // safe | tight | high_risk
    let reason: String
}

private final class LlamaWorkerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var _cancelled = false
    private var _backendInit = false

    var isCancelled: Bool {
        get { lock.lock(); defer { lock.unlock() }; return _cancelled }
        set { lock.lock(); defer { lock.unlock() }; _cancelled = newValue }
    }

    func ensureBackendInitialized() {
        lock.lock()
        defer { lock.unlock() }
        if !_backendInit {
            llama_backend_init()
            _backendInit = true
        }
    }
}

@MainActor
final class LocalLLMEngine: ObservableObject {
    static let shared = LocalLLMEngine()

    @Published var loadedModelName: String? = nil
    @Published var loadedModelDesc: String = ""
    @Published var loadedContextLength: Int = 0
    @Published var isLoadingModel: Bool = false
    @Published var lastTokensPerSec: Double = 0
    @Published var lastPromptTokens: Int = 0
    @Published var memorySnapshot: DeviceMemorySnapshot = .current()
    @Published var statusNote: String = "未加载本地模型"

    private var modelPtr: OpaquePointer? = nil
    private var ctxPtr: OpaquePointer? = nil
    private var activeScopedURL: URL? = nil
    private var loadedConfigHash: String = ""
    private let workerBox = LlamaWorkerBox()
    private let workerQueue = DispatchQueue(label: "top.ilyk.iLykAgent.llama", qos: .userInitiated)
    private var memObserver: NSObjectProtocol?

    private init() {
        memObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.refreshMemory()
                let autoUnload = StorageManager.shared.loadConfig().localLLM.autoUnloadOnMemoryWarning
                if autoUnload && self?.loadedModelName != nil {
                    self?.unload()
                    self?.statusNote = "收到系统内存警告，已自动卸载模型防止闪退"
                }
            }
        }
    }

    func refreshMemory() {
        memorySnapshot = .current()
    }

    /// Pure helper: compute optimal settings for a GGUF file without mutating @Published state.
    func recommend(for modelSizeBytes: Int64, snapshot: DeviceMemorySnapshot? = nil) -> SmartMemoryRecommendation {
        let snap = snapshot ?? memorySnapshot
        let effectiveCeilingMB = snap.availableMB + (loadedModelName != nil ? snap.appUsedMB * 0.75 : 0)
        let modelMB = Double(modelSizeBytes) / (1024.0 * 1024.0)
        let headroomMB = effectiveCeilingMB - (modelMB * 1.12)
        let cpuCount = max(2, min(6, ProcessInfo.processInfo.activeProcessorCount - 2))

        if headroomMB < 220 {
            return SmartMemoryRecommendation(
                contextLength: 2048,
                gpuLayers: 16,
                kvCacheType: "q4_0",
                flashAttention: true,
                batchSize: 128,
                threads: cpuCount,
                localToolMode: "compact",
                toolOutputMaxChars: 1200,
                riskLevel: "high_risk",
                reason: String(format: "模型约 %.0fMB，当前安全上限约 %.0fMB，剩余余量极小。建议换 1.5B~3B Q4_K_M，或降低 GPU 层数 + 开启 Q4_0 KV 缓存。", modelMB, effectiveCeilingMB)
            )
        } else if headroomMB < 680 {
            return SmartMemoryRecommendation(
                contextLength: 3072,
                gpuLayers: 99,
                kvCacheType: "q4_0",
                flashAttention: true,
                batchSize: 128,
                threads: cpuCount,
                localToolMode: "compact",
                toolOutputMaxChars: 1200,
                riskLevel: "tight",
                reason: String(format: "检测到 %.1fGB 设备（可用余量约 %.0fMB）。已自动启用 Q4_0 KV 量化 + FlashAttention + 精简 8 工具集（含搜索），确保多轮调用不闪退。", snap.totalGB, headroomMB)
            )
        } else if headroomMB < 1400 {
            return SmartMemoryRecommendation(
                contextLength: 4096,
                gpuLayers: 99,
                kvCacheType: "q8_0",
                flashAttention: true,
                batchSize: 256,
                threads: cpuCount,
                localToolMode: "compact",
                toolOutputMaxChars: 2400,
                riskLevel: "safe",
                reason: String(format: "内存宽裕（余量约 %.0fMB）。已启用全层 Metal GPU 加速 + Q8_0 KV 缓存 + 4096 上下文。", headroomMB)
            )
        } else {
            return SmartMemoryRecommendation(
                contextLength: 8192,
                gpuLayers: 99,
                kvCacheType: "q8_0",
                flashAttention: true,
                batchSize: 512,
                threads: cpuCount,
                localToolMode: "compact",
                toolOutputMaxChars: 4800,
                riskLevel: "safe",
                reason: String(format: "内存非常充裕（余量约 %.0fMB）。已分配 8192 上下文 + 全层 Metal GPU 加速 + Q8_0 KV 缓存。", headroomMB)
            )
        }
    }

    func effectiveConfig(for model: LocalModelFile, userConfig: LocalLLMConfig) -> LocalLLMConfig {
        if !userConfig.autoMemoryTuning {
            return userConfig
        }
        let rec = recommend(for: model.sizeBytes, snapshot: DeviceMemorySnapshot.current())
        var cfg = userConfig
        cfg.contextLength = rec.contextLength
        cfg.gpuLayers = rec.gpuLayers
        cfg.kvCacheType = rec.kvCacheType
        cfg.flashAttention = rec.flashAttention
        cfg.batchSize = rec.batchSize
        cfg.threads = rec.threads
        return cfg
    }

    func loadModel(file: LocalModelFile, userConfig: LocalLLMConfig) async throws {
        let eff = effectiveConfig(for: file, userConfig: userConfig)
        let hash = "\(file.fileName)|\(eff.contextLength)|\(eff.gpuLayers)|\(eff.kvCacheType)|\(eff.flashAttention)|\(eff.batchSize)|\(eff.threads)"
        if loadedModelName == file.fileName && loadedConfigHash == hash && modelPtr != nil && ctxPtr != nil {
            refreshMemory()
            return
        }

        unload()
        isLoadingModel = true
        statusNote = "正在加载 \(file.fileName)..."
        defer {
            isLoadingModel = false
            refreshMemory()
        }

        // Resolve external security-scoped URL if needed and keep permission open while model is loaded
        var targetURL = file.url
        if let bm = file.bookmarkData {
            var stale = false
            if let resolved = try? URL(resolvingBookmarkData: bm, options: [], relativeTo: nil, bookmarkDataIsStale: &stale) {
                targetURL = resolved
            }
        }
        var didStartScope = false
        if file.isExternalReference {
            didStartScope = targetURL.startAccessingSecurityScopedResource()
        }

        let path = targetURL.path
        let box = self.workerBox
        do {
            let result: (OpaquePointer, OpaquePointer, String, Int) = try await withCheckedThrowingContinuation { cont in
                workerQueue.async {
                    box.ensureBackendInitialized()

                    var mparams = llama_model_default_params()
                    mparams.n_gpu_layers = eff.gpuLayers >= 99 ? -1 : Int32(max(0, eff.gpuLayers))

                    guard let m = llama_model_load_from_file(path, mparams) else {
                        cont.resume(throwing: NSError(domain: "LocalLLM", code: 1, userInfo: [NSLocalizedDescriptionKey: "模型加载失败，可能是 GGUF 文件损坏、权限失效或内存不足"]))
                        return
                    }

                    var cparams = llama_context_default_params()
                    cparams.n_ctx = UInt32(max(512, eff.contextLength))
                    cparams.n_batch = UInt32(max(64, min(eff.batchSize, eff.contextLength)))
                    cparams.n_ubatch = cparams.n_batch
                    let nThreads = eff.threads > 0 ? Int32(eff.threads) : Int32(max(2, min(6, ProcessInfo.processInfo.activeProcessorCount - 2)))
                    cparams.n_threads = nThreads
                    cparams.n_threads_batch = nThreads
                    cparams.flash_attn_type = eff.flashAttention ? LLAMA_FLASH_ATTN_TYPE_ENABLED : LLAMA_FLASH_ATTN_TYPE_DISABLED
                    cparams.offload_kqv = eff.gpuLayers > 0

                    let kvType: ggml_type
                    switch eff.kvCacheType {
                    case "q4_0": kvType = GGML_TYPE_Q4_0
                    case "f16": kvType = GGML_TYPE_F16
                    default: kvType = GGML_TYPE_Q8_0
                    }
                    cparams.type_k = kvType
                    cparams.type_v = kvType

                    guard let c = llama_init_from_model(m, cparams) else {
                        llama_model_free(m)
                        cont.resume(throwing: NSError(domain: "LocalLLM", code: 2, userInfo: [NSLocalizedDescriptionKey: "创建上下文失败（n_ctx=\(eff.contextLength)），请调小上下文或改为 Q4_0 KV 缓存"]))
                        return
                    }

                    var descBuf = [CChar](repeating: 0, count: 256)
                    let len = llama_model_desc(m, &descBuf, descBuf.count)
                    let desc = len > 0 ? String(cString: descBuf) : file.fileName
                    let actualCtx = Int(llama_n_ctx(c))
                    cont.resume(returning: (m, c, desc, actualCtx))
                }
            }

            self.modelPtr = result.0
            self.ctxPtr = result.1
            self.activeScopedURL = didStartScope ? targetURL : nil
            self.loadedModelName = file.fileName
            self.loadedModelDesc = result.2
            self.loadedContextLength = result.3
            self.loadedConfigHash = hash
            self.statusNote = "已就绪：\(file.fileName)（ctx=\(result.3)）"
        } catch {
            if didStartScope { targetURL.stopAccessingSecurityScopedResource() }
            throw error
        }
    }

    func unload() {
        workerBox.isCancelled = true
        let m = modelPtr
        let c = ctxPtr
        let scopedURL = activeScopedURL
        modelPtr = nil
        ctxPtr = nil
        activeScopedURL = nil
        loadedModelName = nil
        loadedModelDesc = ""
        loadedContextLength = 0
        loadedConfigHash = ""
        workerQueue.async {
            if let c = c { llama_free(c) }
            if let m = m { llama_model_free(m) }
            if let scopedURL = scopedURL {
                DispatchQueue.main.async {
                    scopedURL.stopAccessingSecurityScopedResource()
                }
            }
        }
        statusNote = "模型已卸载，内存已释放"
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
            self?.refreshMemory()
        }
    }

    func cancelCurrentGeneration() {
        workerBox.isCancelled = true
    }

    func streamGenerate(
        modelFile: LocalModelFile,
        messages: [ChatMessage],
        systemPrompt: String,
        enableTools: Bool,
        localToolMode: String,
        thinkingLevel: String = "medium",
        userConfig: LocalLLMConfig,
        onDelta: @escaping @MainActor (String, String, Double) -> Void
    ) async throws -> StreamResult {
        try await loadModel(file: modelFile, userConfig: userConfig)
        guard let model = modelPtr, let ctx = ctxPtr else {
            throw NSError(domain: "LocalLLM", code: 3, userInfo: [NSLocalizedDescriptionKey: "本地模型未就绪"])
        }

        let box = self.workerBox
        box.isCancelled = false
        let eff = effectiveConfig(for: modelFile, userConfig: userConfig)
        let isGemma4 = Self.isGemma4Model(model: model)
        var sysParts: [String] = [systemPrompt]
        switch thinkingLevel {
        case "off":
            if !isGemma4 {
                sysParts.append("/no_think\n请直接给出最终回答，不要输出思考过程。")
            } else {
                sysParts.append("请直接给出最终回答，不要输出思考过程。")
            }
        case "low":
            sysParts.append("请简短思考核心要点后尽快作答。")
        case "high":
            sysParts.append("请在作答或调用工具前进行充分、严谨的分步推理。")
        default:
            break
        }
        if enableTools && localToolMode != "off" {
            sysParts.append(ToolEngine.localToolsPrompt(mode: localToolMode))
        }
        let fullSystem = sysParts.joined(separator: "\n\n")

        let chatPairs = Self.buildChatPairs(systemPrompt: fullSystem, messages: messages)
        let maxPredict = max(64, eff.maxPredictTokens)
        let nBatch = max(64, eff.batchSize)

        return try await withCheckedThrowingContinuation { cont in
            workerQueue.async { [weak self] in
                if let mem = llama_get_memory(ctx) {
                    llama_memory_clear(mem, true)
                }

                let prompt = Self.formatPrompt(model: model, pairs: chatPairs, thinkingLevel: thinkingLevel)
                guard let vocab = llama_model_get_vocab(model) else {
                    cont.resume(throwing: NSError(domain: "LocalLLM", code: 4, userInfo: [NSLocalizedDescriptionKey: "无法读取词表"]))
                    return
                }

                var tokens = Self.tokenize(vocab: vocab, text: prompt)
                let ctxLimit = Int(llama_n_ctx(ctx))
                let maxPromptTokens = max(128, ctxLimit - min(maxPredict, ctxLimit / 3))
                if tokens.count > maxPromptTokens {
                    let headKeep = min(384, maxPromptTokens / 3)
                    let tailKeep = maxPromptTokens - headKeep
                    tokens = Array(tokens.prefix(headKeep)) + Array(tokens.suffix(tailKeep))
                }

                let promptCount = tokens.count
                Task { @MainActor in
                    self?.lastPromptTokens = promptCount
                }

                guard let batch = llama_batch_ext_init(ctx) else {
                    cont.resume(throwing: NSError(domain: "LocalLLM", code: 5, userInfo: [NSLocalizedDescriptionKey: "初始化批处理失败"]))
                    return
                }
                defer { llama_batch_ext_free(batch) }

                // Prefill prompt in chunks of nBatch
                var offset = 0
                while offset < tokens.count {
                    if box.isCancelled {
                        cont.resume(throwing: CancellationError())
                        return
                    }
                    let end = min(offset + nBatch, tokens.count)
                    llama_batch_ext_clear(batch)
                    for i in offset..<end {
                        let idx = llama_batch_ext_add_token(batch, 0, tokens[i])
                        var pos = llama_pos(i)
                        llama_batch_ext_set_pos(batch, idx, &pos)
                        if i == tokens.count - 1 {
                            llama_batch_ext_set_output_logits(batch, idx, true)
                        }
                    }
                    let rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch)
                    if rc != 0 {
                        cont.resume(throwing: NSError(domain: "LocalLLM", code: Int(rc), userInfo: [NSLocalizedDescriptionKey: "Prefill 推理失败 (code=\(rc))"]))
                        return
                    }
                    offset = end
                }

                // Setup sampler chain
                let sparams = llama_sampler_chain_default_params()
                guard let sampler = llama_sampler_chain_init(sparams) else {
                    cont.resume(throwing: NSError(domain: "LocalLLM", code: 6, userInfo: [NSLocalizedDescriptionKey: "采样器初始化失败"]))
                    return
                }
                defer { llama_sampler_free(sampler) }

                if eff.repeatPenalty > 1.001 {
                    let nVocab = llama_vocab_n_tokens(vocab)
                    llama_sampler_chain_add(sampler, llama_sampler_init_penalties(nVocab, 64, Float(eff.repeatPenalty), 0.0, 0.0))
                }
                if eff.topK > 0 {
                    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(Int32(eff.topK)))
                }
                llama_sampler_chain_add(sampler, llama_sampler_init_top_p(Float(eff.topP), 1))
                if eff.temperature <= 0.01 {
                    llama_sampler_chain_add(sampler, llama_sampler_init_greedy())
                } else {
                    llama_sampler_chain_add(sampler, llama_sampler_init_temp(Float(eff.temperature)))
                    llama_sampler_chain_add(sampler, llama_sampler_init_dist(UInt32.random(in: 1...UInt32.max)))
                }

                var outputBytes = Data()
                var generated = 0
                var curPos = tokens.count
                let genStart = Date()
                var lastEmit = Date.distantPast

                while generated < maxPredict && curPos < ctxLimit - 2 {
                    if box.isCancelled {
                        break
                    }
                    let newTok = llama_sampler_sample(sampler, ctx, -1)
                    if llama_vocab_is_eog(vocab, newTok) {
                        break
                    }

                    let piece = Self.tokenToData(vocab: vocab, token: newTok)
                    outputBytes.append(piece)
                    generated += 1

                    let now = Date()
                    if now.timeIntervalSince(lastEmit) >= 0.08 {
                        lastEmit = now
                        let elapsed = max(0.05, now.timeIntervalSince(genStart))
                        let tps = Double(generated) / elapsed
                        let partial = String(decoding: outputBytes, as: UTF8.self)
                        let cleanPartial = Self.stripToolCallTagsForDisplay(partial)
                        Task { @MainActor in
                            self?.lastTokensPerSec = tps
                            onDelta(cleanPartial, "", tps)
                        }
                    }

                    llama_batch_ext_clear(batch)
                    let idx = llama_batch_ext_add_token(batch, 0, newTok)
                    var pos = llama_pos(curPos)
                    llama_batch_ext_set_pos(batch, idx, &pos)
                    llama_batch_ext_set_output_logits(batch, idx, true)
                    let rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch)
                    if rc != 0 { break }
                    curPos += 1
                }

                let elapsed = max(0.05, Date().timeIntervalSince(genStart))
                let finalTps = Double(generated) / elapsed
                let fullText = String(decoding: outputBytes, as: UTF8.self)
                let parsed = Self.parseLocalToolCalls(from: fullText)

                Task { @MainActor in
                    self?.lastTokensPerSec = finalTps
                    self?.refreshMemory()
                    onDelta(parsed.cleanText, "", finalTps)
                }

                let streamResult = StreamResult(
                    text: parsed.cleanText,
                    thinking: "",
                    toolCalls: enableTools && localToolMode != "off" ? parsed.calls : []
                )
                cont.resume(returning: streamResult)
            }
        }
    }

    // MARK: - Prompt & Tokenization Helpers
    private static func isGemma4Model(model: OpaquePointer) -> Bool {
        if let tmplPtr = llama_model_chat_template(model, nil) {
            let tmpl = String(cString: tmplPtr)
            if tmpl.contains("<|turn>") || tmpl.contains("<|think|>") {
                return true
            }
        }
        return false
    }

    private static func buildChatPairs(systemPrompt: String, messages: [ChatMessage]) -> [(role: String, content: String)] {
        var pairs: [(String, String)] = []
        if !systemPrompt.isEmpty {
            pairs.append(("system", systemPrompt))
        }
        for m in messages {
            switch m.role {
            case "user":
                var txt = m.content
                for att in m.attachments {
                    if let t = att.text { txt += "\n\n[附件 \(att.name)]:\n\(t)" }
                }
                pairs.append(("user", txt))
            case "assistant":
                var txt = m.content
                if !m.toolCalls.isEmpty {
                    let callsStr = m.toolCalls.map { tc in
                        "<tool_call>{\"name\":\"\(tc.name)\",\"arguments\":\(tc.argumentsJson)}</tool_call>"
                    }.joined(separator: "\n")
                    txt = txt.isEmpty ? callsStr : "\(txt)\n\(callsStr)"
                }
                if !txt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    pairs.append(("assistant", txt))
                }
            case "tool":
                let name = m.toolName ?? "tool"
                let toolMsg = """
                <tool_response name="\(name)">
                \(m.content)
                </tool_response>
                请根据上述工具结果继续回答用户问题：若信息已足够请直接用清晰中文总结；若需查看正文详情可挑 1 个最相关链接调用 fetch_url。不要输出空白。
                """
                pairs.append(("user", toolMsg))
            default:
                break
            }
        }
        return pairs
    }

    private static func formatPrompt(model: OpaquePointer, pairs: [(role: String, content: String)], thinkingLevel: String) -> String {
        // Native Gemma 4 chat template with explicit <|think|> toggle so Gemma 4 properly activates/disables <|channel>thought...<channel|>
        if isGemma4Model(model: model) {
            var s = ""
            let enableThink = thinkingLevel != "off"
            var injectedThink = false
            for p in pairs {
                switch p.role {
                case "system":
                    let prefix = enableThink ? "<|think|>\n" : ""
                    s += "<|turn>system\n\(prefix)\(p.content)<turn|>\n"
                    injectedThink = true
                case "assistant":
                    s += "<|turn>model\n\(p.content)<turn|>\n"
                default:
                    if !injectedThink && enableThink {
                        s += "<|turn>system\n<|think|><turn|>\n"
                        injectedThink = true
                    }
                    s += "<|turn>user\n\(p.content)<turn|>\n"
                }
            }
            s += "<|turn>model\n"
            return s
        }

        let tmplPtr = llama_model_chat_template(model, nil)
        var cStrings: [UnsafeMutablePointer<CChar>] = []
        var cMsgs: [llama_chat_message] = []
        for p in pairs {
            let rPtr = strdup(p.role)!
            let cPtr = strdup(p.content)!
            cStrings.append(rPtr)
            cStrings.append(cPtr)
            cMsgs.append(llama_chat_message(role: rPtr, content: cPtr))
        }
        defer {
            for ptr in cStrings { free(ptr) }
        }

        if let tmplPtr = tmplPtr {
            let needed = cMsgs.withUnsafeBufferPointer { buf -> Int32 in
                llama_chat_apply_template(tmplPtr, buf.baseAddress, buf.count, true, nil, 0)
            }
            if needed > 0 {
                var outBuf = [CChar](repeating: 0, count: Int(needed) + 16)
                let written = cMsgs.withUnsafeBufferPointer { buf -> Int32 in
                    llama_chat_apply_template(tmplPtr, buf.baseAddress, buf.count, true, &outBuf, Int32(outBuf.count))
                }
                if written > 0 {
                    return String(cString: outBuf)
                }
            }
        }

        // ChatML fallback (works well for Qwen / Yi / Hermes / generic GGUFs)
        var s = ""
        for p in pairs {
            s += "<|im_start|>\(p.role)\n\(p.content)<|im_end|>\n"
        }
        s += "<|im_start|>assistant\n"
        return s
    }

    private static func tokenize(vocab: OpaquePointer, text: String) -> [llama_token] {
        let utf8Count = text.utf8.count
        let maxTokens = utf8Count + 16
        var tokens = [llama_token](repeating: 0, count: maxTokens)
        let n = text.withCString { cStr in
            llama_tokenize(vocab, cStr, Int32(utf8Count), &tokens, Int32(maxTokens), true, true)
        }
        if n < 0 {
            let needed = Int(-n) + 8
            var bigger = [llama_token](repeating: 0, count: needed)
            let n2 = text.withCString { cStr in
                llama_tokenize(vocab, cStr, Int32(utf8Count), &bigger, Int32(needed), true, true)
            }
            return n2 > 0 ? Array(bigger.prefix(Int(n2))) : []
        }
        return Array(tokens.prefix(Int(n)))
    }

    private static func tokenToData(vocab: OpaquePointer, token: llama_token) -> Data {
        var buf = [CChar](repeating: 0, count: 64)
        let n = llama_token_to_piece(vocab, token, &buf, Int32(buf.count), 0, true)
        if n < 0 {
            let needed = Int(-n) + 4
            var big = [CChar](repeating: 0, count: needed)
            let n2 = llama_token_to_piece(vocab, token, &big, Int32(needed), 0, true)
            if n2 > 0 {
                return Data(bytes: big, count: Int(n2))
            }
            return Data()
        }
        return n > 0 ? Data(bytes: buf, count: Int(n)) : Data()
    }

    private static func stripToolCallTagsForDisplay(_ raw: String) -> String {
        var s = raw
        if let idx = s.range(of: "<tool_call>", options: .caseInsensitive) {
            s = String(s[..<idx.lowerBound])
        }
        for stop in ["<|im_end|>", "<|eot_id|>", "<end_of_turn>", "<|turn>", "<turn|>", "</s>", "<eos>"] {
            s = s.replacingOccurrences(of: stop, with: "")
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Parses `<tool_call>{...}</tool_call>` or fenced ```tool_call blocks emitted by Qwen/Hermes/Llama/Gemma models.
    private static func parseLocalToolCalls(from raw: String) -> (cleanText: String, calls: [RawToolCall]) {
        var calls: [RawToolCall] = []
        var clean = raw

        let patterns = [
            #"<tool_call>\s*(\{[\s\S]*?\})\s*</tool_call>"#,
            #"```(?:tool_call|json)\s*(\{\s*"name"\s*:[\s\S]*?\})\s*```"#
        ]

        for pat in patterns {
            guard let regex = try? NSRegularExpression(pattern: pat, options: [.caseInsensitive]) else { continue }
            let ns = clean as NSString
            let matches = regex.matches(in: clean, range: NSRange(location: 0, length: ns.length))
            // Only strip ranges that actually decoded into a valid tool call so failed parses never vanish into an empty bubble
            var matchedRangesToRemove: [NSRange] = []
            for m in matches {
                if m.numberOfRanges > 1 {
                    let jsonStr = ns.substring(with: m.range(at: 1))
                    if let call = decodeToolCallJSON(jsonStr) {
                        calls.append(call)
                        matchedRangesToRemove.append(m.range)
                    }
                }
            }
            for r in matchedRangesToRemove.reversed() {
                if let swiftRange = Range(r, in: clean) {
                    clean.removeSubrange(swiftRange)
                }
            }
        }

        for stop in ["<|im_end|>", "<|eot_id|>", "<end_of_turn>", "<|turn>", "<turn|>", "</s>", "<eos>"] {
            clean = clean.replacingOccurrences(of: stop, with: "")
        }

        return (clean.trimmingCharacters(in: .whitespacesAndNewlines), calls)
    }

    private static func decodeToolCallJSON(_ raw: String) -> RawToolCall? {
        let candidates = [
            raw,
            raw
                .replacingOccurrences(of: "“", with: "\"")
                .replacingOccurrences(of: "”", with: "\"")
                .replacingOccurrences(of: "‘", with: "'")
                .replacingOccurrences(of: "’", with: "'")
                .replacingOccurrences(of: #",\s*([}\]])"#, with: "$1", options: .regularExpression)
        ]

        for cand in candidates {
            guard let data = cand.data(using: .utf8),
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let name = obj["name"] as? String, !name.isEmpty else {
                continue
            }
            let argsObj = obj["arguments"] ?? obj["parameters"] ?? [String: Any]()
            let argsJson: String
            if let s = argsObj as? String {
                argsJson = s
            } else if let d = try? JSONSerialization.data(withJSONObject: argsObj),
                      let s = String(data: d, encoding: .utf8) {
                argsJson = s
            } else {
                argsJson = "{}"
            }
            return RawToolCall(id: "local_\(UUID().uuidString.prefix(8))", name: name, argumentsJson: argsJson)
        }
        return nil
    }
}
