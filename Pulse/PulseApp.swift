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
