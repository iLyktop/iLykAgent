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

/// Dedicated off-screen WKWebView search client (keeps real Safari WebKit JS/cookies so Bing/Baidu/Google don't return anti-bot poisoned results).
@MainActor
final class HeadlessSearchEngine: NSObject, WKNavigationDelegate {
    static let shared = HeadlessSearchEngine()

    struct WebSearchItem {
        let title: String
        let url: String
        let snippet: String
    }

    private let webView: WKWebView
    private var loadContinuation: CheckedContinuation<Bool, Never>?

    private override init() {
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = .default()
        cfg.defaultWebpagePreferences.allowsContentJavaScript = true
        webView = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), configuration: cfg)
        webView.customUserAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1"
        super.init()
        webView.navigationDelegate = self
    }

    func search(url: URL, engine: String, maxResults: Int, timeoutSeconds: Double = 12) async -> (items: [WebSearchItem], blockedReason: String?) {
        let loaded = await loadURL(url, timeoutSeconds: timeoutSeconds)
        if !loaded {
            return ([], "页面加载超时或网络受限")
        }

        // Wait briefly for dynamic JS results (Bing/Baidu/Google often hydrate results after initial load)
        for attempt in 0..<4 {
            try? await Task.sleep(nanoseconds: attempt == 0 ? 450_000_000 : 400_000_000)

            let curUrl = (webView.url?.absoluteString ?? "").lowercased()
            if curUrl.contains("wappass.baidu.com") || curUrl.contains("google.com/sorry") || curUrl.contains("/captcha") {
                return ([], "触发了搜索引擎人机验证（\(webView.url?.host ?? engine)），可切换搜索引擎或在右上角内置浏览器中手动通过一次验证")
            }

            let extracted = await extractResults(engine: engine, maxResults: maxResults)
            if !extracted.isEmpty {
                return (extracted, nil)
            }
        }

        return ([], nil)
    }

    private func loadURL(_ url: URL, timeoutSeconds: Double) async -> Bool {
        await withCheckedContinuation { cont in
            if let old = loadContinuation {
                loadContinuation = nil
                old.resume(returning: false)
            }
            loadContinuation = cont
            webView.stopLoading()
            webView.load(URLRequest(url: url, timeoutInterval: timeoutSeconds))

            Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(timeoutSeconds * 1_000_000_000))
                await MainActor.run {
                    guard let self = self, let pending = self.loadContinuation else { return }
                    self.loadContinuation = nil
                    pending.resume(returning: false)
                }
            }
        }
    }

    private func extractResults(engine: String, maxResults: Int) async -> [WebSearchItem] {
        let js: String
        switch engine {
        case "baidu":
            js = """
            (function() {
                var out = [];
                var seen = {};
                var cards = document.querySelectorAll('div.c-result, div.result, article, div.c-container');
                for (var i = 0; i < cards.length && out.length < \(maxResults); i++) {
                    var el = cards[i];
                    if (el.closest('.ec_wise_ad, .ec-tuiguang') || el.getAttribute('data-is-ad') === '1') continue;
                    var tpl = (el.getAttribute('tpl') || '').toLowerCase();
                    if (tpl.indexOf('ad') !== -1 || tpl === 'recommend_list' || tpl === 'rel_search') continue;

                    var titleEl = el.querySelector('h3, .c-title, .c-title-text, [class*="title"]');
                    var title = titleEl ? (titleEl.innerText || '').trim().replace(/\\s+/g, ' ') : '';
                    if (!title || title.length < 2) continue;

                    var url = '';
                    var dataLog = el.getAttribute('data-log');
                    if (dataLog) {
                        try {
                            var obj = JSON.parse(dataLog);
                            if (obj && obj.mu && obj.mu.indexOf('http') === 0) url = obj.mu;
                        } catch (e) {}
                    }
                    if (!url) {
                        var rl = el.querySelector('[rl-link-href]');
                        if (rl) {
                            var h = rl.getAttribute('rl-link-href') || '';
                            if (h.indexOf('http') === 0) url = h;
                        }
                    }
                    if (!url) {
                        var a = el.querySelector('h3 a[href^="http"], .c-title a[href^="http"], a[href^="http"]');
                        if (a && a.href && a.href.indexOf('baidu.com/baidu.php') === -1) url = a.href;
                    }
                    if (!url || seen[url] || seen[title]) continue;

                    var fullText = (el.innerText || '').trim().replace(/\\s+/g, ' ');
                    var snippet = fullText.replace(title, '').trim().slice(0, 260);
                    seen[url] = true;
                    seen[title] = true;
                    out.push({ title: title.slice(0, 120), url: url, snippet: snippet });
                }
                return out;
            })()
            """
        case "google":
            js = """
            (function() {
                var out = [];
                var seen = {};
                var headings = document.querySelectorAll('a h3, a div[role="heading"]');
                for (var i = 0; i < headings.length && out.length < \(maxResults); i++) {
                    var h = headings[i];
                    var a = h.closest('a');
                    if (!a || !a.href || a.href.indexOf('http') !== 0) continue;
                    var href = a.href;
                    if (href.indexOf('google.com/search') !== -1 || href.indexOf('accounts.google.') !== -1 || href.indexOf('support.google.') !== -1) continue;
                    var title = (h.innerText || '').trim().replace(/\\s+/g, ' ');
                    if (!title || seen[href]) continue;
                    var card = a.closest('div.MjjYud, div.g, div[data-hveid], div.xpd') || a.parentElement;
                    var txt = card ? (card.innerText || '').trim().replace(/\\s+/g, ' ') : '';
                    var snippet = txt.replace(title, '').trim().slice(0, 260);
                    seen[href] = true;
                    out.push({ title: title.slice(0, 120), url: href, snippet: snippet });
                }
                return out;
            })()
            """
        case "duckduckgo":
            js = """
            (function() {
                var out = [];
                var seen = {};
                var items = document.querySelectorAll('article[data-testid="result"], div.result, li[data-layout="organic"]');
                for (var i = 0; i < items.length && out.length < \(maxResults); i++) {
                    var el = items[i];
                    var a = el.querySelector('a[data-testid="result-title-a"], a.result__a, h2 a');
                    if (!a || !a.href || a.href.indexOf('http') !== 0) continue;
                    var title = (a.innerText || '').trim().replace(/\\s+/g, ' ');
                    if (!title || seen[a.href]) continue;
                    var snipEl = el.querySelector('[data-result="snippet"], .result__snippet');
                    var snippet = snipEl ? (snipEl.innerText || '').trim().replace(/\\s+/g, ' ').slice(0, 260) : '';
                    seen[a.href] = true;
                    out.push({ title: title.slice(0, 120), url: a.href, snippet: snippet });
                }
                return out;
            })()
            """
        default: // bing
            js = """
            (function() {
                var out = [];
                var seen = {};
                var items = document.querySelectorAll('li.b_algo');
                for (var i = 0; i < items.length && out.length < \(maxResults); i++) {
                    var el = items[i];
                    if (el.classList.contains('b_ad')) continue;
                    var a = el.querySelector('h2 a, .b_algoheader a');
                    if (!a || !a.href || a.href.indexOf('http') !== 0) continue;
                    var title = (a.innerText || '').trim().replace(/\\s+/g, ' ');
                    if (!title || seen[a.href]) continue;
                    var p = el.querySelector('.b_caption p, .b_algoSlug, .b_lineclamp2, .b_lineclamp3, p');
                    var snippet = p ? (p.innerText || '').trim().replace(/\\s+/g, ' ').slice(0, 260) : '';
                    seen[a.href] = true;
                    out.push({ title: title.slice(0, 120), url: a.href, snippet: snippet });
                }
                return out;
            })()
            """
        }

        return await withCheckedContinuation { cont in
            webView.evaluateJavaScript(js) { result, _ in
                guard let arr = result as? [[String: Any]] else {
                    cont.resume(returning: [])
                    return
                }
                let mapped: [WebSearchItem] = arr.compactMap { d in
                    guard let title = d["title"] as? String, !title.isEmpty,
                          let rawUrl = d["url"] as? String, !rawUrl.isEmpty else { return nil }
                    let snippet = (d["snippet"] as? String) ?? ""
                    return WebSearchItem(title: title, url: rawUrl, snippet: snippet)
                }
                cont.resume(returning: mapped)
            }
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        if let pending = loadContinuation {
            loadContinuation = nil
            pending.resume(returning: true)
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        let nsErr = error as NSError
        // Ignore NSURLErrorCancelled caused by client-side redirects during search page load
        if nsErr.domain == NSURLErrorDomain && nsErr.code == NSURLErrorCancelled { return }
        if let pending = loadContinuation {
            loadContinuation = nil
            pending.resume(returning: false)
        }
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain && nsErr.code == NSURLErrorCancelled { return }
        if let pending = loadContinuation {
            loadContinuation = nil
            pending.resume(returning: false)
        }
    }
}

