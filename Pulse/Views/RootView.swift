import SwiftUI

struct RootView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var update: UpdateCenter
    @Environment(\.openURL) private var openURL

    @State private var tab = RootView.initialTab

    private static var initialTab: Int {
        if let argument = ProcessInfo.processInfo.arguments.first(where: { $0.hasPrefix("-tab=") }),
           let value = Int(argument.dropFirst("-tab=".count)) {
            return value
        }
        return 0
    }
    @State private var showingPlayer = false
    @State private var dismissedUpdate: String?

    private var theme: Palette { themeStore.theme.palette }

    private var availableUpdate: UpdateInfo? {
        if case .available(let info) = update.state { return info }
        return nil
    }

    private var updateAlertPresented: Binding<Bool> {
        Binding(
            get: { availableUpdate != nil && dismissedUpdate != availableUpdate?.versionName },
            set: { presented in
                if !presented { dismissedUpdate = availableUpdate?.versionName }
            }
        )
    }

    var body: some View {
        TabView(selection: $tab) {
            LibraryView()
                .miniPlayerInset(onOpen: { showingPlayer = true })
                .tag(0)
                .tabItem {
                    Label {
                        Text(L10n.t("Library"))
                    } icon: {
                        Image(systemName: "music.note.list")
                    }
                }

            PlaylistsView()
                .miniPlayerInset(onOpen: { showingPlayer = true })
                .tag(1)
                .tabItem {
                    Label {
                        Text(L10n.t("Playlists"))
                    } icon: {
                        Image(systemName: "text.badge.plus")
                    }
                }

            PlayerTabScreen()
                .tag(2)
                .tabItem {
                    Label {
                        Text(L10n.t("Player"))
                    } icon: {
                        Image(systemName: "play.circle")
                    }
                }

            SettingsView()
                .miniPlayerInset(onOpen: { showingPlayer = true })
                .tag(3)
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
        .sheet(isPresented: $showingPlayer) {
            PlayerView()
        }
        .task {
            await update.check()
        }
        .alert(L10n.t("Update available: %@", availableUpdate?.versionName ?? ""), isPresented: updateAlertPresented) {
            Button(L10n.t("Update")) {
                if let info = availableUpdate, let url = URL(string: info.ipaUrl) { openURL(url) }
                dismissedUpdate = availableUpdate?.versionName
            }
            Button(L10n.t("Later"), role: .cancel) {}
        } message: {
            Text(updateMessage)
        }
    }

    private var updateMessage: String {
        let hint = L10n.t("Download the new version in Safari, then install it with AltStore, LiveContainer or Files.")
        if let notes = availableUpdate?.notes, !notes.isEmpty {
            return notes + "\n\n" + hint
        }
        return hint
    }
}

/// Content of the Player tab: the Now Playing view when a track exists, or a
/// short empty state otherwise. The mini player is hidden on this tab.
private struct PlayerTabScreen: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        if player.current == nil {
            ZStack {
                LinearGradient(colors: [theme.bg, theme.bgBottom], startPoint: .top, endPoint: .bottom)
                    .ignoresSafeArea()
                VStack(spacing: 12) {
                    Image(systemName: "play.circle")
                        .font(.system(size: 64))
                        .foregroundStyle(theme.textDim)
                    Text(L10n.t("Nothing playing"))
                        .font(.headline)
                        .foregroundStyle(theme.text)
                    Text(L10n.t("Pick a track in the Library."))
                        .font(.subheadline)
                        .foregroundStyle(theme.textDim)
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 32)
            }
        } else {
            PlayerView(embeddedInTab: true)
        }
    }
}

/// Places the mini player above the tab bar of the tab it is applied to, so
/// the tab bar itself stays tappable.
private struct MiniPlayerInset: ViewModifier {
    @EnvironmentObject private var player: PlayerEngine
    let onOpen: () -> Void

    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom, spacing: 0) {
            if player.current != nil {
                MiniPlayer(onOpen: onOpen)
            }
        }
    }
}

private extension View {
    func miniPlayerInset(onOpen: @escaping () -> Void) -> some View {
        modifier(MiniPlayerInset(onOpen: onOpen))
    }
}
