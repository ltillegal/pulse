package com.ludens.pulse.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.PlaylistEntity
import com.ludens.pulse.data.PlaylistTrackEntity
import com.ludens.pulse.data.TrackEntity
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.palette
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(player: PlaybackViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val palette = app.settings.theme.palette()

    val tracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var addTarget by remember { mutableStateOf<TrackEntity?>(null) }

    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }

    val filtered = remember(tracks, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) tracks else tracks.filter {
            it.title.lowercase().contains(needle) ||
                it.artist.lowercase().contains(needle) ||
                it.album.lowercase().contains(needle)
        }
    }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val count = app.library.import(uris)
                val message = if (count > 0) {
                    context.getString(R.string.imported, count)
                } else {
                    context.getString(R.string.nothing_imported)
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.panelLine,
                    focusedTextColor = palette.text,
                    unfocusedTextColor = palette.text,
                    cursorColor = palette.accent
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { importer.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.import_files), tint = palette.accent)
            }
        }

        if (tracks.isNotEmpty()) {
            TabRow(
                selectedTabIndex = mode,
                containerColor = palette.panel,
                contentColor = palette.accent
            ) {
                Tab(selected = mode == 0, onClick = { mode = 0 }, text = { Text(stringResource(R.string.songs)) })
                Tab(selected = mode == 1, onClick = { mode = 1 }, text = { Text(stringResource(R.string.albums)) })
            }
        }

        Box(Modifier.weight(1f)) {
            when {
                tracks.isEmpty() -> EmptyLibrary { importer.launch(arrayOf("audio/*")) }
                mode == 0 -> SongsList(
                    tracks = filtered,
                    palette = palette,
                    onPlay = { index -> player.play(filtered, index) },
                    onLongPress = { track -> addTarget = track }
                )
                else -> AlbumsGrid(filtered) { albumTracks -> player.play(albumTracks, 0) }
            }
        }
    }

    val target = addTarget
    if (target != null) {
        AddToPlaylistDialog(
            playlists = playlists,
            onDismiss = { addTarget = null },
            onPick = { playlist ->
                scope.launch {
                    val position = app.database.dao().countInPlaylist(playlist.id)
                    app.database.dao().addToPlaylist(
                        PlaylistTrackEntity(playlistId = playlist.id, trackId = target.id, position = position)
                    )
                }
                addTarget = null
            },
            onCreate = {
                scope.launch {
                    val name = context.getString(R.string.playlist_default_name, playlists.size + 1)
                    val id = app.database.dao().insertPlaylist(PlaylistEntity(name = name))
                    app.database.dao().addToPlaylist(
                        PlaylistTrackEntity(playlistId = id, trackId = target.id, position = 0)
                    )
                }
                addTarget = null
            }
        )
    }
}

@Composable
private fun AddToPlaylistDialog(
    playlists: List<PlaylistEntity>,
    onDismiss: () -> Unit,
    onPick: (PlaylistEntity) -> Unit,
    onCreate: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            Column {
                if (playlists.isEmpty()) {
                    Text(stringResource(R.string.no_playlists), style = MaterialTheme.typography.bodySmall)
                } else {
                    playlists.forEach { playlist ->
                        Text(
                            playlist.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(playlist) }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onCreate) {
                Text(stringResource(R.string.new_playlist))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    val palette = (androidx.compose.ui.platform.LocalContext.current.applicationContext as PulseApplication)
        .settings.theme.palette()

    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = palette.textDim, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.no_music), color = palette.text, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.no_music_hint), color = palette.textDim, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onImport) { Text(stringResource(R.string.import_files)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongsList(
    tracks: List<TrackEntity>,
    palette: com.ludens.pulse.ui.theme.Palette,
    onPlay: (Int) -> Unit,
    onLongPress: (TrackEntity) -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = { onPlay(index) }, onLongClick = { onLongPress(track) })
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Artwork(path = track.artworkPath, size = 44.dp, corner = 6.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = palette.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (track.subtitle.isNotBlank()) {
                        Text(
                            track.subtitle,
                            color = palette.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                Text(formatDuration(track.durationMs), color = palette.textDim, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun AlbumsGrid(tracks: List<TrackEntity>, onPlay: (List<TrackEntity>) -> Unit) {
    val context = LocalContext.current
    val palette = (context.applicationContext as PulseApplication).settings.theme.palette()
    val unknown = stringResource(R.string.unknown_album)

    val albums = remember(tracks, unknown) {
        tracks.groupBy { it.album.ifBlank { unknown } }.toList().sortedBy { it.first.lowercase() }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(albums, key = { it.first }) { (name, albumTracks) ->
            Column(Modifier.clickable { onPlay(albumTracks) }) {
                Artwork(
                    path = albumTracks.firstOrNull { it.artworkPath != null }?.artworkPath,
                    size = 160.dp,
                    corner = 10.dp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    name,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.tracks_count, albumTracks.size),
                    color = palette.textDim,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
