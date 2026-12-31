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

    var key: String { "\(providerId)|||\(model)" }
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
    var createdAt: Double = Date().timeIntervalSince1970 * 1000
    var updatedAt: Double = Date().timeIntervalSince1970 * 1000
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
}

struct BackupEnvelope: Codable {
    var app: String = "iLykAgent"
    var platform: String = "ios"
    var version: String = "1.0.0"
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
