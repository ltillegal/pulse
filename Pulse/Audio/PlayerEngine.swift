import Foundation
import AVFoundation
import MediaPlayer
import UIKit
import Combine

enum QueueSort {
    case fileName
    case title
}

/// Audio pipeline: player node -> equalizer -> mixer -> output. The mixer tap feeds the
/// FFT visualizer; ReplayGain and the crossfade fade are applied as node volume.
@MainActor
final class PlayerEngine: NSObject, ObservableObject {
    nonisolated static let lastTrackKey = "playback.lastTrackId"

    nonisolated static var storedLastTrackId: String? {
        let value = UserDefaults.standard.string(forKey: lastTrackKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return (value?.isEmpty ?? true) ? nil : value
    }
    @Published private(set) var current: Track?
    /// Genre resolved from the internet for the current tagless track.
    @Published private(set) var resolvedGenre: String?
    @Published private(set) var isPlaying = false
    @Published private(set) var queue: [Track] = []
    @Published private(set) var queueIndex = 0
    @Published private(set) var elapsed: Double = 0

    let settings: AudioSettings
    let spectrum: SpectrumStore

    // Rebuilt from scratch after AVAudioSession.mediaServicesWereReset:
    // nodes from the old graph become permanently unusable.
    private var engine = AVAudioEngine()
    private var playerNode = AVAudioPlayerNode()
    private var equalizer = AVAudioUnitEQ(numberOfBands: AudioSettings.bandFrequencies.count)

    private var file: AVAudioFile?
    private var fileDuration: Double = 0
    private var timer: Timer?
    private var observers: [NSObjectProtocol] = []
    private var cancellables = Set<AnyCancellable>()
    private var artworkCache: (data: Data, image: UIImage)?
    private var genreLookupTask: Task<Void, Never>?
    private var playbackGeneration = 0
    private var positionBase: Double = 0
    private var playResumedAt: Date?
    private var tapInstalled = false

    init(settings: AudioSettings, spectrum: SpectrumStore) {
        self.settings = settings
        self.spectrum = spectrum
        super.init()
        configureGraph()
        configureSession()
        configureRemoteCommands()
        observeAudioSession()
        observeSettings()
    }

    deinit {
        observers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    var duration: Double {
        if let current, current.isCueTrack {
            let window = current.cueDuration
            if window > 0 { return window }
            if fileDuration > 0 {
                let end = current.cueEnd > current.cueStart ? current.cueEnd : fileDuration
                return max(end - current.cueStart, 0)
            }
            return 0
        }
        if fileDuration > 0 { return fileDuration }
        return current?.duration ?? 0
    }

    var progress: Double {
        guard duration > 0 else { return 0 }
        return min(max(elapsed / duration, 0), 1)
    }

    var canGoNext: Bool { queueIndex + 1 < queue.count }
    var canGoPrevious: Bool { queueIndex > 0 || elapsed > 3 }

    // MARK: - Graph

    private func configureGraph() {
        for (index, frequency) in AudioSettings.bandFrequencies.enumerated() where index < equalizer.bands.count {
            let band = equalizer.bands[index]
            band.filterType = .parametric
            band.frequency = frequency
            band.bandwidth = 2.0
            band.gain = 0
            band.bypass = false
        }
        engine.attach(playerNode)
        engine.attach(equalizer)
        let format = AVAudioFormat(standardFormatWithSampleRate: 44100, channels: 2)!
        engine.connect(playerNode, to: equalizer, format: format)
        engine.connect(equalizer, to: engine.mainMixerNode, format: format)
        engine.prepare()
        applyEqualizer()
    }

    private func startEngine(for file: AVAudioFile) throws {
        engine.stop()
        playerNode.stop()
        engine.disconnectNodeOutput(playerNode)
        engine.disconnectNodeOutput(equalizer)
        engine.connect(playerNode, to: equalizer, format: file.processingFormat)
        engine.connect(equalizer, to: engine.mainMixerNode, format: file.processingFormat)
        engine.prepare()
        try engine.start()
        installTapIfNeeded()
    }

    private func installTapIfNeeded() {
        guard !tapInstalled else { return }
        let format = engine.mainMixerNode.outputFormat(forBus: 0)
        let store = spectrum
        engine.mainMixerNode.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
            Self.analyze(buffer, into: store)
        }
        tapInstalled = true
    }

    nonisolated private static func analyze(_ buffer: AVAudioPCMBuffer, into store: SpectrumStore) {
        guard let data = buffer.floatChannelData else { return }
        let frames = Int(buffer.frameLength)
        let channels = Int(buffer.format.channelCount)
        guard frames > 0, channels > 0 else { return }
        store.configure(sampleRate: buffer.format.sampleRate)
        var mono = [Float](repeating: 0, count: frames)
        var sumSquaresLeft: Float = 0
        var sumSquaresRight: Float = 0
        for channel in 0..<channels {
            let source = data[channel]
            for index in 0..<frames {
                let value = source[index]
                mono[index] += value
                if channel == 0 {
                    sumSquaresLeft += value * value
                }
                if channel == 1 || channels == 1 {
                    sumSquaresRight += value * value
                }
            }
        }
        let scale = 1 / Float(channels)
        for index in 0..<frames {
            mono[index] *= scale
        }
        store.push(samples: mono)
        let minDb: Float = 1e-9
        let leftDb = 20 * log10(sqrt(sumSquaresLeft / Float(max(frames, 1))) + minDb) + 9
        let rightDb = 20 * log10(sqrt(sumSquaresRight / Float(max(frames, 1))) + minDb) + 9
        store.pushVu(left: leftDb, right: rightDb)
    }

    // MARK: - Playback

    func play(_ tracks: [Track], startAt index: Int = 0) {
        guard !tracks.isEmpty, tracks.indices.contains(index) else { return }
        queue = tracks
        queueIndex = index
        start(tracks[index])
    }

    /// Restores the last track and its queue without starting playback.
    func restore(_ tracks: [Track], startAt index: Int = 0) {
        guard !tracks.isEmpty, tracks.indices.contains(index) else { return }
        queue = tracks
        queueIndex = index
        start(tracks[index], autoplay: false)
    }

    /// Sorts the live queue (and therefore Up Next) while keeping the current
    /// track/audio untouched. File-name order restores album-like order;
    /// title order is alphabetical.
    func sortQueue(by sort: QueueSort) {
        guard queue.count > 1 else { return }
        let currentId = current?.id
        switch sort {
        case .fileName:
            queue = queue.sorted { first, second in
                let order = first.fileName.localizedStandardCompare(second.fileName)
                if order != .orderedSame { return order == .orderedAscending }
                return first.cueStart < second.cueStart
            }
        case .title:
            queue = queue.sorted { first, second in
                let order = first.title.localizedCaseInsensitiveCompare(second.title)
                if order != .orderedSame { return order == .orderedAscending }
                return first.fileName.localizedStandardCompare(second.fileName) == .orderedAscending
            }
        }
        if let currentId, let index = queue.firstIndex(where: { $0.id == currentId }) {
            queueIndex = index
        } else {
            queueIndex = min(queueIndex, max(queue.count - 1, 0))
        }
    }

    /// Reorders the queue by a manual drag. The current audio item keeps
    /// playing; only its queue index is remapped.
    func reorderQueue(from: Int, to: Int) {
        guard queue.count > 1,
              queue.indices.contains(from),
              queue.indices.contains(to),
              from != to else { return }
        let oldIndex = queueIndex
        let moved = queue.remove(at: from)
        queue.insert(moved, at: to)
        let newIndex: Int
        if oldIndex == from {
            newIndex = to
        } else if from < oldIndex && to >= oldIndex {
            newIndex = oldIndex - 1
        } else if from > oldIndex && to <= oldIndex {
            newIndex = oldIndex + 1
        } else {
            newIndex = oldIndex
        }
        queueIndex = min(max(newIndex, 0), max(queue.count - 1, 0))
    }

    /// Removes every queued entry for a track deleted from the library.
    func removeFromQueue(id: String) {
        guard let removed = queue.firstIndex(where: { $0.id == id }) else { return }
        queue.removeAll { $0.id == id }
        if removed < queueIndex {
            queueIndex -= 1
        } else if queueIndex >= queue.count {
            queueIndex = 0
        }
    }

    func toggle() {
        isPlaying ? pause() : resume()
    }

    func resume() {
        guard file != nil, !isPlaying else { return }
        playerNode.play()
        isPlaying = true
        playResumedAt = Date()
        applyVolume()
        startTimer()
        updateNowPlaying()
    }

    func pause() {
        guard isPlaying else { return }
        let position = currentElapsed()
        playerNode.pause()
        positionBase = position
        playResumedAt = nil
        elapsed = position
        isPlaying = false
        stopTimer()
        applyVolume()
        updateNowPlaying()
    }

    func stop() {
        playbackGeneration += 1
        playerNode.stop()
        engine.pause()
        file = nil
        fileDuration = 0
        isPlaying = false
        stopTimer()
        queue = []
        queueIndex = 0
        current = nil
        genreLookupTask?.cancel()
        resolvedGenre = nil
        elapsed = 0
        positionBase = 0
        playResumedAt = nil
        spectrum.reset()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        MPNowPlayingInfoCenter.default().playbackState = .stopped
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
        guard let file, duration > 0 else { return }
        let target = max(0, min(fraction, 1)) * duration
        let track = current
        let rate = file.processingFormat.sampleRate
        let startSeconds = (track?.cueStart ?? 0) + target
        let startFrame = AVAudioFramePosition(startSeconds * rate)
        let total = file.length
        let start = min(max(startFrame, 0), total)
        let endFrame: AVAudioFramePosition
        if let track, track.isCueTrack, track.cueEnd > track.cueStart {
            endFrame = AVAudioFramePosition(track.cueEnd * rate)
        } else {
            endFrame = total
        }
        let frames = AVAudioFrameCount(max(0, min(endFrame, total) - start))
        guard frames > 0 else { return }

        let wasPlaying = isPlaying
        playbackGeneration += 1
        let generation = playbackGeneration
        playerNode.stop()
        playerNode.scheduleSegment(file, startingFrame: start, frameCount: frames, at: nil,
                                    completionCallbackType: .dataPlayedBack) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.playbackGeneration == generation, self.isPlaying else { return }
                self.next()
            }
        }
        positionBase = target
        elapsed = target
        playResumedAt = wasPlaying ? Date() : nil
        if wasPlaying { playerNode.play() }
        applyVolume()
        updateNowPlaying()
    }

    private func start(_ track: Track, autoplay: Bool = true) {
        playbackGeneration += 1
        let generation = playbackGeneration
        timer?.invalidate()
        timer = nil
        playerNode.stop()
        file = nil
        fileDuration = 0
        isPlaying = false
        current = track
        requestGenreLookup(for: track)
        elapsed = 0
        positionBase = 0
        playResumedAt = nil
        spectrum.reset()

        let url = Importer.fileURL(for: track)
        guard let opened = try? AVAudioFile(forReading: url) else {
            failStart()
            return
        }
        file = opened
        let rate = opened.processingFormat.sampleRate
        fileDuration = rate > 0 ? Double(opened.length) / rate : 0

        do {
            try startEngine(for: opened)
        } catch {
            failStart()
            return
        }

        let total = opened.length
        let startFrame = min(max(AVAudioFramePosition(max(track.cueStart, 0) * rate), 0), total)
        let endFrame: AVAudioFramePosition
        if track.isCueTrack, track.cueEnd > track.cueStart {
            endFrame = min(AVAudioFramePosition(track.cueEnd * rate), total)
        } else {
            endFrame = total
        }
        let frames = AVAudioFrameCount(max(0, endFrame - startFrame))
        guard frames > 0 else {
            failStart()
            return
        }

        playerNode.scheduleSegment(opened, startingFrame: startFrame, frameCount: frames, at: nil,
                                    completionCallbackType: .dataPlayedBack) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.playbackGeneration == generation, self.isPlaying else { return }
                self.next()
            }
        }
        UserDefaults.standard.set(track.id, forKey: Self.lastTrackKey)
        if autoplay {
            playerNode.play()
            isPlaying = true
            playResumedAt = Date()
            applyVolume()
            startTimer()
        } else {
            isPlaying = false
            playResumedAt = nil
            applyVolume()
        }
        updateNowPlaying()
    }

    /// The audio graph dies with the media services. Rebuild every node, then
    /// reopen the current file and restore the position instead of leaving a
    /// dead engine selected as "playing".
    private func rebuildAfterMediaServicesReset() {
        playbackGeneration += 1
        let wasPlaying = isPlaying
        let position = currentElapsed()
        let track = current

        playerNode.stop()
        if tapInstalled {
            engine.mainMixerNode.removeTap(onBus: 0)
            tapInstalled = false
        }
        engine.stop()
        stopTimer()
        isPlaying = false
        file = nil
        fileDuration = 0
        playResumedAt = nil

        engine = AVAudioEngine()
        playerNode = AVAudioPlayerNode()
        equalizer = AVAudioUnitEQ(numberOfBands: AudioSettings.bandFrequencies.count)
        configureGraph()
        configureSession()
        applyVolume()

        guard let track else {
            updateNowPlaying()
            return
        }
        let url = Importer.fileURL(for: track)
        guard let opened = try? AVAudioFile(forReading: url) else {
            failStart()
            return
        }
        file = opened
        let rate = opened.processingFormat.sampleRate
        fileDuration = rate > 0 ? Double(opened.length) / rate : 0
        do {
            try startEngine(for: opened)
        } catch {
            failStart()
            return
        }
        let span = duration
        elapsed = 0
        positionBase = 0
        if span > 0 {
            seek(to: min(max(position / span, 0), 1))
        } else {
            updateNowPlaying()
        }
        if wasPlaying { resume() }
    }

    /// A track that never started must not stay selected as "current": resume()
    /// cannot reopen it and Widget/RootView would count it as a play.
    private func failStart() {
        file = nil
        fileDuration = 0
        isPlaying = false
        stopTimer()
        current = nil
        resolvedGenre = nil
        genreLookupTask?.cancel()
        elapsed = 0
        positionBase = 0
        playResumedAt = nil
        MPNowPlayingInfoCenter.default().playbackState = .stopped
        updateNowPlaying()
    }

    private func currentElapsed() -> Double {
        let base = positionBase
        if let start = playResumedAt {
            return max(0, base + Date().timeIntervalSince(start))
        }
        return max(0, base)
    }

    // MARK: - Timer

    private func startTimer() {
        timer?.invalidate()
        let created = Timer(timeInterval: 0.2, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.isPlaying else { return }
                self.elapsed = min(self.currentElapsed(), self.duration)
                self.applyVolume()
                self.updateNowPlaying()
            }
        }
        timer = created
        RunLoop.main.add(created, forMode: .common)
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    // MARK: - Volume: ReplayGain and crossfade fades

    private func applyVolume() {
        var gain = 1.0
        if settings.replayGainEnabled, let value = current?.replayGain, value != 0 {
            // Attenuation only, so a positive gain never clips.
            gain = min(1.0, pow(10.0, value / 20.0))
        }
        var fade = 1.0
        if settings.crossfadeEnabled {
            let total = duration
            let fadeLength = min(settings.crossfadeSeconds, total / 2)
            if fadeLength > 0 {
                let position = elapsed
                fade = max(0, min(1, min(position / fadeLength, (total - position) / fadeLength)))
            }
        }
        playerNode.volume = Float(max(0, min(1, gain * fade)))
    }

    private func applyEqualizer() {
        equalizer.bypass = !settings.equalizerEnabled
        for (index, gain) in settings.equalizerGains.enumerated() where index < equalizer.bands.count {
            equalizer.bands[index].gain = Float(gain)
        }
    }

    /// Resolves a missing genre through the internet (iTunes Search API) and caches
    /// it per track. The embedded genre tag always wins.
    private func requestGenreLookup(for track: Track) {
        genreLookupTask?.cancel()
        resolvedGenre = nil
        let tag = (track.genre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard GenreLookup.isUnknownGenre(tag), settings.lookupGenreOnline else { return }
        if let cached = GenreLookup.cached(for: track.id) {
            resolvedGenre = cached
            return
        }
        genreLookupTask = Task { [weak self] in
            let found = await GenreLookup.lookup(title: track.title, artist: track.artist, album: track.album)
            guard let self, !Task.isCancelled else { return }
            if let found {
                GenreLookup.remember(found, for: track.id)
                if self.current?.id == track.id {
                    self.resolvedGenre = found
                }
            }
        }
    }

    private func observeSettings() {
        settings.$equalizerEnabled
            .sink { [weak self] _ in
                Task { @MainActor in self?.applyEqualizer() }
            }
            .store(in: &cancellables)
        settings.$equalizerGains
            .sink { [weak self] _ in
                Task { @MainActor in self?.applyEqualizer() }
            }
            .store(in: &cancellables)
        settings.$replayGainEnabled
            .sink { [weak self] _ in
                Task { @MainActor in self?.applyVolume() }
            }
            .store(in: &cancellables)
        settings.$crossfadeEnabled
            .sink { [weak self] _ in
                Task { @MainActor in self?.applyVolume() }
            }
            .store(in: &cancellables)
        settings.$lookupGenreOnline
            .dropFirst()
            .sink { [weak self] _ in
                Task { @MainActor in
                    guard let self, let track = self.current else { return }
                    self.requestGenreLookup(for: track)
                }
            }
            .store(in: &cancellables)
    }

    // MARK: - Session and Now Playing

    private func configureSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default)
        try? session.setActive(true)
    }

    private func observeAudioSession() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(
            forName: AVAudioSession.interruptionNotification, object: nil, queue: .main
        ) { [weak self] notification in
            guard let raw = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
            Task { @MainActor in
                guard let self else { return }
                switch type {
                case .began:
                    self.pause()
                case .ended:
                    let options = (notification.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt)
                        .map(AVAudioSession.InterruptionOptions.init(rawValue:)) ?? []
                    if options.contains(.shouldResume) { self.resume() }
                @unknown default:
                    break
                }
            }
        })
        observers.append(center.addObserver(
            forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main
        ) { [weak self] notification in
            guard let raw = notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  let reason = AVAudioSession.RouteChangeReason(rawValue: raw) else { return }
            if reason == .oldDeviceUnavailable {
                Task { @MainActor in self?.pause() }
            }
        })
        observers.append(center.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.rebuildAfterMediaServicesReset()
            }
        })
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

        if let data = current.artwork {
            if artworkCache?.data != data {
                if let image = UIImage(data: data) {
                    artworkCache = (data, image)
                } else {
                    artworkCache = nil
                }
            }
            if let image = artworkCache?.image {
                info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
            }
        }

        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
