import Foundation
import Combine

struct UpdateInfo: Equatable {
    let versionCode: Int
    let versionName: String
    let ipaUrl: String
    let notes: String
}

/// Checks the public release manifest for a newer iOS build.
/// iOS cannot install an update by itself: "Update" opens the IPA download in Safari,
/// the user then installs it with AltStore, LiveContainer or the Files app.
@MainActor
final class UpdateCenter: ObservableObject {
    enum State: Equatable {
        case unknown
        case checking
        case upToDate
        case available(UpdateInfo)
        case failed
    }

    @Published private(set) var state: State = .unknown

    private var lastCheckAt: Date?
    private static let checkInterval: TimeInterval = 6 * 60 * 60
    private static let endpoint = URL(string: "https://raw.githubusercontent.com/ltillegal/pulse-builds/main/latest.json")!

    private let currentBuild: Int
    private let loader: () async throws -> Data

    init(currentBuild: Int = Int(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "") ?? 0,
         loader: @escaping () async throws -> Data = UpdateCenter.loadManifest) {
        self.currentBuild = currentBuild
        self.loader = loader
    }

    private struct Manifest: Decodable {
        struct IOS: Decodable {
            let versionCode: Int
            let versionName: String
            let ipaUrl: String
            let notes: String?
        }

        let ios: IOS?
    }

    func check(force: Bool = false) async {
        if !force, case .available = state { return }
        if !force, let last = lastCheckAt, Date().timeIntervalSince(last) < Self.checkInterval { return }
        lastCheckAt = Date()
        state = .checking

        do {
            let data = try await loader()
            let manifest = try JSONDecoder().decode(Manifest.self, from: data)
            guard let ios = manifest.ios else {
                state = .failed
                return
            }
            if ios.versionCode > currentBuild {
                state = .available(UpdateInfo(versionCode: ios.versionCode,
                                              versionName: ios.versionName,
                                              ipaUrl: ios.ipaUrl,
                                              notes: ios.notes ?? ""))
            } else {
                state = .upToDate
            }
        } catch {
            state = .failed
        }
    }

    private static func loadManifest() async throws -> Data {
        // URLSession caches raw.githubusercontent.com responses for a few minutes;
        // without this a freshly published release could be missed.
        var request = URLRequest(url: endpoint)
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.timeoutInterval = 15
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }
        return data
    }
}
