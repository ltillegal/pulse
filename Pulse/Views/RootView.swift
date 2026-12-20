import SwiftUI
import SwiftData

struct RootView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var update: UpdateCenter
    @Environment(\.openURL) private var openURL

    @State private var tab = RootView.initialTab
    @State private var restoringSession = RootView.restorationEnabled
    @State private var suppressPlayCountId: String?

    private static var restorationEnabled: Bool {
        let arguments = ProcessInfo.processInfo.arguments
        return !arguments.contains("-ui-testing")
            && !arguments.contains("-demo")
            && !arguments.contains(where: { $0.hasPrefix("-tab=") })
    }

    private static var initialTab: Int {
        if let argument = ProcessInfo.processInfo.arguments.first(where: { $0.hasPrefix("-tab=") }),
           let value = Int(argument.dropFirst("-tab=".count)) {
            return value
        }
        if restorationEnabled, PlayerEngine.storedLastTrackId != nil { return 2 }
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

            PlayerTabScreen(onClose: { tab = 0 })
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
            if suppressPlayCountId == track.id {
                suppressPlayCountId = nil
                return
            }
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
        .task {
            await restoreLastSession()
        }
        .task {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            await LibraryMaintenance.refreshIfNeeded(context: context)
        }
        .overlay {
            if restoringSession && player.current == nil {
                ZStack {
                    LinearGradient(colors: [theme.bg, theme.bgBottom],
                                   startPoint: .top, endPoint: .bottom)
                        .ignoresSafeArea()
                    ProgressView()
                        .tint(theme.accent)
                }
            }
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

    @MainActor private func restoreLastSession() async {
        defer { restoringSession = false }
        guard RootView.restorationEnabled, player.current == nil else { return }
        guard let saved = PlayerEngine.storedLastTrackId else { return }
        let all = (try? context.fetch(FetchDescriptor<Track>())) ?? []
        var track: Track? = all.first(where: { $0.id == saved })
        if track == nil {
            let recent = all.filter { $0.lastPlayedAt != nil }
            track = recent.max { first, second in
                (first.lastPlayedAt ?? .distantPast) < (second.lastPlayedAt ?? .distantPast)
            }
        }
        guard let track else {
            tab = 0
            return
        }
        let queue = restoredQueue(for: track, all: all)
        guard let index = queue.firstIndex(where: { $0.id == track.id }) else {
            tab = 0
            return
        }
        suppressPlayCountId = track.id
        player.restore(queue, startAt: index)
        if player.current == nil {
            suppressPlayCountId = nil
            tab = 0
        }
    }

    @MainActor private func restoredQueue(for track: Track, all: [Track]) -> [Track] {
        let folder = (track.folder ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        var peers: [Track]
        if !folder.isEmpty {
            peers = all.filter {
                ($0.folder ?? "").trimmingCharacters(in: .whitespacesAndNewlines) == folder
            }
        } else if !track.album.isEmpty {
            peers = all.filter { $0.album == track.album && $0.artist == track.artist }
        } else {
            peers = [track]
        }
        if !peers.contains(where: { $0.id == track.id }) { peers.append(track) }
        return peers.sorted { first, second in
            let order = first.fileName.localizedStandardCompare(second.fileName)
            if order != .orderedSame { return order == .orderedAscending }
            if first.cueStart != second.cueStart { return first.cueStart < second.cueStart }
            return first.title.localizedCaseInsensitiveCompare(second.title) == .orderedAscending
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

    let onClose: () -> Void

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
            PlayerView(embeddedInTab: true, onClose: onClose)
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
