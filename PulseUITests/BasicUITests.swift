import XCTest

struct TestLocale {
    let language: String
    let localeIdentifier: String
    let tabTitles: [String]
    let libraryHeading: String
    let unknownGenre: String
    let genreHeading: String

    static let english = TestLocale(language: "en", localeIdentifier: "en_US",
                                    tabTitles: ["Library", "Playlists", "Player", "Settings"],
                                    libraryHeading: "Library",
                                    unknownGenre: "Unknown genre",
                                    genreHeading: "GENRE")
    static let russian = TestLocale(language: "ru", localeIdentifier: "ru_RU",
                                    tabTitles: ["Библиотека", "Плейлисты", "Плеер", "Настройки"],
                                    libraryHeading: "Библиотека",
                                    unknownGenre: "Без жанра",
                                    genreHeading: "ЖАНР")
    static let spanish = TestLocale(language: "es", localeIdentifier: "es_ES",
                                    tabTitles: ["Biblioteca", "Listas", "Reproductor", "Ajustes"],
                                    libraryHeading: "Biblioteca",
                                    unknownGenre: "Género desconocido",
                                    genreHeading: "GÉNERO")
    static let chinese = TestLocale(language: "zh-Hans", localeIdentifier: "zh_CN",
                                    tabTitles: ["媒体库", "播放列表", "播放器", "设置"],
                                    libraryHeading: "媒体库",
                                    unknownGenre: "未知类型",
                                    genreHeading: "流派")
}

