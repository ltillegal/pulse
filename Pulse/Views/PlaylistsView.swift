import SwiftUI
import SwiftData

struct PlaylistsView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var themeStore: ThemeStore

    @Query(sort: \Playlist.createdAt) private var playlists: [Playlist]

    @State private var showingNew = false

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        NavigationStack {
            Group {
                if playlists.isEmpty {
                    ContentUnavailableView {
                        Label {
                            Text(L10n.t("No playlists yet"))
                        } icon: {
                            Image(systemName: "text.badge.plus")
                        }
                    } description: {
                        Text(L10n.t("Create playlists to collect tracks."))
                    } actions: {
                        Button {
                            showingNew = true
                        } label: {
                            Text(L10n.t("New playlist"))
                        }
                        .accessibilityIdentifier("newPlaylistButton")
                    }
                } else {
                    List {
                        ForEach(playlists) { playlist in
                            NavigationLink {
                                PlaylistDetailView(playlist: playlist)
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: "music.note.list")
                                        .foregroundStyle(theme.accent)
                                        .frame(width: 34, height: 34)
                                        .background(theme.panel, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(playlist.name)
                                            .foregroundStyle(theme.text)
                                        Text(L10n.t("%lld tracks", playlist.resolvedTracks.count))
                                            .font(.caption)
                                            .foregroundStyle(theme.textDim)
                                    }
                                }
                            }
                            .listRowBackground(theme.panel.opacity(0.35))
                        }
                        .onDelete(perform: delete)
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                }
            }
            .screenBackground()
            .navigationTitle(L10n.t("Playlists"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showingNew = true
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel(Text(L10n.t("New playlist")))
                }
            }
            .sheet(isPresented: $showingNew) {
                NewPlaylistSheet()
            }
        }
    }

    private func delete(at offsets: IndexSet) {
        for index in offsets {
            context.delete(playlists[index])
        }
        try? context.save()
    }
}

struct NewPlaylistSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var context

    @State private var name = ""

    var body: some View {
        NavigationStack {
            Form {
                TextField(L10n.t("Playlist name"), text: $name)
                    .accessibilityIdentifier("playlistNameField")
            }
            .navigationTitle(L10n.t("New playlist"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        dismiss()
                    } label: {
                        Text(L10n.t("Cancel"))
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        save()
                    } label: {
                        Text(L10n.t("Create"))
                    }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                    .accessibilityIdentifier("createPlaylistButton")
                }
            }
        }
        .presentationDetents([.medium])
    }

    private func save() {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        context.insert(Playlist(name: trimmed))
        try? context.save()
        Haptics.success()
        dismiss()
    }
}

struct PlaylistDetailView: View {
    @Environment(\.modelContext) private var context
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    let playlist: Playlist

    private var theme: Palette { themeStore.theme.palette }

    private var items: [Track] {
        playlist.resolvedTracks
    }

    var body: some View {
        Group {
            if items.isEmpty {
                ContentUnavailableView {
                    Label {
                        Text(L10n.t("Empty playlist"))
                    } icon: {
                        Image(systemName: "music.note")
                    }
                } description: {
                    Text(L10n.t("Add tracks from the library."))
                }
            } else {
                List {
                    Section {
                        Button {
                            Haptics.impact()
                            player.play(items, startAt: 0)
                        } label: {
                            Label {
                                Text(L10n.t("Play all"))
                            } icon: {
                                Image(systemName: "play.fill")
                            }
                            .foregroundStyle(theme.accent)
                        }
                    }

                    Section {
                        ForEach(Array(items.enumerated()), id: \.element.persistentModelID) { index, track in
                            Button {
                                player.play(items, startAt: index)
                            } label: {
                                TrackRow(track: track)
                            }
                            .buttonStyle(.plain)
                            .listRowBackground(theme.panel.opacity(0.35))
                            .swipeActions {
                                Button(role: .destructive) {
                                    remove(track)
                                } label: {
                                    Text(L10n.t("Remove"))
                                }
                            }
                        }
                        .onMove(perform: move)
                    }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
            }
        }
        .screenBackground()
        .navigationTitle(playlist.name)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func remove(_ track: Track) {
        playlist.remove(track, in: context)
        try? context.save()
        Haptics.warning()
    }

    private func move(from source: IndexSet, to destination: Int) {
        var ordered = playlist.orderedItems
        let moving = source.map { ordered[$0] }
        for index in source.sorted(by: >) { ordered.remove(at: index) }
        ordered.insert(contentsOf: moving, at: destination)
        for (index, item) in ordered.enumerated() { item.position = index }
        try? context.save()
    }
}
