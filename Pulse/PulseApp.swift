import SwiftUI
import SwiftData
import Foundation

@main
struct PulseApp: App {
    @StateObject private var language = LanguageStore()
    @StateObject private var theme = ThemeStore()
    @StateObject private var player = PlayerEngine()

    private let container: ModelContainer

    init() {
        do {
            let inMemory = ProcessInfo.processInfo.arguments.contains("-ui-testing")
            let configuration = ModelConfiguration(isStoredInMemoryOnly: inMemory)
            container = try ModelContainer(for: Track.self, Playlist.self, configurations: configuration)
        } catch {
            fatalError("Could not open the library: \(error.localizedDescription)")
        }

        #if DEBUG
        // Debug-only seed so screenshots and tests can show a populated library.
        if ProcessInfo.processInfo.arguments.contains("-seed-library") {
            let context = container.mainContext
            let existing = (try? context.fetch(FetchDescriptor<Track>())) ?? []
            if existing.isEmpty {
                let samples: [(String, String, String, Double, Int, Int)] = [
                    ("So Long", "Ludens", "Sample Album", 245, 7, 0),
                    ("Night Drive", "Marina Sands", "Sample Album", 210, 3, 1),
                    ("Cold Start", "Ludens", "Demos", 188, 0, 2),
                    ("Long Ambient Piece", "Studio", "Sessions", 1320, 2, 3),
                    ("Another Track", "Marina Sands", "Demos", 201, 0, 4),
                    ("Short Intro", "Ludens", "Sessions", 42, 1, 5)
                ]
                for (index, sample) in samples.enumerated() {
                    let track = Track(fileName: "seed-\(index).flac",
                                      title: sample.0,
                                      artist: sample.1,
                                      album: sample.2,
                                      duration: sample.3,
                                      artwork: nil,
                                      addedAt: Date().addingTimeInterval(Double(-sample.5) * 3600))
                    track.playCount = sample.4
                    if sample.4 > 0 {
                        track.lastPlayedAt = Date().addingTimeInterval(Double(-index) * 600)
                    }
                    context.insert(track)
                }
                try? context.save()
            }
        }
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .id(language.selection)
                .environmentObject(language)
                .environmentObject(theme)
                .environmentObject(player)
        }
        .modelContainer(container)
    }
}
