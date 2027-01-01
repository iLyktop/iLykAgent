import SwiftUI

struct SidebarView: View {
    @ObservedObject var vm: AgentViewModel
    @Environment(\.ilykPalette) private var palette
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Header
            HStack(spacing: 10) {
                ZStack {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(palette.accent)
                        .frame(width: 40, height: 40)
                    Image(systemName: "terminal.fill")
                        .foregroundColor(.white)
                        .font(.system(size: 18, weight: .semibold))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("iLykAgent")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(palette.textPrimary)
                    Text("iOS Studio v1.1 · @iLyktop")
                        .font(.system(size: 11))
                        .foregroundColor(palette.textMuted)
                }
                Spacer()
                Button {
                    withAnimation { vm.showSidebar = false }
                } label: {
                    Image(systemName: "xmark")
                        .foregroundColor(palette.textSecondary)
                        .padding(6)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 16)
            .padding(.bottom, 12)

            Divider().background(palette.border)

            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    // Quick Actions 3x2 grid
                    LazyVGrid(columns: [
                        GridItem(.flexible(), spacing: 8),
                        GridItem(.flexible(), spacing: 8),
                        GridItem(.flexible(), spacing: 8)
                    ], spacing: 8) {
                        quickTile(icon: "plus.bubble.fill", label: "新对话") {
                            vm.createNewConversation()
                        }
                        quickTile(icon: "memorychip.fill", label: "本地 GGUF") {
                            vm.showSidebar = false
                            vm.activeSheet = .localModels
                        }
                        quickTile(icon: "cpu.fill", label: "云端 API") {
                            vm.showSidebar = false
                            vm.activeSheet = .models
                        }
                        quickTile(icon: "folder.fill", label: "项目管理") {
                            vm.showSidebar = false
                            vm.activeSheet = .workspace
                        }
                        quickTile(icon: "bolt.shield.fill", label: "本地环境") {
                            vm.showSidebar = false
                            vm.activeSheet = .environment
                        }
                        quickTile(icon: "gearshape.fill", label: "更多设置") {
                            vm.showSidebar = false
                            vm.activeSheet = .settings
                        }
                    }

                    Button {
                        vm.showSidebar = false
                        vm.activeSheet = .browser
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "globe")
                                .font(.system(size: 13))
                                .foregroundColor(palette.accent)
                            Text("打开内置浏览器（可手动接管）")
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundColor(palette.textPrimary)
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.system(size: 11))
                                .foregroundColor(palette.textMuted)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(palette.surfaceVariant)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    }

                    // Active project badge
                    HStack(spacing: 6) {
                        Image(systemName: "folder")
                            .font(.system(size: 12))
                            .foregroundColor(palette.accent)
                        Text("当前项目：\(vm.activeProject.name)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundColor(palette.textSecondary)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(palette.accentSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 8))

                    // History list
                    Text("历史对话 (\(vm.conversations.count))")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(palette.textMuted)
                        .padding(.top, 4)

                    if vm.conversations.isEmpty {
                        Text("暂无历史对话，点击上方「新对话」开始。")
                            .font(.system(size: 12))
                            .foregroundColor(palette.textMuted)
                            .padding(.vertical, 12)
                    } else {
                        VStack(spacing: 6) {
                            ForEach(vm.conversations) { conv in
                                let selected = conv.id == vm.activeConversationId
                                HStack(spacing: 8) {
                                    Button {
                                        vm.selectConversation(conv.id)
                                    } label: {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(conv.title)
                                                .font(.system(size: 13.5, weight: selected ? .semibold : .regular))
                                                .foregroundColor(selected ? palette.accent : palette.textPrimary)
                                                .lineLimit(1)
                                            Text("\(conv.messages.count) 条消息")
                                                .font(.system(size: 10.5))
                                                .foregroundColor(palette.textMuted)
                                        }
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                    }
                                    Button {
                                        vm.deleteConversation(conv.id)
                                    } label: {
                                        Image(systemName: "trash")
                                            .font(.system(size: 12))
                                            .foregroundColor(palette.textMuted)
                                            .padding(6)
                                    }
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 8)
                                .background(selected ? palette.accentSoft : palette.surfaceVariant.opacity(0.6))
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                            }
                        }
                    }
                }
                .padding(14)
            }

            Divider().background(palette.border)

            // Author footer
            HStack(spacing: 12) {
                Button {
                    if let u = URL(string: "https://www.iLyk.top") { openURL(u) }
                } label: {
                    Text("www.iLyk.top")
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundColor(palette.accent)
                }
                Text("·").foregroundColor(palette.textMuted)
                Button {
                    if let u = URL(string: "https://github.com/iLyktop") { openURL(u) }
                } label: {
                    Text("GitHub @iLyktop")
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundColor(palette.textSecondary)
                }
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(palette.surface)
    }

    private func quickTile(icon: String, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 16))
                    .foregroundColor(palette.accent)
                Text(label)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(palette.textPrimary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 10)
            .background(palette.surfaceVariant)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
    }
}
