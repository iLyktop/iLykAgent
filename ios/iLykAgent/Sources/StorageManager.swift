import Foundation

final class StorageManager {
    static let shared = StorageManager()

    let fm = FileManager.default
    let documentsURL: URL
    let appDataURL: URL
    let projectsRootURL: URL
    let modelsRootURL: URL
    let generatedImagesURL: URL

    private let configFile: URL
    private let projectsFile: URL
    private let conversationsFile: URL
    private let memoriesFile: URL
    private let externalModelsFile: URL

    private let encoder: JSONEncoder = {
        let e = JSONEncoder()
        e.outputFormatting = [.prettyPrinted, .sortedKeys]
        return e
    }()
    private let decoder = JSONDecoder()

    private init() {
        documentsURL = fm.urls(for: .documentDirectory, in: .userDomainMask)[0]
        appDataURL = documentsURL.appendingPathComponent(".ilyk_data", isDirectory: true)
        projectsRootURL = documentsURL.appendingPathComponent("projects", isDirectory: true)
        modelsRootURL = documentsURL.appendingPathComponent("models", isDirectory: true)
        generatedImagesURL = appDataURL.appendingPathComponent("generated_images", isDirectory: true)

        try? fm.createDirectory(at: appDataURL, withIntermediateDirectories: true)
        try? fm.createDirectory(at: projectsRootURL, withIntermediateDirectories: true)
        try? fm.createDirectory(at: modelsRootURL, withIntermediateDirectories: true)
        try? fm.createDirectory(at: generatedImagesURL, withIntermediateDirectories: true)

        configFile = appDataURL.appendingPathComponent("config.json")
        projectsFile = appDataURL.appendingPathComponent("projects.json")
        conversationsFile = appDataURL.appendingPathComponent("conversations.json")
        memoriesFile = appDataURL.appendingPathComponent("memories.json")
        externalModelsFile = appDataURL.appendingPathComponent("external_models.json")

        let defaultDir = projectsRootURL.appendingPathComponent("default", isDirectory: true)
        try? fm.createDirectory(at: defaultDir, withIntermediateDirectories: true)
    }

    // MARK: - Local GGUF Models
    private func loadExternalModelRecords() -> [ExternalModelRecord] {
        guard let data = try? Data(contentsOf: externalModelsFile),
              let items = try? decoder.decode([ExternalModelRecord].self, from: data) else {
            return []
        }
        return items
    }

    private func saveExternalModelRecords(_ items: [ExternalModelRecord]) {
        guard let data = try? encoder.encode(items) else { return }
        try? data.write(to: externalModelsFile, options: .atomic)
    }

