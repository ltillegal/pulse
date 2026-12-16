import XCTest
@testable import Pulse

final class GenreProfileTests: XCTestCase {
    func testProfileDataIsComplete() {
        XCTAssertEqual(GenreProfiles.names.count, 18)
        XCTAssertEqual(GenreProfiles.median.count, 18)
        XCTAssertEqual(GenreProfiles.low.count, 18)
        XCTAssertEqual(GenreProfiles.high.count, 18)
        for index in 0..<GenreProfiles.names.count {
            XCTAssertEqual(GenreProfiles.median[index].count, GenreProfiles.points)
            XCTAssertEqual(GenreProfiles.low[index].count, GenreProfiles.points)
            XCTAssertEqual(GenreProfiles.high[index].count, GenreProfiles.points)
        }
    }

    func testGenreTagsMapToProfiles() {
        XCTAssertEqual(GenreProfiles.index(for: "Thrash Metal"), GenreProfiles.names.firstIndex(of: "THRASH"))
        XCTAssertEqual(GenreProfiles.index(for: "Synthpop"), GenreProfiles.names.firstIndex(of: "DANCE"))
        XCTAssertEqual(GenreProfiles.index(for: "Jazz"), GenreProfiles.names.firstIndex(of: "JAZZ"))
        XCTAssertNil(GenreProfiles.index(for: "Soundtrack"))
        XCTAssertNil(GenreProfiles.index(for: ""))
    }

    func testValueInterpolation() {
        let curve = GenreProfiles.median[0]
        XCTAssertEqual(GenreProfiles.value(curve, hz: 20), curve[0], accuracy: 0.01)
        XCTAssertEqual(GenreProfiles.value(curve, hz: 20000), curve[GenreProfiles.points - 1], accuracy: 0.01)
    }
}
