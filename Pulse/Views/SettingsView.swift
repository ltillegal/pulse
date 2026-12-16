import SwiftUI
import SwiftData

struct SettingsView: View {
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var language: LanguageStore
    @EnvironmentObject private var audio: AudioSettings

    @Query private var tracks: [Track]
    @Query private var playlists: [Playlist]

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 3), spacing: 10) {
                        ForEach(AppTheme.allCases) { option in
                            swatch(for: option)
                        }
                    }
                    .padding(.vertical, 6)
                    .listRowBackground(Color.clear)
                } header: {
                    Text(L10n.t("Theme"))
                }

                Section {
                    ForEach(AppLanguage.allCases) { option in
                        Button {
                            language.select(option)
                            Haptics.selection()
                        } label: {
                            HStack(spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(option.title)
                                        .foregroundStyle(theme.text)
                                    if option == .system {
                                        Text(option.resolvedTitle)
                                            .font(.caption)
                                            .foregroundStyle(theme.textDim)
                                    }
                                }
                                Spacer()
                                if language.selection == option {
                                    Image(systemName: "checkmark")
                                        .font(.body.weight(.semibold))
                                        .foregroundStyle(theme.accent)
                                }
                            }
                        }
                        .buttonStyle(.plain)
                        .listRowBackground(theme.panel.opacity(0.35))
                        .accessibilityIdentifier("languageRow-\(option.rawValue)")
                    }
                } header: {
                    Text(L10n.t("Language"))
                }

                Section {
                    LabeledContent {
                        Text("\(tracks.count)")
                    } label: {
                        Text(L10n.t("Tracks"))
                    }
                    LabeledContent {
                        Text("\(playlists.count)")
                    } label: {
                        Text(L10n.t("Playlists"))
                    }
                } header: {
                    Text(L10n.t("Storage"))
                }
                .listRowBackground(theme.panel.opacity(0.35))

                Section {
                    Toggle(L10n.t("ReplayGain"), isOn: $audio.replayGainEnabled)
                        .tint(theme.accent)
                        .accessibilityIdentifier("replayGainToggle")
                    Toggle(L10n.t("Crossfade"), isOn: $audio.crossfadeEnabled)
                        .tint(theme.accent)
                        .accessibilityIdentifier("crossfadeToggle")
                    if audio.crossfadeEnabled {
                        Picker(L10n.t("Crossfade length"), selection: $audio.crossfadeSeconds) {
                            ForEach(AudioSettings.crossfadeChoices, id: \.self) { seconds in
                                Text("\(Int(seconds)) s").tag(seconds)
                            }
                        }
                    }
                    NavigationLink {
                        EqualizerView()
                            .navigationTitle(L10n.t("Equalizer"))
                    } label: {
                        Text(L10n.t("Equalizer"))
                    }
                    .accessibilityIdentifier("equalizerLink")
                } header: {
                    Text(L10n.t("Playback"))
                } footer: {
                    Text(L10n.t("Levels quiet and loud tracks using ReplayGain tags. Fades out the end of a track and fades in the next one."))
                        .foregroundStyle(theme.textDim)
                }
                .listRowBackground(theme.panel.opacity(0.35))

                Section {
                    LabeledContent {
                        Text(version)
                    } label: {
                        Text(L10n.t("Version"))
                    }
                } header: {
                    Text(L10n.t("About"))
                }
                .listRowBackground(theme.panel.opacity(0.35))
            }
            .scrollContentBackground(.hidden)
            .screenBackground()
            .navigationTitle(L10n.t("Settings"))
        }
    }

    private func swatch(for option: AppTheme) -> some View {
        let palette = option.palette
        let selected = themeStore.theme == option

        return Button {
            themeStore.select(option)
            Haptics.selection()
        } label: {
            VStack(spacing: 6) {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(LinearGradient(colors: [palette.bg, palette.panel],
                                         startPoint: .topLeading,
                                         endPoint: .bottomTrailing))
                    .frame(height: 54)
                    .overlay(alignment: .bottomTrailing) {
                        Circle()
                            .fill(palette.accent)
                            .frame(width: 10, height: 10)
                            .padding(6)
                    }
                    .overlay {
                        if selected {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(palette.accent)
                        }
                    }
                    .overlay {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .strokeBorder(selected ? palette.accent : Color.clear, lineWidth: 2)
                    }

                Text(option.title)
                    .font(.caption2)
                    .foregroundStyle(theme.textDim)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("theme-\(option.rawValue)")
    }

    private var version: String {
        let short = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "\(short) (\(build))"
    }
}
