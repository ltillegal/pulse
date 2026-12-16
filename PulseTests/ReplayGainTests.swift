import XCTest
@testable import Pulse

final class ReplayGainTests: XCTestCase {
    private func tempFile(_ data: Data, name: String) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(UUID().uuidString)-\(name)")
        try data.write(to: url)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }

    func testParsesFLACVorbisComment() throws {
        let vendor = "test"
        var block = Data()
        func le32(_ value: UInt32) {
            var little = value.littleEndian
            withUnsafeBytes(of: &little) { block.append(contentsOf: $0) }
        }
        le32(UInt32(vendor.utf8.count))
        block.append(contentsOf: vendor.utf8)
        le32(2)
        let comment = "REPLAYGAIN_TRACK_GAIN=+2.50 dB"
        le32(UInt32(comment.utf8.count))
        block.append(contentsOf: comment.utf8)
        let genreComment = "GENRE=Jazz"
        le32(UInt32(genreComment.utf8.count))
        block.append(contentsOf: genreComment.utf8)

        var file = Data("fLaC".utf8)
        let length = block.count
        file.append(contentsOf: [0x84, UInt8((length >> 16) & 0xFF), UInt8((length >> 8) & 0xFF), UInt8(length & 0xFF)])
        file.append(block)

        let url = try tempFile(file, name: "sample.flac")
        XCTAssertEqual(ReplayGainReader.read(url), 2.5, accuracy: 0.0001)
        XCTAssertEqual(ReplayGainReader.tags(url).genre, "Jazz")
    }

    func testParsesMP3GenreFrame() throws {
        var frame = Data([0])
        frame.append(contentsOf: "Thrash Metal".utf8)

        var body = Data()
        body.append(contentsOf: "TCON".utf8)
        body.append(contentsOf: [UInt8((frame.count >> 24) & 0xFF), UInt8((frame.count >> 16) & 0xFF),
                                UInt8((frame.count >> 8) & 0xFF), UInt8(frame.count & 0xFF)])
        body.append(contentsOf: [0, 0]) // frame flags
        body.append(frame)

        var file = Data([0x49, 0x44, 0x33, 3, 0, 0])
        let size = body.count
        file.append(contentsOf: [UInt8((size >> 21) & 0x7F), UInt8((size >> 14) & 0x7F),
                                 UInt8((size >> 7) & 0x7F), UInt8(size & 0x7F)])
        file.append(body)

        let url = try tempFile(file, name: "sample.mp3")
        let tags = ReplayGainReader.tags(url)
        XCTAssertEqual(tags.genre, "Thrash Metal")
    }

    func testParsesMP3TXXXFrame() throws {
        var frame = Data([0])
        frame.append(contentsOf: "REPLAYGAIN_TRACK_GAIN".utf8)
        frame.append(0)
        frame.append(contentsOf: "-6.20 dB".utf8)

        var body = Data()
        body.append(contentsOf: "TXXX".utf8)
        body.append(contentsOf: [UInt8((frame.count >> 24) & 0xFF), UInt8((frame.count >> 16) & 0xFF),
                                UInt8((frame.count >> 8) & 0xFF), UInt8(frame.count & 0xFF)])
        body.append(contentsOf: [0, 0]) // frame flags
        body.append(frame)

        var file = Data([0x49, 0x44, 0x33, 3, 0, 0])
        let size = body.count
        file.append(contentsOf: [UInt8((size >> 21) & 0x7F), UInt8((size >> 14) & 0x7F),
                                 UInt8((size >> 7) & 0x7F), UInt8(size & 0x7F)])
        file.append(body)

        let url = try tempFile(file, name: "sample.mp3")
        XCTAssertEqual(ReplayGainReader.read(url), -6.2, accuracy: 0.0001)
    }

    func testParsesValueWithComma() throws {
        let value = try XCTUnwrap(ReplayGainReader.parseDB("1,25 dB"))
        XCTAssertEqual(value, 1.25, accuracy: 0.0001)
        XCTAssertNil(ReplayGainReader.parseDB("loud"))
    }

    func testMissingTagIsZero() throws {
        let url = try tempFile(Data("not audio".utf8), name: "sample.mp3")
        XCTAssertEqual(ReplayGainReader.read(url), 0)
    }
}
