package com.ludens.pulse.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/// Looks up a missing genre without requiring an API key and caches the result per
/// track. Resolution order is MusicBrainz (recording -> release -> artist), then
/// Apple's iTunes Search API (the original source), then English Wikipedia
/// (track -> album -> artist). Embedded tags always win; PlaybackViewModel only
/// calls this for tracks without a genre. Every network call runs on
/// Dispatchers.IO with short timeouts and every failure is contained, so a lookup
/// can never affect playback.
object GenreLookup {
    private const val PREFS = "genre_lookup"
    private const val ITUNES_ENDPOINT = "https://itunes.apple.com/search"
    private const val MUSICBRAINZ_ENDPOINT = "https://musicbrainz.org/ws/2"
    private const val WIKIPEDIA_ENDPOINT = "https://en.wikipedia.org/w/api.php"

    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 4_000

    /// MusicBrainz asks for at most one request per second.
    private const val MUSICBRAINZ_INTERVAL_MS = 1_100L
    private const val MUSICBRAINZ_BUDGET_MS = 12_000L
    private const val WIKIPEDIA_BUDGET_MS = 12_000L
    private const val WIKIPEDIA_RESULT_LIMIT = 5

    /// MusicBrainz requires a descriptive User-Agent with a way to contact the app.
    private const val USER_AGENT =
        "OndaPlayer/1.9.47 (Android; https://github.com/ltillegal/pulse)"

    data class Candidate(
        val trackName: String,
        val artistName: String,
        val collectionName: String,
        val genre: String
    )

    private data class WikipediaPage(
        val title: String,
        val index: Int,
        val content: String
    )

