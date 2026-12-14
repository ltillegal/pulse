import SwiftUI

struct RootView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    @State private var tab = RootView.initialTab

    private static var initialTab: Int {
        if let argument = ProcessInfo.processInfo.arguments.first(where: { $0.hasPrefix("-tab=") }),
           let value = Int(argument.dropFirst("-tab=".count)) {
            return value
        }
        return 0
    }
    @State private var showingPlayer = false

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        TabView(selection: $tab) {
            LibraryView()
                .tag(0)
                .tabItem {
                    Label {
                        Text(L10n.t("Library"))
                    } icon: {
                        Image(systemName: "music.note.list")
                    }
                }

            PlaylistsView()
                .tag(1)
                .tabItem {
                    Label {
                        Text(L10n.t("Playlists"))
                    } icon: {
                        Image(systemName: "text.badge.plus")
                    }
                }

            SettingsView()
                .tag(2)
                .tabItem {
                    Label {
                        Text(L10n.t("Settings"))
                    } icon: {
                        Image(systemName: "gearshape")
                    }
                }
        }
        .tint(theme.accent)
        .preferredColorScheme(themeStore.theme.isLight ? .light : .dark)
        .onChange(of: player.current?.id) { _, _ in
            guard let track = player.current else { return }
            track.playCount += 1
            track.lastPlayedAt = .now
            try? context.save()
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if player.current != nil {
                MiniPlayer(onOpen: { showingPlayer = true })
            }
        }
        .sheet(isPresented: $showingPlayer) {
            PlayerView()
        }
    }
}
