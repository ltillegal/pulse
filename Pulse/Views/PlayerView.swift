import SwiftUI

struct PlayerView: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @Environment(\.dismiss) private var dismiss

    @State private var scrub: Double?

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

                ArtworkView(data: player.current?.artwork, size: 300, corner: 16)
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

                upNext

                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
        }
        .presentationDragIndicator(.hidden)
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
