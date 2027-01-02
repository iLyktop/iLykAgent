import Foundation

struct StreamResult {
    var text: String = ""
    var thinking: String = ""
    var toolCalls: [RawToolCall] = []
}

final class ApiClient {
    static let shared = ApiClient()
    private init() {}

    func streamCompletion(
        provider: ProviderItem,
        model: String,
        messages: [ChatMessage],
        systemPrompt: String,
        enableTools: Bool,
        thinkingLevel: String,
        onDelta: @escaping @MainActor (String, String) -> Void
    ) async throws -> StreamResult {
        if provider.format == "anthropic" {
            return try await streamAnthropic(
                provider: provider,
                model: model,
                messages: messages,
                systemPrompt: systemPrompt,
                enableTools: enableTools,
                thinkingLevel: thinkingLevel,
                onDelta: onDelta
            )
        } else {
            return try await streamOpenAI(
                provider: provider,
                model: model,
                messages: messages,
                systemPrompt: systemPrompt,
                enableTools: enableTools,
                thinkingLevel: thinkingLevel,
                onDelta: onDelta
            )
        }
    }

    // MARK: - OpenAI Compatible SSE
    private func streamOpenAI(
        provider: ProviderItem,
        model: String,
        messages: [ChatMessage],
        systemPrompt: String,
        enableTools: Bool,
        thinkingLevel: String,
        onDelta: @escaping @MainActor (String, String) -> Void
    ) async throws -> StreamResult {
        let base = provider.baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/ "))
        let endpoint: String
        if base.hasSuffix("/chat/completions") {
            endpoint = base
        } else if base.hasSuffix("/v1") {
            endpoint = "\(base)/chat/completions"
        } else {
            endpoint = "\(base)/v1/chat/completions"
        }
        guard let url = URL(string: endpoint) else {
            throw NSError(domain: "iLykAgent", code: 100, userInfo: [NSLocalizedDescriptionKey: "API 地址无效: \(endpoint)"])
        }

        var apiMsgs: [[String: Any]] = []
        if !systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            apiMsgs.append(["role": "system", "content": systemPrompt])
        }

        for msg in messages {
            switch msg.role {
            case "user":
                let hasImages = msg.attachments.contains { $0.kind == "image" && $0.dataUrl != nil }
                if hasImages {
                    var parts: [[String: Any]] = []
                    if !msg.content.isEmpty {
                        parts.append(["type": "text", "text": msg.content])
                    }
                    for att in msg.attachments {
                        if att.kind == "image", let dataUrl = att.dataUrl {
                            parts.append(["type": "image_url", "image_url": ["url": dataUrl]])
                        } else if let txt = att.text {
                            parts.append(["type": "text", "text": "\n[附件 \(att.name)]:\n\(txt)"])
                        }
                    }
                    apiMsgs.append(["role": "user", "content": parts])
                } else {
                    var combined = msg.content
                    for att in msg.attachments {
                        if let txt = att.text {
                            combined += "\n\n[附件 \(att.name)]:\n\(txt)"
                        } else if let wp = att.workspacePath {
                            combined += "\n\n[附件已保存到工作区: \(wp)]"
                        }
                    }
                    apiMsgs.append(["role": "user", "content": combined])
                }

            case "assistant":
                var dict: [String: Any] = ["role": "assistant"]
                if !msg.content.isEmpty {
                    dict["content"] = msg.content
                } else if msg.toolCalls.isEmpty {
                    dict["content"] = ""
                }
                if !msg.toolCalls.isEmpty {
                    dict["tool_calls"] = msg.toolCalls.map { tc in
                        [
                            "id": tc.id,
                            "type": "function",
                            "function": [
                                "name": tc.name,
                                "arguments": tc.argumentsJson
                            ]
                        ] as [String: Any]
                    }
                }
                apiMsgs.append(dict)

            case "tool":
                apiMsgs.append([
                    "role": "tool",
                    "tool_call_id": msg.toolCallId ?? "",
                    "content": msg.content
                ])

            default:
                break
            }
        }

        var body: [String: Any] = [
            "model": model,
            "messages": apiMsgs,
            "stream": true
        ]
        if enableTools {
            body["tools"] = ToolEngine.openAIToolsPayload()
        }
        let lowerModel = model.lowercased()
        let isReasoningModel = ["o1", "o3", "o4", "gpt-5", "reasoner", "r1", "qwen3", "gemini-2.5", "gemini-3"].contains { lowerModel.contains($0) }
        if isReasoningModel && thinkingLevel != "off" {
            body["reasoning_effort"] = thinkingLevel
        }

        var req = URLRequest(url: url, timeoutInterval: 180)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !provider.apiKey.isEmpty {
            req.setValue("Bearer \(provider.apiKey)", forHTTPHeaderField: "Authorization")
        }
        req.httpBody = try JSONSerialization.data(withJSONObject: body)

