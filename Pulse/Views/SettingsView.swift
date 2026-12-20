import SwiftUI
import SwiftData

struct SettingsView: View {
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var language: LanguageStore
    @EnvironmentObject private var audio: AudioSettings
    @EnvironmentObject private var update: UpdateCenter
    @Environment(\.openURL) private var openURL

    @Query private var tracks: [Track]
    @Query private var playlists: [Playlist]

    private var theme: Palette { themeStore.theme.palette }

    private let donateURLString = "https://www.paypal.com/donate/?business=0eskimo0%40gmail.com&item_name=OndaPlayer&currency_code=EUR&amount=2"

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
                    Toggle(L10n.t("Haptic feedback"), isOn: Binding(
                        get: { Haptics.isEnabled },
                        set: { Haptics.isEnabled = $0 }
                    ))
                    .tint(theme.accent)
                    .accessibilityIdentifier("hapticsToggle")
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
                    Toggle(L10n.t("Sleeve on track"), isOn: $audio.sleeveOnTrack)
                        .tint(theme.accent)
                        .accessibilityIdentifier("sleeveOnTrackToggle")
                    Toggle(L10n.t("Curve inside sleeve"), isOn: $audio.curveInsideSleeve)
                        .tint(theme.accent)
                        .accessibilityIdentifier("curveInsideSleeveToggle")
                    Toggle(L10n.t("Look up genre online"), isOn: $audio.lookupGenreOnline)
                        .tint(theme.accent)
                        .accessibilityIdentifier("lookupGenreOnlineToggle")
                } header: {
                    Text(L10n.t("Visual"))
                }
                .listRowBackground(theme.panel.opacity(0.35))

                Section {
                    if let status = updateStatus {
                        Text(status)
                            .font(.caption)
                            .foregroundStyle(theme.textDim)
                            .accessibilityIdentifier("updateStatus")
                    }
                    if case .available(let info) = update.state {
                        Button {
                            if let url = URL(string: info.ipaUrl) { openURL(url) }
                        } label: {
                            Text(L10n.t("Update"))
                        }
                        .accessibilityIdentifier("updateButton")
                    } else {
                        Button {
                            Task { await update.check(force: true) }
                        } label: {
                            Text(L10n.t("Check for updates"))
                        }
                        .disabled(updateChecking)
                        .accessibilityIdentifier("checkUpdatesButton")
                    }
                } header: {
                    Text(L10n.t("Updates"))
                } footer: {
                    Text(L10n.t("Download the new version in Safari, then install it with AltStore, LiveContainer or Files."))
                        .foregroundStyle(theme.textDim)
                }
                .listRowBackground(theme.panel.opacity(0.35))

                Section {
                    Button {
                        if let url = URL(string: donateURLString) { openURL(url) }
                    } label: {
                        Label(L10n.t("Donate"), systemImage: "heart.fill")
                    }
                    .tint(theme.accent)
                    .accessibilityIdentifier("donateButton")
                } header: {
                    Text(L10n.t("Support"))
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

    private var updateStatus: String? {
        switch update.state {
        case .available(let info):
            return L10n.t("Update available: %@", info.versionName)
        case .upToDate:
            return L10n.t("You are up to date")
        case .checking:
            return L10n.t("Checking…")
        case .failed:
            return L10n.t("Update check failed")
        case .unknown:
            return nil
        }
    }

    private var updateChecking: Bool {
        if case .checking = update.state { return true }
        return false
    }
}
