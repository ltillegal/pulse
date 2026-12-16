import XCTest
@testable import Pulse

final class CueParserTests: XCTestCase {
    private let sheet = """
    TITLE "Cue Album"
    PERFORMER "Ludens"
    FILE "album.flac" WAVE
      TRACK 01 AUDIO
        TITLE "Part One"
        PERFORMER "Ludens"
        INDEX 01 00:00:00
      TRACK 02 AUDIO
        TITLE "Part Two"
        INDEX 01 00:10:00
      TRACK 03 AUDIO
        TITLE "Part Three"
        INDEX 01 00:20:00
    """

    func testParsesAlbumAndTracks() throws {
        let parsed = try XCTUnwrap(CueParser.parse(sheet))
        XCTAssertEqual(parsed.album, "Cue Album")
        XCTAssertEqual(parsed.fileName, "album.flac")
        XCTAssertEqual(parsed.tracks.map(\.title), ["Part One", "Part Two", "Part Three"])
        XCTAssertEqual(parsed.tracks.map(\.start), [0, 10, 20])
    }

    func testTrackEndIsNextStartAndLastIsOpen() throws {
        let parsed = try XCTUnwrap(CueParser.parse(sheet))
        XCTAssertEqual(parsed.tracks[0].end, 10)
        XCTAssertEqual(parsed.tracks[1].end, 20)
        XCTAssertEqual(parsed.tracks[2].end, 0)
    }

    func testTrackInheritsSheetPerformer() throws {
        let parsed = try XCTUnwrap(CueParser.parse(sheet))
        XCTAssertEqual(parsed.tracks[1].performer, "Ludens")
    }

    func testFrameTimestamp() throws {
        let parsed = try XCTUnwrap(CueParser.parse("""
        FILE "a.wav" WAVE
          TRACK 01 AUDIO
            INDEX 01 00:01:37
        """))
        XCTAssertEqual(parsed.tracks[0].start, 1 + 37.0 / 75.0, accuracy: 0.0001)
    }

    func testFallsBackToFileBaseName() throws {
        let parsed = try XCTUnwrap(CueParser.parse("""
          TRACK 01 AUDIO
            TITLE "Only"
            INDEX 01 00:00:00
        """, fallbackFileName: "fallback"))
        XCTAssertEqual(parsed.fileName, "fallback")
    }

    func testReturnsNilWithoutTracks() {
        XCTAssertNil(CueParser.parse("TITLE \"No tracks\""))
    }

    func testDecodesWindows1251() throws {
        let ascii = Array("FILE \"a.wav\" WAVE\n  TRACK 01 AUDIO\n    TITLE \"".utf8)
        let cyrillic: [UInt8] = [0xCF, 0xE5, 0xF0, 0xE2, 0xFB, 0xE9] // "Первый" in CP1251
        let closing = Array("\"\n    INDEX 01 00:00:00\n".utf8)
        let data = Data(ascii + cyrillic + closing)
        let parsed = try XCTUnwrap(CueParser.parse(CueParser.decode(data)))
        XCTAssertEqual(parsed.tracks.first?.title, "Первый")
    }
}

final class CueWindowDurationTests: XCTestCase {
    func testMiddleWindowUsesExplicitEnd() {
        XCTAssertEqual(Track.cueWindowDuration(cueStart: 10, cueEnd: 20, duration: 10), 10)
    }

    func testLastOpenWindowFallsBackToFileDuration() {
        XCTAssertEqual(Track.cueWindowDuration(cueStart: 20, cueEnd: 0, duration: 30), 30)
    }

    func testMissingDurationDoesNotGoNegative() {
        XCTAssertEqual(Track.cueWindowDuration(cueStart: 20, cueEnd: 0, duration: -5), 0)
    }
}

final class TrackIdentityTests: XCTestCase {
    func testIdUsesStartWindow() {
        XCTAssertEqual(Track.makeId(fileName: "album.wav", cueStart: 0), "album.wav")
        XCTAssertEqual(Track.makeId(fileName: "album.wav", cueStart: 10), "album.wav#10000")
    }
}
