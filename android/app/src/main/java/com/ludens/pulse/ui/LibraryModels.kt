package com.ludens.pulse.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Album
import com.ludens.pulse.R
import com.ludens.pulse.data.TrackEntity
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Timer

enum class LibraryCategory(val labelRes: Int, val icon: ImageVector) {
    SONGS(R.string.songs, Icons.Filled.LibraryMusic),
    ALBUMS(R.string.albums, Icons.Filled.Album),
    ARTISTS(R.string.artists, Icons.Filled.Person),
    FOLDERS(R.string.folders, Icons.Filled.Folder),
    FOLDERS_HIERARCHY(R.string.folders_hierarchy, Icons.Filled.AccountTree),
    GENRES(R.string.genres, Icons.Filled.Category),
    YEARS(R.string.years, Icons.Filled.CalendarMonth)
}

enum class TrackSort(val labelRes: Int, val selector: (TrackEntity) -> Comparable<*>?) {
    TITLE(R.string.sort_title, { it.title.lowercase() }),
    ARTIST(R.string.sort_artist, { it.artist.lowercase() }),
    ALBUM(R.string.sort_album, { it.album.lowercase() }),
    YEAR(R.string.sort_year, { it.year }),
    DURATION(R.string.sort_duration, { it.durationMs }),
    ADDED(R.string.sort_added, { it.addedAt })
}

@Suppress("UNCHECKED_CAST")
fun List<TrackEntity>.sortedBy(sort: TrackSort, ascending: Boolean): List<TrackEntity> {
    val comparator = Comparator<TrackEntity> { a, b ->
        val left = sort.selector(a)
        val right = sort.selector(b)
        if (left == null && right == null) return@Comparator 0
        if (left == null) return@Comparator -1
        if (right == null) return@Comparator 1
        (left as Comparable<Any>).compareTo(right)
    }
    val ordered = sortedWith(comparator)
    return if (ascending) ordered else ordered.reversed()
}

fun List<TrackEntity>.groupedBy(category: LibraryCategory, unknownArtist: String,
                                unknownGenre: String, unknownYear: String,
                                sort: TrackSort = TrackSort.TITLE,
                                ascending: Boolean = true): List<Pair<String, List<TrackEntity>>> {
    val keyed = when (category) {
        LibraryCategory.ARTISTS -> map { (it.artist.ifBlank { unknownArtist }) to it }
        LibraryCategory.FOLDERS -> map { folderName(it.folder) to it }
        LibraryCategory.FOLDERS_HIERARCHY -> map { folderName(it.folder) to it }
        LibraryCategory.GENRES -> map { (it.genre.ifBlank { unknownGenre }) to it }
        LibraryCategory.YEARS -> map { (if (it.year > 0) it.year.toString() else unknownYear) to it }
        else -> emptyList()
    }
    val grouped = keyed.groupBy({ it.first }, { it.second })
        .map { (name, list) -> name to list }
    val sorted = if (category == LibraryCategory.FOLDERS && sort == TrackSort.ADDED) {
        grouped.sortedBy { (_, list) -> list.maxOfOrNull { it.addedAt } ?: 0L }
    } else {
        grouped.sortedBy { it.first.lowercase() }
    }
    return if (ascending) sorted else sorted.reversed()
}

fun folderName(path: String): String {
    if (path.isBlank()) return "/"
    return path.trimEnd('/').substringAfterLast('/')
}


enum class SmartKind(val labelRes: Int, val icon: ImageVector) {
    RECENT_ADDED(R.string.recently_added, Icons.Filled.Schedule),
    RECENT_PLAYED(R.string.recently_played, Icons.Filled.History),
    MOST_PLAYED(R.string.most_played, Icons.Filled.Whatshot),
    LONG_TRACKS(R.string.long_tracks, Icons.Filled.Timer)
}

fun smartTracks(kind: SmartKind, all: List<TrackEntity>): List<TrackEntity> = when (kind) {
    SmartKind.RECENT_ADDED -> all.sortedByDescending { it.addedAt }.take(200)
    SmartKind.RECENT_PLAYED -> all.filter { it.playCount > 0 }.sortedByDescending { it.lastPlayedAt }.take(200)
    SmartKind.MOST_PLAYED -> all.filter { it.playCount > 0 }.sortedByDescending { it.playCount }.take(200)
    SmartKind.LONG_TRACKS -> all.filter { it.durationMs >= 15 * 60 * 1000 }.sortedByDescending { it.durationMs }
}
