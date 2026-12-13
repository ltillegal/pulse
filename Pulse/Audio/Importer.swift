import Foundation
import AVFoundation
import SwiftData

@MainActor
enum Importer {
    static var directory: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir = docs.appendingPathComponent("Tracks", isDirectory: true)
        if !FileManager.default.fileExists(atPath: dir.path) {
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        return dir
    }

    static func fileURL(for track: Track) -> URL {
        directory.appendingPathComponent(track.fileName)
    }

    /// Copies the picked files into the app and stores their metadata.
    static func importFiles(_ urls: [URL], context: ModelContext) async -> Int {
        var added = 0
        for url in urls {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }

            let fileName = uniqueName(for: url.lastPathComponent)
            let destination = directory.appendingPathComponent(fileName)
            do {
                try FileManager.default.copyItem(at: url, to: destination)
            } catch {
                continue
            }

            let info = await metadata(for: destination)
            let track = Track(fileName: fileName,
                              title: info.title,
                              artist: info.artist,
                              album: info.album,
                              duration: info.duration,
                              artwork: info.artwork)
            context.insert(track)
            added += 1
        }
        try? context.save()
        return added
    }

    private static func uniqueName(for proposed: String) -> String {
        let base = (proposed as NSString).deletingPathExtension
        let ext = (proposed as NSString).pathExtension
        var candidate = proposed
        var counter = 1
        while FileManager.default.fileExists(atPath: directory.appendingPathComponent(candidate).path) {
            counter += 1
            candidate = ext.isEmpty ? "\(base)-\(counter)" : "\(base)-\(counter).\(ext)"
        }
        return candidate
    }

    private static func metadata(for url: URL) async
        -> (title: String, artist: String, album: String, duration: Double, artwork: Data?) {
        let asset = AVURLAsset(url: url)
        var title = url.deletingPathExtension().lastPathComponent
        var artist = ""
        var album = ""
        var artwork: Data?
        var duration: Double = 0

        if let list = try? await asset.load(.metadata) {
            for item in list {
                guard let key = item.commonKey else { continue }
                switch key {
                case .commonKeyTitle:
                    if let value = try? await item.load(.stringValue), let text = value, !text.isEmpty {
                        title = text
                    }
                case .commonKeyArtist:
                    if let value = try? await item.load(.stringValue), let text = value, !text.isEmpty {
                        artist = text
                    }
                case .commonKeyAlbumName:
                    if let value = try? await item.load(.stringValue), let text = value, !text.isEmpty {
                        album = text
                    }
                case .commonKeyArtwork:
                    if let value = try? await item.load(.dataValue), let data = value {
                        artwork = data
                    }
                default:
                    break
                }
            }
        }

        if let time = try? await asset.load(.duration) {
            let seconds = time.seconds
            if seconds.isFinite, seconds > 0 { duration = seconds }
        }

        return (title, artist, album, duration, artwork)
    }
}
