import Foundation
import SwiftData

@Model
final class Track {
    @Attribute(.unique) var id: String
    var fileName: String
    var title: String
    var artist: String
    var album: String
    /// Genre tag, read at import. Optional so existing stores migrate.
    var genre: String?
    var duration: Double
    @Attribute(.externalStorage) var artwork: Data?
    var addedAt: Date
    var playCount: Int = 0
    var lastPlayedAt: Date?
    var cueStart: Double = 0
    var cueEnd: Double = 0
    var cueFile: String = ""
    /// ReplayGain track gain in dB, read at import. Optional so existing stores migrate.
    var replayGain: Double?
    /// Folder the file was imported from. iOS copies files into a flat directory,
    /// so this is kept separately for queue grouping and the playlist header.
    var folder: String?

    init(fileName: String,
         title: String,
         artist: String,
         album: String,
         genre: String? = nil,
         duration: Double,
         artwork: Data? = nil,
         addedAt: Date = .now,
         cueStart: Double = 0,
         cueEnd: Double = 0,
         cueFile: String = "",
         replayGain: Double? = nil,
         folder: String? = nil) {
        self.fileName = fileName
        self.id = Self.makeId(fileName: fileName, cueStart: cueStart)
        self.title = title
        self.artist = artist
        self.album = album
        self.genre = genre
        self.duration = duration
        self.artwork = artwork
        self.addedAt = addedAt
        self.cueStart = cueStart
        self.cueEnd = cueEnd
        self.cueFile = cueFile
        self.replayGain = replayGain
        self.folder = folder
    }

    /// CUE tracks sharing one audio file need distinct identities.
    static func makeId(fileName: String, cueStart: Double) -> String {
        cueStart > 0 ? "\(fileName)#\(Int((cueStart * 1000).rounded()))" : fileName
    }

    /// CUE tracks are windows inside one audio file.
    var isCueTrack: Bool { cueEnd > cueStart || cueStart > 0 }

    var cueDuration: Double { Self.cueWindowDuration(cueStart: cueStart, cueEnd: cueEnd, duration: duration) }

    /// CUE windows have an explicit end; the last one is open and runs to the file end.
    static func cueWindowDuration(cueStart: Double, cueEnd: Double, duration: Double) -> Double {
        if cueEnd > cueStart { return cueEnd - cueStart }
        return max(duration, 0)
    }

    var subtitle: String {
        if artist.isEmpty && album.isEmpty { return "" }
        if album.isEmpty { return artist }
        if artist.isEmpty { return album }
        return "\(artist) · \(album)"
    }
}
