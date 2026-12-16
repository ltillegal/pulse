import Foundation

/// Looks up a missing genre in Apple's iTunes Search API by title/artist/album and
/// caches the result per track. Used only by the player; library grouping keeps the
/// embedded tags.
enum GenreLookup {
    struct Candidate {
        let trackName: String
        let artistName: String
        let collectionName: String
        let genre: String
    }

    private struct Response: Decodable {
        let results: [Item]
    }

    private struct Item: Decodable {
        let trackName: String?
        let artistName: String?
        let collectionName: String?
        let primaryGenreName: String?
    }

    private static let cachePrefix = "genreLookup."

    static func cached(for trackId: String) -> String? {
        let value = UserDefaults.standard.string(forKey: cachePrefix + trackId)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return (value?.isEmpty ?? true) ? nil : value
    }

    static func remember(_ genre: String, for trackId: String) {
        UserDefaults.standard.set(genre, forKey: cachePrefix + trackId)
    }

    static func searchTerm(title: String, artist: String, album: String) -> String {
        let clean = cleanTitle(title)
        let term: String
        if !isUnknownArtist(artist) {
            term = "\(artist) \(clean)"
        } else if !isUnknownAlbum(album) {
            term = "\(clean) \(album)"
        } else {
            term = clean
        }
        return term.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Picks the best matching search result, requiring a title match and an artist
    /// match (or, for unknown artists, an artist name that appears in the title/album).
    static func bestGenre(candidates: [Candidate], title: String, artist: String, album: String) -> String? {
        let titleTokens = tokens(cleanTitle(title))
        guard !titleTokens.isEmpty else { return nil }
        let artistKnown = !isUnknownArtist(artist)
        let artistTokens = artistKnown ? tokens(artist) : []
        let albumKnown = !isUnknownAlbum(album)
        let albumTokens = albumKnown ? tokens(album) : []
        let allowedForUnknownArtist = titleTokens.union(albumTokens)

        var best: String?
        var bestScore = -1.0
        for candidate in candidates {
            let genre = candidate.genre.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !genre.isEmpty else { continue }
            let titleResult = tokens(candidate.trackName)
            guard !titleResult.isEmpty else { continue }
            let titleScore = Double(titleResult.intersection(titleTokens).count) / Double(titleResult.count)
            guard titleScore >= 0.5 else { continue }

            let artistResult = tokens(candidate.artistName)
            let artistScore: Double
            if artistKnown {
                artistScore = artistResult.isEmpty ? 0 :
                    Double(artistTokens.intersection(artistResult).count) / Double(artistTokens.count)
            } else {
                artistScore = (artistResult.isEmpty || allowedForUnknownArtist.isEmpty) ? 0 :
                    Double(artistResult.intersection(allowedForUnknownArtist).count) / Double(artistResult.count)
            }
            guard artistScore >= 0.5 else { continue }

            let albumResult = tokens(candidate.collectionName)
            let albumScore = (albumKnown && !albumResult.isEmpty)
                ? Double(albumTokens.intersection(albumResult).count) / Double(albumTokens.count)
                : 0

            let score = titleScore * 2 + artistScore * 2 + albumScore
            if score > bestScore {
                bestScore = score
                best = genre
            }
        }
        return best
    }

    static func lookup(title: String, artist: String, album: String) async -> String? {
        let term = searchTerm(title: title, artist: artist, album: album)
        guard !term.isEmpty else { return nil }
        var components = URLComponents(string: "https://itunes.apple.com/search")
        components?.queryItems = [
            URLQueryItem(name: "term", value: term),
            URLQueryItem(name: "entity", value: "song"),
            URLQueryItem(name: "limit", value: "20"),
            URLQueryItem(name: "country", value: "us")
        ]
        guard let url = components?.url else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = 7
        request.setValue("OndaPlayer/1.9 (iOS)", forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            let decoded = try JSONDecoder().decode(Response.self, from: data)
            let candidates = decoded.results.map {
                Candidate(
                    trackName: $0.trackName ?? "",
                    artistName: $0.artistName ?? "",
                    collectionName: $0.collectionName ?? "",
                    genre: $0.primaryGenreName ?? ""
                )
            }
            return bestGenre(candidates: candidates, title: title, artist: artist, album: album)
        } catch {
            return nil
        }
    }

    private static func cleanTitle(_ title: String) -> String {
        var value = title.trimmingCharacters(in: .whitespacesAndNewlines)
        value = value.replacingOccurrences(of: "\\.[A-Za-z0-9]{1,5}$", with: "", options: .regularExpression)
        value = value.replacingOccurrences(of: "^\\s*\\d+[\\s._-]+", with: "", options: .regularExpression)
        value = value.replacingOccurrences(of: "[_\\-]+", with: " ", options: .regularExpression)
        value = value.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return value.isEmpty ? title.trimmingCharacters(in: .whitespacesAndNewlines) : value
    }

    private static func isUnknownArtist(_ value: String) -> Bool {
        let v = value.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return v.isEmpty || ["<unknown>", "unknown", "unknown artist", "\u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{043D}\u{044B}\u{0439} \u{0438}\u{0441}\u{043F}\u{043E}\u{043B}\u{043D}\u{0438}\u{0442}\u{0435}\u{043B}\u{044C}", "\u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{043D}\u{044B}\u{0439} \u{0430}\u{0440}\u{0442}\u{0438}\u{0441}\u{0442}"].contains(v)
    }

    private static func isUnknownAlbum(_ value: String) -> Bool {
        let v = value.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return v.isEmpty || ["<unknown>", "unknown", "unknown album", "\u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{043D}\u{044B}\u{0439} \u{0430}\u{043B}\u{044C}\u{0431}\u{043E}\u{043C}"].contains(v)
    }

    private static func tokens(_ value: String) -> Set<String> {
        guard !value.isEmpty else { return [] }
        let parts = value.lowercased().components(separatedBy: CharacterSet.alphanumerics.inverted)
        return Set(parts.filter { !$0.isEmpty })
    }
}