        let (bytes, response) = try await URLSession.shared.bytes(for: req)
        if let http = response as? HTTPURLResponse, http.statusCode >= 400 {
            var errBody = ""
            for try await line in bytes.lines { errBody += line + "\n" }
            throw NSError(domain: "iLykAgent", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "HTTP \(http.statusCode): \(errBody.prefix(500))"])
        }

        var result = StreamResult()
        var pendingCalls: [Int: (id: String, name: String, args: String)] = [:]

        for try await line in bytes.lines {
            try Task.checkCancellation()
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            guard trimmed.hasPrefix("data:") else { continue }
            let payload = String(trimmed.dropFirst(5)).trimmingCharacters(in: .whitespaces)
            if payload == "[DONE]" { break }
            guard let data = payload.data(using: .utf8),
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let choices = json["choices"] as? [[String: Any]],
                  let delta = choices.first?["delta"] as? [String: Any] else { continue }

            var addedText = false
            if let r = delta["reasoning_content"] as? String, !r.isEmpty {
                result.thinking += r
                addedText = true
            }
            if let c = delta["content"] as? String, !c.isEmpty {
                result.text += c
                addedText = true
            }
            if addedText {
                await onDelta(result.text, result.thinking)
            }

            if let tcs = delta["tool_calls"] as? [[String: Any]] {
                for tc in tcs {
                    let idx = (tc["index"] as? Int) ?? 0
                    var cur = pendingCalls[idx] ?? (id: "", name: "", args: "")
                    if let id = tc["id"] as? String, !id.isEmpty { cur.id = id }
                    if let fn = tc["function"] as? [String: Any] {
                        if let name = fn["name"] as? String { cur.name += name }
                        if let args = fn["arguments"] as? String { cur.args += args }
                    }
                    pendingCalls[idx] = cur
                }
            }
        }

        result.toolCalls = pendingCalls.keys.sorted().compactMap { idx in
            guard let item = pendingCalls[idx], !item.name.isEmpty else { return nil }
            let id = item.id.isEmpty ? UUID().uuidString : item.id
            let args = item.args.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "{}" : item.args
            return RawToolCall(id: id, name: item.name, argumentsJson: args)
        }
        return result
    }

    // MARK: - Anthropic Messages SSE
    private func streamAnthropic(
        provider: ProviderItem,
        model: String,
        messages: [ChatMessage],
        systemPrompt: String,
        enableTools: Bool,
        thinkingLevel: String,
        onDelta: @escaping @MainActor (String, String) -> Void
    ) async throws -> StreamResult {
        let base = provider.baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/ "))
        let endpoint: String
        if base.hasSuffix("/messages") {
            endpoint = base
        } else if base.hasSuffix("/v1") {
            endpoint = "\(base)/messages"
        } else {
            endpoint = "\(base)/v1/messages"
        }
        guard let url = URL(string: endpoint) else {
            throw NSError(domain: "iLykAgent", code: 100, userInfo: [NSLocalizedDescriptionKey: "API 地址无效: \(endpoint)"])
        }

        var apiMsgs: [[String: Any]] = []
        var pendingToolResults: [[String: Any]] = []

        func flushToolResults() {
            if !pendingToolResults.isEmpty {
                apiMsgs.append(["role": "user", "content": pendingToolResults])
                pendingToolResults.removeAll()
            }
        }

        for msg in messages {
            switch msg.role {
            case "user":
                flushToolResults()
                var blocks: [[String: Any]] = []
                for att in msg.attachments {
                    if att.kind == "image", let dataUrl = att.dataUrl,
                       let commaIdx = dataUrl.firstIndex(of: ",") {
                        let b64 = String(dataUrl[dataUrl.index(after: commaIdx)...])
                        blocks.append([
                            "type": "image",
                            "source": [
                                "type": "base64",
                                "media_type": att.mediaType,
                                "data": b64
                            ]
                        ])
                    } else if let txt = att.text {
                        blocks.append(["type": "text", "text": "[附件 \(att.name)]:\n\(txt)"])
                    }
                }
                if !msg.content.isEmpty {
                    blocks.append(["type": "text", "text": msg.content])
                }
                if !blocks.isEmpty {
                    apiMsgs.append(["role": "user", "content": blocks])
                }

            case "assistant":
                flushToolResults()
                var blocks: [[String: Any]] = []
                if !msg.content.isEmpty {
                    blocks.append(["type": "text", "text": msg.content])
                }
                for tc in msg.toolCalls {
                    let inputObj = (tc.argumentsJson.data(using: .utf8).flatMap { try? JSONSerialization.jsonObject(with: $0) }) ?? [String: Any]()
                    blocks.append([
                        "type": "tool_use",
                        "id": tc.id,
                        "name": tc.name,
                        "input": inputObj
                    ])
                }
                if !blocks.isEmpty {
                    apiMsgs.append(["role": "assistant", "content": blocks])
                }

            case "tool":
                pendingToolResults.append([
                    "type": "tool_result",
                    "tool_use_id": msg.toolCallId ?? "",
                    "content": msg.content
                ])

            default:
                break
            }
        }
        flushToolResults()

        var body: [String: Any] = [
            "model": model,
            "max_tokens": 8192,
            "messages": apiMsgs,
            "stream": true
        ]
        if !systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            body["system"] = systemPrompt
        }
        if enableTools {
            body["tools"] = ToolEngine.anthropicToolsPayload()
        }
        if thinkingLevel != "off" {
            let budget: Int
            switch thinkingLevel {
            case "low": budget = 2048
            case "high": budget = 10000
            default: budget = 4096
            }
            body["thinking"] = ["type": "enabled", "budget_tokens": budget]
            body["max_tokens"] = max(8192, budget + 4096)
        }

        var req = URLRequest(url: url, timeoutInterval: 180)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("2023-06-01", forHTTPHeaderField: "anthropic-version")
        if !provider.apiKey.isEmpty {
            req.setValue(provider.apiKey, forHTTPHeaderField: "x-api-key")
        }
        req.httpBody = try JSONSerialization.data(withJSONObject: body)

        let (bytes, response) = try await URLSession.shared.bytes(for: req)
        if let http = response as? HTTPURLResponse, http.statusCode >= 400 {
            var errBody = ""
            for try await line in bytes.lines { errBody += line + "\n" }
            throw NSError(domain: "iLykAgent", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "HTTP \(http.statusCode): \(errBody.prefix(500))"])
        }

        var result = StreamResult()
        var activeToolBlocks: [Int: (id: String, name: String, json: String)] = [:]

        for try await line in bytes.lines {
            try Task.checkCancellation()
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            guard trimmed.hasPrefix("data:") else { continue }
            let payload = String(trimmed.dropFirst(5)).trimmingCharacters(in: .whitespaces)
            guard let data = payload.data(using: .utf8),
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let type = json["type"] as? String else { continue }

            switch type {
            case "content_block_start":
                if let idx = json["index"] as? Int,
                   let cb = json["content_block"] as? [String: Any],
                   (cb["type"] as? String) == "tool_use" {
                    let id = (cb["id"] as? String) ?? UUID().uuidString
                    let name = (cb["name"] as? String) ?? ""
                    activeToolBlocks[idx] = (id: id, name: name, json: "")
                }

            case "content_block_delta":
                if let idx = json["index"] as? Int,
                   let delta = json["delta"] as? [String: Any],
                   let dType = delta["type"] as? String {
                    if dType == "text_delta", let t = delta["text"] as? String {
                        result.text += t
                        await onDelta(result.text, result.thinking)
                    } else if dType == "thinking_delta", let th = delta["thinking"] as? String {
                        result.thinking += th
                        await onDelta(result.text, result.thinking)
                    } else if dType == "input_json_delta", let pj = delta["partial_json"] as? String {
                        if var cur = activeToolBlocks[idx] {
                            cur.json += pj
                            activeToolBlocks[idx] = cur
                        }
                    }
                }

            case "message_stop":
                break

            default:
                break
            }
        }

        result.toolCalls = activeToolBlocks.keys.sorted().compactMap { idx in
            guard let item = activeToolBlocks[idx], !item.name.isEmpty else { return nil }
            let json = item.json.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "{}" : item.json
            return RawToolCall(id: item.id, name: item.name, argumentsJson: json)
        }
        return result
    }

    // MARK: - Concise title helper
    func generateTitle(provider: ProviderItem, model: String, userPrompt: String) async -> String {
        let cleanPrompt = String(userPrompt.prefix(300))
        let msg = ChatMessage(role: "user", content: "用不超过12个汉字总结以下问题的标题，只输出标题本身，不要标点或解释：\n\(cleanPrompt)")
        do {
            let res = try await streamCompletion(
                provider: provider,
                model: model,
                messages: [msg],
                systemPrompt: "你是标题总结器，只输出简洁标题。",
                enableTools: false,
                thinkingLevel: "off",
                onDelta: { _, _ in }
            )
            var t = res.text
            if let regex = try? NSRegularExpression(pattern: "<think(ing)?>[\\s\\S]*?</think(ing)?>", options: [.caseInsensitive]) {
                t = regex.stringByReplacingMatches(in: t, range: NSRange(location: 0, length: t.utf16.count), withTemplate: "")
            }
            t = t.trimmingCharacters(in: .whitespacesAndNewlines.union(CharacterSet(charactersIn: "\"'“”‘’。！!.,")))
            return t.isEmpty ? String(userPrompt.prefix(16)) : String(t.prefix(24))
        } catch {
            return String(userPrompt.prefix(16))
        }
    }
}
