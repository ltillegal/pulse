import Foundation

/// Looks up a missing genre through MusicBrainz, then Apple's iTunes Search API,
/// then English Wikipedia; the result is cached per track. Used only by the
/// player; library grouping keeps the embedded tags.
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

    static func isUnknownGenre(_ value: String?) -> Bool {
        let clean = (value ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return clean.isEmpty || [
            "unknown", "unknown genre", "genre unknown", "unknown_genre",
            "\u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{043D}\u{043E}",
            "\u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{043D}\u{044B}\u{0439} \u{0436}\u{0430}\u{043D}\u{0440}",
            "\u{0436}\u{0430}\u{043D}\u{0440} \u{043D}\u{0435}\u{0438}\u{0437}\u{0432}\u{0435}\u{0441}\u{0442}\u{0435}\u{043D}"
        ].contains(clean)
    }

    static func lookup(title: String, artist: String, album: String) async -> String? {
        if let genre = await musicBrainzGenre(title: title, artist: artist, album: album),
           let meaningful = meaningfulGenre(genre) {
            return meaningful
        }
        if let genre = await itunesLookup(title: title, artist: artist, album: album),
           let meaningful = meaningfulGenre(genre) {
            return meaningful
        }
        if let genre = await wikipediaGenre(title: title, artist: artist, album: album),
           let meaningful = meaningfulGenre(genre) {
            return meaningful
        }
        return nil
    }

    private static func itunesLookup(title: String, artist: String, album: String) async -> String? {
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
    // MARK: - MusicBrainz

    private static let musicBrainzBase = "https://musicbrainz.org/ws/2"
    private static let musicBrainzUserAgent =
        "OndaPlayer/1.9 (iOS; https://github.com/ltillegal/pulse)"
    private static let musicBrainzThrottle = MusicBrainzThrottle()

    private actor MusicBrainzThrottle {
        private var lastRequest = Date.distantPast

        func waitTurn() async {
            if Task.isCancelled { return }
            let elapsed = Date().timeIntervalSince(lastRequest)
            if elapsed < 1.1 {
                try? await Task.sleep(nanoseconds: UInt64((1.1 - elapsed) * 1_000_000_000))
            }
            lastRequest = Date()
        }
    }

    private static func musicBrainzGenre(title: String, artist: String, album: String) async -> String? {
        let recordingQuery = musicBrainzRecordingQuery(title: title, artist: artist, album: album)
        if let recordingQuery,
           let root = await musicBrainzSearch(entity: "recording", query: recordingQuery, limit: 5),
           let recording = bestMusicBrainzRecording(root, title: title, artist: artist, album: album) {
            var detail = recording
            if let id = recording["id"] as? String, !id.isEmpty,
               let fetched = await musicBrainzLookup(entity: "recording", id: id,
                                                     include: "genres+releases+artist-credits") {
                detail = fetched
            }
            if let genre = musicBrainzGenres(detail).first {
                return genre
            }
            if let releaseId = musicBrainzReleaseId(detail, album: album),
               let genre = await musicBrainzGenreForId(entity: "release", id: releaseId) {
                return genre
            }
            if let artistId = musicBrainzCreditArtistId(detail),
               let genre = await musicBrainzGenreForId(entity: "artist", id: artistId) {
                return genre
            }
        }

        if !isUnknownAlbum(album) {
            let releaseQuery = musicBrainzReleaseQuery(album: album, artist: artist)
            if let releaseQuery,
               let root = await musicBrainzSearch(entity: "release", query: releaseQuery, limit: 5),
               let release = bestMusicBrainzRelease(root, album: album, artist: artist) {
                if let genre = musicBrainzGenres(release).first {
                    return genre
                }
                if let id = release["id"] as? String,
                   let genre = await musicBrainzGenreForId(entity: "release", id: id) {
                    return genre
                }
                if let artistId = musicBrainzCreditArtistId(release),
                   let genre = await musicBrainzGenreForId(entity: "artist", id: artistId) {
                    return genre
                }
            }
        }

        if !isUnknownArtist(artist) {
            let query = "artist:\"\(musicBrainzPhrase(artist))\""
            if let root = await musicBrainzSearch(entity: "artist", query: query, limit: 3),
               let artistResult = bestMusicBrainzArtist(root, artist: artist) {
                if let genre = musicBrainzGenres(artistResult).first {
                    return genre
                }
                if let id = artistResult["id"] as? String,
                   let genre = await musicBrainzGenreForId(entity: "artist", id: id) {
                    return genre
                }
            }
        }
        return nil
    }

    private static func musicBrainzRecordingQuery(title: String, artist: String, album: String) -> String? {
        let titlePhrase = musicBrainzPhrase(cleanTitle(title))
        guard !titlePhrase.isEmpty else { return nil }
        var parts = ["recording:\"\(titlePhrase)\""]
        if !isUnknownArtist(artist) {
            parts.append("artist:\"\(musicBrainzPhrase(artist))\"")
        } else if !isUnknownAlbum(album) {
            parts.append("release:\"\(musicBrainzPhrase(album))\"")
        }
        return parts.joined(separator: " AND ")
    }

    private static func musicBrainzReleaseQuery(album: String, artist: String) -> String? {
        let albumPhrase = musicBrainzPhrase(album)
        guard !albumPhrase.isEmpty else { return nil }
        var parts = ["release:\"\(albumPhrase)\""]
        if !isUnknownArtist(artist) {
            parts.append("artist:\"\(musicBrainzPhrase(artist))\"")
        }
        return parts.joined(separator: " AND ")
    }

    private static func musicBrainzPhrase(_ value: String) -> String {
        value
            .replacingOccurrences(of: "[\\p{Cntrl}]+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "\"", with: "\\\"")
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func musicBrainzSearch(entity: String, query: String, limit: Int) async -> [String: Any]? {
        var components = URLComponents(string: "\(musicBrainzBase)/\(entity)")
        components?.queryItems = [
            URLQueryItem(name: "query", value: query),
            URLQueryItem(name: "fmt", value: "json"),
            URLQueryItem(name: "limit", value: "\(limit)")
        ]
        guard let url = components?.url else { return nil }
        return await musicBrainzJSON(url: url)
    }

    private static func musicBrainzLookup(entity: String, id: String,
                                         include: String) async -> [String: Any]? {
        var components = URLComponents(string: "\(musicBrainzBase)/\(entity)/\(id)")
        components?.queryItems = [
            URLQueryItem(name: "fmt", value: "json"),
            URLQueryItem(name: "inc", value: include)
        ]
        guard let url = components?.url else { return nil }
        return await musicBrainzJSON(url: url)
    }

    private static func musicBrainzGenreForId(entity: String, id: String) async -> String? {
        guard !id.isEmpty else { return nil }
        var components = URLComponents(string: "\(musicBrainzBase)/\(entity)/\(id)")
        components?.queryItems = [
            URLQueryItem(name: "fmt", value: "json"),
            URLQueryItem(name: "inc", value: "genres")
        ]
        guard let url = components?.url else { return nil }
        guard let json = await musicBrainzJSON(url: url) else { return nil }
        return musicBrainzGenres(json).first
    }

    private static func musicBrainzJSON(url: URL) async -> [String: Any]? {
        await musicBrainzThrottle.waitTurn()
        guard !Task.isCancelled else { return nil }
        guard let data = await httpGet(url: url, accept: "application/json",
                                       userAgent: musicBrainzUserAgent) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func musicBrainzGenres(_ json: [String: Any]) -> [String] {
        guard let genres = json["genres"] as? [[String: Any]] else { return [] }
        let scored = genres.compactMap { item -> (String, Int)? in
            guard let name = meaningfulGenre(item["name"] as? String ?? "") else { return nil }
            let count = item["count"] as? Int ?? 0
            return count >= 0 ? (name, count) : nil
        }
        return scored.sorted {
            if $0.1 != $1.1 { return $0.1 > $1.1 }
            return $0.0.lowercased() < $1.0.lowercased()
        }.map(\.0)
    }

    private static func bestMusicBrainzRecording(_ root: [String: Any], title: String,
                                                 artist: String, album: String) -> [String: Any]? {
        guard let recordings = root["recordings"] as? [[String: Any]] else { return nil }
        let titleTokens = tokens(cleanTitle(title))
        guard !titleTokens.isEmpty else { return nil }
        let artistTokens = tokens(artist)
        let artistKnown = !isUnknownArtist(artist)
        let albumTokens = tokens(album)
        let albumKnown = !isUnknownAlbum(album)
        var best: [String: Any]?
        var bestScore = -1.0
        for item in recordings {
            let candidateTokens = tokens(item["title"] as? String ?? "")
            guard !candidateTokens.isEmpty else { continue }
            let titleScore = Double(candidateTokens.intersection(titleTokens).count) / Double(candidateTokens.count)
            guard titleScore >= 0.5 else { continue }
            let candidateArtist = tokens(musicBrainzArtistCredit(item))
            let artistScore: Double
            if artistKnown {
                artistScore = candidateArtist.isEmpty ? 0
                    : Double(artistTokens.intersection(candidateArtist).count) / Double(artistTokens.count)
            } else {
                artistScore = candidateArtist.isEmpty ? 0
                    : Double(candidateArtist.intersection(titleTokens.union(albumTokens)).count) / Double(candidateArtist.count)
            }
            guard artistScore >= 0.5 else { continue }
            let albumScore = albumKnown ? musicBrainzAlbumScore(item, albumTokens: albumTokens) : 0
            let remote = min(max(Double(item["score"] as? Int ?? 0), 0), 100) / 100
            let score = titleScore * 2 + artistScore * 2 + albumScore + remote
            if score > bestScore {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private static func bestMusicBrainzRelease(_ root: [String: Any], album: String,
                                               artist: String) -> [String: Any]? {
        guard let releases = root["releases"] as? [[String: Any]] else { return nil }
        let albumTokens = tokens(album)
        guard !albumTokens.isEmpty else { return nil }
        let artistTokens = tokens(artist)
        let artistKnown = !isUnknownArtist(artist)
        var best: [String: Any]?
        var bestScore = -1.0
        for item in releases {
            let candidateTokens = tokens(item["title"] as? String ?? "")
            guard !candidateTokens.isEmpty else { continue }
            let titleScore = Double(albumTokens.intersection(candidateTokens).count) / Double(albumTokens.count)
            guard titleScore >= 0.5 else { continue }
            let candidateArtist = tokens(musicBrainzArtistCredit(item))
            let artistScore: Double
            if artistKnown {
                artistScore = candidateArtist.isEmpty ? 0
                    : Double(artistTokens.intersection(candidateArtist).count) / Double(artistTokens.count)
                guard artistScore >= 0.5 else { continue }
            } else {
                artistScore = 0
            }
            let remote = min(max(Double(item["score"] as? Int ?? 0), 0), 100) / 100
            let score = titleScore * 2 + artistScore * 2 + remote
            if score > bestScore {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private static func bestMusicBrainzArtist(_ root: [String: Any], artist: String) -> [String: Any]? {
        guard let artists = root["artists"] as? [[String: Any]] else { return nil }
        let artistTokens = tokens(artist)
        guard !artistTokens.isEmpty else { return nil }
        var best: [String: Any]?
        var bestScore = -1.0
        for item in artists {
            let candidateTokens = tokens(item["name"] as? String ?? "")
            guard !candidateTokens.isEmpty else { continue }
            let nameScore = Double(artistTokens.intersection(candidateTokens).count) / Double(artistTokens.count)
            guard nameScore >= 0.5 else { continue }
            let remote = min(max(Double(item["score"] as? Int ?? 0), 0), 100) / 100 * 0.5
            let score = nameScore + remote
            if score > bestScore {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private static func musicBrainzArtistCredit(_ item: [String: Any]) -> String {
        guard let credits = item["artist-credit"] as? [[String: Any]] else {
            return item["artist"] as? String ?? ""
        }
        var result = ""
        for credit in credits {
            var name = credit["name"] as? String ?? ""
            if name.isEmpty {
                name = (credit["artist"] as? [String: Any])?["name"] as? String ?? ""
            }
            guard !name.isEmpty else { continue }
            result += name
            result += credit["joinphrase"] as? String ?? ""
        }
        let trimmed = result.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? (item["artist"] as? String ?? "") : trimmed
    }

    private static func musicBrainzCreditArtistId(_ item: [String: Any]) -> String? {
        guard let credits = item["artist-credit"] as? [[String: Any]] else { return nil }
        for credit in credits {
            if let artist = credit["artist"] as? [String: Any],
               let id = artist["id"] as? String, !id.isEmpty {
                return id
            }
        }
        return nil
    }

    private static func musicBrainzReleaseId(_ recording: [String: Any], album: String) -> String? {
        guard let releases = recording["releases"] as? [[String: Any]], !releases.isEmpty else { return nil }
        let albumTokens = tokens(album)
        guard !albumTokens.isEmpty else { return releases.first?["id"] as? String }
        var bestId: String?
        var bestScore = -1.0
        for release in releases {
            guard let id = release["id"] as? String, !id.isEmpty else { continue }
            let candidate = tokens(release["title"] as? String ?? "")
            guard !candidate.isEmpty else { continue }
            let score = Double(albumTokens.intersection(candidate).count) / Double(albumTokens.count)
            guard score >= 0.5, score > bestScore else { continue }
            bestScore = score
            bestId = id
        }
        return bestId
    }

    private static func musicBrainzAlbumScore(_ recording: [String: Any], albumTokens: Set<String>) -> Double {
        guard !albumTokens.isEmpty, let releases = recording["releases"] as? [[String: Any]] else { return 0 }
        var best = 0.0
        for release in releases {
            let candidate = tokens(release["title"] as? String ?? "")
            guard !candidate.isEmpty else { continue }
            best = max(best, Double(albumTokens.intersection(candidate).count) / Double(albumTokens.count))
        }
        return best
    }

    // MARK: - Wikipedia

    private static let wikipediaEndpoint = "https://en.wikipedia.org/w/api.php"

    private static func wikipediaGenre(title: String, artist: String, album: String) async -> String? {
        let clean = cleanTitle(title)
        if !clean.isEmpty {
            let query = wikipediaTrackQuery(title: clean, artist: artist)
            if let genre = await wikipediaGenreForQuery(query: query, target: clean) { return genre }
        }
        if !isUnknownAlbum(album) {
            let query = wikipediaAlbumQuery(album: album, artist: artist)
            if let genre = await wikipediaGenreForQuery(query: query, target: album) { return genre }
        }
        if !isUnknownArtist(artist) {
            let query = "\"\(wikipediaTerm(artist))\" band"
            if let genre = await wikipediaGenreForQuery(query: query, target: artist) { return genre }
        }
        return nil
    }

    private static func wikipediaTrackQuery(title: String, artist: String) -> String {
        let titleTerm = "\"\(wikipediaTerm(title))\""
        return isUnknownArtist(artist) ? "\(titleTerm) song" : "\(titleTerm) \"\(wikipediaTerm(artist))\""
    }

    private static func wikipediaAlbumQuery(album: String, artist: String) -> String {
        let albumTerm = "\"\(wikipediaTerm(album))\""
        return isUnknownArtist(artist) ? "\(albumTerm) album" : "\(albumTerm) \"\(wikipediaTerm(artist))\""
    }

    private static func wikipediaTerm(_ value: String) -> String {
        value
            .replacingOccurrences(of: "[\\p{Cntrl}\"]+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func wikipediaGenreForQuery(query: String, target: String) async -> String? {
        var components = URLComponents(string: wikipediaEndpoint)
        components?.queryItems = [
            URLQueryItem(name: "action", value: "query"),
            URLQueryItem(name: "generator", value: "search"),
            URLQueryItem(name: "gsrsearch", value: query),
            URLQueryItem(name: "gsrlimit", value: "5"),
            URLQueryItem(name: "gsrnamespace", value: "0"),
            URLQueryItem(name: "prop", value: "revisions"),
            URLQueryItem(name: "rvprop", value: "content"),
            URLQueryItem(name: "rvslots", value: "main"),
            URLQueryItem(name: "rvsection", value: "0"),
            URLQueryItem(name: "redirects", value: "1"),
            URLQueryItem(name: "format", value: "json"),
            URLQueryItem(name: "formatversion", value: "2")
        ]
        guard let url = components?.url,
              let data = await httpGet(url: url, accept: "application/json"),
              let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let queryNode = json["query"] as? [String: Any],
              let pagesNode = queryNode["pages"] else { return nil }

        var parsedPages: [(String, Int, String)] = []
        if let pageList = pagesNode as? [[String: Any]] {
            for page in pageList {
                if let parsed = parseWikipediaPage(page) { parsedPages.append(parsed) }
            }
        } else if let pageObject = pagesNode as? [String: Any] {
            for page in pageObject.values {
                if let pageDict = page as? [String: Any],
                   let parsed = parseWikipediaPage(pageDict) {
                    parsedPages.append(parsed)
                }
            }
        }
        for page in parsedPages.sorted(by: { $0.1 < $1.1 }) where wikipediaTitleMatches(page.0, target: target) {
            if let genre = wikipediaInfoboxGenre(page.2) { return genre }
        }
        return nil
    }

    private static func parseWikipediaPage(_ page: [String: Any]) -> (String, Int, String)? {
        guard let title = page["title"] as? String, !title.isEmpty else { return nil }
        let index = page["index"] as? Int ?? Int.max
        guard let revisions = page["revisions"] as? [[String: Any]],
              let revision = revisions.first,
              let slots = revision["slots"] as? [String: Any],
              let main = slots["main"] as? [String: Any] else { return nil }
        let content = (main["content"] as? String) ?? (main["*"] as? String) ?? ""
        guard !content.isEmpty else { return nil }
        return (title, index, content)
    }

    private static func wikipediaTitleMatches(_ pageTitle: String, target: String) -> Bool {
        let page = wikipediaNormalizedTitle(pageTitle)
        let wanted = wikipediaNormalizedTitle(target)
        return !page.isEmpty && !wanted.isEmpty && page == wanted
    }

    private static func wikipediaNormalizedTitle(_ value: String) -> String {
        var text = value.trimmingCharacters(in: .whitespacesAndNewlines)
        let disambiguators: Set<String> = [
            "song", "single", "album", "band", "singer", "musician", "rapper",
            "group", "duo", "trio", "composer", "record", "ep", "mixtape",
            "soundtrack", "artist", "disc", "songwriter", "dj", "producer",
            "vocalist", "guitarist", "drummer", "pianist", "bassist", "keyboardist"
        ]
        if let regex = try? NSRegularExpression(pattern: "\\s*\\(([^()]*)\\)\\s*$"),
           let match = regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
           let innerRange = Range(match.range(at: 1), in: text),
           let fullRange = Range(match.range, in: text) {
            let inner = tokens(String(text[innerRange]))
            if !inner.isDisjoint(with: disambiguators) {
                text = String(text[..<fullRange.lowerBound])
            }
        }
        text = text.lowercased()
        text = text.replacingOccurrences(of: "[^\\p{L}\\p{N}]+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if text.hasPrefix("the ") { text = String(text.dropFirst(4)) }
        return text
    }

    private static func wikipediaInfoboxGenre(_ wikitext: String) -> String? {
        let head = String(wikitext.prefix(6000)).lowercased()
        let markers = ["| artist", "| album", "| origin", "| years_active", "| years active",
                       "| instrument", "| occupation", "| songwriter", "| birth_name",
                       "| born", "| label"]
        guard markers.contains(where: { head.contains($0) }) else { return nil }
        let lines = wikitext.components(separatedBy: .newlines)
        var index = 0
        while index < lines.count {
            let line = lines[index]
            guard let valueStart = line.range(of: "^\\s*\\|\\s*genre\\s*=\\s*(.*)$",
                                              options: [.regularExpression, .caseInsensitive]) else {
                index += 1
                continue
            }
            var value = String(line[valueStart])
                .replacingOccurrences(of: "^\\s*\\|\\s*genre\\s*=\\s*", with: "",
                                      options: .regularExpression)
            var balance = wikipediaTemplateBalance(value)
            var next = index + 1
            while next < lines.count {
                let candidate = lines[next]
                let trimmed = candidate.trimmingCharacters(in: .whitespaces)
                if balance <= 0 && (trimmed.hasPrefix("|") || trimmed.first == Character(UnicodeScalar(125)!)) { break }
                value += "\n" + candidate
                balance += wikipediaTemplateBalance(candidate)
                next += 1
            }
            if let genre = wikipediaGenreValue(value) { return genre }
            index = next
        }
        return nil
    }

    private static func wikipediaTemplateBalance(_ value: String) -> Int {
        var balance = 0
        let chars = Array(value)
        var index = 0
        while index + 1 < chars.count {
            if chars[index] == "{", chars[index + 1] == "{" {
                balance += 1
                index += 2
            } else if chars[index] == "}", chars[index + 1] == "}" {
                if balance > 0 { balance -= 1 }
                index += 2
            } else {
                index += 1
            }
        }
        return balance
    }

    private static func wikipediaGenreValue(_ raw: String) -> String? {
        var value = raw
        value = value.replacingOccurrences(of: "<!--.*?-->", with: " ", options: .regularExpression)
        value = value.replacingOccurrences(of: "<ref\\b[^>]*/>", with: " ", options: [.regularExpression, .caseInsensitive])
        value = value.replacingOccurrences(of: "<ref\\b[^>]*>.*?</ref>", with: " ", options: [.regularExpression, .caseInsensitive])
        value = value.replacingOccurrences(of: "<br\\s*/?>", with: "\n", options: [.regularExpression, .caseInsensitive])
        var previous = ""
        var guardCount = 0
        while previous != value && guardCount < 16 {
            previous = value
            guardCount += 1
            if let regex = try? NSRegularExpression(pattern: "\\{\\{([^{}]*)\\}\\}") {
                let matches = regex.matches(in: value, range: NSRange(value.startIndex..., in: value))
                for match in matches.reversed() {
                    guard let full = Range(match.range, in: value),
                          let innerRange = Range(match.range(at: 1), in: value) else { continue }
                    let parts = String(value[innerRange]).components(separatedBy: "|")
                    let args = parts.dropFirst().filter { !$0.isEmpty && !$0.contains("=") }
                    value.replaceSubrange(full, with: args.joined(separator: ", "))
                }
            }
        }
        value = value.replacingOccurrences(of: "\\[\\[([^\\[\\]|]+)\\|([^\\[\\]|]+)\\]\\]",
                                          with: "$2", options: .regularExpression)
        value = value.replacingOccurrences(of: "\\[\\[([^\\[\\]|]+)\\]\\]",
                                          with: "$1", options: .regularExpression)
        value = value.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
        value = value.replacingOccurrences(of: "&nbsp;", with: " ")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "'''", with: "")
            .replacingOccurrences(of: "''", with: "")
        let separators = CharacterSet(charactersIn: "\n,;·•*#")
        for rawItem in value.components(separatedBy: separators) {
            let candidate = rawItem
                .replacingOccurrences(of: "^\\s*[*#:]+\\s*", with: "", options: .regularExpression)
                .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
                .trimmingCharacters(in: CharacterSet(charactersIn: " \t\"'-–—|/()"))
                .replacingOccurrences(of: "[{}\\u200B-\\u200D\\uFEFF\\[\\]]", with: "", options: .regularExpression)
            if let genre = meaningfulGenre(candidate) { return genre }
        }
        return nil
    }

    // MARK: - Shared helpers

    private static let genericGenres: Set<String> = [
        "unknown", "unknown genre", "none", "n/a", "na", "null", "genre", "genres",
        "music", "other", "misc", "miscellaneous", "various", "various artists",
        "hlist", "flatlist", "ubl", "plainlist", "nowrap"
    ]

    private static func meaningfulGenre(_ raw: String) -> String? {
        let value = raw.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, value.count <= 80 else { return nil }
        if value.contains(where: { "={}<>|[]".contains($0) }) { return nil }
        if genericGenres.contains(value.lowercased()) { return nil }
        return value
    }

    private static func httpGet(url: URL, accept: String, userAgent: String? = nil) async -> Data? {
        var request = URLRequest(url: url)
        request.timeoutInterval = 4
        request.setValue(userAgent ?? "OndaPlayer/1.9 (iOS)", forHTTPHeaderField: "User-Agent")
        request.setValue(accept, forHTTPHeaderField: "Accept")
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            return data
        } catch {
            return nil
        }
    }

}