class PulseUITests: XCTestCase {
    var l10n: TestLocale { .english }

    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = [
            "-ui-testing",
            // Start every UI test in Wave so the genre header is present
            // regardless of the mode left behind by an earlier run.
            "-audio.visualizationMode", "wave",
            "-appLanguage=\(l10n.language)",
            "-AppleLanguages", "(\(l10n.language))",
            "-AppleLocale", l10n.localeIdentifier
        ]
        app.launch()
    }

    func testTabsExist() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        XCTAssertEqual(app.tabBars.buttons.count, 4)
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

    func testPlayerTabOpens() throws {
        app.terminate()
        app.launchArguments += ["-seed-cue"]
        app.launch()

        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        if !app.keyboards.firstMatch.waitForExistence(timeout: 3) {
            search.tap()
            _ = app.keyboards.firstMatch.waitForExistence(timeout: 3)
        }
        search.typeText("Part")

        let track = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Part One")).firstMatch
        XCTAssertTrue(track.waitForExistence(timeout: 20), "seeded track did not appear")
        track.tap()

        // The search keyboard can cover the tab bar; submit/dismiss it before
        // reaching for the Player tab.
        let keyboard = app.keyboards.firstMatch
        if keyboard.waitForExistence(timeout: 1) {
            for title in ["Search", "Done", "Return"] where keyboard.buttons[title].exists {
                keyboard.buttons[title].tap()
                break
            }
        }

        let playerTab = app.tabBars.buttons.element(boundBy: 2)
        XCTAssertTrue(playerTab.waitForExistence(timeout: 10))
        playerTab.tap()
        XCTAssertTrue(app.staticTexts["playerElapsed"].waitForExistence(timeout: 10),
                      "Player tab should show the now playing screen")
    }

    func testStartupRestoresLastTrackPaused() throws {
        try XCTSkipUnless(l10n.language == "en", "startup check is English-only")

        app.terminate()
        app.launchArguments = [
            "-seed-cue",
            "-appLanguage=en",
            "-AppleLanguages", "(en)",
            "-AppleLocale", "en_US",
            "-tab=0"
        ]
        app.launch()
        XCTAssertTrue(app.navigationBars["Library"].waitForExistence(timeout: 20))
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        search.typeText("Part")
        let track = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Part One")).firstMatch
        XCTAssertTrue(track.waitForExistence(timeout: 20))
        track.tap()
        XCTAssertTrue(app.buttons["miniPlayerOpen"].waitForExistence(timeout: 20))
        sleep(2)
        app.terminate()

        app.launchArguments = [
            "-appLanguage=en",
            "-AppleLanguages", "(en)",
            "-AppleLocale", "en_US"
        ]
        app.launch()
        let elapsed = app.staticTexts["playerElapsed"]
        XCTAssertTrue(elapsed.waitForExistence(timeout: 20), "cold start should open the Player")
        XCTAssertEqual(elapsed.label, "0:00", "restored track should start from the beginning")
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 5), "restored player should be paused")
        XCTAssertTrue(app.staticTexts["Part One"].firstMatch.exists, "last track should be restored")
        XCTAssertTrue(app.staticTexts["Part Two"].waitForExistence(timeout: 5), "folder/album queue should be rebuilt")
    }

    func testQueueOpensPlaylistAndVisualModes() throws {
        try XCTSkipUnless(l10n.language == "en", "queue/playlist check uses English labels")
        app.terminate()
        app.launchArguments += ["-seed-cue"]
        app.launch()

        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        if !app.keyboards.firstMatch.waitForExistence(timeout: 3) {
            search.tap()
            _ = app.keyboards.firstMatch.waitForExistence(timeout: 3)
        }
        search.typeText("Part")

        let track = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Part One")).firstMatch
        XCTAssertTrue(track.waitForExistence(timeout: 20), "seeded track did not appear")
        track.tap()

        let keyboard = app.keyboards.firstMatch
        if keyboard.waitForExistence(timeout: 1) {
            for title in ["Search", "Done", "Return"] where keyboard.buttons[title].exists {
                keyboard.buttons[title].tap()
                break
            }
        }

        let playerTab = app.tabBars.buttons.element(boundBy: 2)
        playerTab.tap()
        XCTAssertTrue(app.staticTexts["playerElapsed"].waitForExistence(timeout: 10))

        let queueKey = app.buttons["Queue"]
        XCTAssertTrue(queueKey.waitForExistence(timeout: 10), "deck Queue key is missing")
        queueKey.tap()

        XCTAssertTrue(app.staticTexts["Playlist"].waitForExistence(timeout: 10),
                      "Queue should open the Playlist screen")
        let sort = app.buttons["playlistSort"]
        XCTAssertTrue(sort.waitForExistence(timeout: 5), "SORT button is missing")
        sort.tap()
        let alphabetical = app.buttons["ALPHABETICAL"]
        XCTAssertTrue(alphabetical.waitForExistence(timeout: 5), "SORT menu is missing")
        alphabetical.tap()

        let close = app.buttons["playlistClose"]
        XCTAssertTrue(close.waitForExistence(timeout: 5), "Playlist close button is missing")
        close.tap()

        let visual = app.buttons["Visual"]
        XCTAssertTrue(visual.waitForExistence(timeout: 5), "Visual key is missing")
        var sawBars = false
        for _ in 0..<3 {
            visual.tap()
            if app.staticTexts["BARS"].waitForExistence(timeout: 2) {
                sawBars = true
                break
            }
        }
        XCTAssertTrue(sawBars, "BARS visual mode should be reachable")
    }

    func testPlaybackStarts() throws {
        app.terminate()
        app.launchArguments += ["-seed-cue"]
        app.launch()

        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        if !app.keyboards.firstMatch.waitForExistence(timeout: 3) {
            search.tap()
            _ = app.keyboards.firstMatch.waitForExistence(timeout: 3)
        }
        search.typeText("Part")

        let track = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Part One")).firstMatch
        XCTAssertTrue(track.waitForExistence(timeout: 20), "seeded track did not appear")
        track.tap()

        let mini = app.buttons["miniPlayerOpen"]
        XCTAssertTrue(mini.waitForExistence(timeout: 10), "mini player did not appear")
        mini.tap()

        let elapsed = app.staticTexts["playerElapsed"]
        XCTAssertTrue(elapsed.waitForExistence(timeout: 10))
        let before = elapsed.label
        sleep(4)
        let after = elapsed.label
        XCTAssertNotEqual(before, after, "elapsed time should advance while playing")

        // The genre header is always visible in Wave/Bars; its value may be
        // an online lookup result, so do not depend on "Unknown genre".
        XCTAssertTrue(app.staticTexts[l10n.genreHeading].waitForExistence(timeout: 5), "genre label is missing")
    }

    func testAudioSettingsScreens() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 3).tap()

        let replayGain = app.switches["replayGainToggle"]
        for _ in 0..<8 where !replayGain.exists { app.swipeUp() }
        XCTAssertTrue(replayGain.waitForExistence(timeout: 5))
        XCTAssertTrue(app.switches["crossfadeToggle"].exists)

        let sleeve = app.switches["sleeveOnTrackToggle"]
        let curve = app.switches["curveInsideSleeveToggle"]
        let lookup = app.switches["lookupGenreOnlineToggle"]
        for _ in 0..<8 where !sleeve.exists || !curve.exists || !lookup.exists { app.swipeUp() }
        XCTAssertTrue(sleeve.exists, "sleeve on track option is missing")
        XCTAssertTrue(curve.exists, "curve inside sleeve option is missing")
        XCTAssertTrue(lookup.exists, "online genre lookup option is missing")

        let link = app.buttons["equalizerLink"]
        for _ in 0..<8 where !link.exists { app.swipeDown() }
        XCTAssertTrue(link.exists)
        link.tap()
        XCTAssertTrue(app.sliders["eqSlider-0"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.sliders["eqSlider-4"].exists)
    }

    func testUpdatesSection() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 3).tap()

        let check = app.buttons["checkUpdatesButton"]
        let update = app.buttons["updateButton"]
        for _ in 0..<8 where !check.exists && !update.exists { app.swipeUp() }
        XCTAssertTrue(check.waitForExistence(timeout: 5) || update.exists, "updates section is missing")
    }

    func testDonateLinkExists() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 3).tap()

        let donate = app.buttons["donateButton"]
        for _ in 0..<12 where !donate.exists { app.swipeUp() }
        XCTAssertTrue(donate.exists, "donate link is missing")
    }

    func testThemesAreSelectable() throws {
        XCTAssertTrue(app.navigationBars[l10n.libraryHeading].waitForExistence(timeout: 20))
        app.tabBars.buttons.element(boundBy: 3).tap()
        // Make sure the settings list is at the top before looking for the theme grid.
        for _ in 0..<2 { app.swipeDown() }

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
        app.tabBars.buttons.element(boundBy: 3).tap()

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

final class PulseUITestsSpanish: PulseUITests {
    override var l10n: TestLocale { .spanish }
}

final class PulseUITestsChinese: PulseUITests {
    override var l10n: TestLocale { .chinese }
}
