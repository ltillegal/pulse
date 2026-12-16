import SwiftUI

/// FFT bars for the now-playing artwork toggle.
struct SpectrumBarsView: View {
    @ObservedObject var store: SpectrumStore
    let color: Color

    var body: some View {
        Canvas { context, size in
            let bars = store.bars
            guard !bars.isEmpty, size.width > 0, size.height > 0 else { return }
            let count = bars.count
            let slot = size.width / CGFloat(count)
            let barWidth = slot * 0.62
            for index in 0..<count {
                let value = CGFloat(min(max(bars[index], 0), 1))
                let height = max(2, value * size.height)
                let x = CGFloat(index) * slot + (slot - barWidth) / 2
                let rect = CGRect(x: x, y: size.height - height, width: barWidth, height: height)
                context.fill(Path(roundedRect: rect, cornerRadius: barWidth / 2), with: .color(color))
                if index < store.peaks.count {
                    let peak = CGFloat(min(max(store.peaks[index], 0), 1))
                    let y = size.height - max(2, peak * size.height)
                    let dot = CGRect(x: x, y: y - 1, width: barWidth, height: 2)
                    context.fill(Path(roundedRect: dot, cornerRadius: 1), with: .color(color.opacity(0.4)))
                }
            }
        }
    }
}
