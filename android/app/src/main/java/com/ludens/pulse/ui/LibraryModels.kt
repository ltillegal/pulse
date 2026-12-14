package com.ludens.pulse.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Album
import com.ludens.pulse.R
import com.ludens.pulse.data.TrackEntity

enum class LibraryCategory(val labelRes: Int, val icon: ImageVector) {
    SONGS(R.string.songs, Icons.Filled.LibraryMusic),
    ALBUMS(R.string.albums, Icons.Filled.Album),
    ARTISTS(R.string.artists, Icons.Filled.Person),
    FOLDERS(R.string.folders, Icons.Filled.Folder),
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
                                unknownGenre: String, unknownYear: String): List<Pair<String, List<TrackEntity>>> {
    val keyed = when (category) {
        LibraryCategory.ARTISTS -> map { (it.artist.ifBlank { unknownArtist }) to it }
        LibraryCategory.FOLDERS -> map { folderName(it.folder) to it }
        LibraryCategory.GENRES -> map { (it.genre.ifBlank { unknownGenre }) to it }
        LibraryCategory.YEARS -> map { (if (it.year > 0) it.year.toString() else unknownYear) to it }
        else -> emptyList()
    }
    return keyed.groupBy({ it.first }, { it.second })
        .map { (name, list) -> name to list }
        .sortedBy { it.first.lowercase() }
}

fun folderName(path: String): String {
    if (path.isBlank()) return "/"
    return path.trimEnd('/').substringAfterLast('/')
}
