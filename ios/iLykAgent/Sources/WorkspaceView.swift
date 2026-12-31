import SwiftUI

struct WorkspaceView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.ilykPalette) private var palette

    @State private var newProjectName = ""
    @State private var files: [WorkspaceFileInfo] = []
    @State private var previewTitle = ""
    @State private var previewText: String? = nil

    var body: some View {
        NavigationStack {
            List {
                Section("新建虚拟项目") {
                    HStack {
                        TextField("输入项目名称...", text: $newProjectName)
                        Button("创建") {
                            vm.createProject(name: newProjectName)
                            newProjectName = ""
                            refreshFiles()
                        }
                        .disabled(newProjectName.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }

                Section("项目列表（已同步 iPhone「文件」App）") {
                    ForEach(vm.projects) { p in
                        let active = p.id == vm.config.activeProjectId
                        Button {
                            vm.selectProject(p.id)
                            refreshFiles()
                        } label: {
                            HStack {
                                Image(systemName: active ? "folder.fill" : "folder")
                                    .foregroundColor(active ? palette.accent : palette.textMuted)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(p.name)
                                        .font(.system(size: 14, weight: active ? .semibold : .regular))
                                        .foregroundColor(palette.textPrimary)
                                    Text("projects/\(p.id)")
                                        .font(.caption2)
                                        .foregroundColor(palette.textMuted)
                                }
                                Spacer()
                                if active {
                                    Text("当前")
                                        .font(.caption2)
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(palette.accentSoft)
                                        .foregroundColor(palette.accent)
                                        .clipShape(Capsule())
                                }
                            }
                        }
                        .swipeActions {
                            if p.id != "default" {
                                Button(role: .destructive) {
                                    vm.deleteProject(p.id)
                                    refreshFiles()
                                } label: {
                                    Label("删除", systemImage: "trash")
                                }
                            }
                        }
                    }
                }

                Section("当前项目文件 (\(files.count))") {
                    if files.isEmpty {
                        Text("当前目录为空，可以让 AI 创建文件或在此项目下上传附件。")
                            .font(.caption)
                            .foregroundColor(palette.textMuted)
                    } else {
                        ForEach(files) { f in
                            HStack {
                                Image(systemName: f.isDirectory ? "folder.fill" : "doc.text")
                                    .foregroundColor(f.isDirectory ? palette.warn : palette.textSecondary)
                                Text(f.relativePath)
                                    .font(.system(size: 13))
                                    .lineLimit(1)
                                Spacer()
                                if !f.isDirectory {
                                    Button("查看") {
                                        previewTitle = f.name
                                        previewText = (try? String(contentsOf: f.fullURL, encoding: .utf8)) ?? "(二进制文件，请在「文件」App 中打开)"
                                    }
                                    .font(.caption)
                                    ShareLink(item: f.fullURL) {
                                        Image(systemName: "square.and.arrow.up")
                                            .font(.caption)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("项目管理与文件")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
            .onAppear { refreshFiles() }
            .sheet(isPresented: Binding(get: { previewText != nil }, set: { if !$0 { previewText = nil } })) {
                NavigationStack {
                    ScrollView {
                        Text(previewText ?? "")
                            .font(.system(size: 12.5, design: .monospaced))
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding()
                    }
                    .navigationTitle(previewTitle)
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("关闭") { previewText = nil }
                        }
                    }
                }
            }
        }
    }

    private func refreshFiles() {
        files = StorageManager.shared.listWorkspaceFiles(projectId: vm.config.activeProjectId, recursive: true)
    }
}
