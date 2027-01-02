import Foundation

struct ProviderItem: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var name: String = ""
    var format: String = "openai" // openai | anthropic | image
    var baseUrl: String = ""
    var apiKey: String = ""
    var models: [String] = []
    var createdAt: Double = Date().timeIntervalSince1970 * 1000

    enum CodingKeys: String, CodingKey {
        case id, name, format, models
        case baseUrl = "base_url"
        case apiKey = "api_key"
        case createdAt = "created_at"
    }

    init(id: String = UUID().uuidString,
         name: String = "",
         format: String = "openai",
         baseUrl: String = "",
         apiKey: String = "",
         models: [String] = [],
         createdAt: Double = Date().timeIntervalSince1970 * 1000) {
        self.id = id
        self.name = name
        self.format = format
        self.baseUrl = baseUrl
        self.apiKey = apiKey
        self.models = models
        self.createdAt = createdAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        name = (try? c.decode(String.self, forKey: .name)) ?? ""
        format = (try? c.decode(String.self, forKey: .format)) ?? "openai"
        baseUrl = (try? c.decode(String.self, forKey: .baseUrl)) ?? ""
        apiKey = (try? c.decode(String.self, forKey: .apiKey)) ?? ""
        models = (try? c.decode([String].self, forKey: .models)) ?? []
        createdAt = (try? c.decode(Double.self, forKey: .createdAt)) ?? (Date().timeIntervalSince1970 * 1000)
    }
}

struct ModelSelection: Codable, Equatable {
    var providerId: String
    var model: String

    static let localGGUFProviderId = "__local_gguf__"

    var isLocalGGUF: Bool { providerId == Self.localGGUFProviderId }
    var key: String { "\(providerId)|||\(model)" }
}

struct LocalLLMConfig: Codable, Equatable {
    var autoMemoryTuning: Bool = true
    var contextLength: Int = 4096          // 1024..16384
    var gpuLayers: Int = 99                // 0..99 (Metal offload; 99 = all layers)
    var kvCacheType: String = "q8_0"       // f16 | q8_0 | q4_0
    var flashAttention: Bool = true
    var batchSize: Int = 256               // 64 | 128 | 256 | 512
    var threads: Int = 0                   // 0 = auto
    var temperature: Double = 0.65
    var topP: Double = 0.90
    var topK: Int = 40
    var repeatPenalty: Double = 1.08
    var maxPredictTokens: Int = 1024
    var autoUnloadOnMemoryWarning: Bool = true
    // Multimodal Vision (mmproj) — optional & memory-safe
    var visionMode: String = "off"         // off | on_demand | always_on
    var selectedMmprojFile: String = ""    // "" = auto-match best mmproj*.gguf in models/
    var visionUseGPU: Bool = true          // Metal GPU acceleration for vision encoder
    var visionMaxImageTokens: Int = 512    // 0 = model default, 256 | 512 | 1024
    var visionMaxImageEdge: Int = 896      // 0 = original, 512 | 768 | 896 | 1024

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        autoMemoryTuning = (try? c.decode(Bool.self, forKey: .autoMemoryTuning)) ?? true
        contextLength = (try? c.decode(Int.self, forKey: .contextLength)) ?? 4096
        gpuLayers = (try? c.decode(Int.self, forKey: .gpuLayers)) ?? 99
        kvCacheType = (try? c.decode(String.self, forKey: .kvCacheType)) ?? "q8_0"
        flashAttention = (try? c.decode(Bool.self, forKey: .flashAttention)) ?? true
        batchSize = (try? c.decode(Int.self, forKey: .batchSize)) ?? 256
        threads = (try? c.decode(Int.self, forKey: .threads)) ?? 0
        temperature = (try? c.decode(Double.self, forKey: .temperature)) ?? 0.65
        topP = (try? c.decode(Double.self, forKey: .topP)) ?? 0.90
        topK = (try? c.decode(Int.self, forKey: .topK)) ?? 40
        repeatPenalty = (try? c.decode(Double.self, forKey: .repeatPenalty)) ?? 1.08
        maxPredictTokens = (try? c.decode(Int.self, forKey: .maxPredictTokens)) ?? 1024
        autoUnloadOnMemoryWarning = (try? c.decode(Bool.self, forKey: .autoUnloadOnMemoryWarning)) ?? true
        visionMode = (try? c.decode(String.self, forKey: .visionMode)) ?? "off"
        selectedMmprojFile = (try? c.decode(String.self, forKey: .selectedMmprojFile)) ?? ""
        visionUseGPU = (try? c.decode(Bool.self, forKey: .visionUseGPU)) ?? true
        visionMaxImageTokens = (try? c.decode(Int.self, forKey: .visionMaxImageTokens)) ?? 512
        visionMaxImageEdge = (try? c.decode(Int.self, forKey: .visionMaxImageEdge)) ?? 896
    }
}

