package com.ludens.pulse.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File

data class M3uResult(val playlistName: String, val matched: List<TrackEntity>, val total: Int)

/// Reads .m3u / .m3u8 playlists handed over by the system file picker.
object M3uImport {

    fun readEntries(context: Context, uri: Uri): List<String> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return emptyList()
        val text = CyrillicText.decodeFile(bytes)
        return text.lineSequence()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.trim('"') }
            .map { if (it.startsWith("file://")) Uri.parse(it).path ?: it else it }
            .toList()
    }

    fun displayName(context: Context, uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Playlist"
        return name.substringBeforeLast('.', name)
    }

    /// Matches entries by absolute path first, then by file name.
    fun match(tracks: List<TrackEntity>, entries: List<String>): List<TrackEntity> {
        val byPath = tracks.associateBy { it.path }
        val byName = tracks.groupBy { File(it.path).name.lowercase() }

        val result = mutableListOf<TrackEntity>()
        for (entry in entries) {
            val normalized = entry.replace('\\', '/')
            val direct = byPath[normalized]
                ?: byPath.entries.firstOrNull { it.key.endsWith(normalized, ignoreCase = true) }?.value
            if (direct != null) {
                result += direct
                continue
            }
            val fileName = normalized.substringAfterLast('/').lowercase()
            byName[fileName]?.firstOrNull()?.let { result += it }
        }
        return result.distinctBy { it.id }
    }
}
