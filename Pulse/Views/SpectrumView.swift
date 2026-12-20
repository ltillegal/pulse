import Foundation
import SwiftUI

/// Smooth now-playing spectrum wave, styled after LudensScope's GENRES view.
/// The live FFT is drawn as a soft curve; when the genre tag matches one of the
/// reference profiles, its p10-p90 corridor and median are drawn in amber behind it.
struct SpectrumWaveView: View {
    @ObservedObject var store: SpectrumStore
    let color: Color
    let accent2: Color
    let profileIndex: Int?
    let curveInsideSleeve: Bool

    var body: some View {
        Canvas { context, size in
            guard size.width > 0, size.height > 0 else { return }
            drawGrid(context, size)
            if store.active, !store.bars.isEmpty {
                if let index = profileIndex, index >= 0, index < GenreProfiles.names.count, store.anchorDb > -80 {
                    drawGenreCorridor(context, size, index: index)
                }
                drawLiveWave(context, size)
            } else {
                drawIdleWave(context, size)
            }
        }
    }

    private func drawGrid(_ context: GraphicsContext, _ size: CGSize) {
        for fraction in [0.25, 0.5, 0.75] {
            var path = Path()
            let y = size.height * fraction
            path.move(to: CGPoint(x: 0, y: y))
            path.addLine(to: CGPoint(x: size.width, y: y))
            context.stroke(path, with: .color(color.opacity(0.07)), lineWidth: 1)
        }
    }

