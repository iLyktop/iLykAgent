import Foundation
import WebKit
import UIKit

@MainActor
final class BrowserEngine: NSObject, ObservableObject, WKNavigationDelegate {
    static let shared = BrowserEngine()

    let webView: WKWebView
    @Published var currentURLString: String = "https://www.iLyk.top"
    @Published var pageTitle: String = ""
    @Published var isLoading: Bool = false
    @Published var canGoBack: Bool = false
    @Published var canGoForward: Bool = false

    private var navContinuation: CheckedContinuation<String, Never>?

    private override init() {
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.defaultWebpagePreferences.allowsContentJavaScript = true
        webView = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), configuration: cfg)
        webView.customUserAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
        super.init()
        webView.navigationDelegate = self
    }

    func navigate(to rawUrl: String, timeoutSeconds: Double = 20) async -> String {
        var urlStr = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if !urlStr.contains("://") {
            urlStr = "https://" + urlStr
        }
        guard let url = URL(string: urlStr) else {
            return "错误：无效的 URL: \(rawUrl)"
        }
        currentURLString = urlStr

        return await withCheckedContinuation { continuation in
            if let old = navContinuation {
                navContinuation = nil
                old.resume(returning: "已中断前一个导航")
            }
            navContinuation = continuation
            isLoading = true
            webView.load(URLRequest(url: url, timeoutInterval: timeoutSeconds))

            Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(timeoutSeconds * 1_000_000_000))
                await MainActor.run {
                    guard let self = self, let pending = self.navContinuation else { return }
                    self.navContinuation = nil
                    self.isLoading = false
                    pending.resume(returning: "页面加载超时（\(Int(timeoutSeconds))s），当前 URL: \(self.webView.url?.absoluteString ?? urlStr)")
                }
            }
        }
    }

    func goBack() { if webView.canGoBack { webView.goBack() } }
    func goForward() { if webView.canGoForward { webView.goForward() } }
    func reload() { webView.reload() }

    func getPageText() async -> String {
        let js = """
        (function() {
            var title = document.title || '';
            var url = location.href || '';
            var text = (document.body ? document.body.innerText : '').replace(/\\n{3,}/g, '\\n\\n').trim();
            if (text.length > 12000) text = text.substring(0, 12000) + '\\n...(已截断)';
            var links = Array.from(document.querySelectorAll('a[href]')).slice(0, 30).map(function(a, i) {
                return (i+1) + '. ' + (a.innerText || '').trim().slice(0, 60) + ' -> ' + a.href;
            }).join('\\n');
            return '标题: ' + title + '\\nURL: ' + url + '\\n\\n正文:\\n' + text + (links ? '\\n\\n主要链接:\\n' + links : '');
        })()
        """
        return await evalJS(js)
    }

    func click(selector: String) async -> String {
        let escaped = jsStringLiteral(selector)
        let js = """
        (function() {
            var sel = \(escaped);
            var el = null;
            try { el = document.querySelector(sel); } catch (e) {}
            if (!el) {
                var all = Array.from(document.querySelectorAll('a, button, input[type=submit], [role=button]'));
                el = all.find(function(x) { return (x.innerText || x.value || '').trim().includes(sel); });
            }
            if (!el) return '未找到元素: ' + sel;
            el.scrollIntoView({block: 'center'});
            el.click();
            return '已点击: ' + (el.innerText || el.value || sel).trim().slice(0, 80);
        })()
        """
        let res = await evalJS(js)
        try? await Task.sleep(nanoseconds: 800_000_000)
        return res
    }

    func typeText(selector: String, text: String, submit: Bool = false) async -> String {
        let escSel = jsStringLiteral(selector)
        let escTxt = jsStringLiteral(text)
        let js = """
        (function() {
            var sel = \(escSel);
            var txt = \(escTxt);
            var el = null;
            try { el = document.querySelector(sel); } catch (e) {}
            if (!el) return '未找到输入框: ' + sel;
            el.focus();
            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
            var taSetter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value');
            if (el.tagName === 'TEXTAREA' && taSetter && taSetter.set) {
                taSetter.set.call(el, txt);
            } else if (setter && setter.set) {
                setter.set.call(el, txt);
            } else {
                el.value = txt;
            }
            el.dispatchEvent(new Event('input', {bubbles: true}));
            el.dispatchEvent(new Event('change', {bubbles: true}));
            if (\(submit ? "true" : "false")) {
                if (el.form) el.form.submit();
                else el.dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', bubbles: true}));
            }
            return '已输入文本到: ' + sel;
        })()
        """
        return await evalJS(js)
    }

    func evalJS(_ script: String) async -> String {
        await withCheckedContinuation { continuation in
            webView.evaluateJavaScript(script) { result, error in
                if let error = error {
                    continuation.resume(returning: "JS 执行错误: \(error.localizedDescription)")
                } else if let result = result {
                    if let dict = result as? [String: Any],
                       let data = try? JSONSerialization.data(withJSONObject: dict, options: [.prettyPrinted]),
                       let str = String(data: data, encoding: .utf8) {
                        continuation.resume(returning: str)
                    } else if let arr = result as? [Any],
                              let data = try? JSONSerialization.data(withJSONObject: arr, options: [.prettyPrinted]),
                              let str = String(data: data, encoding: .utf8) {
                        continuation.resume(returning: str)
                    } else {
                        continuation.resume(returning: String(describing: result))
                    }
                } else {
                    continuation.resume(returning: "undefined")
                }
            }
        }
    }

    func takeScreenshot(projectId: String) async -> (path: String?, message: String) {
        let config = WKSnapshotConfiguration()
        return await withCheckedContinuation { continuation in
            webView.takeSnapshot(with: config) { image, error in
                if let error = error {
                    continuation.resume(returning: (nil, "截图失败: \(error.localizedDescription)"))
                    return
                }
                guard let image = image, let data = image.pngData() else {
                    continuation.resume(returning: (nil, "截图生成失败"))
                    return
                }
                let filename = "screenshot_\(Int(Date().timeIntervalSince1970)).png"
                if let fileURL = StorageManager.shared.resolveSafeURL(in: projectId, relativePath: filename) {
                    do {
                        try data.write(to: fileURL, options: .atomic)
                        continuation.resume(returning: (filename, "截图已保存到工作区: \(filename)"))
                        return
                    } catch {
                        continuation.resume(returning: (nil, "保存截图失败: \(error.localizedDescription)"))
                        return
                    }
                }
                continuation.resume(returning: (nil, "无法解析截图保存路径"))
            }
        }
    }

    private func jsStringLiteral(_ value: String) -> String {
        if let data = try? JSONSerialization.data(withJSONObject: [value]),
           let arr = String(data: data, encoding: .utf8),
           arr.count >= 2 {
            return String(arr.dropFirst().dropLast())
        }
        let escaped = value
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "\"", with: "\\\"")
            .replacingOccurrences(of: "\n", with: "\\n")
        return "\"\(escaped)\""
    }

    // MARK: - WKNavigationDelegate
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        currentURLString = webView.url?.absoluteString ?? currentURLString
        pageTitle = webView.title ?? ""
        isLoading = false
        canGoBack = webView.canGoBack
        canGoForward = webView.canGoForward

        if let pending = navContinuation {
            navContinuation = nil
            Task { [weak self] in
                let summary = await self?.getPageText() ?? "加载完成"
                pending.resume(returning: summary)
            }
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        isLoading = false
        canGoBack = webView.canGoBack
        canGoForward = webView.canGoForward
        if let pending = navContinuation {
            navContinuation = nil
            pending.resume(returning: "页面加载失败: \(error.localizedDescription)")
        }
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        isLoading = false
        canGoBack = webView.canGoBack
        canGoForward = webView.canGoForward
        if let pending = navContinuation {
            navContinuation = nil
            pending.resume(returning: "页面加载失败: \(error.localizedDescription)")
        }
    }
}
