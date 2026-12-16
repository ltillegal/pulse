import Foundation

enum AppLanguage: String, CaseIterable, Identifiable {
    case system
    case english = "en"
    case russian = "ru"
    case persian = "fa"
    case spanish = "es"
    case portuguese = "pt"
    case chinese = "zh-Hans"
    case polish = "pl"
    case ukrainian = "uk"
    case hindi = "hi"

    var id: String { rawValue }

    /// What "System" resolves to right now: "English" or "Русский".
    var resolvedTitle: String {
        switch L10n.effectiveCode {
        case "ru": return "Русский"
        case "en": return "English"
        case "fa": return "فارسی"
        case "es": return "Español"
        case "pt": return "Português"
        case "zh-Hans", "zh", "zh-CN": return "中文"
        case "pl": return "Polski"
        case "uk": return "Українська"
        case "hi": return "हिन्दी"
        default: return L10n.effectiveCode
        }
    }

    var title: String {
        switch self {
        case .system:
            return L10n.t("System")
        case .english:
            return "English"
        case .russian:
            return "Русский"
        case .persian:
            return "فارسی"
        case .spanish:
            return "Español"
        case .portuguese:
            return "Português"
        case .chinese:
            return "中文"
        case .polish:
            return "Polski"
        case .ukrainian:
            return "Українська"
        case .hindi:
            return "हिन्दी"
        }
    }
}

/// Holds the selection; changing it rebuilds the view tree so every string is re-read.
@MainActor
final class LanguageStore: ObservableObject {
    @Published private(set) var selection: AppLanguage

    init() {
        if let argument = ProcessInfo.processInfo.arguments.first(where: { $0.hasPrefix("-appLanguage=") }) {
            let value = String(argument.dropFirst("-appLanguage=".count))
            UserDefaults.standard.set(value, forKey: L10n.storageKey)
        }
        let raw = UserDefaults.standard.string(forKey: L10n.storageKey) ?? "system"
        selection = AppLanguage(rawValue: raw) ?? .system
    }

    func select(_ language: AppLanguage) {
        UserDefaults.standard.set(language.rawValue, forKey: L10n.storageKey)
        selection = language
    }
}
