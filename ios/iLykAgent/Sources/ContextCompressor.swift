import Foundation

struct ContextPrepareResult {
    let messages: [ChatMessage]
    let summaryPrefix: String
    let estimatedTokens: Int
    let tokenBudget: Int
    let foldedToolCount: Int
    let compressedOldCount: Int
    let needsLLMSummary: Bool
    let messagesToSummarize: [ChatMessage]
    let nextCompressedUpToCount: Int
}

final class ContextCompressor {
    static let shared = ContextCompressor()
    private init() {}

    /// Fast heuristic token estimator supporting Chinese (~1.6 chars/token) + English/Code (~3.8 chars/token).
    static func estimateTokens(_ text: String) -> Int {
        guard !text.isEmpty else { return 0 }
        var cjk = 0
        var other = 0
        for scalar in text.unicodeScalars {
            if scalar.value >= 0x4E00 && scalar.value <= 0x9FFF {
                cjk += 1
            } else {
                other += 1
            }
        }
        return Int(Double(cjk) * 0.75 + Double(other) * 0.28) + 4
    }

    static func estimateMessagesTokens(_ messages: [ChatMessage], systemPrompt: String) -> Int {
        var total = estimateTokens(systemPrompt)
        for m in messages {
            total += estimateTokens(m.content) + 6
            for tc in m.toolCalls {
                total += estimateTokens(tc.name) + estimateTokens(tc.argumentsJson) + 8
            }
            for att in m.attachments {
                if let t = att.text { total += estimateTokens(t) }
            }
        }
        return total
    }

    /// Prepare history for an API/Local call with configurable tool folding and rolling window compression.
    func prepare(
        conversation: Conversation,
        systemPrompt: String,
        isLocal: Bool,
        localContextLength: Int,
        opt: ContextOptConfig
    ) -> ContextPrepareResult {
        let budget = isLocal ? max(512, localContextLength - 512) : max(4096, opt.cloudContextBudget)
        let threshold = Int(Double(budget) * min(0.95, max(0.45, opt.compressThresholdRatio)))

        let allMsgs = conversation.messages
        let startIdx = min(conversation.compressedUpToCount, allMsgs.count)
        let tail = Array(allMsgs[startIdx...])
        let keepRecent = max(2, opt.keepRecentMessages)

        var foldedCount = 0
        var processed: [ChatMessage] = []

        // Step 1: Fold old tool outputs beyond recent window (zero-cost massive context savings)
        let foldCutoff = max(0, tail.count - keepRecent)
        for (idx, msg) in tail.enumerated() {
            var copy = msg
            if opt.foldOldToolOutputs && msg.role == "tool" && idx < foldCutoff {
                let len = msg.content.count
                if len > 240 {
                    let preview = String(msg.content.prefix(140)).replacingOccurrences(of: "\n", with: " ")
                    copy.content = "[已折叠旧工具输出: \(msg.toolName ?? "tool") · 原 \(len) 字] \(preview)..."
                    foldedCount += 1
                }
            } else if msg.role == "tool" && opt.toolOutputMaxChars > 0 && msg.content.count > opt.toolOutputMaxChars {
                copy.content = ToolEngine.truncateOutput(msg.content, maxChars: opt.toolOutputMaxChars)
            }
            // Never pass previous thinking blocks back into prompt
            copy.thinking = nil
            processed.append(copy)
        }

        let summaryPrefix = conversation.compressedSummary.trimmingCharacters(in: .whitespacesAndNewlines)
        let sysWithSummary = summaryPrefix.isEmpty ? systemPrompt : "\(systemPrompt)\n\n【前情对话压缩摘要】\n\(summaryPrefix)"
        var est = Self.estimateMessagesTokens(processed, systemPrompt: sysWithSummary)

        // Step 2: Check if over threshold -> request rolling compression of older turns
        if opt.autoCompress && est > threshold && processed.count > keepRecent + 1 {
            let cutCount = max(2, processed.count - keepRecent)
            // Ensure we don't split right between an assistant tool_call and its tool_result
            var safeCut = cutCount
            while safeCut < processed.count && processed[safeCut].role == "tool" {
                safeCut += 1
            }
            if safeCut < processed.count && safeCut > 0 {
                let toCompress = Array(processed[0..<safeCut])
                let remaining = Array(processed[safeCut...])
                let nextUpTo = startIdx + safeCut

                if opt.strategy == "hybrid_summary" {
                    return ContextPrepareResult(
                        messages: remaining,
                        summaryPrefix: summaryPrefix,
                        estimatedTokens: Self.estimateMessagesTokens(remaining, systemPrompt: sysWithSummary),
                        tokenBudget: budget,
                        foldedToolCount: foldedCount,
                        compressedOldCount: safeCut,
                        needsLLMSummary: true,
                        messagesToSummarize: toCompress,
                        nextCompressedUpToCount: nextUpTo
                    )
                } else {
                    // Pure rule-based fast digest (zero extra model call)
                    let digest = buildRuleDigest(existingSummary: summaryPrefix, messages: toCompress)
                    let newSys = "\(systemPrompt)\n\n【前情对话压缩摘要】\n\(digest)"
                    est = Self.estimateMessagesTokens(remaining, systemPrompt: newSys)
                    return ContextPrepareResult(
                        messages: remaining,
                        summaryPrefix: digest,
                        estimatedTokens: est,
                        tokenBudget: budget,
                        foldedToolCount: foldedCount,
                        compressedOldCount: safeCut,
                        needsLLMSummary: false,
                        messagesToSummarize: [],
                        nextCompressedUpToCount: nextUpTo
                    )
                }
            }
        }

        // Step 3: Emergency hard drop if still exceeding 95% of budget
        while est > Int(Double(budget) * 0.95) && processed.count > 2 {
            processed.removeFirst()
            while let first = processed.first, first.role == "tool" {
                processed.removeFirst()
            }
            est = Self.estimateMessagesTokens(processed, systemPrompt: sysWithSummary)
        }

        return ContextPrepareResult(
            messages: processed,
            summaryPrefix: summaryPrefix,
            estimatedTokens: est,
            tokenBudget: budget,
            foldedToolCount: foldedCount,
            compressedOldCount: 0,
            needsLLMSummary: false,
            messagesToSummarize: [],
            nextCompressedUpToCount: startIdx
        )
    }

