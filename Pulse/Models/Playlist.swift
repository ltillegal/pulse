import Foundation
import SwiftData

@Model
final class Playlist {
    var name: String
    /// Legacy ordered ids from older builds; migrated into `items` on launch.
    var trackFileNames: [String]
    var createdAt: Date
    @Relationship(deleteRule: .cascade, inverse: \PlaylistItem.playlist) var items: [PlaylistItem]

    init(name: String, trackFileNames: [String] = [], createdAt: Date = .now) {
        self.name = name
        self.trackFileNames = trackFileNames
        self.createdAt = createdAt
        self.items = []
    }

    /// Items in playlist order.
    var orderedItems: [PlaylistItem] {
        items.sorted { $0.position < $1.position }
    }

    var resolvedTracks: [Track] {
        orderedItems.compactMap(\.track)
    }

    func contains(_ track: Track) -> Bool {
        items.contains { $0.track?.id == track.id }
    }

    func add(_ track: Track, in context: ModelContext) {
        guard !contains(track) else { return }
        let item = PlaylistItem(position: (items.map(\.position).max() ?? -1) + 1)
        item.track = track
        item.playlist = self
        context.insert(item)
    }

    func remove(_ track: Track, in context: ModelContext) {
        let matching = items.filter { $0.track?.id == track.id }
        matching.forEach { context.delete($0) }
    }
}

@Model
final class PlaylistItem {
    var position: Int
    var track: Track?
    var playlist: Playlist?

    init(position: Int) {
        self.position = position
    }
}

/// Moves playlists from the old ordered id array to ordered items.
@MainActor
enum PlaylistMigration {
    static func run(context: ModelContext) {
        let playlists = (try? context.fetch(FetchDescriptor<Playlist>())) ?? []
        guard playlists.contains(where: { !$0.trackFileNames.isEmpty }) else { return }
        let tracks = (try? context.fetch(FetchDescriptor<Track>())) ?? []
        var byId: [String: Track] = [:]
        for track in tracks { byId[track.id] = track }

        for playlist in playlists where !playlist.trackFileNames.isEmpty {
            var position = (playlist.items.map(\.position).max() ?? -1) + 1
            for legacy in playlist.trackFileNames {
                guard let track = byId[legacy], !playlist.contains(track) else { continue }
                playlist.add(track, in: context)
                position += 1
            }
            playlist.trackFileNames = []
        }
        try? context.save()
    }
}
