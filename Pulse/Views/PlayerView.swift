import SwiftUI
import UIKit
import Foundation

struct PlayerView: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @EnvironmentObject private var audio: AudioSettings
    @EnvironmentObject private var spectrum: SpectrumStore
    @Environment(\.dismiss) private var dismiss

    var embeddedInTab: Bool = false
    var onClose: (() -> Void)? = nil

    @State private var scrub: Double?
    @State private var showPlaylist = false

    private var theme: Palette { themeStore.theme.palette }

    private var genre: String {
        let tag = (player.current?.genre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !GenreLookup.isUnknownGenre(tag) { return tag }
        return (player.resolvedGenre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var genreLabel: String {
        genre.isEmpty ? L10n.t("Unknown genre") : genre
    }

    private var genreProfile: Int? {
        GenreProfiles.index(for: genre)
    }

    private var upcoming: [Track] {
        let start = player.queueIndex + 1
        guard start < player.queue.count else { return [] }
        return Array(player.queue[start...])
    }

    private var modeLabel: String {
        switch audio.visualizationMode {
        case .wave: return "WAVE"
        case .bars: return "BARS"
        case .vu: return ""
        }
    }

    var body: some View {
        ZStack {
            LinearGradient(colors: [theme.bg, theme.bgBottom], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()

            VStack(spacing: 0) {
                header
                visual
                titleBlock
                sliderBlock
                TapeDeck(
                    style: .player,
                    isPlaying: player.isPlaying,
                    onFirst: { showPlaylist = true },
                    onRewind: {
                        Haptics.impact()
                        player.previous()
                    },
                    onToggle: {
                        Haptics.impact()
                        player.toggle()
                    },
                    onForward: {
                        Haptics.impact()
                        player.next()
                    },
                    onVisual: {
                        Haptics.selection()
                        audio.cycleVisualMode()
                    }
                )
                .padding(.top, 10)
                upNext
            }
            .padding(.horizontal, 22)
            .padding(.top, 4)
            .padding(.bottom, 6)
        }
        .presentationDragIndicator(.hidden)
        .accessibilityHidden(showPlaylist)
        .fullScreenCover(isPresented: $showPlaylist) {
            PlaylistView()
        }
    }

    private var header: some View {
        HStack(spacing: 0) {
            Button {
                if let onClose { onClose() } else { dismiss() }
            } label: {
                Image(systemName: "chevron.down")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(theme.text)
                    .frame(width: 44, height: 44)
                    .background(theme.panel.opacity(0.55), in: Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(L10n.t("Close")))
            .accessibilityIdentifier("playerClose")

            Spacer(minLength: 0)
            Text(L10n.t("Now playing").uppercased())
                .font(.system(size: 12, weight: .semibold))
                .tracking(2)
                .foregroundStyle(theme.textDim)
            Spacer(minLength: 0)

            Button {
                showPlaylist = true
            } label: {
                Image(systemName: "list.bullet.rectangle")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(theme.text)
                    .frame(width: 44, height: 44)
                    .background(theme.panel.opacity(0.55), in: Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(L10n.t("Playlist")))
            .accessibilityIdentifier("playerPlaylist")
        }
        .frame(height: 44)
        .padding(.top, 2)
    }

    @ViewBuilder
    private var visual: some View {
        ZStack(alignment: .topLeading) {
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(theme.panel.opacity(0.55))

            if audio.sleeveOnTrack,
               let data = player.current?.artwork,
               let image = UIImage(data: data) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .opacity(0.30)
                    .clipped()
                    .allowsHitTesting(false)
            }

            switch audio.visualizationMode {
            case .wave:
                SpectrumWaveView(
                    store: spectrum,
                    color: theme.accent,
                    accent2: theme.accent2,
                    profileIndex: genreProfile,
                    curveInsideSleeve: audio.curveInsideSleeve
                )
                .padding(.horizontal, 16)
                .padding(.top, 48)
                .padding(.bottom, 14)
            case .bars:
                SpectrumBarsView(
                    store: spectrum,
                    color: theme.accent,
                    accent2: theme.accent2
                )
                .padding(.horizontal, 16)
                .padding(.top, 48)
                .padding(.bottom, 14)
            case .vu:
                VuMetersView(store: spectrum, playing: player.isPlaying)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 20)
            }

            if audio.visualizationMode != .vu {
                HStack(spacing: 8) {
                    Text(L10n.t("Genre").uppercased())
                        .font(.system(size: 11, weight: .semibold))
                        .tracking(1.1)
                        .foregroundStyle(theme.textDim)
                    Text(genreLabel)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(theme.text)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                    Text(verbatim: modeLabel)
                        .font(.system(size: 11, weight: .semibold))
                        .tracking(1.3)
                        .foregroundStyle(theme.textDim)
                }
                .padding(.horizontal, 16)
                .padding(.top, 13)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 236)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .shadow(color: .black.opacity(0.35), radius: 24, y: 12)
        .padding(.top, 8)
    }

    private var titleBlock: some View {
        VStack(spacing: 4) {
            Text(player.current?.title ?? "")
                .font(.system(size: 26, weight: .semibold))
                .foregroundStyle(theme.text)
                .lineLimit(1)
            Text(player.current?.subtitle ?? "")
                .font(.subheadline)
                .foregroundStyle(theme.textDim)
                .lineLimit(1)
        }
        .padding(.top, 12)
    }

    private var sliderBlock: some View {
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
        .padding(.top, 12)
    }

    @ViewBuilder
    private var upNext: some View {
        if upcoming.isEmpty {
            Spacer(minLength: 0)
        } else {
            VStack(alignment: .leading, spacing: 2) {
                Text(L10n.t("Up next").uppercased())
                    .font(.system(size: 11, weight: .semibold))
                    .tracking(1.4)
                    .foregroundStyle(theme.textDim)
                    .padding(.bottom, 2)
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(Array(upcoming.enumerated()), id: \.element.id) { index, track in
                            Button {
                                let target = player.queueIndex + 1 + index
                                if player.queue.indices.contains(target) {
                                    player.play(player.queue, startAt: target)
                                }
                            } label: {
                                HStack(spacing: 0) {
                                    Text(String(format: "%02d", index + 1))
                                        .font(.system(size: 11))
                                        .foregroundStyle(theme.textDim)
                                        .frame(width: 26, alignment: .leading)
                                    Text(track.title)
                                        .font(.system(size: 13))
                                        .foregroundStyle(theme.text)
                                        .lineLimit(1)
                                    Spacer(minLength: 8)
                                    Text(Format.duration(track.duration))
                                        .font(.system(size: 11).monospacedDigit())
                                        .foregroundStyle(theme.textDim)
                                }
                                .frame(height: 23)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .frame(maxHeight: 170)
            }
            .padding(.top, 8)
        }
    }
}

/// Full-screen queue editor. The current folder is shown above the rows;
/// sorting and manual drag reordering change the live queue and Up Next while
/// the current audio continues.
struct PlaylistView: View {
    @EnvironmentObject private var player: PlayerEngine
    @EnvironmentObject private var themeStore: ThemeStore
    @Environment(\.dismiss) private var dismiss

    @State private var drag: PlaylistDragState?

    private let rowHeight: CGFloat = 36
    private let rowGap: CGFloat = 6
    private var rowStride: CGFloat { rowHeight + rowGap }

    private var theme: Palette { themeStore.theme.palette }

    private var folderLabel: String {
        shortenedQueueFolder(player.current?.folder ?? player.current?.album)
    }

    var body: some View {
        ZStack {
            LinearGradient(colors: [theme.bg, theme.bgBottom], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()

            VStack(spacing: 0) {
                header
                folderRow
                if player.queue.isEmpty {
                    Text(L10n.t("Queue is empty"))
                        .font(.footnote)
                        .foregroundStyle(theme.textDim)
                        .padding(16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Spacer(minLength: 0)
                } else {
                    ScrollView {
                        LazyVStack(spacing: rowGap) {
                            ForEach(Array(player.queue.enumerated()), id: \.element.id) { index, track in
                                playlistRow(index: index, track: track)
                            }
                        }
                        .padding(.horizontal, 10)
                        .padding(.top, 8)
                    }
                    .frame(maxHeight: .infinity)
                }
                TapeDeck(
                    style: .playlist,
                    isPlaying: player.isPlaying,
                    onFirst: { dismiss() },
                    onRewind: {
                        Haptics.impact()
                        player.previous()
                    },
                    onToggle: {
                        Haptics.impact()
                        player.toggle()
                    },
                    onForward: {
                        Haptics.impact()
                        player.next()
                    }
                )
                .padding(.horizontal, 10)
                .padding(.top, 8)
                .padding(.bottom, 8)
            }
        }
    }

    private var header: some View {
        HStack(spacing: 0) {
            Text(L10n.t("Playlist"))
                .font(.system(size: 28, weight: .semibold))
                .foregroundStyle(theme.text)
                .lineLimit(1)
                .padding(.leading, 8)
            Spacer(minLength: 8)
            Menu {
                Button {
                    player.sortQueue(by: .fileName)
                } label: {
                    Text(L10n.t("Track name").uppercased())
                }
                Button {
                    player.sortQueue(by: .title)
                } label: {
                    Text(L10n.t("Alphabetical").uppercased())
                }
            } label: {
                Text(L10n.t("Sort").uppercased())
                    .font(.system(size: 12, weight: .semibold))
                    .tracking(0.8)
                    .foregroundStyle(theme.text)
                    .padding(.horizontal, 10)
                    .frame(height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("playlistSort")
            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(theme.text)
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(L10n.t("Close")))
            .accessibilityIdentifier("playlistClose")
        }
        .padding(.horizontal, 8)
        .padding(.top, 6)
    }

    private var folderRow: some View {
        HStack(spacing: 12) {
            Text(folderLabel)
                .font(.system(size: 13))
                .foregroundStyle(theme.textDim)
                .lineLimit(1)
            Spacer(minLength: 0)
            Text(L10n.t("Hold ≡ and drag"))
                .font(.system(size: 11))
                .foregroundStyle(theme.textDim)
                .lineLimit(1)
        }
        .padding(.horizontal, 18)
        .padding(.top, 2)
    }

    private func playlistRow(index: Int, track: Track) -> some View {
        let active = index == player.queueIndex
        let dragging = drag?.trackId == track.id
        return HStack(spacing: 0) {
            Image(systemName: "line.3.horizontal")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(theme.textDim)
                .frame(width: 44, height: rowHeight)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 1)
                        .onChanged { value in
                            if drag == nil {
                                drag = PlaylistDragState(
                                    trackId: track.id,
                                    fromIndex: index,
                                    targetIndex: index,
                                    offsetY: 0
                                )
                            }
                            guard var current = drag, current.trackId == track.id else { return }
                            current.offsetY = value.translation.height
                            let target = index + Int((value.translation.height / rowStride).rounded())
                            current.targetIndex = min(max(target, 0), max(player.queue.count - 1, 0))
                            drag = current
                        }
                        .onEnded { _ in
                            let current = drag
                            drag = nil
                            guard let current, current.trackId == track.id else { return }
                            if current.fromIndex != current.targetIndex {
                                player.reorderQueue(from: current.fromIndex, to: current.targetIndex)
                            }
                        }
                )
            Button {
                player.play(player.queue, startAt: index)
            } label: {
                HStack(spacing: 10) {
                    Text("\(index + 1)")
                        .font(.system(size: 11).monospacedDigit())
                        .foregroundStyle(active ? theme.accent : theme.textDim)
                        .frame(width: 24, alignment: .leading)
                    ArtworkView(data: track.artwork, size: 24, corner: 5)
                    Text(track.title)
                        .font(.system(size: 13))
                        .foregroundStyle(active ? theme.accent : theme.text)
                        .lineLimit(1)
                    Spacer(minLength: 8)
                    Text(Format.duration(track.duration))
                        .font(.system(size: 11).monospacedDigit())
                        .foregroundStyle(theme.textDim)
                }
                .padding(.trailing, 12)
                .frame(height: rowHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .frame(height: rowHeight)
        .background(
            active ? theme.panelLine.opacity(0.55) : theme.panel.opacity(0.45),
            in: RoundedRectangle(cornerRadius: 16, style: .continuous)
        )
        .offset(y: dragging ? (drag?.offsetY ?? 0) : 0)
        .zIndex(dragging ? 1 : 0)
    }
}

private struct PlaylistDragState {
    let trackId: String
    let fromIndex: Int
    var targetIndex: Int
    var offsetY: CGFloat
}

private func shortenedQueueFolder(_ value: String?) -> String {
    let raw = value?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    let name = (raw as NSString).lastPathComponent
    guard !name.isEmpty else { return "" }
    let stripped = name
        .replacingOccurrences(of: "\\s*\\([^()]*\\)", with: "", options: .regularExpression)
        .replacingOccurrences(of: "\\s*\\[[^\\[\\]]*\\]", with: "", options: .regularExpression)
        .trimmingCharacters(in: .whitespacesAndNewlines)
    return stripped.isEmpty ? name : stripped
}
