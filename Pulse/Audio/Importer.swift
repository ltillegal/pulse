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
    /// A .cue sheet turns its audio file into virtual tracks and hides the plain file entry.
    static func importFiles(_ urls: [URL], context: ModelContext) async -> Int {
        var audioDestinations: [URL] = []
        var cueDestinations: [URL] = []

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
            if destination.pathExtension.lowercased() == "cue" {
                cueDestinations.append(destination)
            } else {
                audioDestinations.append(destination)
            }
        }

        var sheets: [CueEntry] = []
        for cue in cueDestinations {
            guard let sheet = CueParser.read(cue) else { continue }
            guard let audio = findAudio(named: sheet.fileName) else { continue }
            sheets.append(CueEntry(cue: cue, sheet: sheet, audio: audio))
        }
        let referenced = Set(sheets.map { $0.audio.lastPathComponent })

        var added = 0
        for url in audioDestinations where !referenced.contains(url.lastPathComponent) {
            let info = await metadata(for: url)
            let tags = ReplayGainReader.tags(url)
            let genre = tags.genre ?? info.genre
            let track = Track(fileName: url.lastPathComponent,
                              title: info.title,
                              artist: info.artist,
                              album: info.album,
                              genre: genre,
                              duration: info.duration,
                              artwork: info.artwork,
                              replayGain: tags.replayGainDB == 0 ? nil : tags.replayGainDB)
            context.insert(track)
            added += 1
        }

        for entry in sheets {
            added += await importCue(entry, context: context)
        }

        do {
            try context.save()
        } catch {
            // Do not claim success when the store rejected the import.
            context.rollback()
            return 0
        }
        return added
    }

    private struct CueEntry {
        let cue: URL
        let sheet: CueSheet
        let audio: URL
    }

    private static func importCue(_ entry: CueEntry, context: ModelContext) async -> Int {
        let audioName = entry.audio.lastPathComponent
        removePlainTracks(for: audioName, context: context)

        let info = await metadata(for: entry.audio)
        let tags = ReplayGainReader.tags(entry.audio)
        let genre = tags.genre ?? info.genre
        var created = 0

        for cueTrack in entry.sheet.tracks {
            let title = resolvedTitle(cueTrack: cueTrack, sheet: entry.sheet, audio: entry.audio)
            let artist = cueTrack.performer.isEmpty ? entry.sheet.performer : cueTrack.performer
            let duration = resolvedDuration(cueTrack: cueTrack, fileDuration: info.duration)
            let end = cueTrack.end > cueTrack.start ? cueTrack.end : 0

            let track = Track(fileName: audioName,
                              title: title,
                              artist: artist,
                              album: entry.sheet.album,
                              genre: genre,
                              duration: duration,
                              artwork: info.artwork,
                              cueStart: cueTrack.start,
                              cueEnd: end,
                              cueFile: entry.cue.lastPathComponent,
                              replayGain: tags.replayGainDB == 0 ? nil : tags.replayGainDB)
            context.insert(track)
            created += 1
        }
        return created
    }

    private static func resolvedTitle(cueTrack: CueTrack, sheet: CueSheet, audio: URL) -> String {
        if !cueTrack.title.isEmpty { return cueTrack.title }
        if !sheet.album.isEmpty { return sheet.album }
        return audio.deletingPathExtension().lastPathComponent
    }

    private static func resolvedDuration(cueTrack: CueTrack, fileDuration: Double) -> Double {
        if cueTrack.end > cueTrack.start { return cueTrack.end - cueTrack.start }
        if fileDuration > cueTrack.start { return fileDuration - cueTrack.start }
        return fileDuration
    }

    private static func removePlainTracks(for audioName: String, context: ModelContext) {
        let existing = (try? context.fetch(FetchDescriptor<Track>())) ?? []
        for track in existing where track.fileName == audioName && !track.isCueTrack {
            context.delete(track)
        }
    }

    /// Finds an audio file in the library by cue FILE name, ignoring case and extension.
    private static func findAudio(named name: String) -> URL? {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
        let audio = files.filter { $0.pathExtension.lowercased() != "cue" }
        let target = (name as NSString).lastPathComponent
        if let exact = audio.first(where: { $0.lastPathComponent.caseInsensitiveCompare(target) == .orderedSame }) {
            return exact
        }
        let base = (target as NSString).deletingPathExtension
        return audio.first {
            ($0.lastPathComponent as NSString).deletingPathExtension.caseInsensitiveCompare(base) == .orderedSame
        }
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
        -> (title: String, artist: String, album: String, duration: Double, artwork: Data?, genre: String?) {
        let asset = AVURLAsset(url: url)
        var title = url.deletingPathExtension().lastPathComponent
        var artist = ""
        var album = ""
        var artwork: Data?
        var genre: String?
        var duration: Double = 0

        if let list = try? await asset.load(.metadata) {
            let genreIdentifiers: Set<AVMetadataIdentifier> = [
                .iTunesMetadataUserGenre,
                .iTunesMetadataPredefinedGenre,
                .quickTimeMetadataGenre,
                .quickTimeUserDataGenre
            ]
            for item in list {
                if let identifier = item.identifier, genreIdentifiers.contains(identifier),
                   let text = try? await item.load(.stringValue), !text.isEmpty {
                    genre = text
                }
                guard let key = item.commonKey else { continue }
                switch key {
                case .commonKeyTitle:
                    if let text = try? await item.load(.stringValue), !text.isEmpty {
                        title = text
                    }
                case .commonKeyArtist:
                    if let text = try? await item.load(.stringValue), !text.isEmpty {
                        artist = text
                    }
                case .commonKeyAlbumName:
                    if let text = try? await item.load(.stringValue), !text.isEmpty {
                        album = text
                    }
                case .commonKeyArtwork:
                    if let data = try? await item.load(.dataValue) {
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

        return (title, artist, album, duration, artwork, genre)
    }
}