    private val wikipediaGenreField =
        Regex("""^\s*\|\s*genre\s*=\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val wikipediaTrailingParenthetical = Regex("""\s*\(([^()]*)\)\s*$""")
    private val wikipediaMusicDisambiguators = setOf(
        "song", "single", "album", "band", "singer", "musician", "rapper",
        "group", "duo", "trio", "composer", "record", "ep", "mixtape",
        "soundtrack", "artist", "disc", "songwriter", "dj", "producer",
        "vocalist", "guitarist", "drummer", "pianist", "bassist", "keyboardist"
    )
    private val genericGenres = setOf(
        "unknown", "unknown genre", "none", "n/a", "na", "null", "genre", "genres",
        "music", "other", "misc", "miscellaneous", "various", "various artists",
        "hlist", "flatlist", "ubl", "plainlist", "nowrap"
    )

    private val musicBrainzMutex = Mutex()
    private var musicBrainzLastRequestNanos = 0L

    /// A blank or placeholder genre (common in old rips) should be treated as
    /// missing so the Full lookup can fill it. Existing real tags are untouched.
    fun isUnknownGenre(value: String?): Boolean {
        val clean = value?.trim()?.lowercase(Locale.ROOT) ?: return true
        return clean.isEmpty() || clean in setOf(
            "unknown", "unknown genre", "genre unknown", "unknown_genre",
            "неизвестно", "неизвестный жанр", "жанр неизвестен"
        )
    }

    fun cached(context: Context, trackId: String): String? =
        prefs(context).getString(key(trackId), null)?.trim()?.takeIf { it.isNotEmpty() }

    suspend fun resolve(
        context: Context,
        trackId: String,
        title: String,
        artist: String,
        album: String
    ): String? {
        try {
            cached(context, trackId)?.let { return it }
        } catch (_: Exception) {
            // A preferences failure must not prevent the in-memory result below.
        }
        val genre = try {
            withContext(Dispatchers.IO) { lookup(title, artist, album) }
        } catch (_: Exception) {
            // Best-effort side lookup: every failure, including cancellation when
            // the track changes, abandons the lookup without escaping to the caller
            // or writing a cache entry.
            null
        }
        val meaningful = genre?.let { meaningfulGenre(it) } ?: return null
        return try {
            prefs(context).edit().putString(key(trackId), meaningful).apply()
            meaningful
        } catch (_: Exception) {
            meaningful
        }
    }

    private suspend fun lookup(title: String, artist: String, album: String): String? {
        source { musicBrainzGenre(title, artist, album) }?.let { return it }
        source { fetch(title, artist, album) }?.let { return it }
        return source { wikipediaGenre(title, artist, album) }
    }

    /// Runs one source, swallowing every failure except coroutine cancellation.
    private suspend fun source(block: suspend () -> String?): String? =
        try {
            block()?.takeIf { it.isNotBlank() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }

    internal fun searchTerm(title: String, artist: String, album: String): String {
        val clean = cleanTitle(title)
        val term = when {
            !unknownArtist(artist) -> "$artist $clean"
            !unknownAlbum(album) -> "$clean $album"
            else -> clean
        }
        return term.replace(Regex("\\s+"), " ").trim()
    }

    internal fun bestGenre(
        candidates: List<Candidate>,
        title: String,
        artist: String,
        album: String
    ): String? {
        val titleTokens = tokens(cleanTitle(title))
        if (titleTokens.isEmpty()) return null
        val artistKnown = !unknownArtist(artist)
        val artistTokens = if (artistKnown) tokens(artist) else emptySet()
        val albumKnown = !unknownAlbum(album)
        val albumTokens = if (albumKnown) tokens(album) else emptySet()
        val allowedForUnknownArtist = titleTokens + albumTokens

        var best: String? = null
        var bestScore = -1f
        for (candidate in candidates) {
            val genre = candidate.genre.trim()
            if (genre.isEmpty()) continue
            val titleResult = tokens(candidate.trackName)
            if (titleResult.isEmpty()) continue
            val titleScore = titleResult.count { it in titleTokens }.toFloat() / titleResult.size
            if (titleScore < 0.5f) continue

            val artistResult = tokens(candidate.artistName)
            val artistScore = if (artistKnown) {
                if (artistResult.isEmpty()) 0f
                else artistTokens.count { it in artistResult }.toFloat() / artistTokens.size
            } else {
                if (artistResult.isEmpty() || allowedForUnknownArtist.isEmpty()) 0f
                else artistResult.count { it in allowedForUnknownArtist }.toFloat() / artistResult.size
            }
            if (artistScore < 0.5f) continue

            val albumResult = tokens(candidate.collectionName)
            val albumScore = if (albumKnown && albumResult.isNotEmpty()) {
                albumTokens.count { it in albumResult }.toFloat() / albumTokens.size
            } else 0f

            val score = titleScore * 2f + artistScore * 2f + albumScore
            if (score > bestScore) {
                bestScore = score
                best = genre
            }
        }
        return best
    }

    // ---------------------------------------------------------------------
    // Source 1: MusicBrainz (recording -> release -> artist)
    // ---------------------------------------------------------------------

    private suspend fun musicBrainzGenre(
        title: String,
        artist: String,
        album: String
    ): String? = withTimeoutOrNull(MUSICBRAINZ_BUDGET_MS) {
        var releaseId: String? = null
        var artistId: String? = null

        // Track level: recording search followed by a genre lookup on the match.
        val recordingQuery = musicBrainzRecordingQuery(title, artist, album)
        val recording = if (recordingQuery == null) {
            null
        } else {
            musicBrainzSearch("recording", recordingQuery, 5)?.let {
                bestMusicBrainzRecording(it, title, artist, album)
            }
        }
        if (recording != null) {
            musicBrainzGenres(recording).firstOrNull()?.let { return@withTimeoutOrNull it }
            val recordingId = recording.optString("id")
            if (recordingId.isNotBlank()) {
                musicBrainzLookupGenre("recording", recordingId)?.let { return@withTimeoutOrNull it }
            }
            releaseId = musicBrainzReleaseId(recording, album)
            artistId = musicBrainzCreditArtistId(recording)
        }

        // Release level: reuse the matched recording's release when it fits the
        // album tag, otherwise search releases by album + artist.
        if (releaseId != null) {
            musicBrainzLookupGenre("release", releaseId)?.let { return@withTimeoutOrNull it }
        } else if (!unknownAlbum(album)) {
            val releaseQuery = musicBrainzReleaseQuery(album, artist)
            val release = if (releaseQuery == null) {
                null
            } else {
                musicBrainzSearch("release", releaseQuery, 5)?.let {
                    bestMusicBrainzRelease(it, album, artist)
                }
            }
            if (release != null) {
                musicBrainzGenres(release).firstOrNull()?.let { return@withTimeoutOrNull it }
                val id = release.optString("id")
                if (id.isNotBlank()) {
                    musicBrainzLookupGenre("release", id)?.let { return@withTimeoutOrNull it }
                }
            }
        }

        // Artist level: reuse the matched recording's artist when available,
        // otherwise search artists by name.
        if (artistId != null) {
            musicBrainzLookupGenre("artist", artistId)?.let { return@withTimeoutOrNull it }
        } else if (!unknownArtist(artist)) {
            val artistQuery = musicBrainzArtistQuery(artist)
            val artistResult = if (artistQuery == null) {
                null
            } else {
                musicBrainzSearch("artist", artistQuery, 3)?.let {
                    bestMusicBrainzArtist(it, artist)
                }
            }
            if (artistResult != null) {
                musicBrainzGenres(artistResult).firstOrNull()?.let { return@withTimeoutOrNull it }
                val id = artistResult.optString("id")
                if (id.isNotBlank()) {
                    musicBrainzLookupGenre("artist", id)?.let { return@withTimeoutOrNull it }
                }
            }
        }
        null
    }

    private fun musicBrainzRecordingQuery(title: String, artist: String, album: String): String? {
        val titlePhrase = musicBrainzPhrase(cleanTitle(title))
        if (titlePhrase.isBlank()) return null
        val parts = ArrayList<String>(2)
        parts += "recording:\"$titlePhrase\""
        val artistPhrase = if (!unknownArtist(artist)) musicBrainzPhrase(artist) else ""
        if (artistPhrase.isNotBlank()) {
            parts += "artist:\"$artistPhrase\""
        } else {
            val albumPhrase = if (!unknownAlbum(album)) musicBrainzPhrase(album) else ""
            if (albumPhrase.isNotBlank()) parts += "release:\"$albumPhrase\""
        }
        return parts.joinToString(" AND ")
    }

    private fun musicBrainzReleaseQuery(album: String, artist: String): String? {
        val albumPhrase = musicBrainzPhrase(album)
        if (albumPhrase.isBlank()) return null
        val parts = ArrayList<String>(2)
        parts += "release:\"$albumPhrase\""
        val artistPhrase = if (!unknownArtist(artist)) musicBrainzPhrase(artist) else ""
        if (artistPhrase.isNotBlank()) parts += "artist:\"$artistPhrase\""
        return parts.joinToString(" AND ")
    }

    private fun musicBrainzArtistQuery(artist: String): String? {
        val phrase = musicBrainzPhrase(artist)
        if (phrase.isBlank()) return null
        return "artist:\"$phrase\""
    }

    private fun musicBrainzPhrase(value: String): String =
        value.replace(Regex("[\\p{Cntrl}]+"), " ")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace(Regex("\\s+"), " ")
            .trim()

    private suspend fun musicBrainzSearch(entity: String, query: String, limit: Int): JSONObject? {
        val url = "$MUSICBRAINZ_ENDPOINT/$entity?query=${encode(query)}&fmt=json&limit=$limit"
        return musicBrainzGetJson(url)
    }

    private suspend fun musicBrainzLookupGenre(entity: String, id: String): String? {
        if (id.isBlank()) return null
        val url = "$MUSICBRAINZ_ENDPOINT/$entity/${encode(id)}?fmt=json&inc=genres"
        val json = musicBrainzGetJson(url) ?: return null
        return musicBrainzGenres(json).firstOrNull()
    }

    private suspend fun musicBrainzGetJson(url: String): JSONObject? {
        val body = musicBrainzThrottledGet(url) ?: return null
        return try {
            JSONObject(body)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun musicBrainzThrottledGet(url: String): String? =
        musicBrainzMutex.withLock {
            val now = System.nanoTime()
            if (musicBrainzLastRequestNanos != 0L) {
                val elapsedMs = (now - musicBrainzLastRequestNanos) / 1_000_000L
                if (elapsedMs < MUSICBRAINZ_INTERVAL_MS) {
                    delay(MUSICBRAINZ_INTERVAL_MS - elapsedMs)
                }
            }
            musicBrainzLastRequestNanos = System.nanoTime()
            httpGet(url, "application/json")
        }

    /// MusicBrainz genres are curated (tags are free-form), so use only them and
    /// order by vote count. The raw name is returned; nothing is mapped onto the
    /// app's local genre profiles.
    private fun musicBrainzGenres(json: JSONObject): List<String> {
        val genres = json.optJSONArray("genres") ?: return emptyList()
        val scored = ArrayList<Pair<String, Int>>(genres.length())
        for (index in 0 until genres.length()) {
            val item = genres.optJSONObject(index) ?: continue
            val name = meaningfulGenre(item.optString("name")) ?: continue
            val count = item.optInt("count", 0)
            if (count < 0) continue
            scored += name to count
        }
        scored.sortWith(
            compareByDescending<Pair<String, Int>> { it.second }
                .thenBy { it.first.lowercase(Locale.ROOT) }
        )
        return scored.map { it.first }
    }

    private fun bestMusicBrainzRecording(
        root: JSONObject,
        title: String,
        artist: String,
        album: String
    ): JSONObject? {
        val recordings = root.optJSONArray("recordings") ?: return null
        val titleTokens = tokens(cleanTitle(title))
        if (titleTokens.isEmpty()) return null
        val artistTokens = tokens(artist)
        val artistKnown = artistTokens.isNotEmpty()
        val albumTokens = tokens(album)
        val albumKnown = albumTokens.isNotEmpty()
        val allowedForUnknownArtist = titleTokens + albumTokens

        var best: JSONObject? = null
        var bestScore = -1f
        for (index in 0 until recordings.length()) {
            val item = recordings.optJSONObject(index) ?: continue
            val candidateTitleTokens = tokens(item.optString("title"))
            if (candidateTitleTokens.isEmpty()) continue
            val titleScore =
                candidateTitleTokens.count { it in titleTokens }.toFloat() / candidateTitleTokens.size
            if (titleScore < 0.5f) continue

            val candidateArtistTokens = tokens(musicBrainzArtistCredit(item))
            val artistScore = if (artistKnown) {
                if (candidateArtistTokens.isEmpty()) 0f
                else artistTokens.count { it in candidateArtistTokens }.toFloat() / artistTokens.size
            } else {
                if (candidateArtistTokens.isEmpty() || allowedForUnknownArtist.isEmpty()) 0f
                else candidateArtistTokens.count { it in allowedForUnknownArtist }.toFloat() /
                    candidateArtistTokens.size
            }
            if (artistScore < 0.5f) continue

            val albumScore = if (albumKnown) musicBrainzAlbumScore(item, albumTokens) else 0f
            val score = titleScore * 2f + artistScore * 2f + albumScore +
                item.optInt("score", 0).coerceIn(0, 100) / 100f
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private fun bestMusicBrainzRelease(
        root: JSONObject,
        album: String,
        artist: String
    ): JSONObject? {
        val releases = root.optJSONArray("releases") ?: return null
        val albumTokens = tokens(album)
        if (albumTokens.isEmpty()) return null
        val artistTokens = tokens(artist)
        val artistKnown = artistTokens.isNotEmpty()

        var best: JSONObject? = null
        var bestScore = -1f
        for (index in 0 until releases.length()) {
            val item = releases.optJSONObject(index) ?: continue
            val candidateTitleTokens = tokens(item.optString("title"))
            if (candidateTitleTokens.isEmpty()) continue
            val titleScore =
                albumTokens.count { it in candidateTitleTokens }.toFloat() / albumTokens.size
            if (titleScore < 0.5f) continue

            val candidateArtistTokens = tokens(musicBrainzArtistCredit(item))
            val artistScore = if (artistKnown) {
                if (candidateArtistTokens.isEmpty()) 0f
                else artistTokens.count { it in candidateArtistTokens }.toFloat() / artistTokens.size
            } else 0f
            if (artistKnown && artistScore < 0.5f) continue

            val score = titleScore * 2f + artistScore * 2f +
                item.optInt("score", 0).coerceIn(0, 100) / 100f
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private fun bestMusicBrainzArtist(root: JSONObject, artist: String): JSONObject? {
        val artists = root.optJSONArray("artists") ?: return null
        val artistTokens = tokens(artist)
        if (artistTokens.isEmpty()) return null

        var best: JSONObject? = null
        var bestScore = -1f
        for (index in 0 until artists.length()) {
            val item = artists.optJSONObject(index) ?: continue
            val candidateTokens = tokens(item.optString("name"))
            if (candidateTokens.isEmpty()) continue
            val nameScore = artistTokens.count { it in candidateTokens }.toFloat() / artistTokens.size
            if (nameScore < 0.5f) continue
            val score = nameScore + item.optInt("score", 0).coerceIn(0, 100) / 100f * 0.5f
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private fun musicBrainzArtistCredit(item: JSONObject): String {
        val credits = item.optJSONArray("artist-credit") ?: return item.optString("artist")
        val builder = StringBuilder()
        for (index in 0 until credits.length()) {
            val credit = credits.optJSONObject(index) ?: continue
            val name = credit.optString("name").ifBlank {
                credit.optJSONObject("artist")?.optString("name").orEmpty()
            }
            if (name.isBlank()) continue
            builder.append(name)
            builder.append(credit.optString("joinphrase"))
        }
        return builder.toString().trim().ifBlank { item.optString("artist") }
    }

    private fun musicBrainzCreditArtistId(item: JSONObject): String? {
        val credits = item.optJSONArray("artist-credit") ?: return null
        for (index in 0 until credits.length()) {
            val credit = credits.optJSONObject(index) ?: continue
            val id = credit.optJSONObject("artist")?.optString("id").orEmpty()
            if (id.isNotBlank()) return id
        }
        return null
    }

    private fun musicBrainzReleaseId(recording: JSONObject, album: String): String? {
        val releases = recording.optJSONArray("releases") ?: return null
        if (releases.length() == 0) return null
        val albumTokens = tokens(album)
        if (albumTokens.isEmpty()) {
            return releases.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
        }
        var bestId: String? = null
        var bestScore = -1f
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            val id = release.optString("id")
            if (id.isBlank()) continue
            val candidateTokens = tokens(release.optString("title"))
            if (candidateTokens.isEmpty()) continue
            val score = albumTokens.count { it in candidateTokens }.toFloat() / albumTokens.size
            if (score < 0.5f) continue
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return bestId
    }

    private fun musicBrainzAlbumScore(recording: JSONObject, albumTokens: Set<String>): Float {
        if (albumTokens.isEmpty()) return 0f
        val releases = recording.optJSONArray("releases") ?: return 0f
        var best = 0f
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            val candidateTokens = tokens(release.optString("title"))
            if (candidateTokens.isEmpty()) continue
            val score = albumTokens.count { it in candidateTokens }.toFloat() / albumTokens.size
            if (score > best) best = score
        }
        return best
    }

    // ---------------------------------------------------------------------
    // Source 2: iTunes Search API (existing behavior)
    // ---------------------------------------------------------------------

    private suspend fun fetch(title: String, artist: String, album: String): String? {
        val term = searchTerm(title, artist, album)
        if (term.isBlank()) return null
        val encoded = URLEncoder.encode(term, "UTF-8")
        val url = "$ITUNES_ENDPOINT?term=$encoded&entity=song&limit=20&country=us"
        val body = httpGet(url, "application/json") ?: return null
        return try {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            val candidates = ArrayList<Candidate>(results.length())
            for (index in 0 until results.length()) {
                val item = results.optJSONObject(index) ?: continue
                candidates += Candidate(
                    trackName = item.optString("trackName"),
                    artistName = item.optString("artistName"),
                    collectionName = item.optString("collectionName"),
                    genre = item.optString("primaryGenreName")
                )
            }
            bestGenre(candidates, title, artist, album)?.let { meaningfulGenre(it) }
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------------
    // Source 3: Wikipedia (track -> album -> artist)
    // ---------------------------------------------------------------------

    private suspend fun wikipediaGenre(
        title: String,
        artist: String,
        album: String
    ): String? = withTimeoutOrNull(WIKIPEDIA_BUDGET_MS) {
        val clean = cleanTitle(title)
        if (clean.isNotBlank()) {
            val query = wikipediaTrackQuery(clean, artist)
            wikipediaGenreForQuery(query, clean)?.let { return@withTimeoutOrNull it }
        }
        if (!unknownAlbum(album)) {
            val query = wikipediaAlbumQuery(album, artist)
            wikipediaGenreForQuery(query, album)?.let { return@withTimeoutOrNull it }
        }
        if (!unknownArtist(artist)) {
            val query = "\"${wikipediaTerm(artist)}\" band"
            wikipediaGenreForQuery(query, artist)?.let { return@withTimeoutOrNull it }
        }
        null
    }

    private fun wikipediaTrackQuery(title: String, artist: String): String {
        val titleTerm = "\"${wikipediaTerm(title)}\""
        return if (!unknownArtist(artist)) {
            "$titleTerm \"${wikipediaTerm(artist)}\""
        } else {
            "$titleTerm song"
        }
    }

    private fun wikipediaAlbumQuery(album: String, artist: String): String {
        val albumTerm = "\"${wikipediaTerm(album)}\""
        return if (!unknownArtist(artist)) {
            "$albumTerm \"${wikipediaTerm(artist)}\""
        } else {
            "$albumTerm album"
        }
    }

    private fun wikipediaTerm(value: String): String =
        value.replace(Regex("[\\p{Cntrl}\"]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private suspend fun wikipediaGenreForQuery(query: String, target: String): String? {
        val url = "$WIKIPEDIA_ENDPOINT?action=query&generator=search" +
            "&gsrsearch=${encode(query)}&gsrlimit=$WIKIPEDIA_RESULT_LIMIT&gsrnamespace=0" +
            "&prop=revisions&rvprop=content&rvslots=main&rvsection=0&redirects=1" +
            "&format=json&formatversion=2"
        val body = httpGet(url, "application/json") ?: return null
        val pages = parseWikipediaPages(body)
        for (page in pages.sortedBy { it.index }) {
            if (!wikipediaTitleMatches(page.title, target)) continue
            val genre = try {
                wikipediaInfoboxGenre(page.content)
            } catch (_: Exception) {
                null
            }
            if (genre != null) return genre
        }
        return null
    }

    private fun parseWikipediaPages(body: String): List<WikipediaPage> {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            return emptyList()
        }
        val query = root.optJSONObject("query") ?: return emptyList()
        val pagesNode = query.opt("pages") ?: return emptyList()
        val pages = ArrayList<WikipediaPage>()

        fun addPage(page: JSONObject) {
            val title = page.optString("title")
            if (title.isBlank()) return
            val index = page.optInt("index", Int.MAX_VALUE)
            val revision = page.optJSONArray("revisions")?.optJSONObject(0) ?: return
            val main = revision.optJSONObject("slots")?.optJSONObject("main")
            val content = main?.optString("content").orEmpty().ifBlank {
                main?.optString("*").orEmpty()
            }
            if (content.isBlank()) return
            pages += WikipediaPage(title = title, index = index, content = content)
        }

        when (pagesNode) {
            is JSONArray -> {
                for (index in 0 until pagesNode.length()) {
                    pagesNode.optJSONObject(index)?.let(::addPage)
                }
            }
            is JSONObject -> {
                val keys = pagesNode.keys()
                while (keys.hasNext()) {
                    pagesNode.optJSONObject(keys.next())?.let(::addPage)
                }
            }
        }
        return pages
    }

    private fun wikipediaTitleMatches(pageTitle: String, target: String): Boolean {
        val page = wikipediaNormalizedTitle(pageTitle)
        val wanted = wikipediaNormalizedTitle(target)
        return page.isNotEmpty() && wanted.isNotEmpty() && page == wanted
    }

    private fun wikipediaNormalizedTitle(value: String): String {
        var text = value.trim()
        val trailing = wikipediaTrailingParenthetical.find(text)
        if (trailing != null) {
            val innerTokens = tokens(trailing.groupValues[1])
            if (innerTokens.any { it in wikipediaMusicDisambiguators }) {
                text = text.substring(0, trailing.range.first).trim()
            }
        }
        text = text.lowercase(Locale.ROOT)
        text = text.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (text.startsWith("the ")) text = text.substring(4).trim()
        return text
    }

    private fun wikipediaInfoboxGenre(wikitext: String): String? {
        if (!looksLikeWikipediaMusicPage(wikitext)) return null
        val lines = wikitext.lines()
        var index = 0
        while (index < lines.size) {
            val match = wikipediaGenreField.find(lines[index])
            if (match == null) {
                index++
                continue
            }
            val value = StringBuilder(match.groupValues[1])
            var balance = wikipediaTemplateBalance(match.groupValues[1])
            var next = index + 1
            while (next < lines.size) {
                val line = lines[next]
                val trimmed = line.trimStart()
                if (balance <= 0 && (trimmed.startsWith("|") || trimmed.startsWith("}}"))) break
                value.append('\n').append(line)
                balance += wikipediaTemplateBalance(line)
                next++
            }
            val genre = wikipediaGenreValue(value.toString())
            if (genre != null) return genre
            index = next
        }
        return null
    }

    private fun looksLikeWikipediaMusicPage(wikitext: String): Boolean {
        val head = wikitext.take(6_000).lowercase(Locale.ROOT)
        return head.contains("| artist") ||
            head.contains("| album") ||
            head.contains("| origin") ||
            head.contains("| years_active") ||
            head.contains("| years active") ||
            head.contains("| instrument") ||
            head.contains("| occupation") ||
            head.contains("| songwriter") ||
            head.contains("| birth_name") ||
            head.contains("| born") ||
            head.contains("| label")
    }

    private fun wikipediaTemplateBalance(value: String): Int {
        var balance = 0
        var index = 0
        while (index < value.length - 1) {
            if (value[index] == '{' && value[index + 1] == '{') {
                balance++
                index += 2
            } else if (value[index] == '}' && value[index + 1] == '}') {
                if (balance > 0) balance--
                index += 2
            } else {
                index++
            }
        }
        return balance
    }

    private fun wikipediaGenreValue(raw: String): String? {
        var value = raw
        value = value.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
        value = value.replace(Regex("<ref\\b[^>]*/>", RegexOption.IGNORE_CASE), " ")
        value = value.replace(
            Regex("<ref\\b[^>]*>.*?</ref>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            " "
        )
        value = value.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        value = expandWikipediaTemplates(value)
        value = value.replace(Regex("\\[\\[([^\\[\\]|]+)\\|([^\\[\\]|]+)\\]\\]")) { it.groupValues[2] }
        value = value.replace(Regex("\\[\\[([^\\[\\]|]+)\\]\\]")) { it.groupValues[1] }
        value = value.replace(Regex("\\[https?://[^\\s\\]]+\\s+([^\\]]+)\\]")) { it.groupValues[1] }
        value = value.replace(Regex("\\[https?://[^\\]]+\\]"), " ")
        value = value.replace("[[", " ").replace("]]", " ")
        value = value.replace(Regex("<[^>]+>"), " ")
        value = value.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        value = value.replace("'''", "").replace("''", "")

        for (rawItem in value.split('\n', ',', ';', '·', '•', '*', '#')) {
            var candidate = rawItem
            candidate = candidate.replace(Regex("^\\s*[*#:]+\\s*"), "")
            candidate = candidate.replace(Regex("\\s+"), " ").trim()
            candidate = candidate.trim(' ', '\t', '"', '\'', '-', '–', '—', '|', '/', '(', ')')
            candidate = candidate.replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            candidate = candidate.replace(Regex("[{}\\[\\]]"), "")
            meaningfulGenre(candidate)?.let { return it }
        }
        return null
    }

    private fun expandWikipediaTemplates(value: String): String {
        var result = value
        var guard = 0
        while (guard < 16) {
            guard++
            val open = result.lastIndexOf("{{")
            if (open < 0) break
            val close = result.indexOf("}}", open + 2)
            if (close < 0) break
            val inner = result.substring(open + 2, close)
            val parts = splitWikipediaTemplateParts(inner)
            val args = if (parts.size > 1) {
                parts.drop(1).filter { it.isNotBlank() && !it.contains('=') }
            } else {
                emptyList()
            }
            val replacement = args.joinToString(", ")
            result = result.substring(0, open) + replacement + result.substring(close + 2)
        }
        return result
    }

    private fun splitWikipediaTemplateParts(value: String): List<String> {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        var linkDepth = 0
        var index = 0
        while (index < value.length) {
            val c = value[index]
            if (c == '[' && index + 1 < value.length && value[index + 1] == '[') {
                linkDepth++
                current.append("[[")
                index += 2
                continue
            }
            if (c == ']' && index + 1 < value.length && value[index + 1] == ']') {
                if (linkDepth > 0) linkDepth--
                current.append("]]")
                index += 2
                continue
            }
            if (c == '|' && linkDepth == 0) {
                parts += current.toString()
                current.setLength(0)
            } else {
                current.append(c)
            }
            index++
        }
        parts += current.toString()
        return parts
    }

    // ---------------------------------------------------------------------
    // Shared helpers
    // ---------------------------------------------------------------------

    private fun meaningfulGenre(raw: String): String? {
        val value = raw.replace(Regex("\\s+"), " ").trim()
        if (value.isEmpty() || value.length > 80) return null
        if (value.any { it == '=' || it == '{' || it == '}' || it == '<' || it == '>' || it == '|' || it == '[' || it == ']' }) {
            return null
        }
        if (value.lowercase(Locale.ROOT) in genericGenres) return null
        return value
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /// Blocking HTTP GET, always dispatched to IO by this helper itself. The
    /// connection is disconnected in `finally`; there are no retries.
    private suspend fun httpGet(url: String, accept: String): String? =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val current = URL(url).openConnection() as HttpURLConnection
                connection = current
                current.requestMethod = "GET"
                current.connectTimeout = CONNECT_TIMEOUT_MS
                current.readTimeout = READ_TIMEOUT_MS
                current.instanceFollowRedirects = true
                current.useCaches = false
                current.setRequestProperty("User-Agent", USER_AGENT)
                current.setRequestProperty("Accept", accept)
                if (current.responseCode !in 200..299) {
                    null
                } else {
                    current.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } finally {
                connection?.disconnect()
            }
        }

    private fun cleanTitle(title: String): String {
        var value = title.trim()
        value = value.replace(Regex("\\.[A-Za-z0-9]{1,5}$"), "")
        value = value.replace(Regex("^\\s*\\d+[\\s._-]+"), "")
        value = value.replace(Regex("[_\\-]+"), " ")
        value = value.replace(Regex("\\s+"), " ")
        return value.trim().ifBlank { title.trim() }
    }

    private fun unknownArtist(value: String): Boolean {
        val v = value.trim().lowercase(Locale.ROOT)
        return v.isEmpty() || v in setOf("\u003cunknown\u003e", "unknown", "unknown artist", "неизвестный исполнитель", "неизвестный артист")
    }

    private fun unknownAlbum(value: String): Boolean {
        val v = value.trim().lowercase(Locale.ROOT)
        return v.isEmpty() || v in setOf("\u003cunknown\u003e", "unknown", "unknown album", "неизвестный альбом")
    }

    private fun tokens(value: String): Set<String> {
        if (value.isBlank()) return emptySet()
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(trackId: String) = "genre_$trackId"
}
