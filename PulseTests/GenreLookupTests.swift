import XCTest
@testable import Pulse

final class GenreLookupTests: XCTestCase {
    func testSearchTermCleansFilenameAndUsesAlbum() {
        XCTAssertEqual(
            GenreLookup.searchTerm(title: "08-wonderbrass-fudge", artist: "<unknown>", album: "Wonderbrass"),
            "wonderbrass fudge Wonderbrass"
        )
        XCTAssertEqual(
            GenreLookup.searchTerm(title: "Don't Talk Old to Me", artist: "Alice Cooper", album: "Special Forces"),
            "Alice Cooper Don't Talk Old to Me"
        )
    }

    func testPicksTheMatchingWonderbrassTrack() {
        let candidates = [
            GenreLookup.Candidate(trackName: "Fudge", artistName: "Wonderbrass",
                                  collectionName: "Wonderbrass II", genre: "Jazz"),
            GenreLookup.Candidate(trackName: "Wonderbrass", artistName: "Bossa Bros",
                                  collectionName: "Brazil Latin House", genre: "Dance")
        ]
        XCTAssertEqual(
            GenreLookup.bestGenre(candidates: candidates, title: "08-wonderbrass-fudge",
                                  artist: "<unknown>", album: "Wonderbrass"),
            "Jazz"
        )
    }

    func testKnownArtistMatch() {
        let candidates = [
            GenreLookup.Candidate(trackName: "Don't Talk Old to Me", artistName: "Alice Cooper",
                                  collectionName: "Special Forces", genre: "Hard Rock")
        ]
        XCTAssertEqual(
            GenreLookup.bestGenre(candidates: candidates, title: "Don't Talk Old to Me",
                                  artist: "Alice Cooper", album: "Special Forces"),
            "Hard Rock"
        )
    }

    func testRejectsWrongArtist() {
        let candidates = [
            GenreLookup.Candidate(trackName: "Wonderbrass", artistName: "Bossa Bros",
                                  collectionName: "Brazil Latin House", genre: "Dance")
        ]
        XCTAssertNil(
            GenreLookup.bestGenre(candidates: candidates, title: "08-wonderbrass-fudge",
                                  artist: "<unknown>", album: "Wonderbrass")
        )
    }
}