struct ContextOptConfig: Codable, Equatable {
    var autoCompress: Bool = true
    var strategy: String = "hybrid_summary" // prune_tools | hybrid_summary
    var localToolMode: String = "compact"   // compact | full | off
    var cloudContextBudget: Int = 32000     // estimated token budget for cloud compression
    var compressThresholdRatio: Double = 0.72
    var keepRecentMessages: Int = 6
    var toolOutputMaxChars: Int = 2400      // 0 = unlimited
    var fetchMaxChars: Int = 6000           // 0 = unlimited
    var searchEngine: String = "bing"       // auto | bing | baidu | google | duckduckgo
    var foldOldToolOutputs: Bool = true
    var useLocalModelForTitle: Bool = false

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        autoCompress = (try? c.decode(Bool.self, forKey: .autoCompress)) ?? true
        strategy = (try? c.decode(String.self, forKey: .strategy)) ?? "hybrid_summary"
        localToolMode = (try? c.decode(String.self, forKey: .localToolMode)) ?? "compact"
        cloudContextBudget = (try? c.decode(Int.self, forKey: .cloudContextBudget)) ?? 32000
        compressThresholdRatio = (try? c.decode(Double.self, forKey: .compressThresholdRatio)) ?? 0.72
        keepRecentMessages = (try? c.decode(Int.self, forKey: .keepRecentMessages)) ?? 6
        toolOutputMaxChars = (try? c.decode(Int.self, forKey: .toolOutputMaxChars)) ?? 2400
        fetchMaxChars = (try? c.decode(Int.self, forKey: .fetchMaxChars)) ?? 6000
        searchEngine = (try? c.decode(String.self, forKey: .searchEngine)) ?? "bing"
        foldOldToolOutputs = (try? c.decode(Bool.self, forKey: .foldOldToolOutputs)) ?? true
        useLocalModelForTitle = (try? c.decode(Bool.self, forKey: .useLocalModelForTitle)) ?? false
    }
}

struct LocalModelFile: Identifiable, Equatable {
    var id: String { fileName }
    var fileName: String
    var url: URL
    var sizeBytes: Int64
    var isExternalReference: Bool = false
    var bookmarkData: Data? = nil

    var isVisionProjector: Bool {
        let lower = fileName.lowercased()
        return lower.contains("mmproj") || lower.contains("projector")
    }

    var sizeMB: Double { Double(sizeBytes) / (1024.0 * 1024.0) }
    var sizeDisplay: String {
        if sizeBytes >= 1024 * 1024 * 1024 {
            return String(format: "%.2f GB", Double(sizeBytes) / (1024.0 * 1024.0 * 1024.0))
        }
        return String(format: "%.0f MB", sizeMB)
    }
}

struct ExternalModelRecord: Codable, Equatable {
    var fileName: String
    var bookmarkData: Data
    var sizeBytes: Int64
}

struct RoleItem: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var name: String = ""
    var prompt: String = ""
    var createdAt: Double = Date().timeIntervalSince1970 * 1000

    enum CodingKeys: String, CodingKey {
        case id, name, prompt
        case createdAt = "created_at"
    }
}

struct ProjectItem: Identifiable, Codable, Equatable {
    var id: String
    var name: String
    var description: String = ""
    var createdAt: Double = Date().timeIntervalSince1970 * 1000
    var updatedAt: Double = Date().timeIntervalSince1970 * 1000

    static let defaultProject = ProjectItem(id: "default", name: "默认工作区", description: "本地虚拟项目目录")
}

struct AttachmentItem: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var kind: String // image | file
    var name: String
    var mediaType: String
    var dataUrl: String?
    var text: String?
    var workspacePath: String?
}

struct ToolCallRecord: Identifiable, Codable, Equatable {
    var id: String
    var name: String
    var argumentsJson: String
    var result: String?
    var isError: Bool = false
    var isRunning: Bool = false
    var durationMs: Int?
}

struct ChatMessage: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var role: String // user | assistant | tool
    var content: String = ""
    var thinking: String?
    var thinkingDurationSec: Double? = nil
    var attachments: [AttachmentItem] = []
    var toolCalls: [ToolCallRecord] = []
    var toolCallId: String?
    var toolName: String?
    var timestamp: Double = Date().timeIntervalSince1970 * 1000
}

struct PlanStep: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var title: String
    var status: String // pending | in_progress | done
}

