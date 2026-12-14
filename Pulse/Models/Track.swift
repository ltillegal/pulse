import Foundation
import SwiftData

@Model
final class Track {
    @Attribute(.unique) var fileName: String
    var title: String
    var artist: String
    var album: String
    var duration: Double
    var artwork: Data?
    var addedAt: Date
    var playCount: Int = 0
    var lastPlayedAt: Date?

    init(fileName: String,
         title: String,
         artist: String,
         album: String,
         duration: Double,
         artwork: Data? = nil,
         addedAt: Date = .now) {
        self.fileName = fileName
        self.title = title
        self.artist = artist
        self.album = album
        self.duration = duration
        self.artwork = artwork
        self.addedAt = addedAt
    }

    var subtitle: String {
        if artist.isEmpty && album.isEmpty { return "" }
        if album.isEmpty { return artist }
        if artist.isEmpty { return album }
        return "\(artist) · \(album)"
    }
}
