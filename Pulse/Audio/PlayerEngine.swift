import Foundation
import AVFoundation
import MediaPlayer
import UIKit

@MainActor
final class PlayerEngine: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published private(set) var current: Track?
    @Published private(set) var isPlaying = false
    @Published private(set) var queue: [Track] = []
    @Published private(set) var queueIndex = 0
    @Published private(set) var elapsed: Double = 0

    private var player: AVAudioPlayer?
    private var timer: Timer?

    override init() {
        super.init()
        configureSession()
        configureRemoteCommands()
    }

    var duration: Double {
        if let current, current.isCueTrack { return current.cueDuration }
        if let player, player.duration > 0 { return player.duration }
        return current?.duration ?? 0
    }

    var progress: Double {
        guard duration > 0 else { return 0 }
        return min(max(elapsed / duration, 0), 1)
    }

    var canGoNext: Bool { queueIndex + 1 < queue.count }
    var canGoPrevious: Bool { queueIndex > 0 || elapsed > 3 }

    // MARK: - Playback

    func play(_ tracks: [Track], startAt index: Int = 0) {
        guard !tracks.isEmpty, tracks.indices.contains(index) else { return }
        queue = tracks
        queueIndex = index
        start(tracks[index])
    }

    func toggle() {
        isPlaying ? pause() : resume()
    }

    func resume() {
        guard let player else { return }
        player.play()
        isPlaying = true
        startTimer()
        updateNowPlaying()
    }

    func pause() {
        player?.pause()
        isPlaying = false
        stopTimer()
        updateNowPlaying()
    }

    func next() {
        guard canGoNext else {
            pause()
            return
        }
        queueIndex += 1
        start(queue[queueIndex])
    }

    func previous() {
        if elapsed > 3 {
            seek(to: 0)
            return
        }
        guard queueIndex > 0 else {
            seek(to: 0)
            return
        }
        queueIndex -= 1
        start(queue[queueIndex])
    }

    func seek(to fraction: Double) {
        guard let player else { return }
        let offset = current?.cueStart ?? 0
        let target = offset + max(0, min(fraction, 1)) * duration
        player.currentTime = target
        elapsed = target - offset
        updateNowPlaying()
    }

    private func start(_ track: Track) {
        player?.stop()
        current = track
        elapsed = 0

        let url = Importer.fileURL(for: track)
        player = try? AVAudioPlayer(contentsOf: url)
        player?.delegate = self
        player?.prepareToPlay()
        if track.isCueTrack { player?.currentTime = track.cueStart }
        player?.play()
        isPlaying = player?.isPlaying ?? false

        startTimer()
        updateNowPlaying()
    }

    // MARK: - Timer

    private func startTimer() {
        stopTimer()
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let self, let player = self.player else { return }
                let offset = self.current?.cueStart ?? 0
                self.elapsed = max(player.currentTime - offset, 0)
                self.updateNowPlaying()

                // Stop at the CUE window end.
                if let current = self.current, current.isCueTrack,
                   current.cueEnd > current.cueStart, player.currentTime >= current.cueEnd {
                    self.next()
                }
            }
        }
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    // MARK: - AVAudioPlayerDelegate

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in
            self.next()
        }
    }

    // MARK: - Session and Now Playing

    private func configureSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default)
        try? session.setActive(true)
    }

    private func configureRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()

        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.resume() }
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.pause() }
            return .success
        }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.toggle() }
            return .success
        }
        center.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.next() }
            return .success
        }
        center.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.previous() }
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            Task { @MainActor in
                guard let self, self.duration > 0 else { return }
                self.seek(to: event.positionTime / self.duration)
            }
            return .success
        }
    }

    private func updateNowPlaying() {
        guard let current else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }

        var info: [String: Any] = [
            MPMediaItemPropertyTitle: current.title,
            MPMediaItemPropertyArtist: current.artist,
            MPMediaItemPropertyAlbumTitle: current.album,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]

        if let data = current.artwork, let image = UIImage(data: data) {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        }

        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
