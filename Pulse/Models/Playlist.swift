import Foundation
import SwiftData

@Model
final class Playlist {
    var name: String
    var trackFileNames: [String]
    var createdAt: Date

    init(name: String, trackFileNames: [String] = [], createdAt: Date = .now) {
        self.name = name
        self.trackFileNames = trackFileNames
        self.createdAt = createdAt
    }
}
