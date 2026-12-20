import Foundation
import Combine

/// Log-frequency FFT analyser: 48 bands 20 Hz - 16 kHz, Hann window, attack/release
/// smoothing and peak hold. Fed with mono PCM from the player's mixer tap.
final class SpectrumStore: ObservableObject {
    @Published private(set) var bars: [Float] = []
    @Published private(set) var peaks: [Float] = []
    @Published private(set) var anchorDb: Float = -60
    @Published private(set) var vuLeftDb: Float = -20
    @Published private(set) var vuRightDb: Float = -20
    @Published private(set) var active = false

    private let fftSize = 1024
    private let barCount = 48
    private let ringSize = 4096
    private let minHz: Float = 20
    private let maxHz: Float = 16000

    private let lock = NSLock()
    private var ring = [Float](repeating: 0, count: 4096)
    private var writeIndex = 0
    private var pending = 0
    private var configuredRate: Double = 0
    private var barStart = [Int](repeating: 1, count: 48)
    private var barEnd = [Int](repeating: 2, count: 48)
    private var barHz = [Float](repeating: 0, count: 48)
    private var smoothed = [Float](repeating: 0, count: 48)
    private var smoothedPlain = [Float](repeating: 0, count: 48)
    private var peakHold = [Float](repeating: 0, count: 48)
    private let window: [Float] = (0..<1024).map { index in
        Float(0.5 - 0.5 * cos(2.0 * Double.pi * Double(index) / 1023.0))
    }
    private var real = [Float](repeating: 0, count: 1024)
    private var imag = [Float](repeating: 0, count: 1024)
    private var lastPublish = Date.distantPast
    private var vuSmoothLeft: Float = -20
    private var vuSmoothRight: Float = -20

    init() {
        configure(sampleRate: 44100)
    }

    func configure(sampleRate: Double) {
        guard sampleRate > 0 else { return }
        lock.lock()
        defer { lock.unlock() }
        guard sampleRate != configuredRate else { return }
        configuredRate = sampleRate
        prepareBandsLocked()
    }

    private func prepareBandsLocked() {
        let maxFreq = Float(configuredRate) / 2
        let low = minHz
        let high = min(maxHz, maxFreq)
        guard high > low, maxFreq > 0 else { return }
        for bar in 0..<barCount {
            let from = low * pow(high / low, Float(bar) / Float(barCount))
            let to = low * pow(high / low, Float(bar + 1) / Float(barCount))
            let start = Int(from / maxFreq * Float(fftSize / 2))
            let end = Int(to / maxFreq * Float(fftSize / 2))
            barStart[bar] = min(max(start, 1), fftSize / 2 - 1)
            barEnd[bar] = min(max(end, barStart[bar] + 1), fftSize / 2)
            barHz[bar] = (from * to).squareRoot()
        }
    }

    /// Mono PCM samples, already averaged across channels.
    func push(samples: [Float]) {
        lock.lock()
        for sample in samples {
            ring[writeIndex] = sample
            writeIndex = (writeIndex + 1) % ringSize
            pending += 1
        }
        if pending >= fftSize {
            pending = 0
            processLocked()
        }
        lock.unlock()
    }

    func reset() {
        lock.lock()
        for index in ring.indices { ring[index] = 0 }
        writeIndex = 0
        pending = 0
        for bar in 0..<barCount {
            smoothed[bar] = 0
            smoothedPlain[bar] = 0
            peakHold[bar] = 0
        }
        lastPublish = .distantPast
        vuSmoothLeft = -20
        vuSmoothRight = -20
        lock.unlock()
        DispatchQueue.main.async { [weak self] in
            self?.bars = []
            self?.peaks = []
            self?.anchorDb = -60
            self?.vuLeftDb = -20
            self?.vuRightDb = -20
            self?.active = false
        }
    }

