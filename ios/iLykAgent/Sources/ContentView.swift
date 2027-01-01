import SwiftUI

struct ContentView: View {
    @StateObject private var vm = AgentViewModel()
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let palette = IlykPalette.resolve(mode: vm.config.themeMode, systemScheme: colorScheme)

        ZStack(alignment: .leading) {
            ChatView(vm: vm)
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            if vm.showSidebar {
                Color.black.opacity(0.32)
                    .ignoresSafeArea()
                    .onTapGesture {
                        withAnimation(.easeInOut(duration: 0.22)) { vm.showSidebar = false }
                    }

                SidebarView(vm: vm)
                    .frame(width: min(UIScreen.main.bounds.width * 0.82, 320))
                    .frame(maxHeight: .infinity)
                    .shadow(color: Color.black.opacity(0.18), radius: 14, x: 4, y: 0)
                    .transition(.move(edge: .leading))
            }
        }
        .environment(\.ilykPalette, palette)
        .preferredColorScheme(vm.config.themeMode == "dark" ? .dark : (vm.config.themeMode == "light" ? .light : nil))
        .sheet(item: $vm.activeSheet) { sheet in
            Group {
                switch sheet {
                case .models:
                    ModelsManagerView(vm: vm)
                case .localModels:
                    LocalModelView(vm: vm)
                case .settings:
                    MoreSettingsView(vm: vm)
                case .workspace:
                    WorkspaceView(vm: vm)
                case .environment:
                    EnvironmentView(vm: vm)
                case .browser:
                    BrowserSheetView()
                }
            }
            .environment(\.ilykPalette, palette)
        }
        .onOpenURL { url in
            if url.pathExtension.lowercased() == "gguf" {
                Task.detached(priority: .userInitiated) {
                    if let imported = try? StorageManager.shared.importLocalModel(from: url) {
                        await MainActor.run {
                            vm.refreshLocalModels()
                            vm.config.selectedModel = ModelSelection(
                                providerId: ModelSelection.localGGUFProviderId,
                                model: imported.fileName
                            )
                            vm.saveConfig()
                            vm.activeSheet = .localModels
                        }
                    }
                }
            }
        }
    }
}
