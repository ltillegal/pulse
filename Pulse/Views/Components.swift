import SwiftUI
import UIKit

struct ArtworkView: View {
    @EnvironmentObject private var themeStore: ThemeStore
    let data: Data?
    var size: CGFloat
    var corner: CGFloat = 8

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        Group {
            if let data, let image = UIImage(data: data) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    theme.panel
                    Image(systemName: "music.note")
                        .font(.system(size: size * 0.32))
                        .foregroundStyle(theme.textDim)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
    }
}

struct TrackRow: View {
    @EnvironmentObject private var themeStore: ThemeStore
    let track: Track

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        HStack(spacing: 12) {
            ArtworkView(data: track.artwork, size: 44, corner: 6)

            VStack(alignment: .leading, spacing: 2) {
                Text(track.title)
                    .font(.body)
                    .foregroundStyle(theme.text)
                    .lineLimit(1)
                if !track.subtitle.isEmpty {
                    Text(track.subtitle)
                        .font(.caption)
                        .foregroundStyle(theme.textDim)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 8)

            Text(Format.duration(track.duration))
                .font(.caption.monospacedDigit())
                .foregroundStyle(theme.textDim)
        }
        .padding(.vertical, 2)
        .contentShape(Rectangle())
    }
}

struct ScreenBackground: ViewModifier {
    @EnvironmentObject private var themeStore: ThemeStore

    func body(content: Content) -> some View {
        content.background(
            LinearGradient(colors: [themeStore.theme.palette.bg, themeStore.theme.palette.bgBottom],
                           startPoint: .top,
                           endPoint: .bottom)
                .ignoresSafeArea()
        )
    }
}

extension View {
    func screenBackground() -> some View { modifier(ScreenBackground()) }
}

struct TrackCard: View {
    @EnvironmentObject private var themeStore: ThemeStore
    let track: Track

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        HStack(spacing: 12) {
            ArtworkView(data: track.artwork, size: 46, corner: 8)

            VStack(alignment: .leading, spacing: 2) {
                Text(track.title)
                    .font(.body)
                    .foregroundStyle(theme.text)
                    .lineLimit(1)
                Text(track.subtitle)
                    .font(.caption)
                    .foregroundStyle(theme.textDim)
                    .lineLimit(1)
            }

            Spacer(minLength: 8)

            Text(Format.duration(track.duration))
                .font(.caption.monospacedDigit())
                .foregroundStyle(theme.textDim)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(theme.panel.opacity(0.55), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct CategoryCard: View {
    @EnvironmentObject private var themeStore: ThemeStore
    let symbol: String
    let title: String
    let count: Int

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Circle().fill(theme.accent.opacity(0.15))
                Image(systemName: symbol)
                    .font(.system(size: 18))
                    .foregroundStyle(theme.accent)
            }
            .frame(width: 44, height: 44)

            Text(title)
                .font(.headline)
                .foregroundStyle(theme.text)

            Spacer(minLength: 8)

            Text("\(count)")
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(theme.textDim)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(theme.panel.opacity(0.55), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

enum TapeDeckStyle: Equatable {
    case player
    case playlist
}

/// Shared cassette-deck faceplate used by the Now Playing screen and the
/// full-screen Playlist.
struct TapeDeck: View {
    @EnvironmentObject private var themeStore: ThemeStore
    let style: TapeDeckStyle
    let isPlaying: Bool
    var onFirst: () -> Void
    var onRewind: () -> Void
    var onToggle: () -> Void
    var onForward: () -> Void
    var onVisual: () -> Void = {}

    private var theme: Palette { themeStore.theme.palette }

    var body: some View {
        VStack(spacing: 5) {
            HStack(spacing: 4) {
                Text("OndaPlayer · TAPE DECK".uppercased())
                    .font(.system(size: 9, weight: .semibold))
                    .tracking(1)
                    .foregroundStyle(theme.textDim)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Circle()
                    .fill(isPlaying ? theme.accent : theme.textDim.opacity(0.35))
                    .frame(width: 6, height: 6)
            }
            .padding(.horizontal, 2)

            HStack(spacing: 6) {
                if style == .player {
                    deckKey(label: L10n.t("Queue").uppercased(), symbol: "list.bullet",
                            accessibility: L10n.t("Queue"), action: onFirst)
                } else {
                    deckKey(label: L10n.t("Player").uppercased(), symbol: "headphones",
                            accessibility: L10n.t("Player"), action: onFirst)
                }
                deckKey(label: "REW", symbol: "backward.fill",
                        accessibility: L10n.t("Previous"), action: onRewind)
                deckKey(label: "PLAY/PAUSE", symbol: isPlaying ? "pause.fill" : "play.fill",
                        accessibility: L10n.t(isPlaying ? "Pause" : "Play"),
                        active: true, action: onToggle)
                deckKey(label: "F.FWD", symbol: "forward.fill",
                        accessibility: L10n.t("Next"), action: onForward)
                if style == .player {
                    deckKey(label: L10n.t("Visual").uppercased(), symbol: "sparkles",
                            accessibility: L10n.t("Visual"), action: onVisual)
                }
            }
        }
        .padding(.horizontal, 7)
        .padding(.vertical, 6)
        .background(
            LinearGradient(colors: [theme.panelLine.opacity(0.30), theme.panel.opacity(0.55)],
                           startPoint: .top, endPoint: .bottom),
            in: RoundedRectangle(cornerRadius: 14, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(theme.panelLine.opacity(0.50), lineWidth: 1)
        )
    }

    private func deckKey(label: String, symbol: String, accessibility: String,
                         active: Bool = false,
                         action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: symbol)
                    .font(.system(size: 20, weight: .semibold))
                Text(label)
                    .font(.system(size: 8, weight: .semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.58)
            }
            .foregroundStyle(active ? theme.bg : theme.text)
            .frame(maxWidth: .infinity)
            .frame(height: 68)
            .background(
                active
                ? AnyShapeStyle(LinearGradient(colors: [theme.accent, theme.accent.opacity(0.78)],
                                                startPoint: .top, endPoint: .bottom))
                : AnyShapeStyle(LinearGradient(colors: [theme.panelLine.opacity(0.80), theme.panel.opacity(0.98)],
                                                startPoint: .top, endPoint: .bottom)),
                in: RoundedRectangle(cornerRadius: 9, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .stroke(active ? theme.accent : theme.panelLine.opacity(0.65), lineWidth: 1)
            )
            .shadow(color: .black.opacity(0.15), radius: 2, y: 2)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(accessibility))
    }
}
