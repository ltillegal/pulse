package com.ludens.pulse.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/// Looks up a missing genre in Apple's iTunes Search API by track metadata and
/// caches the result per track. Used only by the player; the library grouping keeps
/// the embedded tags.
object GenreLookup {
    private const val ENDPOINT = "https://itunes.apple.com/search"
    private const val PREFS = "genre_lookup"

    data class Candidate(
        val trackName: String,
        val artistName: String,
        val collectionName: String,
        val genre: String
    )

    fun cached(context: Context, trackId: String): String? =
        prefs(context).getString(key(trackId), null)?.trim()?.takeIf { it.isNotEmpty() }

    suspend fun resolve(
        context: Context,
        trackId: String,
        title: String,
        artist: String,
        album: String
    ): String? {
        cached(context, trackId)?.let { return it }
        val genre = withContext(Dispatchers.IO) { fetch(title, artist, album) } ?: return null
        prefs(context).edit().putString(key(trackId), genre).apply()
        return genre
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

    private fun fetch(title: String, artist: String, album: String): String? {
        val term = searchTerm(title, artist, album)
        if (term.isBlank()) return null
        val encoded = URLEncoder.encode(term, "UTF-8")
        val connection = URL("$ENDPOINT?term=$encoded&entity=song&limit=20&country=us").openConnection() as HttpURLConnection
        connection.connectTimeout = 7_000
        connection.readTimeout = 7_000
        connection.setRequestProperty("User-Agent", "OndaPlayer/1.9 (Android)")
        connection.setRequestProperty("Accept", "application/json")
        return try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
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
            bestGenre(candidates, title, artist, album)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(trackId: String) = "genre_$trackId"
}