    /// Feeds one RMS reading per channel from the player's mixer tap. 0 VU is
    /// calibrated around -9 LUFS, matching the Android meter.
    func pushVu(left: Float, right: Float) {
        let targetLeft = min(max(left, -20), 3)
        let targetRight = min(max(right, -20), 3)
        lock.lock()
        let alphaLeft: Float = targetLeft > vuSmoothLeft ? 0.34 : 0.08
        let alphaRight: Float = targetRight > vuSmoothRight ? 0.34 : 0.08
        vuSmoothLeft += (targetLeft - vuSmoothLeft) * alphaLeft
        vuSmoothRight += (targetRight - vuSmoothRight) * alphaRight
        let leftValue = vuSmoothLeft
        let rightValue = vuSmoothRight
        lock.unlock()
        DispatchQueue.main.async { [weak self] in
            self?.vuLeftDb = leftValue
            self?.vuRightDb = rightValue
        }
    }

    private func processLocked() {
        for index in 0..<fftSize {
            var position = writeIndex - fftSize + index
            if position < 0 { position += ringSize }
            real[index] = ring[position] * window[index]
            imag[index] = 0
        }
        fft()

        for bar in 0..<barCount {
            var sum: Float = 0
            let from = barStart[bar]
            let to = max(barEnd[bar], from + 1)
            if from < fftSize / 2 {
                for bin in from..<min(to, fftSize / 2) {
                    let r = real[bin]
                    let i = imag[bin]
                    sum += (r * r + i * i).squareRoot()
                }
                let average = sum / Float(max(to - from, 1))
                // A full-scale sine peaks at FFT_SIZE / 4 with a Hann window.
                let reference = Float(fftSize / 4)
                let db = 20 * log10(average / reference + 1e-9)
                let normalized = min(max((db + 60) / 60, 0), 1)
                let tilt = 1 + (Float(bar) / Float(barCount)) * 0.8
                let target = min(max(normalized * tilt, 0), 1)
                let previous = smoothed[bar]
                smoothed[bar] = previous + (target - previous) * (target > previous ? 0.55 : 0.16)
                let previousPlain = smoothedPlain[bar]
                smoothedPlain[bar] = previousPlain + (normalized - previousPlain) * (normalized > previousPlain ? 0.55 : 0.16)
                peakHold[bar] = max(smoothed[bar], peakHold[bar] * 0.90)
            }
        }

        var anchorSum: Float = 0
        var anchorCount = 0
        for bar in 0..<barCount {
            let hz = barHz[bar]
            if hz >= 100 && hz <= 10000 {
                anchorSum += smoothedPlain[bar] * 60 - 60
                anchorCount += 1
            }
        }
        let anchor = anchorCount > 0 ? anchorSum / Float(anchorCount) : -60

        let now = Date()
        guard now.timeIntervalSince(lastPublish) >= 0.045 else { return }
        lastPublish = now
        let barsCopy = smoothed
        let peaksCopy = peakHold
        DispatchQueue.main.async { [weak self] in
            self?.bars = barsCopy
            self?.peaks = peaksCopy
            self?.anchorDb = anchor
            self?.active = true
        }
    }

    private func fft() {
        let n = fftSize
        var j = 0
        for i in 1..<n {
            var bit = n >> 1
            while j & bit != 0 {
                j ^= bit
                bit >>= 1
            }
            j ^= bit
            if i < j {
                real.swapAt(i, j)
                imag.swapAt(i, j)
            }
        }
        var length = 2
        while length <= n {
            let angle = -2.0 * Double.pi / Double(length)
            let wRe = Float(cos(angle))
            let wIm = Float(sin(angle))
            var start = 0
            while start < n {
                var curRe: Float = 1
                var curIm: Float = 0
                for k in 0..<(length / 2) {
                    let uRe = real[start + k]
                    let uIm = imag[start + k]
                    let halfRe = real[start + k + length / 2]
                    let halfIm = imag[start + k + length / 2]
                    let vRe = halfRe * curRe - halfIm * curIm
                    let vIm = halfRe * curIm + halfIm * curRe
                    real[start + k] = uRe + vRe
                    imag[start + k] = uIm + vIm
                    real[start + k + length / 2] = uRe - vRe
                    imag[start + k + length / 2] = uIm - vIm
                    let nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                start += length
            }
            length <<= 1
        }
    }
}
