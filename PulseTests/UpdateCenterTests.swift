import XCTest
@testable import Pulse

final class UpdateCenterTests: XCTestCase {
    private func manifestData(ios: Bool = true) -> Data {
        var object: [String: Any] = ["versionCode": 45, "versionName": "1.9.34"]
        if ios {
            object["ios"] = [
                "versionCode": 4,
                "versionName": "1.3",
                "ipaUrl": "https://example.com/Pulse-1.3.ipa",
                "notes": "iOS notes"
            ]
        }
        return try! JSONSerialization.data(withJSONObject: object)
    }

    @MainActor
    private func center(build: Int, data: Data? = nil) -> UpdateCenter {
        let payload = data ?? manifestData()
        return UpdateCenter(currentBuild: build, loader: { payload })
    }

    @MainActor
    func testNewerIOSBuildIsAvailable() async {
        let update = center(build: 3)
        await update.check(force: true)
        guard case .available(let info) = update.state else {
            return XCTFail("expected an available update, got \(update.state)")
        }
        XCTAssertEqual(info.versionCode, 4)
        XCTAssertEqual(info.versionName, "1.3")
        XCTAssertEqual(info.ipaUrl, "https://example.com/Pulse-1.3.ipa")
        XCTAssertEqual(info.notes, "iOS notes")
    }

    @MainActor
    func testSameBuildIsUpToDate() async {
        let update = center(build: 4)
        await update.check(force: true)
        XCTAssertEqual(update.state, .upToDate)
    }

    @MainActor
    func testManifestWithoutIOSSectionFails() async {
        let update = center(build: 3, data: manifestData(ios: false))
        await update.check(force: true)
        XCTAssertEqual(update.state, .failed)
    }

    @MainActor
    func testBrokenJSONFails() async {
        let update = center(build: 3, data: Data("not json".utf8))
        await update.check(force: true)
        XCTAssertEqual(update.state, .failed)
    }
}
