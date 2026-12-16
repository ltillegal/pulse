import Foundation

struct TrackTags {
    let replayGainDB: Double
    let genre: String?
}

/// Reads a ReplayGain track gain (dB) and the genre from FLAC Vorbis comments
/// or MP3 ID3v2 TXXX / TCON frames.
enum ReplayGainReader {
    static func read(_ url: URL) -> Double { tags(url).replayGainDB }

    static func tags(_ url: URL) -> TrackTags {
        let parsed: (gain: Double?, genre: String?)? = {
            switch url.pathExtension.lowercased() {
            case "flac": return readFlac(url)
            case "mp3": return readMp3(url)
            default: return nil
            }
        }()
        return TrackTags(replayGainDB: parsed?.gain ?? 0, genre: parsed?.genre)
    }

    // MARK: - FLAC

    private static func readFlac(_ url: URL) -> (gain: Double?, genre: String?)? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        guard handle.readData(ofLength: 4) == Data("fLaC".utf8) else { return nil }

        while true {
            let header = handle.readData(ofLength: 4)
            guard header.count == 4 else { return nil }
            let isLast = (header[0] & 0x80) != 0
            let type = header[0] & 0x7F
            let length = (Int(header[1]) << 16) | (Int(header[2]) << 8) | Int(header[3])
            if type == 4 {
                let block = handle.readData(ofLength: length)
                if block.count >= 8 { return parseVorbisComments(block) }
                return nil
            }
            if isLast { return nil }
            do {
                try handle.seek(toOffset: handle.offsetInFile + UInt64(length))
            } catch {
                return nil
            }
        }
    }

    private static func parseVorbisComments(_ data: Data) -> (gain: Double?, genre: String?)? {
        var offset = 0
        func littleUInt32() -> Int? {
            guard offset + 4 <= data.count else { return nil }
            let value = UInt32(data[offset]) | (UInt32(data[offset + 1]) << 8)
                | (UInt32(data[offset + 2]) << 16) | (UInt32(data[offset + 3]) << 24)
            offset += 4
            return Int(value)
        }
        guard let vendorLength = littleUInt32(), offset + vendorLength <= data.count else { return nil }
        offset += vendorLength
        guard let count = littleUInt32() else { return nil }

        var track: Double?
        var album: Double?
        var genre: String?
        for _ in 0..<count {
            guard let length = littleUInt32(), length >= 0, offset + length <= data.count else { break }
            let text = String(decoding: data[offset..<(offset + length)], as: UTF8.self)
            offset += length
            let parts = text.split(separator: "=", maxSplits: 1)
            guard parts.count == 2 else { continue }
            switch parts[0].uppercased() {
            case "REPLAYGAIN_TRACK_GAIN": track = track ?? parseDB(String(parts[1]))
            case "REPLAYGAIN_ALBUM_GAIN": album = album ?? parseDB(String(parts[1]))
            case "GENRE": genre = genre ?? cleanGenre(String(parts[1]))
            default: break
            }
        }
        return (track ?? album, genre)
    }

    // MARK: - MP3 (ID3v2.3 / 2.4 TXXX and TCON)

    private static func readMp3(_ url: URL) -> (gain: Double?, genre: String?)? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        let header = handle.readData(ofLength: 10)
        guard header.count == 10,
              header[0] == 0x49, header[1] == 0x44, header[2] == 0x33 else { return nil }
        let version = header[3]
        guard version == 3 || version == 4 else { return nil }
        let size = (Int(header[6] & 0x7F) << 21) | (Int(header[7] & 0x7F) << 14)
            | (Int(header[8] & 0x7F) << 7) | Int(header[9] & 0x7F)
        guard size > 0, size < 8_000_000 else { return nil }
        let tag = handle.readData(ofLength: size)
        guard tag.count == size else { return nil }

        var gain: Double?
        var genre: String?
        var offset = 0
        while offset + 10 <= tag.count {
            let id = String(decoding: tag[offset..<(offset + 4)], as: UTF8.self)
            if tag[offset] == 0 { break }
            let rawSize: Int
            if version == 4 {
                rawSize = (Int(tag[offset + 4] & 0x7F) << 21) | (Int(tag[offset + 5] & 0x7F) << 14)
                    | (Int(tag[offset + 6] & 0x7F) << 7) | Int(tag[offset + 7] & 0x7F)
            } else {
                rawSize = (Int(tag[offset + 4]) << 24) | (Int(tag[offset + 5]) << 16)
                    | (Int(tag[offset + 6]) << 8) | Int(tag[offset + 7])
            }
            offset += 10
            guard rawSize > 0, offset + rawSize <= tag.count else { break }
            let frame = tag[offset..<(offset + rawSize)]
            if id == "TXXX" {
                if gain == nil, let value = parseTXXX(frame) { gain = value }
            } else if id == "TCON" {
                if genre == nil { genre = parseTCON(frame) }
            }
            offset += rawSize
            if gain != nil && genre != nil { break }
        }
        return (gain, genre)
    }

    private static func parseTXXX(_ frame: Data) -> Double? {
        guard let encoding = frame.first else { return nil }
        let body = Array(frame.dropFirst())
        var description: String
        var value: String
        if encoding == 1 || encoding == 2 {
            // UTF-16 with a two-byte zero terminator.
            var splitIndex: Int?
            var index = 0
            while index + 1 < body.count {
                if body[index] == 0 && body[index + 1] == 0 {
                    splitIndex = index
                    break
                }
                index += 2
            }
            guard let splitIndex else { return nil }
            let descriptionEncoding: String.Encoding = encoding == 1 ? .utf16 : .utf16BigEndian
            description = String(data: Data(body[..<splitIndex]), encoding: descriptionEncoding) ?? ""
            value = String(data: Data(body[(splitIndex + 2)...]), encoding: descriptionEncoding) ?? ""
        } else {
            guard let splitIndex = body.firstIndex(of: 0) else { return nil }
            let stringEncoding: String.Encoding = encoding == 0 ? .isoLatin1 : .utf8
            description = String(data: Data(body[..<splitIndex]), encoding: stringEncoding) ?? ""
            value = String(data: Data(body[(splitIndex + 1)...]), encoding: stringEncoding) ?? ""
        }
        guard description.uppercased() == "REPLAYGAIN_TRACK_GAIN" else { return nil }
        return parseDB(value)
    }

    private static func parseTCON(_ frame: Data) -> String? {
        guard let encoding = frame.first else { return nil }
        let body = Data(frame.dropFirst())
        let decoded: String?
        switch encoding {
        case 0: decoded = String(data: body, encoding: .isoLatin1)
        case 1: decoded = String(data: body, encoding: .utf16)
        case 2: decoded = String(data: body, encoding: .utf16BigEndian)
        default: decoded = String(data: body, encoding: .utf8)
        }
        return cleanGenre(decoded ?? "")
    }

    private static func cleanGenre(_ raw: String) -> String? {
        var value = raw.split(separator: "\0", maxSplits: 1).first.map(String.init) ?? ""
        value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty else { return nil }
        // TCON often stores "(17)" or "(17)Rock"; a bare numeric genre is skipped.
        if value.hasPrefix("("), let closing = value.firstIndex(of: ")") {
            let inside = value[value.index(after: value.startIndex)..<closing]
            if !inside.isEmpty, inside.allSatisfy({ $0.isNumber }) {
                value = String(value[value.index(after: closing)...]).trimmingCharacters(in: .whitespaces)
            }
        }
        if !value.isEmpty, value.allSatisfy({ $0.isNumber }) { return nil }
        guard !value.isEmpty else { return nil }
        return String(value.prefix(60))
    }

    // MARK: - Value

    static func parseDB(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let token = trimmed.split(separator: " ").first.map(String.init) ?? trimmed
        return Double(token.replacingOccurrences(of: ",", with: "."))
    }
}
