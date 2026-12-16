import Foundation

/// Reads a ReplayGain track gain (dB) from FLAC Vorbis comments or MP3 ID3v2 TXXX frames.
enum ReplayGainReader {
    static func read(_ url: URL) -> Double {
        switch url.pathExtension.lowercased() {
        case "flac": return readFlac(url) ?? 0
        case "mp3": return readMp3(url) ?? 0
        default: return 0
        }
    }

    // MARK: - FLAC

    private static func readFlac(_ url: URL) -> Double? {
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

    private static func parseVorbisComments(_ data: Data) -> Double? {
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
        for _ in 0..<count {
            guard let length = littleUInt32(), length >= 0, offset + length <= data.count else { break }
            let text = String(decoding: data[offset..<(offset + length)], as: UTF8.self)
            offset += length
            let parts = text.split(separator: "=", maxSplits: 1)
            guard parts.count == 2 else { continue }
            switch parts[0].uppercased() {
            case "REPLAYGAIN_TRACK_GAIN": track = track ?? parseDB(String(parts[1]))
            case "REPLAYGAIN_ALBUM_GAIN": album = album ?? parseDB(String(parts[1]))
            default: break
            }
        }
        return track ?? album
    }

    // MARK: - MP3 (ID3v2.3 / 2.4 TXXX)

    private static func readMp3(_ url: URL) -> Double? {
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
            if id == "TXXX" {
                let value = parseTXXX(tag[offset..<(offset + rawSize)])
                offset += rawSize
                if let value { return value }
            } else {
                offset += rawSize
            }
        }
        return nil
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
            description = String(data: Data(body[..<splitIndex]), encoding: .utf16) ?? ""
            value = String(data: Data(body[(splitIndex + 2)...]), encoding: .utf16) ?? ""
        } else {
            guard let splitIndex = body.firstIndex(of: 0) else { return nil }
            description = String(decoding: body[..<splitIndex], as: UTF8.self)
            value = String(decoding: body[(splitIndex + 1)...], as: UTF8.self)
        }
        guard description.uppercased() == "REPLAYGAIN_TRACK_GAIN" else { return nil }
        return parseDB(value)
    }

    // MARK: - Value

    static func parseDB(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let token = trimmed.split(separator: " ").first.map(String.init) ?? trimmed
        return Double(token.replacingOccurrences(of: ",", with: "."))
    }
}
