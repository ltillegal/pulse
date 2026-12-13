import Foundation

/// Runtime localization that does not depend on the system language.
/// Reads the same `.lproj/Localizable.strings` files the app ships with.
enum L10n {
    static let storageKey = "appLanguage"

    /// "system" | "en" | "ru"
    static var selection: String {
        UserDefaults.standard.string(forKey: storageKey) ?? "system"
    }

    static var effectiveCode: String {
        let selected = selection
        if selected != "system", !selected.isEmpty {
            return selected
        }
        return Bundle.main.preferredLocalizations.first ?? "en"
    }

    private static var cache: [String: [String: String]] = [:]

    static func t(_ key: String) -> String {
        let code = effectiveCode
        if let cached = cache[code] {
            return cached[key] ?? key
        }
        let table = load(code)
        cache[code] = table
        return table[key] ?? key
    }

    static func t(_ key: String, _ arguments: CVarArg...) -> String {
        let format = t(key)
        guard !arguments.isEmpty else { return format }
        return String(format: format, arguments: arguments)
    }

    private static func load(_ code: String) -> [String: String] {
        let path = Bundle.main.bundlePath + "/\(code).lproj/Localizable.strings"
        guard let dictionary = NSDictionary(contentsOfFile: path) as? [String: String] else {
            return [:]
        }
        return dictionary
    }
}
