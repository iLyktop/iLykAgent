import SwiftUI
import UIKit

enum MarkdownBlock: Identifiable {
    case text(id: Int, content: String)
    case code(id: Int, language: String, content: String)
    case image(id: Int, alt: String, url: String)

    var id: Int {
        switch self {
        case .text(let id, _): return id
        case .code(let id, _, _): return id
        case .image(let id, _, _): return id
        }
    }
}

struct MarkdownView: View {
    let text: String
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        let blocks = Self.parseBlocks(text)
        VStack(alignment: .leading, spacing: 8) {
            ForEach(blocks) { block in
                switch block {
                case .text(_, let str):
                    if !str.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        renderInlineMarkdown(str)
                    }
                case .code(_, let lang, let code):
                    CodeBlockView(language: lang, code: code)
                case .image(_, let alt, let urlStr):
                    ChatImageView(alt: alt, urlString: urlStr)
                }
            }
        }
    }

    @ViewBuilder
    private func renderInlineMarkdown(_ raw: String) -> some View {
        if let attr = try? AttributedString(markdown: raw, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)) {
            Text(attr)
                .font(.system(size: 15))
                .foregroundColor(palette.textPrimary)
                .textSelection(.enabled)
        } else {
            Text(raw)
                .font(.system(size: 15))
                .foregroundColor(palette.textPrimary)
                .textSelection(.enabled)
        }
    }

    static func parseBlocks(_ raw: String) -> [MarkdownBlock] {
        var blocks: [MarkdownBlock] = []
        var nextId = 0
        let lines = raw.components(separatedBy: "\n")
        var inCode = false
        var codeLang = ""
        var buffer: [String] = []

        func flushText() {
            guard !buffer.isEmpty else { return }
            let joined = buffer.joined(separator: "\n")
            buffer.removeAll()
            appendWithImages(joined, blocks: &blocks, nextId: &nextId)
        }

        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("```") {
                if inCode {
                    blocks.append(.code(id: nextId, language: codeLang, content: buffer.joined(separator: "\n")))
                    nextId += 1
                    buffer.removeAll()
                    inCode = false
                    codeLang = ""
                } else {
                    flushText()
                    inCode = true
                    codeLang = String(trimmed.dropFirst(3)).trimmingCharacters(in: .whitespaces)
                }
            } else {
                buffer.append(line)
            }
        }
        if inCode {
            blocks.append(.code(id: nextId, language: codeLang, content: buffer.joined(separator: "\n")))
        } else {
            flushText()
        }
        return blocks
    }

    private static func appendWithImages(_ text: String, blocks: inout [MarkdownBlock], nextId: inout Int) {
        let pattern = #"!\[([^\]]*)\]\(([^)\s]+)\)"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else {
            blocks.append(.text(id: nextId, content: text))
            nextId += 1
            return
        }
        let ns = text as NSString
        let matches = regex.matches(in: text, range: NSRange(location: 0, length: ns.length))
        if matches.isEmpty {
            blocks.append(.text(id: nextId, content: text))
            nextId += 1
            return
        }
        var cursor = 0
        for m in matches {
            if m.range.location > cursor {
                let before = ns.substring(with: NSRange(location: cursor, length: m.range.location - cursor))
                if !before.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    blocks.append(.text(id: nextId, content: before))
                    nextId += 1
                }
            }
            let alt = ns.substring(with: m.range(at: 1))
            let url = ns.substring(with: m.range(at: 2))
            blocks.append(.image(id: nextId, alt: alt, url: url))
            nextId += 1
            cursor = m.range.location + m.range.length
        }
        if cursor < ns.length {
            let after = ns.substring(from: cursor)
            if !after.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                blocks.append(.text(id: nextId, content: after))
                nextId += 1
            }
        }
    }
}

struct CodeBlockView: View {
    let language: String
    let code: String
    @State private var copied = false
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(language.isEmpty ? "code" : language)
                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                    .foregroundColor(Color.white.opacity(0.75))
                Spacer()
                Button {
                    UIPasteboard.general.string = code
                    copied = true
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { copied = false }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: copied ? "checkmark" : "doc.on.doc")
                        Text(copied ? "已复制" : "复制")
                    }
                    .font(.system(size: 11))
                    .foregroundColor(Color.white.opacity(0.85))
                }
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(palette.codeHeader)

            ScrollView(.horizontal, showsIndicators: false) {
                Text(code)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundColor(palette.codeText)
                    .textSelection(.enabled)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .background(palette.codeBg)
        }
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

struct ChatImageView: View {
    let alt: String
    let urlString: String
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let localImage = loadLocalOrDataImage() {
                Image(uiImage: localImage)
                    .resizable()
                    .scaledToFit()
                    .frame(maxHeight: 320)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
            } else if let url = URL(string: urlString), urlString.hasPrefix("http") {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .empty:
                        HStack(spacing: 8) {
                            ProgressView()
                            Text("正在加载图片...")
                                .font(.caption)
                                .foregroundColor(palette.textMuted)
                        }
                        .frame(maxWidth: .infinity, minHeight: 80)
                        .background(palette.surfaceVariant)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    case .success(let image):
                        image
                            .resizable()
                            .scaledToFit()
                            .frame(maxHeight: 320)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    case .failure:
                        Text("图片加载失败：\(urlString)")
                            .font(.caption)
                            .foregroundColor(palette.danger)
                            .padding(8)
                            .background(palette.surfaceVariant)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    @unknown default:
                        EmptyView()
                    }
                }
            } else {
                Text("无法显示图片：\(urlString)")
                    .font(.caption)
                    .foregroundColor(palette.textMuted)
            }
            if !alt.isEmpty {
                Text(alt)
                    .font(.caption2)
                    .foregroundColor(palette.textMuted)
            }
        }
    }

    private func loadLocalOrDataImage() -> UIImage? {
        if urlString.hasPrefix("data:image"),
           let commaIdx = urlString.firstIndex(of: ",") {
            let b64 = String(urlString[urlString.index(after: commaIdx)...])
            if let data = Data(base64Encoded: b64) {
                return UIImage(data: data)
            }
        }
        if urlString.hasPrefix("file://"), let url = URL(string: urlString) {
            return UIImage(contentsOfFile: url.path)
        }
        if urlString.hasPrefix("/") {
            return UIImage(contentsOfFile: urlString)
        }
        return nil
    }
}
