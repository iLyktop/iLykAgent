import SwiftUI
import WebKit

struct WebViewWrapper: UIViewRepresentable {
    let webView: WKWebView

    func makeUIView(context: Context) -> WKWebView {
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

struct BrowserSheetView: View {
    @ObservedObject private var browser = BrowserEngine.shared
    @State private var urlInput: String = ""
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    Button { browser.goBack() } label: {
                        Image(systemName: "chevron.left")
                            .foregroundColor(browser.canGoBack ? palette.textPrimary : palette.textMuted.opacity(0.4))
                    }
                    .disabled(!browser.canGoBack)

                    Button { browser.goForward() } label: {
                        Image(systemName: "chevron.right")
                            .foregroundColor(browser.canGoForward ? palette.textPrimary : palette.textMuted.opacity(0.4))
                    }
                    .disabled(!browser.canGoForward)

                    TextField("输入网址...", text: $urlInput)
                        .font(.system(size: 13))
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .submitLabel(.go)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(palette.surfaceVariant)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                        .onSubmit {
                            Task { _ = await browser.navigate(to: urlInput) }
                        }

                    Button {
                        if browser.isLoading {
                            browser.webView.stopLoading()
                        } else {
                            browser.reload()
                        }
                    } label: {
                        Image(systemName: browser.isLoading ? "xmark" : "arrow.clockwise")
                            .foregroundColor(palette.textPrimary)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(palette.surface)

                Divider().background(palette.border)

                WebViewWrapper(webView: browser.webView)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .navigationTitle("内置浏览器（可手动接管）")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
            .onAppear {
                urlInput = browser.currentURLString
                if browser.webView.url == nil {
                    Task { _ = await browser.navigate(to: "https://www.iLyk.top") }
                }
            }
            .onChange(of: browser.currentURLString) { newVal in
                urlInput = newVal
            }
        }
    }
}
