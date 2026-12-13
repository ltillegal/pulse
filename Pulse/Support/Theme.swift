import SwiftUI

/// Seven palettes ported from LudensScope (Source/ui/Theme.h).
struct Palette {
    let bg: Color
    let bgBottom: Color
    let panel: Color
    let panelLine: Color
    let text: Color
    let textDim: Color
    let accent: Color
    let accent2: Color
}

enum AppTheme: String, CaseIterable, Identifiable {
    case blue, dark, light, magenta, green, red, orange

    var id: String { rawValue }

    var title: String {
        switch self {
        case .blue: return "Blue"
        case .dark: return "Dark"
        case .light: return "Light"
        case .magenta: return "Magenta"
        case .green: return "Green"
        case .red: return "Red"
        case .orange: return "Orange"
        }
    }

    var isLight: Bool { self == .light }

    var palette: Palette {
        switch self {
        case .blue:
            return Palette(bg: Color(hex: "#012d3a"), bgBottom: Color(hex: "#013746"),
                           panel: Color(hex: "#014e68"), panelLine: Color(hex: "#0d6a86"),
                           text: Color(hex: "#eaf8fb"), textDim: Color(hex: "#a9cdd8"),
                           accent: Color(hex: "#7beeff"), accent2: Color(hex: "#ffc46b"))
        case .dark:
            return Palette(bg: Color(hex: "#07080a"), bgBottom: Color(hex: "#0c0f14"),
                           panel: Color(hex: "#0e1116"), panelLine: Color(hex: "#1f262f"),
                           text: Color(hex: "#c3ccd6"), textDim: Color(hex: "#6e7884"),
                           accent: Color(hex: "#5ee1cf"), accent2: Color(hex: "#f0b45e"))
        case .light:
            return Palette(bg: Color(hex: "#dfe6ea"), bgBottom: Color(hex: "#eef3f6"),
                           panel: Color(hex: "#f7f9fb"), panelLine: Color(hex: "#8ea2ac"),
                           text: Color(hex: "#17262e"), textDim: Color(hex: "#4f626d"),
                           accent: Color(hex: "#076b7f"), accent2: Color(hex: "#8c5500"))
        case .magenta:
            return Palette(bg: Color(hex: "#1a0a15"), bgBottom: Color(hex: "#240d1c"),
                           panel: Color(hex: "#33132a"), panelLine: Color(hex: "#5a2448"),
                           text: Color(hex: "#f6d9ea"), textDim: Color(hex: "#b07f9b"),
                           accent: Color(hex: "#ff5fbf"), accent2: Color(hex: "#ffc46b"))
        case .green:
            return Palette(bg: Color(hex: "#071a10"), bgBottom: Color(hex: "#0b2418"),
                           panel: Color(hex: "#0f2e1f"), panelLine: Color(hex: "#1f5338"),
                           text: Color(hex: "#d6f2e0"), textDim: Color(hex: "#7fae94"),
                           accent: Color(hex: "#4fe08a"), accent2: Color(hex: "#ffd166"))
        case .red:
            return Palette(bg: Color(hex: "#1a0808"), bgBottom: Color(hex: "#260c0c"),
                           panel: Color(hex: "#331111"), panelLine: Color(hex: "#5a2020"),
                           text: Color(hex: "#f6dada"), textDim: Color(hex: "#b08080"),
                           accent: Color(hex: "#ff7a5c"), accent2: Color(hex: "#ffc46b"))
        case .orange:
            return Palette(bg: Color(hex: "#1a0f05"), bgBottom: Color(hex: "#241507"),
                           panel: Color(hex: "#33200c"), panelLine: Color(hex: "#5a3a1f"),
                           text: Color(hex: "#f6e6d2"), textDim: Color(hex: "#b09072"),
                           accent: Color(hex: "#ff9f43"), accent2: Color(hex: "#ffd166"))
        }
    }
}

@MainActor
final class ThemeStore: ObservableObject {
    static let storageKey = "appTheme"

    @Published private(set) var theme: AppTheme

    init() {
        let raw = UserDefaults.standard.string(forKey: Self.storageKey) ?? ""
        theme = AppTheme(rawValue: raw) ?? .blue
    }

    func select(_ theme: AppTheme) {
        UserDefaults.standard.set(theme.rawValue, forKey: Self.storageKey)
        self.theme = theme
    }
}

extension Color {
    init(hex: String) {
        let cleaned = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var value: UInt64 = 0
        Scanner(string: cleaned).scanHexInt64(&value)

        let red = Double((value & 0xFF0000) >> 16) / 255
        let green = Double((value & 0x00FF00) >> 8) / 255
        let blue = Double(value & 0x0000FF) / 255

        self.init(.sRGB, red: red, green: green, blue: blue, opacity: 1)
    }
}
