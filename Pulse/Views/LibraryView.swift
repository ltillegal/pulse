import SwiftUI
import SwiftData
import UniformTypeIdentifiers

enum SmartList: String, CaseIterable, Hashable {
    case recentlyAdded, recentlyPlayed, mostPlayed, longTracks

    var title: String {
        switch self {
        case .recentlyAdded: return L10n.t("Recently added")
        case .recentlyPlayed: return L10n.t("Recently played")
        case .mostPlayed: return L10n.t("Most played")
        case .longTracks: return L10n.t("Long tracks")
        }
    }

    var symbol: String {
        switch self {
        case .recentlyAdded: return "clock"
        case .recentlyPlayed: return "clock.arrow.circlepath"
        case .mostPlayed: return "flame"
        case .longTracks: return "timer"
        }
    }

    func tracks(in all: [Track]) -> [Track] {
        switch self {
        case .recentlyAdded:
            return Array(all.sorted { $0.addedAt > $1.addedAt }.prefix(200))
        case .recentlyPlayed:
            return Array(all
                .filter { $0.lastPlayedAt != nil }
                .sorted { ($0.lastPlayedAt ?? .distantPast) > ($1.lastPlayedAt ?? .distantPast) }
                .prefix(200))
        case .mostPlayed:
            return Array(all
                .filter { $0.playCount > 0 }
                .sorted { $0.playCount > $1.playCount }
                .prefix(200))
        case .longTracks:
            return all.filter { $0.duration >= 15 * 60 }.sorted { $0.duration > $1.duration }
        }
    }
}

enum LibraryRoute: Hashable {
    case songs
    case albums
    case artists
    case smart(SmartList)
}

struct LibraryView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    @Query(sort: \Track.title) private var tracks: [Track]
    @Query(sort: \Playlist.createdAt) private var playlists: [Playlist]

    @State private var search = ""
    @State private var showingImporter = false
    @State private var importedMessage: String?
    @State private var pendingDelete: Track?

    private var theme: Palette { themeStore.theme.palette }

    private var importTypes: [UTType] {
        if let cue = UTType(filenameExtension: "cue") { return [.audio, cue] }
        return [.audio, .plainText]
    }

    private var filtered: [Track] {
        guard !search.isEmpty else { return tracks }
        let needle = search.lowercased()
        return tracks.filter {
            $0.title.lowercased().contains(needle)
            || $0.artist.lowercased().contains(needle)
            || $0.album.lowercased().contains(needle)
        }
    }

    private var albums: [(name: String, tracks: [Track])] {
        // Same album title by different artists is a different album.
        let grouped = Dictionary(grouping: filtered) { "\($0.album)\u{1F}\($0.artist)" }
        return grouped
            .map { _, tracks in
                let album = tracks.first?.album ?? ""
                let artist = tracks.first?.artist ?? ""
                let name: String
                if !album.isEmpty {
                    name = album
                } else if !artist.isEmpty {
                    name = artist
                } else {
                    name = L10n.t("Unknown album")
                }
                return (name: name, tracks: tracks)
            }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    private var artists: [(name: String, tracks: [Track])] {
        let grouped = Dictionary(grouping: tracks) { $0.artist.isEmpty ? L10n.t("Unknown artist") : $0.artist }
        return grouped
            .map { (name: $0.key, tracks: $0.value) }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    var body: some View {
        NavigationStack {
            Group {
                if tracks.isEmpty {
                    emptyState
                } else if search.isEmpty {
                    home
                } else {
                    ScrollView {
                        LazyVStack(spacing: 8) {
                            ForEach(Array(filtered.enumerated()), id: \.element.persistentModelID) { index, track in
                                Button {
                                    Haptics.impact()
                                    player.play(filtered, startAt: index)
                                } label: {
                                    TrackCard(track: track)
                                }
                                .buttonStyle(.plain)
                                .contextMenu {
                                    Button {
                                        player.play(filtered, startAt: index)
                                    } label: {
                                        Text(L10n.t("Play"))
                                    }
                                    playlistMenu(for: track)
                                    Divider()
                                    Button(role: .destructive) {
                                        pendingDelete = track
                                    } label: {
                                        Text(L10n.t("Delete"))
                                    }
                                }
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.top, 4)
                    }
                }
            }
            .screenBackground()
            .navigationTitle(L10n.t("Library"))
            .searchable(text: $search, prompt: Text(L10n.t("Search")))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showingImporter = true
                    } label: {
                        Image(systemName: "plus.circle")
                    }
                    .accessibilityLabel(Text(L10n.t("Import files")))
                    .accessibilityIdentifier("importButton")
                }
            }
            .navigationDestination(for: LibraryRoute.self) { route in
                destination(route)
            }
            .fileImporter(isPresented: $showingImporter,
                          allowedContentTypes: importTypes,
                          allowsMultipleSelection: true) { result in
                handleImport(result)
            }
            .alert(L10n.t("Import finished"), isPresented: Binding(
                get: { importedMessage != nil },
                set: { if !$0 { importedMessage = nil } }
            )) {
                Button {} label: { Text("OK") }
            } message: {
                Text(importedMessage ?? "")
            }
            .deleteConfirmation($pendingDelete, context: context, playlists: playlists, player: player)
        }
    }

    private var emptyState: some View {
        ContentUnavailableView {
            Label {
                Text(L10n.t("No music yet"))
            } icon: {
                Image(systemName: "music.note")
            }
        } description: {
            Text(L10n.t("Add audio files from Files, AirDrop or Share."))
        } actions: {
            Button {
                showingImporter = true
            } label: {
                Text(L10n.t("Import files"))
            }
            .accessibilityIdentifier("importButton")
        }
    }

    private var home: some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                NavigationLink(value: LibraryRoute.songs) {
                    CategoryCard(symbol: "music.note.list", title: L10n.t("Songs"), count: tracks.count)
                }
                .buttonStyle(.plain)

                NavigationLink(value: LibraryRoute.albums) {
                    CategoryCard(symbol: "opticaldisc", title: L10n.t("Albums"), count: albums.count)
                }
                .buttonStyle(.plain)

                NavigationLink(value: LibraryRoute.artists) {
                    CategoryCard(symbol: "person", title: L10n.t("Artists"), count: artists.count)
                }
                .buttonStyle(.plain)

                ForEach(SmartList.allCases, id: \.self) { smart in
                    NavigationLink(value: LibraryRoute.smart(smart)) {
                        CategoryCard(
                            symbol: smart.symbol,
                            title: smart.title,
                            count: smart.tracks(in: tracks).count
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 4)
        }
    }

    @ViewBuilder
    private func destination(_ route: LibraryRoute) -> some View {
        switch route {
        case .songs:
            SongListScreen(tracks: tracks)
        case .albums:
            AlbumsScreen(albums: albums)
        case .artists:
            ArtistsScreen(artists: artists)
        case .smart(let smart):
            TrackCollectionScreen(
                title: smart.title,
                tracks: smart.tracks(in: tracks),
                emptyText: L10n.t("Nothing here yet")
            )
        }
    }

    @ViewBuilder
    private func playlistMenu(for track: Track) -> some View {
        if !playlists.isEmpty {
            Menu {
                ForEach(playlists, id: \.persistentModelID) { playlist in
                    Button(playlist.name) {
                        add(track, to: playlist)
                    }
                }
            } label: {
                Text(L10n.t("Add to playlist"))
            }
        }
    }

    private func add(_ track: Track, to playlist: Playlist) {
        playlist.add(track, in: context)
        try? context.save()
    }

    private func handleImport(_ result: Result<[URL], Error>) {
        guard case .success(let urls) = result else {
            importedMessage = L10n.t("Import failed")
            return
        }
        guard !urls.isEmpty else { return }
        Task { @MainActor in
            let outcome = await Importer.importFiles(urls, context: context)
            switch outcome {
            case .imported(let count):
                importedMessage = L10n.t("Imported %lld tracks", count)
            case .nothing:
                importedMessage = L10n.t("Nothing was imported.")
            case .failed:
                importedMessage = L10n.t("Import failed")
            }
        }
    }
}

