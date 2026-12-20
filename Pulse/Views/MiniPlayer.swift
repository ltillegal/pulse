import SwiftUI

struct MiniPlayer: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore

    let onOpen: () -> Void

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        VStack(spacing: 0) {
            GeometryReader { proxy in
                ZStack(alignment: .leading) {
                    Rectangle().fill(theme.panelLine.opacity(0.5))
                    Rectangle()
                        .fill(theme.accent)
                        .frame(width: proxy.size.width * player.progress)
                }
            }
            .frame(height: 2)

            HStack(spacing: 12) {
                Button(action: onOpen) {
                    HStack(spacing: 12) {
                        ArtworkView(data: player.current?.artwork, size: 38, corner: 6)

                        VStack(alignment: .leading, spacing: 1) {
                            Text(player.current?.title ?? "")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(theme.text)
                                .lineLimit(1)
                            Text(player.current?.subtitle ?? "")
                                .font(.caption2)
                                .foregroundStyle(theme.textDim)
                                .lineLimit(1)
                        }

                        Spacer(minLength: 8)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("miniPlayerOpen")

                Button {
                    Haptics.impact()
                    player.toggle()
                } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(theme.text)
                        .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L10n.t(player.isPlaying ? "Pause" : "Play"))
                .accessibilityIdentifier("miniPlayPause")

                Button {
                    Haptics.impact()
                    player.next()
                } label: {
                    Image(systemName: "forward.fill")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(theme.textDim)
                        .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L10n.t("Next"))
                .accessibilityIdentifier("miniNext")
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
        }
        .background(.ultraThinMaterial)
        .contentShape(Rectangle())
    }
}
