import SwiftUI
import SwiftData
import Foundation

@main
extension PulseApp {
    #if DEBUG
    /// Writes a 30 second test tone and a cue sheet, then imports them.
    static func seedCue(context: ModelContext) {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let inbox = docs.appendingPathComponent("seed-inbox", isDirectory: true)
        try? FileManager.default.createDirectory(at: inbox, withIntermediateDirectories: true)

        let wav = inbox.appendingPathComponent("test-album.wav")
        let cue = inbox.appendingPathComponent("test-album.cue")

        // 30 seconds, 8 kHz, 16-bit mono silence.
        let sampleRate = 8000
        let samples = sampleRate * 30
        var data = Data()
        data.append("RIFF".data(using: .ascii)!)
        appendLE(&data, UInt32(36 + samples * 2))
        data.append("WAVEfmt ".data(using: .ascii)!)
        appendLE(&data, UInt32(16))
        appendLE(&data, UInt16(1))
        appendLE(&data, UInt16(1))
        appendLE(&data, UInt32(sampleRate))
        appendLE(&data, UInt32(sampleRate * 2))
        appendLE(&data, UInt16(2))
        appendLE(&data, UInt16(16))
        data.append("data".data(using: .ascii)!)
        appendLE(&data, UInt32(samples * 2))
        data.append(Data(count: samples * 2))
        try? data.write(to: wav)

        let cueText = """
        PERFORMER "Ludens"
        TITLE "Cue Album"
        FILE "test-album.wav" WAVE
          TRACK 01 AUDIO
            TITLE "Part One"
            INDEX 01 00:00:00
          TRACK 02 AUDIO
            TITLE "Part Two"
            INDEX 01 00:10:00
          TRACK 03 AUDIO
            TITLE "Part Three"
            INDEX 01 00:20:00
        """
        try? cueText.write(to: cue, atomically: true, encoding: .utf8)

        Task { @MainActor in
            _ = await Importer.importFiles([wav, cue], context: context)
        }
    }

    static func appendLE<T: FixedWidthInteger>(_ data: inout Data, _ value: T) {
        var little = value.littleEndian
        withUnsafeBytes(of: &little) { data.append(contentsOf: $0) }
    }
    #endif
}

struct PulseApp: App {
    @StateObject private var language = LanguageStore()
    @StateObject private var theme = ThemeStore()
    @StateObject private var audio: AudioSettings
    @StateObject private var spectrum: SpectrumStore
    @StateObject private var player: PlayerEngine
    @StateObject private var update: UpdateCenter
    @State private var storageMessage: String?

    private let container: ModelContainer

    init() {
        let audioSettings = AudioSettings()
        let spectrumStore = SpectrumStore()
        _audio = StateObject(wrappedValue: audioSettings)
        _spectrum = StateObject(wrappedValue: spectrumStore)
        _player = StateObject(wrappedValue: PlayerEngine(settings: audioSettings, spectrum: spectrumStore))
        _update = StateObject(wrappedValue: UpdateCenter())

        var storageMessage: String?

        let inMemory = ProcessInfo.processInfo.arguments.contains("-ui-testing")
        let configuration = ModelConfiguration(isStoredInMemoryOnly: inMemory)
        do {
            container = try ModelContainer(for: Track.self, Playlist.self, configurations: configuration)
        } catch {
            // Keep the old files: a failed open must never silently turn the
            // library into an in-memory store that vanishes on next launch.
            Self.archiveBrokenStore()
            storageMessage = "Library store reset"
            do {
                container = try ModelContainer(for: Track.self, Playlist.self, configurations: configuration)
            } catch {
                let memory = ModelConfiguration(isStoredInMemoryOnly: true)
                container = try! ModelContainer(for: Track.self, Playlist.self, configurations: memory)
                storageMessage = "Library store unavailable"
            }
        }
        _storageMessage = State(initialValue: storageMessage)

        #if DEBUG
        // Debug-only: a generated WAV plus a cue sheet, imported through the real importer.
        if ProcessInfo.processInfo.arguments.contains("-seed-cue") {
            PulseApp.seedCue(context: container.mainContext)
        }

        // Debug-only seed so screenshots and tests can show a populated library.
        PlaylistMigration.run(context: container.mainContext)

        if ProcessInfo.processInfo.arguments.contains("-seed-library")
            || ProcessInfo.processInfo.arguments.contains("-demo") {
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

        // Debug-only: a track with embedded artwork for storage-mode checks.
        if ProcessInfo.processInfo.arguments.contains("-seed-artwork") {
            let context = container.mainContext
            let existing = (try? context.fetch(FetchDescriptor<Track>())) ?? []
            if !existing.contains(where: { $0.title == "Artwork Seed" }) {
                let png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
                let track = Track(fileName: "seed-artwork.png", title: "Artwork Seed", artist: "Ludens",
                                  album: "Art", duration: 60, artwork: Data(base64Encoded: png))
                context.insert(track)
            }
            if !existing.contains(where: { $0.title == "Artwork Big" }) {
                let big = Track(fileName: "seed-artwork-big.png", title: "Artwork Big", artist: "Ludens",
                                album: "Art", duration: 60, artwork: Data(repeating: 0xAB, count: 200_000))
                context.insert(big)
            }
            try? context.save()
        }

        // Debug-only: an old-style playlist (ordered ids, no items) to exercise PlaylistMigration.
        if ProcessInfo.processInfo.arguments.contains("-seed-legacy-playlist") {
            let context = container.mainContext
            let tracks = (try? context.fetch(FetchDescriptor<Track>())) ?? []
            let legacy = Playlist(name: "Legacy", trackFileNames: tracks.map(\.id))
            context.insert(legacy)
            try? context.save()
            PlaylistMigration.run(context: context)
        }
        #endif
    }

    /// Moves the whole SwiftData store set aside, including WAL/SHM sidecars.
    private static func archiveBrokenStore() {
        let files = FileManager.default
        let support = URL.applicationSupportDirectory
        let backups = support.appendingPathComponent("library-backups", isDirectory: true)
        try? files.createDirectory(at: backups, withIntermediateDirectories: true)

        let stamp = ISO8601DateFormatter().string(from: Date())
            .replacingOccurrences(of: ":", with: "-")
        let token = "\(stamp)-\(UUID().uuidString.prefix(8))"

        for suffix in ["store", "store-wal", "store-shm"] {
            let source = support.appendingPathComponent("default.\(suffix)")
            guard files.fileExists(atPath: source.path) else { continue }
            let destination = backups.appendingPathComponent("default-\(token).\(suffix)")
            try? files.moveItem(at: source, to: destination)
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .id(language.selection)
                .environment(\.layoutDirection, L10n.effectiveCode == "fa" ? .rightToLeft : .leftToRight)
                .environment(\.locale, Locale(identifier: L10n.effectiveCode))
                .environmentObject(language)
                .environmentObject(theme)
                .environmentObject(audio)
                .environmentObject(spectrum)
                .environmentObject(player)
                .environmentObject(update)
                .alert(L10n.t("Library storage"), isPresented: Binding(
                    get: { storageMessage != nil },
                    set: { presented in if !presented { storageMessage = nil } }
                )) {
                    Button("OK", role: .cancel) {}
                } message: {
                    Text(L10n.t(storageMessage ?? ""))
                }
        }
        .modelContainer(container)
    }
}