struct SongListScreen: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @Environment(\.modelContext) private var context

    @Query(sort: \Playlist.createdAt) private var playlists: [Playlist]
    let tracks: [Track]

    @State private var search = ""
    @State private var pendingDelete: Track?

    private var theme: Palette { themeStore.theme.palette }

    private var importTypes: [UTType] {
        if let cue = UTType(filenameExtension: "cue") { return [.audio, cue] }
        return [.audio, .plainText]
    }

    private var filtered: [Track] {
        guard !search.isEmpty else { return tracks }
        let needle = search.lowercased()
        return tracks.filter {
            $0.title.lowercased().contains(needle)
            || $0.artist.lowercased().contains(needle)
            || $0.album.lowercased().contains(needle)
        }
    }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                ForEach(Array(filtered.enumerated()), id: \.element.persistentModelID) { index, track in
                    Button {
                        Haptics.impact()
                        player.play(filtered, startAt: index)
                    } label: {
                        TrackCard(track: track)
                    }
                    .buttonStyle(.plain)
                    .contextMenu {
                        Button {
                            player.play(filtered, startAt: index)
                        } label: {
                            Text(L10n.t("Play"))
                        }
                        if !playlists.isEmpty {
                            Menu {
                                ForEach(playlists, id: \.persistentModelID) { playlist in
                                    Button(playlist.name) {
                                        playlist.add(track, in: context)
                                        try? context.save()
                                    }
                                }
                            } label: {
                                Text(L10n.t("Add to playlist"))
                            }
                        }
                        Divider()
                        Button(role: .destructive) {
                            pendingDelete = track
                        } label: {
                            Text(L10n.t("Delete"))
                        }
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 4)
        }
        .screenBackground()
        .navigationTitle(L10n.t("Songs"))
        .searchable(text: $search, prompt: Text(L10n.t("Search")))
        .deleteConfirmation($pendingDelete, context: context, playlists: playlists, player: player)
    }
}

