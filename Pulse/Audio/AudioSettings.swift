import Foundation
import Combine

enum VisualMode: String, CaseIterable, Identifiable {
    case wave
    case bars
    case vu

    var id: String { rawValue }
}

/// Persisted audio options: ReplayGain, crossfade and the equalizer.
@MainActor
final class AudioSettings: ObservableObject {
    static let bandFrequencies: [Float] = [60, 230, 910, 3000, 14000]
    static let bandRange: ClosedRange<Double> = -15...15
    static let crossfadeChoices: [Double] = [1, 3, 6]
    static let presets: [(name: String, gains: [Double])] = [
        ("Flat", [0, 0, 0, 0, 0]),
        ("Bass", [6, 4, 0, 0, 0]),
        ("Vocal", [-2, 0, 3, 3, 1]),
        ("Rock", [4, 2, -1, 2, 4]),
        ("Electronic", [5, 3, 0, 2, 4])
    ]

    @Published var replayGainEnabled: Bool {
        didSet { defaults.set(replayGainEnabled, forKey: "audio.replayGain") }
    }
    @Published var crossfadeEnabled: Bool {
        didSet { defaults.set(crossfadeEnabled, forKey: "audio.crossfade") }
    }
    @Published var crossfadeSeconds: Double {
        didSet { defaults.set(crossfadeSeconds, forKey: "audio.crossfadeSeconds") }
    }
    @Published var equalizerEnabled: Bool {
        didSet { defaults.set(equalizerEnabled, forKey: "audio.equalizer") }
    }
    @Published var sleeveOnTrack: Bool {
        didSet { defaults.set(sleeveOnTrack, forKey: "audio.sleeveOnTrack") }
    }
    @Published var curveInsideSleeve: Bool {
        didSet { defaults.set(curveInsideSleeve, forKey: "audio.curveInsideSleeve") }
    }
    @Published var lookupGenreOnline: Bool {
        didSet { defaults.set(lookupGenreOnline, forKey: "audio.lookupGenreOnline") }
    }
    @Published var visualizationMode: VisualMode {
        didSet { defaults.set(visualizationMode.rawValue, forKey: "audio.visualizationMode") }
    }
    @Published var equalizerGains: [Double] {
        didSet { defaults.set(equalizerGains, forKey: "audio.equalizerGains") }
    }

    private let defaults = UserDefaults.standard

    init() {
        let stored = UserDefaults.standard
        replayGainEnabled = stored.bool(forKey: "audio.replayGain")
        crossfadeEnabled = stored.bool(forKey: "audio.crossfade")
        let seconds = stored.double(forKey: "audio.crossfadeSeconds")
        crossfadeSeconds = seconds > 0 ? seconds : 3
        equalizerEnabled = stored.bool(forKey: "audio.equalizer")
        sleeveOnTrack = (stored.object(forKey: "audio.sleeveOnTrack") as? Bool) ?? true
        curveInsideSleeve = (stored.object(forKey: "audio.curveInsideSleeve") as? Bool) ?? true
        lookupGenreOnline = (stored.object(forKey: "audio.lookupGenreOnline") as? Bool) ?? true
        visualizationMode = VisualMode(rawValue: stored.string(forKey: "audio.visualizationMode") ?? "") ?? .wave
        if let gains = stored.array(forKey: "audio.equalizerGains") as? [Double],
           gains.count == Self.bandFrequencies.count {
            equalizerGains = gains
        } else {
            equalizerGains = Array(repeating: 0, count: Self.bandFrequencies.count)
        }
    }

    func usePreset(_ index: Int) {
        guard Self.presets.indices.contains(index) else { return }
        equalizerGains = Self.presets[index].gains
    }

    func reset() {
        equalizerGains = Array(repeating: 0, count: Self.bandFrequencies.count)
    }

    func cycleVisualMode() {
        let all = VisualMode.allCases
        guard let index = all.firstIndex(of: visualizationMode) else {
            visualizationMode = .wave
            return
        }
        visualizationMode = all[(index + 1) % all.count]
    }

    var activePresetIndex: Int? {
        Self.presets.firstIndex { $0.gains == equalizerGains }
    }
}