    func listLocalModels() -> [LocalModelFile] {
        var found: [LocalModelFile] = []
        let scanDirs = [modelsRootURL, documentsURL]
        var seen = Set<String>()
        for dir in scanDirs {
            let items = (try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey, .isDirectoryKey], options: [.skipsHiddenFiles])) ?? []
            for url in items {
                let name = url.lastPathComponent
                guard name.lowercased().hasSuffix(".gguf") else { continue }
                guard !seen.contains(name) else { continue }
                seen.insert(name)
                let vals = try? url.resourceValues(forKeys: [.fileSizeKey, .isDirectoryKey])
                if vals?.isDirectory == true { continue }
                let size = Int64(vals?.fileSize ?? 0)
                found.append(LocalModelFile(fileName: name, url: url, sizeBytes: size, isExternalReference: false, bookmarkData: nil))
            }
        }
        for rec in loadExternalModelRecords() {
            guard !seen.contains(rec.fileName) else { continue }
            var stale = false
            if let resolved = try? URL(resolvingBookmarkData: rec.bookmarkData, options: [], relativeTo: nil, bookmarkDataIsStale: &stale) {
                seen.insert(rec.fileName)
                found.append(LocalModelFile(
                    fileName: rec.fileName,
                    url: resolved,
                    sizeBytes: rec.sizeBytes,
                    isExternalReference: true,
                    bookmarkData: rec.bookmarkData
                ))
            }
        }
        return found.sorted { $0.fileName.localizedStandardCompare($1.fileName) == .orderedAscending }
    }

    func localModelURL(for fileName: String) -> URL? {
        let inModels = modelsRootURL.appendingPathComponent(fileName)
        if fm.fileExists(atPath: inModels.path) { return inModels }
        let inDocs = documentsURL.appendingPathComponent(fileName)
        if fm.fileExists(atPath: inDocs.path) { return inDocs }
        if let rec = loadExternalModelRecords().first(where: { $0.fileName == fileName }) {
            var stale = false
            return try? URL(resolvingBookmarkData: rec.bookmarkData, options: [], relativeTo: nil, bookmarkDataIsStale: &stale)
        }
        return nil
    }

    /// Smart import: tries zero-copy security-scoped bookmark first (instant for 3GB+ models!),
    /// falling back to copying into Documents/models/ if the provider doesn't support in-place bookmarks.
    func importLocalModel(from sourceURL: URL) throws -> LocalModelFile {
        let scoped = sourceURL.startAccessingSecurityScopedResource()
        defer { if scoped { sourceURL.stopAccessingSecurityScopedResource() } }

        let name = sourceURL.lastPathComponent
        guard name.lowercased().hasSuffix(".gguf") else {
            throw NSError(domain: "iLykAgent", code: 2, userInfo: [NSLocalizedDescriptionKey: "请选择 .gguf 格式的模型文件（当前：\(name)）"])
        }

        let size = Int64((try? sourceURL.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)
        if size < 1024 {
            throw NSError(domain: "iLykAgent", code: 3, userInfo: [NSLocalizedDescriptionKey: "文件过小（\(size) 字节），请确认不是未下载完的占位文件"])
        }

        // If already inside our Documents/models or Documents, no copy needed
        let srcPath = sourceURL.standardizedFileURL.path
        if srcPath.hasPrefix(modelsRootURL.standardizedFileURL.path + "/") ||
            srcPath.hasPrefix(documentsURL.standardizedFileURL.path + "/") {
            return LocalModelFile(fileName: name, url: sourceURL, sizeBytes: size, isExternalReference: false, bookmarkData: nil)
        }

        // Try zero-copy bookmark first
        if let bm = try? sourceURL.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil) {
            var stale = false
            if let resolved = try? URL(resolvingBookmarkData: bm, options: [], relativeTo: nil, bookmarkDataIsStale: &stale) {
                let testAccess = resolved.startAccessingSecurityScopedResource()
                let readable = fm.isReadableFile(atPath: resolved.path)
                if testAccess { resolved.stopAccessingSecurityScopedResource() }
                if readable {
                    var recs = loadExternalModelRecords().filter { $0.fileName != name }
                    recs.append(ExternalModelRecord(fileName: name, bookmarkData: bm, sizeBytes: size))
                    saveExternalModelRecords(recs)
                    return LocalModelFile(fileName: name, url: resolved, sizeBytes: size, isExternalReference: true, bookmarkData: bm)
                }
            }
        }

        // Fallback: copy into Documents/models/
        let dest = modelsRootURL.appendingPathComponent(name)
        if dest.standardizedFileURL != sourceURL.standardizedFileURL {
            if fm.fileExists(atPath: dest.path) {
                try fm.removeItem(at: dest)
            }
            try fm.copyItem(at: sourceURL, to: dest)
        }
        let copiedSize = Int64((try? dest.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? Int(size))
        return LocalModelFile(fileName: name, url: dest, sizeBytes: copiedSize, isExternalReference: false, bookmarkData: nil)
    }

    func deleteLocalModel(_ file: LocalModelFile) {
        if file.isExternalReference {
            let recs = loadExternalModelRecords().filter { $0.fileName != file.fileName }
            saveExternalModelRecords(recs)
        } else if let url = localModelURL(for: file.fileName) {
            try? fm.removeItem(at: url)
        }
    }

    // MARK: - Config
    func loadConfig() -> AppConfig {
        guard let data = try? Data(contentsOf: configFile),
              let cfg = try? decoder.decode(AppConfig.self, from: data) else {
            return AppConfig()
        }
        return cfg
    }

    func saveConfig(_ config: AppConfig) {
        guard let data = try? encoder.encode(config) else { return }
        try? data.write(to: configFile, options: .atomic)
    }

    // MARK: - Projects
    func loadProjects() -> [ProjectItem] {
        guard let data = try? Data(contentsOf: projectsFile),
              let items = try? decoder.decode([ProjectItem].self, from: data),
              !items.isEmpty else {
            return [.defaultProject]
        }
        return items
    }

    func saveProjects(_ items: [ProjectItem]) {
        guard let data = try? encoder.encode(items) else { return }
        try? data.write(to: projectsFile, options: .atomic)
    }

    func projectDir(for projectId: String) -> URL {
        let safe = sanitizeId(projectId)
        let url = projectsRootURL.appendingPathComponent(safe, isDirectory: true)
        try? fm.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    func deleteProjectDir(for projectId: String) {
        guard projectId != "default" else { return }
        let safe = sanitizeId(projectId)
        let url = projectsRootURL.appendingPathComponent(safe, isDirectory: true)
        try? fm.removeItem(at: url)
    }

    func resolveSafeURL(in projectId: String, relativePath: String) -> URL? {
        let root = projectDir(for: projectId).standardizedFileURL
        let clean = relativePath.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\\", with: "/")
        if clean.isEmpty || clean == "." || clean == "/" {
            return root
        }
        let stripped = clean.hasPrefix("/") ? String(clean.dropFirst()) : clean
        let target = root.appendingPathComponent(stripped).standardizedFileURL
        let rootPath = root.path
        let targetPath = target.path
        if targetPath == rootPath || targetPath.hasPrefix(rootPath + "/") {
            return target
        }
        return nil
    }

    func listWorkspaceFiles(projectId: String, subpath: String = "", recursive: Bool = false) -> [WorkspaceFileInfo] {
        guard let base = resolveSafeURL(in: projectId, relativePath: subpath) else { return [] }
        let root = projectDir(for: projectId).standardizedFileURL
        let rootPrefix = root.path.hasSuffix("/") ? root.path : root.path + "/"

        var results: [WorkspaceFileInfo] = []
        if recursive {
            guard let enumerator = fm.enumerator(at: base, includingPropertiesForKeys: [.isDirectoryKey, .fileSizeKey], options: [.skipsHiddenFiles]) else {
                return []
            }
            for case let fileURL as URL in enumerator {
                let vals = try? fileURL.resourceValues(forKeys: [.isDirectoryKey, .fileSizeKey])
                let rel = fileURL.standardizedFileURL.path.replacingOccurrences(of: rootPrefix, with: "")
                results.append(WorkspaceFileInfo(
                    name: fileURL.lastPathComponent,
                    relativePath: rel,
                    isDirectory: vals?.isDirectory ?? false,
                    size: Int64(vals?.fileSize ?? 0),
                    fullURL: fileURL
                ))
                if results.count >= 500 { break }
            }
        } else {
            let items = (try? fm.contentsOfDirectory(at: base, includingPropertiesForKeys: [.isDirectoryKey, .fileSizeKey], options: [.skipsHiddenFiles])) ?? []
            for fileURL in items {
                let vals = try? fileURL.resourceValues(forKeys: [.isDirectoryKey, .fileSizeKey])
                let rel = fileURL.standardizedFileURL.path.replacingOccurrences(of: rootPrefix, with: "")
                results.append(WorkspaceFileInfo(
                    name: fileURL.lastPathComponent,
                    relativePath: rel,
                    isDirectory: vals?.isDirectory ?? false,
                    size: Int64(vals?.fileSize ?? 0),
                    fullURL: fileURL
                ))
            }
        }

        return results.sorted {
            if $0.isDirectory != $1.isDirectory { return $0.isDirectory }
            return $0.relativePath.localizedStandardCompare($1.relativePath) == .orderedAscending
        }
    }

    // MARK: - Conversations
    func loadConversations() -> [Conversation] {
        guard let data = try? Data(contentsOf: conversationsFile),
              let items = try? decoder.decode([Conversation].self, from: data) else {
            return []
        }
        return items.sorted { $0.updatedAt > $1.updatedAt }
    }

    func saveConversations(_ items: [Conversation]) {
        guard let data = try? encoder.encode(items) else { return }
        try? data.write(to: conversationsFile, options: .atomic)
    }

    // MARK: - Memories
    func loadMemories() -> [MemoryEntry] {
        guard let data = try? Data(contentsOf: memoriesFile),
              let items = try? decoder.decode([MemoryEntry].self, from: data) else {
            return []
        }
        return items
    }

    func saveMemories(_ items: [MemoryEntry]) {
        guard let data = try? encoder.encode(items) else { return }
        try? data.write(to: memoriesFile, options: .atomic)
    }

    // MARK: - Generated Images
    func saveGeneratedImage(data: Data, ext: String = "png") -> URL? {
        let name = "img_\(Int(Date().timeIntervalSince1970 * 1000))_\(UUID().uuidString.prefix(6)).\(ext)"
        let url = generatedImagesURL.appendingPathComponent(name)
        do {
            try data.write(to: url, options: .atomic)
            return url
        } catch {
            return nil
        }
    }

    func sanitizeId(_ raw: String) -> String {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "_-"))
        let cleaned = raw.unicodeScalars.filter { allowed.contains($0) }.map { String($0) }.joined()
        return cleaned.isEmpty ? "default" : String(cleaned.prefix(48))
    }

    // MARK: - Export / Import JSON (compatible with Android iLykAgent backup format)
    func exportConfigJSON(config: AppConfig) -> String {
        let env = BackupEnvelope(
            app: "iLykAgent",
            platform: "ios",
            version: "1.1.0",
            exportedAt: Date().timeIntervalSince1970 * 1000,
            providers: config.providers,
            roles: config.roles,
            selectedModel: config.selectedModel,
            imageModel: config.imageModel,
            systemPrompt: config.systemPrompt,
            thinkingLevel: config.thinkingLevel,
            maxToolSteps: config.maxToolSteps,
            themeMode: config.themeMode,
            enableTools: config.enableTools,
            remoteExecUrl: config.remoteExecUrl,
            remoteExecToken: config.remoteExecToken,
            localLLM: config.localLLM,
            contextOpt: config.contextOpt
        )
        guard let data = try? encoder.encode(env),
              let str = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return str
    }

    func importConfigJSON(_ raw: String, into current: AppConfig) throws -> AppConfig {
        guard let data = raw.data(using: .utf8),
              let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw NSError(domain: "iLykAgent", code: 1, userInfo: [NSLocalizedDescriptionKey: "JSON 格式无效"])
        }
        var updated = current

        let root: [String: Any]
        if let inner = json["data"] as? [String: Any] {
            root = inner
        } else if let inner = json["config"] as? [String: Any] {
            root = inner
        } else {
            root = json
        }

        if let providersObj = root["providers"] {
            let pData = try JSONSerialization.data(withJSONObject: providersObj)
            if let list = try? decoder.decode([ProviderItem].self, from: pData) {
                updated.providers = list
            }
        }
        if let rolesObj = root["roles"] {
            let rData = try JSONSerialization.data(withJSONObject: rolesObj)
            if let list = try? decoder.decode([RoleItem].self, from: rData) {
                updated.roles = list
            }
        }
        if let selObj = root["selected_model"] ?? root["selectedModel"],
           !(selObj is NSNull),
           let sData = try? JSONSerialization.data(withJSONObject: selObj),
           let sel = try? decoder.decode(ModelSelection.self, from: sData) {
            updated.selectedModel = sel
        }
        if let imgObj = root["image_model"] ?? root["imageModel"],
           !(imgObj is NSNull),
           let iData = try? JSONSerialization.data(withJSONObject: imgObj),
           let img = try? decoder.decode(ModelSelection.self, from: iData) {
            updated.imageModel = img
        }
        if let sp = (root["system_prompt"] ?? root["systemPrompt"]) as? String {
            updated.systemPrompt = sp
        }
        if let tl = (root["thinking_level"] ?? root["thinkingLevel"]) as? String {
            updated.thinkingLevel = tl
        }
        if let ms = (root["max_tool_steps"] ?? root["maxToolSteps"]) as? Int {
            updated.maxToolSteps = ms
        }
        if let tm = (root["theme_mode"] ?? root["themeMode"]) as? String {
            updated.themeMode = tm
        }
        if let et = (root["enable_tools"] ?? root["enableTools"]) as? Bool {
            updated.enableTools = et
        }
        if let ru = (root["remote_exec_url"] ?? root["remoteExecUrl"]) as? String {
            updated.remoteExecUrl = ru
        }
        if let rt = (root["remote_exec_token"] ?? root["remoteExecToken"]) as? String {
            updated.remoteExecToken = rt
        }
        if let llmObj = root["local_llm"],
           let lData = try? JSONSerialization.data(withJSONObject: llmObj),
           let lCfg = try? decoder.decode(LocalLLMConfig.self, from: lData) {
            updated.localLLM = lCfg
        }
        if let ctxObj = root["context_opt"],
           let cData = try? JSONSerialization.data(withJSONObject: ctxObj),
           let cCfg = try? decoder.decode(ContextOptConfig.self, from: cData) {
            updated.contextOpt = cCfg
        }

        return updated
    }
}
