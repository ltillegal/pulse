import SwiftUI
import UIKit

struct PlayerView: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var audio: AudioSettings
    @EnvironmentObject private var spectrum: SpectrumStore
    @Environment(\.dismiss) private var dismiss

    var embeddedInTab: Bool = false
    @State private var scrub: Double?
    @State private var showEqualizer = false

    private var theme: Palette { themeStore.theme.palette }

    private var genre: String {
        let tag = (player.current?.genre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !tag.isEmpty { return tag }
        return (player.resolvedGenre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var genreLabel: String {
        genre.isEmpty ? L10n.t("Unknown genre") : genre
    }

    private var genreProfile: Int? {
        GenreProfiles.index(for: genre)
    }

    var body: some View {
        ZStack {
            LinearGradient(colors: [theme.bg, theme.bgBottom], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()

            VStack(spacing: 18) {
                if !embeddedInTab {
                    Capsule()
                        .fill(theme.textDim.opacity(0.4))
                        .frame(width: 36, height: 5)
                        .padding(.top, 8)
                }

                ZStack(alignment: .topLeading) {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(theme.panel.opacity(0.6))
                    // Optional semi-transparent sleeve behind the wave. Without
                    // artwork the wave is shown on its own.
                    if audio.sleeveOnTrack, let data = player.current?.artwork, let image = UIImage(data: data) {
                        Image(uiImage: image)
                            .resizable()
                            .scaledToFill()
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .opacity(0.30)
                            .clipped()
                            .allowsHitTesting(false)
                    }
                    SpectrumWaveView(store: spectrum, color: theme.accent, accent2: theme.accent2, profileIndex: genreProfile, curveInsideSleeve: audio.curveInsideSleeve)
                        .padding(.horizontal, 16)
                        .padding(.top, 54)
                        .padding(.bottom, 18)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(L10n.t("Genre").uppercased())
                            .font(.caption2.weight(.medium))
                            .tracking(1.4)
                            .foregroundStyle(theme.textDim)
                        Text(genreLabel)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(theme.text)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 14)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 250)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .shadow(color: .black.opacity(0.35), radius: 24, y: 12)
                .padding(.top, 8)

                VStack(spacing: 4) {
                    Text(player.current?.title ?? "")
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(theme.text)
                        .lineLimit(1)
                    Text(player.current?.subtitle ?? "")
                        .font(.subheadline)
                        .foregroundStyle(theme.textDim)
                        .lineLimit(1)
                }

                VStack(spacing: 4) {
                    Slider(value: Binding(
                        get: { scrub ?? player.elapsed },
                        set: { scrub = $0 }
                    ), in: 0...max(player.duration, 0.01)) { editing in
                        if !editing, let value = scrub {
                            player.seek(to: value / max(player.duration, 0.01))
                            scrub = nil
                        }
                    }
                    .tint(theme.accent)
                    .accessibilityIdentifier("playerSlider")

                    HStack {
                        Text(Format.duration(scrub ?? player.elapsed))
                            .accessibilityIdentifier("playerElapsed")
                        Spacer()
                        Text("-" + Format.duration(max(player.duration - (scrub ?? player.elapsed), 0)))
                    }
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(theme.textDim)
                }

                HStack(spacing: 44) {
                    Button {
                        Haptics.impact()
                        player.previous()
                    } label: {
                        Image(systemName: "backward.fill")
                            .font(.system(size: 28))
                            .foregroundStyle(theme.text)
                    }
                    .accessibilityIdentifier("playerPrevious")

                    Button {
                        Haptics.impact()
                        player.toggle()
                    } label: {
                        ZStack {
                            Circle()
                                .fill(theme.accent)
                                .frame(width: 76, height: 76)
                            Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                                .font(.system(size: 32, weight: .bold))
                                .foregroundStyle(theme.bg)
                        }
                    }
                    .accessibilityIdentifier("playerPlayPause")

                    Button {
                        Haptics.impact()
                        player.next()
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 28))
                            .foregroundStyle(theme.text)
                    }
                    .accessibilityIdentifier("playerNext")
                }
                .buttonStyle(.plain)

                HStack(spacing: 12) {
                    actionPill(title: L10n.t("Equalizer"), icon: "slider.horizontal.3") {
                        showEqualizer = true
                    }
                }

                upNext

                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
        }
        .presentationDragIndicator(.hidden)
        .sheet(isPresented: $showEqualizer) {
            NavigationStack {
                EqualizerView()
                    .navigationTitle(L10n.t("Equalizer"))
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button(L10n.t("Done")) { showEqualizer = false }
                        }
                    }
            }
            .environmentObject(audio)
            .environmentObject(themeStore)
        }
    }

    private func actionPill(title: String, icon: String, active: Bool = false, action: @escaping () -> Void) -> some View {
        Button {
            Haptics.impact()
            action()
        } label: {
            Label(title, systemImage: icon)
                .font(.footnote.weight(.medium))
                .foregroundStyle(active ? theme.accent : theme.text)
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(
                    Capsule().fill(active ? theme.accent.opacity(0.18) : theme.panel.opacity(0.55))
                )
        }
        .buttonStyle(.plain)
    }

    private var upNext: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(L10n.t("Up next"))
                .font(.footnote.weight(.semibold))
                .foregroundStyle(theme.textDim)
                .padding(.top, 6)

            if player.queue.isEmpty {
                Text(L10n.t("Queue is empty"))
                    .font(.footnote)
                    .foregroundStyle(theme.textDim)
            } else {
                ScrollView {
                    VStack(spacing: 8) {
                        ForEach(Array(player.queue.enumerated()), id: \.element.persistentModelID) { index, track in
                            HStack(spacing: 10) {
                                Text("\(index + 1)")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(index == player.queueIndex ? theme.accent : theme.textDim)
                                    .frame(width: 20, alignment: .trailing)
                                Text(track.title)
                                    .font(.footnote)
                                    .foregroundStyle(index == player.queueIndex ? theme.accent : theme.text)
                                    .lineLimit(1)
                                Spacer(minLength: 4)
                                Text(Format.duration(track.duration))
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(theme.textDim)
                            }
                        }
                    }
                    .padding(.bottom, 8)
                }
                .frame(maxHeight: 170)
            }
        }
    }
}