struct TrackCollectionScreen: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @Environment(\.modelContext) private var context

    @Query(sort: \Playlist.createdAt) private var playlists: [Playlist]
    let title: String
    let tracks: [Track]
    let emptyText: String

    @State private var pendingDelete: Track?

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        Group {
            if tracks.isEmpty {
                ContentUnavailableView(title, systemImage: "music.note", description: Text(emptyText))
            } else {
                ScrollView {
                    LazyVStack(spacing: 8) {
                        ForEach(Array(tracks.enumerated()), id: \.element.persistentModelID) { index, track in
                            Button {
                                Haptics.impact()
                                player.play(tracks, startAt: index)
                            } label: {
                                TrackCard(track: track)
                            }
                            .buttonStyle(.plain)
                            .contextMenu {
                                Button {
                                    player.play(tracks, startAt: index)
                                } label: {
                                    Text(L10n.t("Play"))
                                }
                                if !playlists.isEmpty {
                                    Menu {
                                        ForEach(playlists, id: \.persistentModelID) { playlist in
                                            Button(playlist.name) {
                                                playlist.add(track, in: context)
                                                try? context.save()
                                            }
                                        }
                                    } label: {
                                        Text(L10n.t("Add to playlist"))
                                    }
                                }
                                Divider()
                                Button(role: .destructive) {
                                    pendingDelete = track
                                } label: {
                                    Text(L10n.t("Delete"))
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, 4)
                }
            }
        }
        .screenBackground()
        .navigationTitle(title)
        .deleteConfirmation($pendingDelete, context: context, playlists: playlists, player: player)
    }
}

struct AlbumsScreen: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    let albums: [(name: String, tracks: [Track])]

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 14), GridItem(.flexible(), spacing: 14)], spacing: 14) {
                ForEach(albums, id: \.name) { album in
                    Button {
                        Haptics.impact()
                        player.play(album.tracks, startAt: 0)
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            ArtworkView(data: album.tracks.first(where: { $0.artwork != nil })?.artwork,
                                        size: 160,
                                        corner: 10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            Text(album.name)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(theme.text)
                                .lineLimit(1)
                            Text(L10n.t("%lld tracks", album.tracks.count))
                                .font(.caption)
                                .foregroundStyle(theme.textDim)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle(L10n.t("Albums"))
    }
}

struct ArtistsScreen: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    let artists: [(name: String, tracks: [Track])]

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                ForEach(artists, id: \.name) { artist in
                    Button {
                        Haptics.impact()
                        player.play(artist.tracks, startAt: 0)
                    } label: {
                        CategoryCard(symbol: "person", title: artist.name, count: artist.tracks.count)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 4)
        }
        .screenBackground()
        .navigationTitle(L10n.t("Artists"))
    }
}

@MainActor
enum TrackLibrary {
    /// Deletes a track, its file (when no other CUE window uses it) and its playlist entries.
    static func delete(_ track: Track, from context: ModelContext, playlists: [Playlist], player: PlayerEngine?) {
        if player?.current?.id == track.id {
            player?.stop()
        } else {
            // Other queued entries still point at the deleted Track object.
            player?.removeFromQueue(id: track.id)
        }
        playlists.forEach { playlist in
            playlist.trackFileNames.removeAll { $0 == track.id }
            playlist.remove(track, in: context)
        }
        let fileName = track.fileName
        let stillUsed = ((try? context.fetch(FetchDescriptor<Track>())) ?? []).contains {
            $0.id != track.id && $0.fileName == fileName
        }
        context.delete(track)
        try? context.save()
        if !stillUsed {
            try? FileManager.default.removeItem(at: Importer.directory.appendingPathComponent(fileName))
        }
    }
}

private struct DeleteConfirmation: ViewModifier {
    @Binding var track: Track?
    let context: ModelContext
    let playlists: [Playlist]
    let player: PlayerEngine

    func body(content: Content) -> some View {
        content.confirmationDialog(
            L10n.t("Delete track?"),
            isPresented: Binding(
                get: { track != nil },
                set: { if !$0 { track = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button(L10n.t("Delete"), role: .destructive) {
                if let pending = track {
                    TrackLibrary.delete(pending, from: context, playlists: playlists, player: player)
                }
                track = nil
            }
            Button(L10n.t("Cancel"), role: .cancel) { track = nil }
        } message: {
            Text(L10n.t("The file is removed from the library and from the device."))
        }
    }
}

extension View {
    func deleteConfirmation(
        _ track: Binding<Track?>,
        context: ModelContext,
        playlists: [Playlist],
        player: PlayerEngine
    ) -> some View {
        modifier(DeleteConfirmation(track: track, context: context, playlists: playlists, player: player))
    }
}
