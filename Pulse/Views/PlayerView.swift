import SwiftUI

struct PlayerView: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var audio: AudioSettings
    @EnvironmentObject private var spectrum: SpectrumStore
    @Environment(\.dismiss) private var dismiss

    @State private var scrub: Double?
    @State private var showEqualizer = false
    @State private var showVisualizer = false

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        ZStack {
            LinearGradient(colors: [theme.bg, theme.bgBottom], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()

            VStack(spacing: 18) {
                Capsule()
                    .fill(theme.textDim.opacity(0.4))
                    .frame(width: 36, height: 5)
                    .padding(.top, 8)

                ZStack {
                    if showVisualizer {
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(theme.panel.opacity(0.6))
                        SpectrumBarsView(store: spectrum, color: theme.accent)
                            .padding(.horizontal, 18)
                            .padding(.vertical, 42)
                    } else {
                        ArtworkView(data: player.current?.artwork, size: 300, corner: 16)
                    }
                    Image(systemName: "waveform")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(showVisualizer ? theme.accent : theme.textDim.opacity(0.6))
                        .padding(12)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                }
                .frame(width: 300, height: 300)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .shadow(color: .black.opacity(0.35), radius: 24, y: 12)
                .padding(.top, 8)
                .contentShape(Rectangle())
                .onTapGesture {
                    showVisualizer.toggle()
                    Haptics.impact()
                }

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
                    actionPill(title: L10n.t("Visualizer"), icon: "waveform", active: showVisualizer) {
                        showVisualizer.toggle()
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
