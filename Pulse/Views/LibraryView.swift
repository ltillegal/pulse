import SwiftUI
import SwiftData
import UniformTypeIdentifiers

struct LibraryView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    @Query(sort: \Track.title) private var tracks: [Track]
    @Query(sort: \Playlist.createdAt) private var playlists: [Playlist]

    @State private var search = ""
    @State private var mode = 0
    @State private var showingImporter = false
    @State private var importedMessage: String?

    private var theme: Palette { themeStore.theme.palette }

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
        let grouped = Dictionary(grouping: filtered) { $0.album.isEmpty ? $0.artist : $0.album }
        return grouped
            .map { (name: $0.key.isEmpty ? L10n.t("Unknown album") : $0.key, tracks: $0.value) }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    var body: some View {
        NavigationStack {
            Group {
                if tracks.isEmpty {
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
                } else {
                    VStack(spacing: 0) {
                        Picker(selection: $mode) {
                            Text(L10n.t("Songs")).tag(0)
                            Text(L10n.t("Albums")).tag(1)
                        } label: {
                            EmptyView()
                        }
                        .pickerStyle(.segmented)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)

                        if mode == 0 {
                            songsList
                        } else {
                            albumGrid
                        }
                    }
                }
            }
            .screenBackground()
            .searchable(text: $search, prompt: Text(L10n.t("Search")))
            .navigationTitle(L10n.t("Library"))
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
            .fileImporter(isPresented: $showingImporter,
                          allowedContentTypes: [.audio],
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
        }
    }

    private var songsList: some View {
        List {
            ForEach(Array(filtered.enumerated()), id: \.element.persistentModelID) { index, track in
                Button {
                    Haptics.impact()
                    player.play(filtered, startAt: index)
                } label: {
                    TrackRow(track: track)
                }
                .buttonStyle(.plain)
                .listRowBackground(theme.panel.opacity(0.35))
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
                                    add(track, to: playlist)
                                }
                            }
                        } label: {
                            Text(L10n.t("Add to playlist"))
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private var albumGrid: some View {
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
    }

    private func add(_ track: Track, to playlist: Playlist) {
        guard !playlist.trackFileNames.contains(track.fileName) else { return }
        playlist.trackFileNames.append(track.fileName)
        try? context.save()
    }

    private func handleImport(_ result: Result<[URL], Error>) {
        guard case .success(let urls) = result, !urls.isEmpty else { return }
        Task {
            let count = await Importer.importFiles(urls, context: context)
            importedMessage = count > 0
                ? L10n.t("Imported %lld tracks", count)
                : L10n.t("Nothing was imported.")
        }
    }
}
