import Foundation

struct CueTrack {
    var title: String
    var performer: String
    var start: Double
    var end: Double = 0
}

struct CueSheet {
    var fileName: String
    var album: String
    var performer: String
    var tracks: [CueTrack]
}

/// Parses .cue sheets (UTF-8 or Windows-1251), same rules as the Android scanner.
enum CueParser {
    static func read(_ url: URL) -> CueSheet? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return parse(decode(data), fallbackFileName: url.deletingPathExtension().lastPathComponent)
    }

    static func decode(_ data: Data) -> String {
        if let text = String(data: data, encoding: .utf8) { return text }
        // Windows-1251, common for older Russian rips.
        if let text = String(data: data, encoding: windows1251) { return text }
        return String(decoding: data, as: UTF8.self)
    }

    static func parse(_ text: String, fallbackFileName: String = "") -> CueSheet? {
        var album = ""
        var performer = ""
        var fileName = ""
        var raw: [(number: Int, title: String, performer: String, start: Double)] = []

        for rawLine in text.components(separatedBy: .newlines) {
            let line = rawLine.trimmingCharacters(in: .whitespaces)
            if line.isEmpty { continue }

            if line.hasPrefix("FILE ") {
                fileName = quoted(line.dropFirst(5))
                continue
            }

            if line.hasPrefix("TRACK ") {
                let number = Int(line.dropFirst(6).split(separator: " ").first ?? "") ?? 0
                raw.append((number, "", "", -1))
                continue
            }

            guard let current = raw.indices.last else {
                if line.hasPrefix("TITLE ") { album = quoted(line.dropFirst(6)) }
                if line.hasPrefix("PERFORMER ") { performer = quoted(line.dropFirst(10)) }
                continue
            }

            if line.hasPrefix("INDEX 01 ") {
                raw[current].start = timestamp(String(line.dropFirst(9)))
            } else if line.hasPrefix("TITLE ") {
                raw[current].title = quoted(line.dropFirst(6))
            } else if line.hasPrefix("PERFORMER ") {
                raw[current].performer = quoted(line.dropFirst(10))
            }
        }

        guard !raw.isEmpty else { return nil }

        var tracks: [CueTrack] = raw.map { entry in
            CueTrack(title: entry.title, performer: entry.performer.isEmpty ? performer : entry.performer,
                     start: max(entry.start, 0))
        }
        for index in tracks.indices {
            tracks[index].end = index + 1 < tracks.count ? tracks[index + 1].start : 0
        }

        return CueSheet(fileName: fileName.isEmpty ? fallbackFileName : fileName,
                        album: album, performer: performer, tracks: tracks)
    }

    private static func timestamp(_ value: String) -> Double {
        let parts = value.split(separator: ":").map { String($0) }
        guard parts.count >= 2, let minutes = Double(parts[0]), let seconds = Double(parts[1]) else {
            return -1
        }
        let frames = parts.count > 2 ? (Double(parts[2]) ?? 0) : 0
        return minutes * 60 + seconds + frames / 75
    }

    private static func quoted(_ value: Substring) -> String {
        var text = value.trimmingCharacters(in: .whitespaces)
        if text.hasPrefix("\"") {
            text.removeFirst()
            if let end = text.firstIndex(of: "\"") { text = String(text[..<end]) }
        }
        return text
    }

    private static let windows1251: String.Encoding = {
        let cf = CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.windowsCyrillic.rawValue))
        return String.Encoding(rawValue: cf)
    }()
}