struct Conversation: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var projectId: String = "default"
    var title: String = "新对话"
    var messages: [ChatMessage] = []
    var planSteps: [PlanStep] = []
    var compressedSummary: String = ""
    var compressedUpToCount: Int = 0
    var createdAt: Double = Date().timeIntervalSince1970 * 1000
    var updatedAt: Double = Date().timeIntervalSince1970 * 1000

    init(id: String = UUID().uuidString,
         projectId: String = "default",
         title: String = "新对话",
         messages: [ChatMessage] = [],
         planSteps: [PlanStep] = [],
         compressedSummary: String = "",
         compressedUpToCount: Int = 0) {
        self.id = id
        self.projectId = projectId
        self.title = title
        self.messages = messages
        self.planSteps = planSteps
        self.compressedSummary = compressedSummary
        self.compressedUpToCount = compressedUpToCount
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        projectId = (try? c.decode(String.self, forKey: .projectId)) ?? "default"
        title = (try? c.decode(String.self, forKey: .title)) ?? "新对话"
        messages = (try? c.decode([ChatMessage].self, forKey: .messages)) ?? []
        planSteps = (try? c.decode([PlanStep].self, forKey: .planSteps)) ?? []
        compressedSummary = (try? c.decode(String.self, forKey: .compressedSummary)) ?? ""
        compressedUpToCount = (try? c.decode(Int.self, forKey: .compressedUpToCount)) ?? 0
        createdAt = (try? c.decode(Double.self, forKey: .createdAt)) ?? (Date().timeIntervalSince1970 * 1000)
        updatedAt = (try? c.decode(Double.self, forKey: .updatedAt)) ?? (Date().timeIntervalSince1970 * 1000)
    }
}

struct MemoryEntry: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var key: String
    var value: String
    var updatedAt: Double = Date().timeIntervalSince1970 * 1000
}

struct AppConfig: Codable, Equatable {
    var providers: [ProviderItem] = []
    var roles: [RoleItem] = []
    var selectedModel: ModelSelection?
    var imageModel: ModelSelection?
    var systemPrompt: String = ""
    var thinkingLevel: String = "medium" // off | low | medium | high
    var maxToolSteps: Int = 20 // 0 = unlimited
    var themeMode: String = "auto" // auto | light | dark
    var keepScreenAwake: Bool = true
    var enableTools: Bool = true
    var remoteExecUrl: String = ""
    var remoteExecToken: String = ""
    var activeProjectId: String = "default"
    var localLLM: LocalLLMConfig = LocalLLMConfig()
    var contextOpt: ContextOptConfig = ContextOptConfig()

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        providers = (try? c.decode([ProviderItem].self, forKey: .providers)) ?? []
        roles = (try? c.decode([RoleItem].self, forKey: .roles)) ?? []
        selectedModel = try? c.decodeIfPresent(ModelSelection.self, forKey: .selectedModel)
        imageModel = try? c.decodeIfPresent(ModelSelection.self, forKey: .imageModel)
        systemPrompt = (try? c.decode(String.self, forKey: .systemPrompt)) ?? ""
        thinkingLevel = (try? c.decode(String.self, forKey: .thinkingLevel)) ?? "medium"
        maxToolSteps = (try? c.decode(Int.self, forKey: .maxToolSteps)) ?? 20
        themeMode = (try? c.decode(String.self, forKey: .themeMode)) ?? "auto"
        keepScreenAwake = (try? c.decode(Bool.self, forKey: .keepScreenAwake)) ?? true
        enableTools = (try? c.decode(Bool.self, forKey: .enableTools)) ?? true
        remoteExecUrl = (try? c.decode(String.self, forKey: .remoteExecUrl)) ?? ""
        remoteExecToken = (try? c.decode(String.self, forKey: .remoteExecToken)) ?? ""
        activeProjectId = (try? c.decode(String.self, forKey: .activeProjectId)) ?? "default"
        localLLM = (try? c.decode(LocalLLMConfig.self, forKey: .localLLM)) ?? LocalLLMConfig()
        contextOpt = (try? c.decode(ContextOptConfig.self, forKey: .contextOpt)) ?? ContextOptConfig()
    }
}

struct BackupEnvelope: Codable {
    var app: String = "iLykAgent"
    var platform: String = "ios"
    var version: String = "1.1.0"
    var exportedAt: Double = Date().timeIntervalSince1970 * 1000
    var providers: [ProviderItem]?
    var roles: [RoleItem]?
    var selectedModel: ModelSelection?
    var imageModel: ModelSelection?
    var systemPrompt: String?
    var thinkingLevel: String?
    var maxToolSteps: Int?
    var themeMode: String?
    var enableTools: Bool?
    var remoteExecUrl: String?
    var remoteExecToken: String?
    var localLLM: LocalLLMConfig?
    var contextOpt: ContextOptConfig?

    enum CodingKeys: String, CodingKey {
        case app, platform, version, providers, roles
        case exportedAt = "exported_at"
        case selectedModel = "selected_model"
        case imageModel = "image_model"
        case systemPrompt = "system_prompt"
        case thinkingLevel = "thinking_level"
        case maxToolSteps = "max_tool_steps"
        case themeMode = "theme_mode"
        case enableTools = "enable_tools"
        case remoteExecUrl = "remote_exec_url"
        case remoteExecToken = "remote_exec_token"
        case localLLM = "local_llm"
        case contextOpt = "context_opt"
    }
}

struct WorkspaceFileInfo: Identifiable, Equatable {
    var id: String { relativePath }
    var name: String
    var relativePath: String
    var isDirectory: Bool
    var size: Int64
    var fullURL: URL
}

struct ToolSpec {
    let name: String
    let description: String
    let parametersSchema: [String: Any]
}