    private func drawLiveWave(_ context: GraphicsContext, _ size: CGSize) {
        let bars = store.bars
        let count = bars.count
        guard count > 1 else { return }
        var points: [CGPoint] = []
        points.reserveCapacity(count)
        for index in 0..<count {
            let value = CGFloat(min(max(bars[index], 0), 1))
            let fraction = Double(index) / Double(count - 1)
            let x = size.width * CGFloat(fraction)
            var y = size.height - value * size.height
            if curveInsideSleeve,
               let profileIndex,
               GenreProfiles.low.indices.contains(profileIndex),
               store.anchorDb > -80,
               let band = corridorBandY(index: profileIndex, fraction: fraction, anchor: Double(store.anchorDb), size: size) {
                y = min(max(y, band.top), band.bottom)
            }
            points.append(CGPoint(x: x, y: y))
        }
        let wave = smoothPath(points)
        var fill = wave
        fill.addLine(to: CGPoint(x: size.width, y: size.height))
        fill.addLine(to: CGPoint(x: 0, y: size.height))
        fill.closeSubpath()
        context.fill(fill, with: .linearGradient(
            Gradient(colors: [color.opacity(0.28), color.opacity(0.015)]),
            startPoint: CGPoint(x: 0, y: 0),
            endPoint: CGPoint(x: 0, y: size.height)
        ))
        context.stroke(wave, with: .color(color.opacity(0.14)),
                       style: StrokeStyle(lineWidth: 8, lineCap: .round, lineJoin: .round))
        context.stroke(wave, with: .color(color.opacity(0.32)),
                       style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
        context.stroke(wave, with: .color(color),
                       style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
    }

    /// Screen-space vertical band of the genre corridor at a horizontal fraction.
    /// Used by the optional strict "curve inside sleeve" mode.
    private func corridorBandY(index: Int, fraction: Double, anchor: Double, size: CGSize) -> (top: CGFloat, bottom: CGFloat)? {
        guard GenreProfiles.low.indices.contains(index) else { return nil }
        let position = fraction * (log(16000.0 / 20.0) / log(20000.0 / 20.0)) * Double(GenreProfiles.points - 1)
        let i0 = min(max(Int(position), 0), GenreProfiles.points - 1)
        let i1 = min(i0 + 1, GenreProfiles.points - 1)
        let t = Float(min(max(position - Double(i0), 0), 1))
        func sample(_ curve: [Float]) -> Float { curve[i0] * (1 - t) + curve[i1] * t }
        let tilt = 1 + fraction * 0.8
        func y(_ db: Float) -> CGFloat {
            let normalized = min(max((Double(db) + anchor + 60) / 60, 0), 1)
            let value = min(max(normalized * tilt, 0), 1)
            return size.height * (1 - value)
        }
        return (y(sample(GenreProfiles.high[index])), y(sample(GenreProfiles.low[index])))
    }

    private func drawGenreCorridor(_ context: GraphicsContext, _ size: CGSize, index: Int) {
        let medianCurve = GenreProfiles.median[index]
        let lowCurve = GenreProfiles.low[index]
        let highCurve = GenreProfiles.high[index]
        // LudensScope GENRES behaviour: anchor the corridor to the live mean
        // over 100 Hz - 10 kHz so the live curve sits inside it.
        let anchor = Double(store.anchorDb)

        var lowPoints: [CGPoint] = []
        var highPoints: [CGPoint] = []
        var medianPoints: [CGPoint] = []
        for point in 0..<GenreProfiles.points {
            let hz = 20 * pow(20000.0 / 20.0, Double(point) / Double(GenreProfiles.points - 1))
            if hz > 16000 { break }
            let fraction = min(max(log(hz / 20) / log(16000.0 / 20.0), 0), 1)
            let x = size.width * fraction
            let tilt = 1 + fraction * 0.8
            func y(_ db: Float) -> CGFloat {
                let normalized = min(max((Double(db) + anchor + 60) / 60, 0), 1)
                let value = min(max(normalized * tilt, 0), 1)
                return size.height * (1 - value)
            }
            lowPoints.append(CGPoint(x: x, y: y(lowCurve[point])))
            highPoints.append(CGPoint(x: x, y: y(highCurve[point])))
            medianPoints.append(CGPoint(x: x, y: y(medianCurve[point])))
        }
        guard highPoints.count >= 2 else { return }

        var band = Path()
        band.move(to: highPoints[0])
        for point in highPoints.dropFirst() { band.addLine(to: point) }
        for point in lowPoints.reversed() { band.addLine(to: point) }
        band.closeSubpath()

        context.fill(band, with: .linearGradient(
            Gradient(colors: [accent2.opacity(0.13), accent2.opacity(0.015)]),
            startPoint: CGPoint(x: 0, y: 0),
            endPoint: CGPoint(x: 0, y: size.height)
        ))
        context.stroke(band, with: .color(accent2.opacity(0.22)), lineWidth: 0.9)
        context.stroke(smoothPath(medianPoints), with: .color(accent2.opacity(0.85)),
                       style: StrokeStyle(lineWidth: 1.4, lineCap: .round, lineJoin: .round))
    }

    private func drawIdleWave(_ context: GraphicsContext, _ size: CGSize) {
        var points: [CGPoint] = []
        for index in 0...48 {
            let fraction = Double(index) / 48
            let value = min(max(0.42 + 0.18 * sin(fraction * Double.pi * 3.2)
                                + 0.07 * sin(fraction * Double.pi * 8 + 0.8), 0), 1)
            points.append(CGPoint(x: size.width * fraction, y: size.height * (1 - value)))
        }
        let wave = smoothPath(points)
        var fill = wave
        fill.addLine(to: CGPoint(x: size.width, y: size.height))
        fill.addLine(to: CGPoint(x: 0, y: size.height))
        fill.closeSubpath()
        context.fill(fill, with: .linearGradient(
            Gradient(colors: [color.opacity(0.10), color.opacity(0)]),
            startPoint: CGPoint(x: 0, y: 0),
            endPoint: CGPoint(x: 0, y: size.height)
        ))
        context.stroke(wave, with: .color(color.opacity(0.35)),
                       style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
    }

    private func smoothPath(_ points: [CGPoint]) -> Path {
        var path = Path()
        guard let first = points.first else { return path }
        path.move(to: first)
        guard points.count > 2 else {
            for point in points.dropFirst() { path.addLine(to: point) }
            return path
        }
        for index in 1..<(points.count - 1) {
            let point = points[index]
            let next = points[index + 1]
            let mid = CGPoint(x: (point.x + next.x) / 2, y: (point.y + next.y) / 2)
            path.addQuadCurve(to: mid, control: point)
        }
        path.addLine(to: points[points.count - 1])
        return path
    }
}

/// Live bar spectrum used by the BARS visual mode. Genre labels are drawn by the
/// caller, like the Android version; there is no genre corridor in this mode.
struct SpectrumBarsView: View {
    @ObservedObject var store: SpectrumStore
    let color: Color
    let accent2: Color

    var body: some View {
        Canvas { context, size in
            guard size.width > 0, size.height > 0 else { return }
            let left: CGFloat = 18
            let right = max(left, size.width - 18)
            let top: CGFloat = 64
            let bottom = max(top, size.height - 18)
            let values = store.active ? store.bars : []
            let count = values.isEmpty ? 48 : values.count
            let slot = (right - left) / CGFloat(max(count, 1))
            let barWidth = max(slot * 0.62, 1.5)
            for index in 0..<count {
                let value = CGFloat(values.isEmpty ? 0 : min(max(values[index], 0), 1))
                let barHeight = max(value * (bottom - top), 2)
                let x = left + slot * CGFloat(index) + (slot - barWidth) / 2
                let rect = CGRect(x: x, y: bottom - barHeight, width: barWidth, height: barHeight)
                let barColor = index % 7 == 3 ? accent2 : color
                context.fill(
                    Path(roundedRect: rect, cornerRadius: barWidth / 2),
                    with: .color(barColor.opacity(store.active ? 0.92 : 0.28))
                )
            }
        }
    }
}

/// Two moving-coil VU meters fed by the per-channel RMS values from the mixer.
/// The artwork is static; only the needles are drawn live. No labels.
struct VuMetersView: View {
    @ObservedObject var store: SpectrumStore
    let playing: Bool

    var body: some View {
        GeometryReader { geometry in
            let gap: CGFloat = 10
            let availableWidth = max((geometry.size.width - gap) / 2, 1)
            let naturalHeight = availableWidth * 800 / 860
            let height = min(geometry.size.height, naturalHeight)
            let width = height * 860 / 800
            HStack(spacing: gap) {
                Spacer(minLength: 0)
                VuMeterView(vuDb: playing ? store.vuLeftDb : -20)
                    .frame(width: width, height: height)
                VuMeterView(vuDb: playing ? store.vuRightDb : -20)
                    .frame(width: width, height: height)
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
        }
    }
}

private struct VuMeterView: View {
    let vuDb: Float

    var body: some View {
        GeometryReader { geometry in
            ZStack {
                Image("vu_meter")
                    .resizable()
                    .interpolation(.high)
                    .scaledToFit()
                Canvas { context, size in
                    guard size.width > 0, size.height > 0 else { return }
                    let pivot = CGPoint(x: size.width * 0.5, y: size.height * 0.57)
                    let radius = size.width * (154.0 / 430.0)
                    let angle = vuAngleDegrees(vuDb) * Double.pi / 180
                    let end = CGPoint(
                        x: pivot.x + CGFloat(cos(angle)) * radius,
                        y: pivot.y - CGFloat(sin(angle)) * radius
                    )
                    let stroke = max(size.width * 0.0085, 1.2)

                    var shadow = Path()
                    shadow.move(to: CGPoint(x: pivot.x + stroke * 0.4, y: pivot.y + stroke * 0.7))
                    shadow.addLine(to: CGPoint(x: end.x + stroke * 0.4, y: end.y + stroke * 0.7))
                    context.stroke(
                        shadow,
                        with: .color(Color.black.opacity(0.33)),
                        style: StrokeStyle(lineWidth: stroke * 1.25, lineCap: .round)
                    )

                    var needle = Path()
                    needle.move(to: pivot)
                    needle.addLine(to: end)
                    context.stroke(
                        needle,
                        with: .color(Color(red: 21 / 255, green: 18 / 255, blue: 15 / 255)),
                        style: StrokeStyle(lineWidth: stroke, lineCap: .round)
                    )

                    let hubRadius = size.width * 0.020
                    let innerRadius = size.width * 0.007
                    context.fill(
                        Path(ellipseIn: CGRect(x: pivot.x - hubRadius, y: pivot.y - hubRadius,
                                               width: hubRadius * 2, height: hubRadius * 2)),
                        with: .color(Color(red: 176 / 255, green: 27 / 255, blue: 23 / 255))
                    )
                    context.fill(
                        Path(ellipseIn: CGRect(x: pivot.x - innerRadius, y: pivot.y - innerRadius,
                                               width: innerRadius * 2, height: innerRadius * 2)),
                        with: .color(Color(red: 91 / 255, green: 9 / 255, blue: 8 / 255))
                    )
                }
            }
        }
    }
}

private let vuValues: [Float] = [-20, -10, -7, -5, -3, -2, -1, 0, 1, 2, 3]
private let vuAngles: [Double] = [160, 146, 132, 118, 104, 90, 76, 62, 48, 34, 20]

private func vuAngleDegrees(_ db: Float) -> Double {
    if db <= vuValues[0] { return vuAngles[0] }
    if db >= vuValues[vuValues.count - 1] { return vuAngles[vuAngles.count - 1] }
    for index in 1..<vuValues.count where db <= vuValues[index] {
        let span = vuValues[index] - vuValues[index - 1]
        let fraction = span <= 0 ? 0 : (db - vuValues[index - 1]) / span
        return vuAngles[index - 1] + (vuAngles[index] - vuAngles[index - 1]) * Double(fraction)
    }
    return vuAngles[vuAngles.count - 1]
}
