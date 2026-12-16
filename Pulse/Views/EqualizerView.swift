import SwiftUI

struct EqualizerView: View {
    @EnvironmentObject private var audio: AudioSettings
    @EnvironmentObject private var themeStore: ThemeStore

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        Form {
            Section {
                Toggle(L10n.t("Enabled"), isOn: $audio.equalizerEnabled)
                    .tint(theme.accent)
                Picker(L10n.t("Preset"), selection: Binding(
                    get: { audio.activePresetIndex ?? -1 },
                    set: { if $0 >= 0 { audio.usePreset($0) } }
                )) {
                    ForEach(Array(AudioSettings.presets.enumerated()), id: \.offset) { index, preset in
                        Text(L10n.t(preset.name)).tag(index)
                    }
                }
                Button {
                    audio.reset()
                    Haptics.impact()
                } label: {
                    Text(L10n.t("Reset"))
                }
                .disabled(audio.equalizerGains.allSatisfy({ $0 == 0 }))
            }
            Section {
                ForEach(AudioSettings.bandFrequencies.indices, id: \.self) { index in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(bandTitle(index))
                                .font(.caption)
                                .foregroundStyle(theme.textDim)
                            Spacer()
                            Text(String(format: "%+.0f dB", audio.equalizerGains[index]))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(theme.textDim)
                        }
                        Slider(value: $audio.equalizerGains[index], in: AudioSettings.bandRange, step: 1)
                            .tint(theme.accent)
                            .accessibilityIdentifier("eqSlider-\(index)")
                    }
                }
            } header: {
                Text(L10n.t("Bands"))
            }
        }
        .scrollContentBackground(.hidden)
        .screenBackground()
    }

    private func bandTitle(_ index: Int) -> String {
        let frequency = AudioSettings.bandFrequencies[index]
        if frequency >= 1000 {
            let khz = frequency / 1000
            return khz == khz.rounded() ? "\(Int(khz)) kHz" : String(format: "%.1f kHz", khz)
        }
        return "\(Int(frequency)) Hz"
    }
}
