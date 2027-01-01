import Foundation
import JavaScriptCore
import SQLite3
import UIKit

struct RawToolCall {
    let id: String
    let name: String
    let argumentsJson: String
}

final class ToolEngine {
    static let shared = ToolEngine()
    private init() {}

    static let allSpecs: [ToolSpec] = [
        ToolSpec(
            name: "list_files",
            description: "列出当前项目工作区中的文件和目录。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "path": ["type": "string", "description": "相对路径，留空表示根目录"],
                    "recursive": ["type": "boolean", "description": "是否递归列出子目录"]
                ]
            ]
        ),
        ToolSpec(
            name: "read_file",
            description: "读取当前项目工作区中指定文件的文本内容。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "path": ["type": "string", "description": "相对于项目根目录的文件路径"],
                    "start_line": ["type": "integer", "description": "可选起始行号（从1开始）"],
                    "end_line": ["type": "integer", "description": "可选结束行号"]
                ],
                "required": ["path"]
            ]
        ),
        ToolSpec(
            name: "write_file",
            description: "创建或覆盖写入项目工作区中的文件。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "path": ["type": "string", "description": "相对文件路径"],
                    "content": ["type": "string", "description": "完整文件内容"]
                ],
                "required": ["path", "content"]
            ]
        ),
        ToolSpec(
            name: "edit_file",
            description: "精确替换文件中匹配的文本片段。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "path": ["type": "string", "description": "相对文件路径"],
                    "old_text": ["type": "string", "description": "要替换的原文本"],
                    "new_text": ["type": "string", "description": "替换后的新文本"]
                ],
                "required": ["path", "old_text", "new_text"]
            ]
        ),
        ToolSpec(
            name: "delete_file",
            description: "删除项目工作区中的文件或目录。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "path": ["type": "string", "description": "相对路径"]
                ],
                "required": ["path"]
            ]
        ),
        ToolSpec(
            name: "search_files",
            description: "在项目工作区文本文件中搜索关键字或正则表达式。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "pattern": ["type": "string", "description": "关键字或正则表达式"],
                    "is_regex": ["type": "boolean", "description": "是否按正则匹配"]
                ],
                "required": ["pattern"]
            ]
        ),
        ToolSpec(
            name: "run_js",
            description: "在 iOS 内置 JavaScriptCore 引擎中执行 JavaScript 代码。内置 console.log、readFile(path)、writeFile(path, text)、listFiles(path)。适合计算、JSON 处理、生成文件与数据处理。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "code": ["type": "string", "description": "要执行的 JavaScript 代码"]
                ],
                "required": ["code"]
            ]
        ),
        ToolSpec(
            name: "run_sql",
            description: "在当前项目工作区的 SQLite 数据库（默认为 workspace.db）中执行 SQL 语句（建表、查询、插入、更新等）。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "sql": ["type": "string", "description": "要执行的 SQL 语句"],
                    "db_name": ["type": "string", "description": "可选数据库文件名，默认 workspace.db"]
                ],
                "required": ["sql"]
            ]
        ),
        ToolSpec(
            name: "run_command",
            description: "在用户配置的远程 Linux 执行桥接节点上执行 Shell 命令（如 python3、node、git）。若未配置远程节点，将提示用户前往设置配置。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "command": ["type": "string", "description": "要执行的 Shell 命令"]
                ],
                "required": ["command"]
            ]
        ),
        ToolSpec(
            name: "get_env_info",
            description: "获取当前 iOS 运行环境信息、可用引擎、工作区路径和远程 Linux 状态。",
            parametersSchema: [
                "type": "object",
                "properties": [:]
            ]
        ),
        ToolSpec(
            name: "fetch_url",
            description: "通过 HTTP/HTTPS 抓取网页或 API 内容。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "url": ["type": "string", "description": "目标 URL"],
                    "strip_html": ["type": "boolean", "description": "是否提取纯文本，默认 true"]
                ],
                "required": ["url"]
            ]
        ),
        ToolSpec(
            name: "web_search",
            description: "使用搜索引擎查询实时信息，返回标题、摘要和链接。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "query": ["type": "string", "description": "搜索关键词"],
                    "max_results": ["type": "integer", "description": "最多返回条数，默认 8"]
                ],
                "required": ["query"]
            ]
        ),
        ToolSpec(
            name: "browser_navigate",
            description: "使用内置 WKWebView 浏览器打开指定网址并返回页面文本与链接。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "url": ["type": "string", "description": "目标网址"]
                ],
                "required": ["url"]
            ]
        ),
        ToolSpec(
            name: "browser_get_text",
            description: "读取内置浏览器当前页面的标题、正文与链接。",
            parametersSchema: [
                "type": "object",
                "properties": [:]
            ]
        ),
        ToolSpec(
            name: "browser_click",
            description: "在内置浏览器中按 CSS 选择器或按钮文字点击元素。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "selector": ["type": "string", "description": "CSS 选择器或可见文本"]
                ],
                "required": ["selector"]
            ]
        ),
        ToolSpec(
            name: "browser_type",
            description: "在内置浏览器的输入框中填入文本。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "selector": ["type": "string", "description": "CSS 选择器"],
                    "text": ["type": "string", "description": "输入的文本"],
                    "submit": ["type": "boolean", "description": "是否提交表单"]
                ],
                "required": ["selector", "text"]
            ]
        ),
        ToolSpec(
            name: "browser_eval_js",
            description: "在内置浏览器当前页面上下文中执行 JavaScript 代码。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "script": ["type": "string", "description": "JavaScript 代码"]
                ],
                "required": ["script"]
            ]
        ),
        ToolSpec(
            name: "browser_screenshot",
            description: "对内置浏览器当前页面截图并保存到工作区 PNG 文件，返回 Markdown 图片引用。",
            parametersSchema: [
                "type": "object",
                "properties": [:]
            ]
        ),
        ToolSpec(
            name: "generate_image",
            description: "调用用户配置的绘图模型（OpenAI Images 兼容接口）生成图片并返回 Markdown 图片链接。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "prompt": ["type": "string", "description": "详细的图片生成提示词"],
                    "size": ["type": "string", "description": "尺寸，如 1024x1024"]
                ],
                "required": ["prompt"]
            ]
        ),
        ToolSpec(
            name: "remember",
            description: "将重要偏好、背景信息或结论保存到跨对话长期记忆中。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "key": ["type": "string", "description": "记忆键名"],
                    "value": ["type": "string", "description": "记忆内容"]
                ],
                "required": ["key", "value"]
            ]
        ),
        ToolSpec(
            name: "recall",
            description: "读取跨对话长期记忆中的条目（留空则返回全部）。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "keyword": ["type": "string", "description": "可选过滤关键词"]
                ]
            ]
        ),
        ToolSpec(
            name: "create_plan",
            description: "为复杂多步任务创建或更新任务计划列表。",
            parametersSchema: [
                "type": "object",
                "properties": [
                    "steps": [
                        "type": "array",
                        "items": [
                            "type": "object",
                            "properties": [
                                "title": ["type": "string"],
                                "status": ["type": "string", "description": "pending | in_progress | done"]
                            ],
                            "required": ["title"]
                        ]
                    ]
                ],
                "required": ["steps"]
            ]
        )
    ]

    static let compactToolNames: Set<String> = [
        "list_files", "read_file", "write_file", "run_js", "run_sql", "fetch_url", "browser_navigate"
    ]

    static func specs(forMode mode: String) -> [ToolSpec] {
        switch mode {
        case "off": return []
        case "compact": return allSpecs.filter { compactToolNames.contains($0.name) }
        default: return allSpecs
        }
    }

    static func localToolsPrompt(mode: String) -> String {
        let list = specs(forMode: mode)
        guard !list.isEmpty else { return "" }
        let lines = list.map { spec -> String in
            let props = (spec.parametersSchema["properties"] as? [String: [String: Any]]) ?? [:]
            let req = Set((spec.parametersSchema["required"] as? [String]) ?? [])
            let paramsDesc = props.keys.sorted().map { k -> String in
                let typeStr = (props[k]?["type"] as? String) ?? "string"
                let mark = req.contains(k) ? "*" : ""
                return "\(k)\(mark):\(typeStr)"
            }.joined(separator: ", ")
            return "- \(spec.name)(\(paramsDesc)): \(spec.description)"
        }.joined(separator: "\n")

        return """
        【工具调用规范】
        如需调用工具，请严格输出以下标签格式（可连续输出多个），不要在标签内写注释：
        <tool_call>{"name":"工具名","arguments":{"参数名":"值"}}</tool_call>
        可用工具（带*为必填）：
        \(lines)
        """
    }

    static func truncateOutput(_ raw: String, maxChars: Int) -> String {
        let limit = max(200, maxChars)
        guard raw.count > limit else { return raw }
        let headLen = Int(Double(limit) * 0.72)
        let tailLen = max(80, limit - headLen - 40)
        let head = String(raw.prefix(headLen))
        let tail = String(raw.suffix(tailLen))
        let omitted = raw.count - headLen - tailLen
        return "\(head)\n\n...[已截断 \(omitted) 字符以节省上下文]...\n\n\(tail)"
    }

    static func openAIToolsPayload() -> [[String: Any]] {
        allSpecs.map { spec in
            [
                "type": "function",
                "function": [
                    "name": spec.name,
                    "description": spec.description,
                    "parameters": spec.parametersSchema
                ]
            ]
        }
    }

    static func anthropicToolsPayload() -> [[String: Any]] {
        allSpecs.map { spec in
            [
                "name": spec.name,
                "description": spec.description,
                "input_schema": spec.parametersSchema
            ]
        }
    }

    struct ExecutionOutcome {
        let output: String
        let isError: Bool
        var updatedPlan: [PlanStep]? = nil
        var updatedMemories: [MemoryEntry]? = nil
    }

    func execute(
        call: RawToolCall,
        projectId: String,
        config: AppConfig,
        memories: [MemoryEntry]
    ) async -> ExecutionOutcome {
        let args = parseJSON(call.argumentsJson)

        switch call.name {
        case "list_files":
            let path = (args["path"] as? String) ?? ""
            let rec = (args["recursive"] as? Bool) ?? false
            let files = StorageManager.shared.listWorkspaceFiles(projectId: projectId, subpath: path, recursive: rec)
            if files.isEmpty { return ExecutionOutcome(output: "目录为空。", isError: false) }
            let lines = files.map { f in
                f.isDirectory ? "[DIR]  \(f.relativePath)/" : "[FILE] \(f.relativePath) (\(formatBytes(f.size)))"
            }
            return ExecutionOutcome(output: lines.joined(separator: "\n"), isError: false)

        case "read_file":
            guard let path = args["path"] as? String,
                  let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path) else {
                return ExecutionOutcome(output: "错误：缺少或非法的文件路径。", isError: true)
            }
            guard let content = try? String(contentsOf: url, encoding: .utf8) else {
                return ExecutionOutcome(output: "错误：无法读取文件 \(path)", isError: true)
            }
            let lines = content.components(separatedBy: "\n")
            let start = max(1, (args["start_line"] as? Int) ?? 1)
            let end = min(lines.count, (args["end_line"] as? Int) ?? min(lines.count, start + 399))
            if start > lines.count { return ExecutionOutcome(output: "(空内容，总行数 \(lines.count))", isError: false) }
            let slice = (start...end).map { "\($0): \(lines[$0 - 1])" }.joined(separator: "\n")
            return ExecutionOutcome(output: "文件 \(path)（第 \(start)-\(end) 行，共 \(lines.count) 行）:\n\(slice)", isError: false)

        case "write_file":
            guard let path = args["path"] as? String,
                  let content = args["content"] as? String,
                  let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path) else {
                return ExecutionOutcome(output: "错误：参数无效或路径越界。", isError: true)
            }
            do {
                try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                try content.write(to: url, atomically: true, encoding: .utf8)
                return ExecutionOutcome(output: "已写入 \(path)（\(content.count) 字符）", isError: false)
            } catch {
                return ExecutionOutcome(output: "写入失败: \(error.localizedDescription)", isError: true)
            }

        case "edit_file":
            guard let path = args["path"] as? String,
                  let oldText = args["old_text"] as? String,
                  let newText = args["new_text"] as? String,
                  let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path) else {
                return ExecutionOutcome(output: "错误：参数无效。", isError: true)
            }
            guard let original = try? String(contentsOf: url, encoding: .utf8) else {
                return ExecutionOutcome(output: "错误：找不到文件 \(path)", isError: true)
            }
            guard original.contains(oldText) else {
                return ExecutionOutcome(output: "错误：未在 \(path) 中找到目标文本。", isError: true)
            }
            let updated = original.replacingOccurrences(of: oldText, with: newText)
            do {
                try updated.write(to: url, atomically: true, encoding: .utf8)
                return ExecutionOutcome(output: "已成功编辑 \(path)", isError: false)
            } catch {
                return ExecutionOutcome(output: "保存失败: \(error.localizedDescription)", isError: true)
            }

        case "delete_file":
            guard let path = args["path"] as? String,
                  !path.trimmingCharacters(in: .whitespaces).isEmpty,
                  let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path) else {
                return ExecutionOutcome(output: "错误：路径无效。", isError: true)
            }
            do {
                try FileManager.default.removeItem(at: url)
                return ExecutionOutcome(output: "已删除 \(path)", isError: false)
            } catch {
                return ExecutionOutcome(output: "删除失败: \(error.localizedDescription)", isError: true)
            }

        case "search_files":
            guard let pattern = args["pattern"] as? String, !pattern.isEmpty else {
                return ExecutionOutcome(output: "错误：缺少 pattern 参数。", isError: true)
            }
            let isRegex = (args["is_regex"] as? Bool) ?? false
            let files = StorageManager.shared.listWorkspaceFiles(projectId: projectId, recursive: true).filter { !$0.isDirectory }
            var hits: [String] = []
            let regex = isRegex ? (try? NSRegularExpression(pattern: pattern, options: [])) : nil
            for file in files {
                guard let content = try? String(contentsOf: file.fullURL, encoding: .utf8) else { continue }
                let lines = content.components(separatedBy: "\n")
                for (idx, line) in lines.enumerated() {
                    let matched: Bool
                    if let regex = regex {
                        let range = NSRange(location: 0, length: line.utf16.count)
                        matched = regex.firstMatch(in: line, range: range) != nil
                    } else {
                        matched = line.localizedCaseInsensitiveContains(pattern)
                    }
                    if matched {
                        hits.append("\(file.relativePath):\(idx + 1): \(line.prefix(200))")
                        if hits.count >= 80 { break }
                    }
                }
                if hits.count >= 80 { break }
            }
            return ExecutionOutcome(
                output: hits.isEmpty ? "未找到匹配结果。" : hits.joined(separator: "\n"),
                isError: false
            )

        case "run_js":
            let code = (args["code"] as? String) ?? ""
            let result = runJavaScript(code: code, projectId: projectId)
            return ExecutionOutcome(output: result.output, isError: result.isError)

        case "run_sql":
            let sql = (args["sql"] as? String) ?? ""
            let dbName = (args["db_name"] as? String) ?? "workspace.db"
            let result = runSQLite(sql: sql, dbName: dbName, projectId: projectId)
            return ExecutionOutcome(output: result.output, isError: result.isError)

        case "run_command":
            let cmd = (args["command"] as? String) ?? ""
            let result = await runRemoteCommand(command: cmd, config: config)
            return ExecutionOutcome(output: result.output, isError: result.isError)

        case "get_env_info":
            let dev = await MainActor.run { (UIDevice.current.model, UIDevice.current.systemVersion) }
            let remoteState = config.remoteExecUrl.trimmingCharacters(in: .whitespaces).isEmpty ? "未配置" : "已配置 (\(config.remoteExecUrl))"
            let info = """
            平台: iOS \(dev.1) (\(dev.0))
            应用: iLykAgent iOS Native v1.0.0
            本地工作区: Files/iLykAgent/projects/\(projectId)
            内置执行引擎:
            - JavaScriptCore (run_js): 可用（支持读写工作区文件）
            - SQLite3 (run_sql): 可用
            - WKWebView 浏览器 (browser_*): 可用（支持前台手动接管）
            - HTTP/Search (fetch_url / web_search): 可用
            - 远程 Linux 桥接 (run_command): \(remoteState)
            说明: 受 iOS 沙盒 W^X 限制，未越狱设备无法直接运行 PRoot/Alpine 原生二进制，可通过 run_js / run_sql 本地完成大部分任务，或配置远程 Linux 桥接执行完整 Shell 命令。
            """
            return ExecutionOutcome(output: info, isError: false)

        case "fetch_url":
            guard let urlStr = args["url"] as? String, let url = URL(string: urlStr) else {
                return ExecutionOutcome(output: "错误：无效 URL。", isError: true)
            }
            let strip = (args["strip_html"] as? Bool) ?? true
            return await fetchURL(url: url, stripHTML: strip)

        case "web_search":
            let query = (args["query"] as? String) ?? ""
            let maxRes = max(1, min(15, (args["max_results"] as? Int) ?? 8))
            return await webSearch(query: query, maxResults: maxRes)

        case "browser_navigate":
            let url = (args["url"] as? String) ?? ""
            let out = await BrowserEngine.shared.navigate(to: url)
            return ExecutionOutcome(output: out, isError: false)

        case "browser_get_text":
            let out = await BrowserEngine.shared.getPageText()
            return ExecutionOutcome(output: out, isError: false)

        case "browser_click":
            let sel = (args["selector"] as? String) ?? ""
            let out = await BrowserEngine.shared.click(selector: sel)
            return ExecutionOutcome(output: out, isError: false)

        case "browser_type":
            let sel = (args["selector"] as? String) ?? ""
            let txt = (args["text"] as? String) ?? ""
            let submit = (args["submit"] as? Bool) ?? false
            let out = await BrowserEngine.shared.typeText(selector: sel, text: txt, submit: submit)
            return ExecutionOutcome(output: out, isError: false)

        case "browser_eval_js":
            let script = (args["script"] as? String) ?? ""
            let out = await BrowserEngine.shared.evalJS(script)
            return ExecutionOutcome(output: out, isError: false)

        case "browser_screenshot":
            let res = await BrowserEngine.shared.takeScreenshot(projectId: projectId)
            if let rel = res.path,
               let full = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: rel) {
                return ExecutionOutcome(output: "\(res.message)\n![browser screenshot](file://\(full.path))", isError: false)
            }
            return ExecutionOutcome(output: res.message, isError: true)

        case "generate_image":
            let prompt = (args["prompt"] as? String) ?? ""
            let size = (args["size"] as? String) ?? "1024x1024"
            return await generateImage(prompt: prompt, size: size, config: config)

        case "remember":
            let key = (args["key"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let val = (args["value"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if key.isEmpty || val.isEmpty {
                return ExecutionOutcome(output: "错误：key 与 value 不能为空。", isError: true)
            }
            var list = memories
            if let idx = list.firstIndex(where: { $0.key == key }) {
                list[idx].value = val
                list[idx].updatedAt = Date().timeIntervalSince1970 * 1000
            } else {
                list.append(MemoryEntry(key: key, value: val))
            }
            StorageManager.shared.saveMemories(list)
            return ExecutionOutcome(output: "已记住 [\(key)] = \(val)", isError: false, updatedMemories: list)

        case "recall":
            let kw = ((args["keyword"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let filtered = kw.isEmpty ? memories : memories.filter {
                $0.key.localizedCaseInsensitiveContains(kw) || $0.value.localizedCaseInsensitiveContains(kw)
            }
            if filtered.isEmpty { return ExecutionOutcome(output: "暂无匹配的长期记忆。", isError: false) }
            let out = filtered.map { "- [\($0.key)]: \($0.value)" }.joined(separator: "\n")
            return ExecutionOutcome(output: out, isError: false)

        case "create_plan":
            let rawSteps = (args["steps"] as? [[String: Any]]) ?? []
            let steps = rawSteps.compactMap { dict -> PlanStep? in
                guard let title = dict["title"] as? String, !title.isEmpty else { return nil }
                let status = (dict["status"] as? String) ?? "pending"
                return PlanStep(title: title, status: status)
            }
            let txt = steps.enumerated().map { "\($0.offset + 1). [\($0.element.status)] \($0.element.title)" }.joined(separator: "\n")
            return ExecutionOutcome(output: "已更新任务计划：\n\(txt)", isError: false, updatedPlan: steps)

        default:
            return ExecutionOutcome(output: "未知工具: \(call.name)", isError: true)
        }
    }

    // MARK: - JavaScriptCore Engine
    func runJavaScript(code: String, projectId: String) -> (output: String, isError: Bool) {
        guard let ctx = JSContext() else {
            return ("无法初始化 JavaScriptCore 引擎", true)
        }
        var logs: [String] = []
        var jsErr: String?
        ctx.exceptionHandler = { _, exc in
            jsErr = exc?.toString() ?? "Unknown JS Error"
        }

        let logBlock: @convention(block) (String) -> Void = { msg in
            logs.append(msg)
        }
        let consoleObj = JSValue(newObjectIn: ctx)
        consoleObj?.setObject(unsafeBitCast(logBlock, to: AnyObject.self), forKeyedSubscript: "log" as NSString)
        consoleObj?.setObject(unsafeBitCast(logBlock, to: AnyObject.self), forKeyedSubscript: "warn" as NSString)
        consoleObj?.setObject(unsafeBitCast(logBlock, to: AnyObject.self), forKeyedSubscript: "error" as NSString)
        ctx.setObject(consoleObj, forKeyedSubscript: "console" as NSString)

        let readBlock: @convention(block) (String) -> String = { path in
            guard let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path),
                  let text = try? String(contentsOf: url, encoding: .utf8) else {
                return ""
            }
            return text
        }
        let writeBlock: @convention(block) (String, String) -> Bool = { path, text in
            guard let url = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: path) else { return false }
            do {
                try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                try text.write(to: url, atomically: true, encoding: .utf8)
                return true
            } catch {
                return false
            }
        }
        let listBlock: @convention(block) (String) -> [String] = { path in
            StorageManager.shared.listWorkspaceFiles(projectId: projectId, subpath: path).map { $0.relativePath }
        }

        ctx.setObject(unsafeBitCast(readBlock, to: AnyObject.self), forKeyedSubscript: "readFile" as NSString)
        ctx.setObject(unsafeBitCast(writeBlock, to: AnyObject.self), forKeyedSubscript: "writeFile" as NSString)
        ctx.setObject(unsafeBitCast(listBlock, to: AnyObject.self), forKeyedSubscript: "listFiles" as NSString)

        let val = ctx.evaluateScript(code)
        if let err = jsErr {
            let prefix = logs.isEmpty ? "" : logs.joined(separator: "\n") + "\n"
            return ("\(prefix)JS 错误: \(err)", true)
        }
        var parts: [String] = []
        if !logs.isEmpty {
            parts.append(logs.joined(separator: "\n"))
        }
        if let v = val, !v.isUndefined {
            parts.append("=> \(v.toString() ?? "")")
        }
        return (parts.isEmpty ? "(执行完成，无输出)" : parts.joined(separator: "\n"), false)
    }

    // MARK: - SQLite3 Engine
    func runSQLite(sql: String, dbName: String, projectId: String) -> (output: String, isError: Bool) {
        let safeDbName = dbName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "workspace.db" : dbName
        guard let dbURL = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: safeDbName) else {
            return ("非法的数据库文件名", true)
        }
        var db: OpaquePointer?
        if sqlite3_open(dbURL.path, &db) != SQLITE_OK {
            let msg = db.flatMap { String(cString: sqlite3_errmsg($0)) } ?? "无法打开数据库"
            if let db = db { sqlite3_close(db) }
            return ("SQLite 错误: \(msg)", true)
        }
        defer { sqlite3_close(db) }

        var stmt: OpaquePointer?
        if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) != SQLITE_OK {
            let msg = String(cString: sqlite3_errmsg(db))
            return ("SQL 语法错误: \(msg)", true)
        }
        defer { sqlite3_finalize(stmt) }

        let colCount = sqlite3_column_count(stmt)
        if colCount > 0 {
            let headers = (0..<colCount).map { i -> String in
                if let namePtr = sqlite3_column_name(stmt, i) {
                    return String(cString: namePtr)
                }
                return "col_\(i)"
            }
            var rows: [String] = [headers.joined(separator: " | ")]
            var count = 0
            while sqlite3_step(stmt) == SQLITE_ROW && count < 200 {
                let vals = (0..<colCount).map { i -> String in
                    if let cStr = sqlite3_column_text(stmt, i) {
                        return String(cString: cStr)
                    }
                    return "NULL"
                }
                rows.append(vals.joined(separator: " | "))
                count += 1
            }
            return (rows.joined(separator: "\n"), false)
        } else {
            let rc = sqlite3_step(stmt)
            if rc != SQLITE_DONE {
                let msg = String(cString: sqlite3_errmsg(db))
                return ("SQL 执行失败: \(msg)", true)
            }
            let changes = sqlite3_changes(db)
            return ("执行成功，影响行数: \(changes)", false)
        }
    }

    // MARK: - Optional Remote Linux Bridge
    private func runRemoteCommand(command: String, config: AppConfig) async -> (output: String, isError: Bool) {
        let endpoint = config.remoteExecUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !endpoint.isEmpty, let url = URL(string: endpoint) else {
            return ("未配置远程 Linux 桥接地址。\n提示：在 iOS 本地请优先使用 run_js / run_sql / 文件工具；如需运行 python3/node/git，请在「设置 → 远程 Linux 桥接」填写你的 VPS/NAS/Docker HTTP 执行接口地址。", true)
        }
        var req = URLRequest(url: url, timeoutInterval: 60)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !config.remoteExecToken.trimmingCharacters(in: .whitespaces).isEmpty {
            req.setValue("Bearer \(config.remoteExecToken)", forHTTPHeaderField: "Authorization")
        }
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["command": command])

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let body = String(data: data, encoding: .utf8) ?? ""
            if code >= 200 && code < 300 {
                return (body.isEmpty ? "(执行完成)" : body, false)
            }
            return ("远程执行 HTTP \(code): \(body)", true)
        } catch {
            return ("远程执行失败: \(error.localizedDescription)", true)
        }
    }

    // MARK: - Fetch URL & Web Search
    private func fetchURL(url: URL, stripHTML: Bool) async -> ExecutionOutcome {
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15", forHTTPHeaderField: "User-Agent")
        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let raw = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
            let text = stripHTML ? Self.stripHTMLTags(raw) : raw
            let trimmed = text.count > 12000 ? String(text.prefix(12000)) + "\n...(已截断)" : text
            return ExecutionOutcome(output: "HTTP \(code)\n\(trimmed)", isError: code >= 400)
        } catch {
            return ExecutionOutcome(output: "抓取失败: \(error.localizedDescription)", isError: true)
        }
    }

    private func webSearch(query: String, maxResults: Int) async -> ExecutionOutcome {
        guard let encoded = query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "https://html.duckduckgo.com/html/?q=\(encoded)") else {
            return ExecutionOutcome(output: "无效的搜索词", isError: true)
        }
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15", forHTTPHeaderField: "User-Agent")
        do {
            let (data, _) = try await URLSession.shared.data(for: req)
            let html = String(data: data, encoding: .utf8) ?? ""
            let pattern = #"<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>([\s\S]*?)</a>"#
            let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive])
            let range = NSRange(location: 0, length: html.utf16.count)
            let matches = regex?.matches(in: html, range: range) ?? []
            var lines: [String] = []
            for (i, m) in matches.prefix(maxResults).enumerated() {
                if let hrefRange = Range(m.range(at: 1), in: html),
                   let titleRange = Range(m.range(at: 2), in: html) {
                    let link = String(html[hrefRange])
                    let title = Self.stripHTMLTags(String(html[titleRange]))
                    lines.append("\(i + 1). \(title)\n   \(link)")
                }
            }
            if lines.isEmpty {
                return ExecutionOutcome(output: "搜索未解析到结果，可改用 browser_navigate 打开搜索引擎查看。", isError: false)
            }
            return ExecutionOutcome(output: lines.joined(separator: "\n\n"), isError: false)
        } catch {
            return ExecutionOutcome(output: "搜索失败: \(error.localizedDescription)", isError: true)
        }
    }

    // MARK: - Image Generation
    private func generateImage(prompt: String, size: String, config: AppConfig) async -> ExecutionOutcome {
        guard let sel = config.imageModel,
              let provider = config.providers.first(where: { $0.id == sel.providerId }) else {
            return ExecutionOutcome(output: "未配置绘图模型，请先在「模型管理」中添加并选择绘图模型。", isError: true)
        }
        let base = provider.baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/ "))
        let endpoint = base.hasSuffix("/images/generations") ? base : (base.hasSuffix("/v1") ? "\(base)/images/generations" : "\(base)/v1/images/generations")
        guard let url = URL(string: endpoint) else {
            return ExecutionOutcome(output: "绘图接口地址无效: \(endpoint)", isError: true)
        }
        var req = URLRequest(url: url, timeoutInterval: 90)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !provider.apiKey.isEmpty {
            req.setValue("Bearer \(provider.apiKey)", forHTTPHeaderField: "Authorization")
        }
        let body: [String: Any] = [
            "model": sel.model,
            "prompt": prompt,
            "size": size
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return ExecutionOutcome(output: "绘图接口返回无效 JSON (HTTP \(code))", isError: true)
            }
            if code >= 400 {
                return ExecutionOutcome(output: "绘图失败 HTTP \(code): \(String(data: data, encoding: .utf8) ?? "")", isError: true)
            }
            if let arr = json["data"] as? [[String: Any]], let first = arr.first {
                if let imgUrl = first["url"] as? String {
                    return ExecutionOutcome(output: "图片已生成：\n![\(prompt.prefix(40))](\(imgUrl))", isError: false)
                }
                if let b64 = first["b64_json"] as? String,
                   let imgData = Data(base64Encoded: b64),
                   let saved = StorageManager.shared.saveGeneratedImage(data: imgData) {
                    return ExecutionOutcome(output: "图片已生成：\n![\(prompt.prefix(40))](file://\(saved.path))", isError: false)
                }
            }
            return ExecutionOutcome(output: "未从返回中找到图片数据。", isError: true)
        } catch {
            return ExecutionOutcome(output: "绘图请求异常: \(error.localizedDescription)", isError: true)
        }
    }

    // MARK: - Helpers
    private func parseJSON(_ raw: String) -> [String: Any] {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return [:]
        }
        return obj
    }

    private func formatBytes(_ bytes: Int64) -> String {
        if bytes < 1024 { return "\(bytes)B" }
        if bytes < 1024 * 1024 { return String(format: "%.1fKB", Double(bytes) / 1024.0) }
        return String(format: "%.1fMB", Double(bytes) / (1024.0 * 1024.0))
    }

    static func stripHTMLTags(_ html: String) -> String {
        var s = html
        for tag in ["script", "style", "noscript"] {
            if let r = try? NSRegularExpression(pattern: "<\(tag)[^>]*>[\\s\\S]*?</\(tag)>", options: [.caseInsensitive]) {
                s = r.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: s.utf16.count), withTemplate: " ")
            }
        }
        if let r = try? NSRegularExpression(pattern: "<[^>]+>", options: []) {
            s = r.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: s.utf16.count), withTemplate: " ")
        }
        s = s.replacingOccurrences(of: "&nbsp;", with: " ")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"")
        if let r = try? NSRegularExpression(pattern: "\\s{2,}", options: []) {
            s = r.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: s.utf16.count), withTemplate: " ")
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
