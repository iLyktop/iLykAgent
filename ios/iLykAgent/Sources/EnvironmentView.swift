import SwiftUI

struct EnvironmentView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette

    @State private var selectedTab = 0 // 0=overview, 1=js, 2=sql
    @State private var jsInput = "const files = listFiles('');\nconsole.log('工作区文件:', JSON.stringify(files));\n1 + 2 * 3;"
    @State private var jsOutput = ""
    @State private var sqlInput = "SELECT sqlite_version() AS version;"
    @State private var sqlOutput = ""

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("模式", selection: $selectedTab) {
                    Text("环境状态").tag(0)
                    Text("JS 终端").tag(1)
                    Text("SQLite").tag(2)
                }
                .pickerStyle(.segmented)
                .padding()

                if selectedTab == 0 {
                    overviewTab
                } else if selectedTab == 1 {
                    jsConsoleTab
                } else {
                    sqlConsoleTab
                }
            }
            .background(palette.bg)
            .navigationTitle("本地执行环境")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }

    private var overviewTab: some View {
        List {
            Section("iOS 原生内置引擎（零越狱 · 即开即用）") {
                statusRow(name: "JavaScriptCore 引擎", detail: "支持 console.log / 读写工作区文件", ok: true)
                statusRow(name: "SQLite3 数据库", detail: "项目内置 workspace.db", ok: true)
                statusRow(name: "WKWebView 浏览器", detail: "支持点击/输入/JS/截图/手动接管", ok: true)
                statusRow(name: "Files 文件共享", detail: "可在 iPhone「文件」App 直接访问项目", ok: true)
            }
            Section("可选：远程 Linux 执行桥接") {
                TextField("HTTP 接口地址（如 https://your-vps/exec）", text: $vm.config.remoteExecUrl)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                SecureField("Bearer Token（可选）", text: $vm.config.remoteExecToken)
                Button("保存远程配置") {
                    vm.saveConfig()
                }
                Text("说明：受 iOS 沙盒 W^X 限制，未越狱设备无法直接运行 PRoot/Alpine 原生二进制。如需跑 python3 / node / git / gcc，可填入自建 VPS/NAS 的 HTTP Shell 桥接接口。")
                    .font(.caption)
                    .foregroundColor(palette.textMuted)
            }
        }
    }

    private var jsConsoleTab: some View {
        VStack(alignment: .leading, spacing: 10) {
            TextEditor(text: $jsInput)
                .font(.system(size: 13, design: .monospaced))
                .frame(height: 150)
                .padding(8)
                .background(palette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            Button {
                dismissKeyboard()
                let res = ToolEngine.shared.runJavaScript(code: jsInput, projectId: vm.config.activeProjectId)
                jsOutput = res.output
            } label: {
                Label("运行 JavaScript", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(palette.accent)
                    .foregroundColor(.white)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
            }
            ScrollView {
                Text(jsOutput.isEmpty ? "输出将显示在这里..." : jsOutput)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundColor(palette.codeText)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(10)
            }
            .background(palette.codeBg)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .onTapGesture { dismissKeyboard() }
        }
        .padding()
    }

    private var sqlConsoleTab: some View {
        VStack(alignment: .leading, spacing: 10) {
            TextEditor(text: $sqlInput)
                .font(.system(size: 13, design: .monospaced))
                .frame(height: 130)
                .padding(8)
                .background(palette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            Button {
                dismissKeyboard()
                let res = ToolEngine.shared.runSQLite(sql: sqlInput, dbName: "workspace.db", projectId: vm.config.activeProjectId)
                sqlOutput = res.output
            } label: {
                Label("执行 SQL", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(palette.accent)
                    .foregroundColor(.white)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
            }
            ScrollView {
                Text(sqlOutput.isEmpty ? "查询结果将显示在这里..." : sqlOutput)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundColor(palette.codeText)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(10)
            }
            .background(palette.codeBg)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .onTapGesture { dismissKeyboard() }
        }
        .padding()
    }

    private func statusRow(name: String, detail: String, ok: Bool) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(name).font(.system(size: 14, weight: .semibold))
                Text(detail).font(.caption).foregroundColor(palette.textMuted)
            }
            Spacer()
            Image(systemName: ok ? "checkmark.circle.fill" : "minus.circle")
                .foregroundColor(ok ? palette.ok : palette.textMuted)
        }
    }
}
