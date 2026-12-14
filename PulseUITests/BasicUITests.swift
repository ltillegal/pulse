import XCTest

struct TestLocale {
    let language: String
    let localeIdentifier: String
    let tabTitles: [String]
    let libraryHeading: String

    static let english = TestLocale(language: "en", localeIdentifier: "en_US",
                                    tabTitles: ["Library", "Playlists", "Settings"],
                                    libraryHeading: "Library")
    static let russian = TestLocale(language: "ru", localeIdentifier: "ru_RU",
                                    tabTitles: ["Библиотека", "Плейлисты", "Настройки"],
                                    libraryHeading: "Библиотека")
}

class PulseUITests: XCTestCase {
    var l10n: TestLocale { .english }

    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = [
            "-ui-testing",
            "-appLanguage=\(l10n.language)",
            "-AppleLanguages", "(\(l10n.language))",
            "-AppleLocale", l10n.localeIdentifier
        ]
        app.launch()
    }

    func testTabsExist() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        XCTAssertEqual(app.tabBars.buttons.count, 3)
        for (index, title) in l10n.tabTitles.enumerated() {
            XCTAssertEqual(app.tabBars.buttons.element(boundBy: index).label, title)
        }
    }

    func testEmptyStates() throws {
        XCTAssertTrue(app.staticTexts[l10n.libraryHeading].firstMatch.waitForExistence(timeout: 20))

        app.tabBars.buttons.element(boundBy: 1).tap()
        XCTAssertTrue(app.navigationBars[l10n.tabTitles[1]].waitForExistence(timeout: 10))
    }

    func testLegacyPlaylistMigrates() throws {
        app.terminate()
        app.launchArguments += ["-seed-library", "-seed-legacy-playlist"]
        app.launch()

        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 1).tap()

        let legacy = app.staticTexts["Legacy"]
        XCTAssertTrue(legacy.waitForExistence(timeout: 10))
        // The playlist gets its ordered items from the legacy id list.
        let count = app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "6")).firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 5))
    }

    func testCreatePlaylist() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 1).tap()

        app.buttons["newPlaylistButton"].tap()

        let field = app.textFields["playlistNameField"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.tap()
        field.typeText("Road trip")

        app.buttons["createPlaylistButton"].tap()

        XCTAssertTrue(app.staticTexts["Road trip"].waitForExistence(timeout: 10))
    }

    func testThemesAreSelectable() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 2).tap()

        let theme = app.buttons["theme-green"]
        var attempt = 0
        while !theme.exists && attempt < 5 {
            app.swipeUp()
            attempt += 1
        }
        XCTAssertTrue(theme.exists, "theme swatches are missing")
        theme.tap()
    }

    func testLanguageCanBeSwitched() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 2).tap()

        let russian = app.buttons["languageRow-ru"]
        var attempt = 0
        while !russian.exists && attempt < 6 {
            app.swipeUp()
            attempt += 1
        }
        XCTAssertTrue(russian.exists, "language switch is missing")
        russian.tap()

        XCTAssertTrue(app.tabBars.buttons["Библиотека"].waitForExistence(timeout: 20))
    }
}

final class PulseUITestsRussian: PulseUITests {
    override var l10n: TestLocale { .russian }
}
