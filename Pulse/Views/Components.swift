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