    /// Zero-inference deterministic digest fallback
    func buildRuleDigest(existingSummary: String, messages: [ChatMessage]) -> String {
        var bullets: [String] = []
        if !existingSummary.isEmpty {
            bullets.append(existingSummary)
        }
        for m in messages {
            let clean = m.content.replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            switch m.role {
            case "user":
                if !clean.isEmpty { bullets.append("用户: \(clean.prefix(120))") }
            case "assistant":
                if !m.toolCalls.isEmpty {
                    let names = m.toolCalls.map { $0.name }.joined(separator: ",")
                    bullets.append("助手调用[\(names)]" + (clean.isEmpty ? "" : ": \(clean.prefix(100))"))
                } else if !clean.isEmpty {
                    bullets.append("助手: \(clean.prefix(140))")
                }
            case "tool":
                if !clean.isEmpty {
                    bullets.append("工具[\(m.toolName ?? "tool")]: \(clean.prefix(90))")
                }
            default:
                break
            }
        }
        let joined = bullets.joined(separator: "\n")
        return joined.count > 1600 ? String(joined.suffix(1600)) : joined
    }

    func buildSummaryPrompt(existingSummary: String, messages: [ChatMessage]) -> String {
        let transcript = messages.map { m -> String in
            let snippet = m.content.count > 500 ? String(m.content.prefix(500)) + "..." : m.content
            if m.role == "tool" {
                return "[工具 \(m.toolName ?? "tool")]: \(snippet)"
            }
            return "[\(m.role == "user" ? "用户" : "助手")]: \(snippet)"
        }.joined(separator: "\n")

        return """
        请把以下历史对话和工具结果压缩成一份简洁、高密度的中文摘要（不超过 220 字），重点保留：
        1. 用户的核心目标和约束
        2. 已经修改/创建的文件名、关键数据或结论
        3. 下一步待办事项
        不要寒暄，直接输出要点列表。

        \(existingSummary.isEmpty ? "" : "已有前情摘要：\n\(existingSummary)\n\n")新增对话记录：
        \(transcript)
        """
    }
}
