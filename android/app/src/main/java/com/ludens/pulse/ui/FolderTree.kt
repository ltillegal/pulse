package com.ludens.pulse.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ludens.pulse.R
import com.ludens.pulse.data.TrackEntity
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette

class FolderNode(val name: String, val path: String) {
    val children = linkedMapOf<String, FolderNode>()
    val tracks = mutableListOf<TrackEntity>()

    fun trackCount(): Int = tracks.size + children.values.sumOf { it.trackCount() }
}

/// Builds the folder tree starting at the storage level.
fun buildFolderTree(tracks: List<TrackEntity>): Pair<FolderNode, String> {
    val folders = tracks.map { it.folder }.filter { it.isNotBlank() }
    val underStorage = folders.count { it.startsWith("/storage/") }
    val base = if (folders.isNotEmpty() && underStorage >= folders.size * 0.9) {
        "/storage"
    } else {
        commonPrefix(folders)
    }

    var root = FolderNode("/", base)
    for (track in tracks) {
        val relative = when {
            track.folder.isBlank() -> ""
            track.folder.startsWith(base) -> track.folder.removePrefix(base).trim('/')
            else -> "Other/" + track.folder.trim('/')
        }
        var node = root
        for (part in relative.split('/').filter { it.isNotEmpty() }) {
            node = node.children.getOrPut(part) { FolderNode(part, "${node.path}/$part") }
        }
        node.tracks += track
    }

    // Skip pointless single-child levels so the first screen is useful.
    while (root.tracks.isEmpty() && root.children.size == 1) {
        root = root.children.values.first()
    }
    return root to root.path
}

private fun commonPrefix(paths: List<String>): String {
    if (paths.isEmpty()) return ""
    var prefix = paths.first()
    for (path in paths.drop(1)) {
        while (!path.startsWith(prefix) && prefix.isNotEmpty()) {
            prefix = prefix.dropLast(1)
        }
        if (prefix.isEmpty()) return ""
    }
    return prefix.substringBeforeLast('/', prefix).trimEnd('/')
}

@Composable
fun FoldersHierarchyContent(
    tracks: List<TrackEntity>,
    player: PlaybackViewModel,
    palette: Palette
) {
    val (root, base) = remember(tracks) { buildFolderTree(tracks) }
    var path by remember { mutableStateOf(base) }

    val node = remember(path, root) {
        descend(if (path == root.path) root else findNode(root, path) ?: root)
    }
    val internalLabel = stringResource(R.string.internal_storage)
    val sdLabel = stringResource(R.string.sd_card)

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.path != base) {
                IconButton(onClick = {
                    val parent = node.path.substringBeforeLast('/', node.path)
                    path = if (parent.length < base.length) base else parent
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = palette.text)
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
            Icon(Icons.Filled.Folder, contentDescription = null, tint = palette.accent)
            Spacer(Modifier.width(8.dp))
            Text(
                node.path.removePrefix(base).trim('/').split('/')
                    .filter { it.isNotEmpty() }
                    .joinToString(" / ") { storageLabel(it, internalLabel, sdLabel) }
                    .ifEmpty { stringResource(R.string.folders_hierarchy) },
                color = palette.text,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text("${node.trackCount()}", color = palette.textDim, style = MaterialTheme.typography.labelMedium)
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(node.children.values.toList(), key = { it.path }) { child ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.panel.copy(alpha = 0.5f))
                        .clickable { path = descend(child).path }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = palette.accent)
                    Spacer(Modifier.width(12.dp))
                    Text(storageLabel(child.name, internalLabel, sdLabel), color = palette.text, modifier = Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.tracks_count, child.trackCount()), color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall)
                }
            }

            itemsIndexed(node.tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(track, palette, onClick = { player.play(node.tracks, index) })
            }
        }
    }
}

/// Skips folders that only contain one subfolder and no tracks of their own.
private fun descend(node: FolderNode): FolderNode {
    var current = node
    while (current.tracks.isEmpty() && current.children.size == 1) {
        current = current.children.values.first()
    }
    return current
}

private fun findNode(node: FolderNode, path: String): FolderNode? {
    if (node.path == path) return node
    for (child in node.children.values) {
        findNode(child, path)?.let { return it }
    }
    return null
}

/// Storage roots get human names instead of volume ids.
private fun storageLabel(name: String, internalLabel: String, sdLabel: String): String = when {
    name.equals("emulated", true) || name.equals("sdcard0", true) -> internalLabel
    name.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")) -> sdLabel
    else -> name
}
