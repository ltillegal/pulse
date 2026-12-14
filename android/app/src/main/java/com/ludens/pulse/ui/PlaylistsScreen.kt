package com.ludens.pulse.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.PlaylistEntity
import com.ludens.pulse.data.TrackEntity
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.palette
import kotlinx.coroutines.launch

enum class SmartKind(val labelRes: Int) {
    RECENT_ADDED(R.string.recently_added),
    RECENT_PLAYED(R.string.recently_played),
    MOST_PLAYED(R.string.most_played),
    LONG_TRACKS(R.string.long_tracks)
}

@Composable
fun PlaylistsScreen(player: PlaybackViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val palette = app.settings.theme.palette()

    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())
    val allTracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    var opened by remember { mutableStateOf<PlaylistEntity?>(null) }
    var smart by remember { mutableStateOf<SmartKind?>(null) }
    var creating by remember { mutableStateOf(false) }

    val activeSmart = smart
    val current = opened
    if (activeSmart != null) {
        SmartListScreen(activeSmart, allTracks, player, onBack = { smart = null })
        return
    }
    if (current != null) {
        PlaylistDetail(current, player, onBack = { opened = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.playlists),
                style = MaterialTheme.typography.titleLarge,
                color = palette.text,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { creating = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.new_playlist), tint = palette.accent)
            }
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text(
                    stringResource(R.string.smart_lists).uppercase(),
                    color = palette.textDim,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            items(SmartKind.entries, key = { it.name }) { kind ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { smart = kind }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(iconFor(kind), contentDescription = null, tint = palette.accent)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(kind.labelRes), color = palette.text, modifier = Modifier.weight(1f))
                    Text("${smartCount(kind, allTracks)}", color = palette.textDim, style = MaterialTheme.typography.labelSmall)
                }
            }

            item {
                Text(
                    stringResource(R.string.playlists).uppercase(),
                    color = palette.textDim,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (playlists.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.PlaylistPlay, contentDescription = null, tint = palette.textDim)
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.no_playlists), color = palette.textDim)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { creating = true }) { Text(stringResource(R.string.new_playlist)) }
                    }
                }
            } else {
                items(playlists, key = { it.id }) { playlist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { opened = playlist }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PlaylistPlay, contentDescription = null, tint = palette.accent)
                        Spacer(Modifier.width(12.dp))
                        Text(playlist.name, color = palette.text, modifier = Modifier.weight(1f), maxLines = 1)
                    }
                }
            }
        }
    }

    if (creating) {
        CreatePlaylistDialog(
            onDismiss = { creating = false },
            onCreate = { name ->
                scope.launch { app.database.dao().insertPlaylist(PlaylistEntity(name = name)) }
                creating = false
            }
        )
    }
}

private fun iconFor(kind: SmartKind) = when (kind) {
    SmartKind.RECENT_ADDED -> Icons.Filled.Schedule
    SmartKind.RECENT_PLAYED -> Icons.Filled.History
    SmartKind.MOST_PLAYED -> Icons.Filled.Whatshot
    SmartKind.LONG_TRACKS -> Icons.Filled.Timer
}

private fun smartTracks(kind: SmartKind, all: List<TrackEntity>): List<TrackEntity> = when (kind) {
    SmartKind.RECENT_ADDED -> all.sortedByDescending { it.addedAt }.take(200)
    SmartKind.RECENT_PLAYED -> all.filter { it.playCount > 0 }.sortedByDescending { it.lastPlayedAt }.take(200)
    SmartKind.MOST_PLAYED -> all.filter { it.playCount > 0 }.sortedByDescending { it.playCount }.take(200)
    SmartKind.LONG_TRACKS -> all.filter { it.durationMs >= 15 * 60 * 1000 }.sortedByDescending { it.durationMs }
}

private fun smartCount(kind: SmartKind, all: List<TrackEntity>): Int = smartTracks(kind, all).size

@Composable
private fun SmartListScreen(
    kind: SmartKind,
    allTracks: List<TrackEntity>,
    player: PlaybackViewModel,
    onBack: () -> Unit
) {
    val palette = (androidx.compose.ui.platform.LocalContext.current.applicationContext as PulseApplication)
        .settings.theme.palette()
    val tracks = remember(kind, allTracks) { smartTracks(kind, allTracks) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = palette.text)
            }
            Text(
                stringResource(kind.labelRes),
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                modifier = Modifier.weight(1f)
            )
            if (tracks.isNotEmpty()) {
                IconButton(onClick = { player.play(tracks, 0) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play_all), tint = palette.accent)
                }
            }
        }

        if (tracks.isEmpty()) {
            Text(stringResource(R.string.empty_playlist), color = palette.textDim, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { player.play(tracks, index) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Artwork(uri = track.artworkUri, size = 44.dp, corner = 6.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (track.subtitle.isNotBlank()) {
                                Text(track.subtitle, color = palette.textDim, maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(formatDuration(track.durationMs), color = palette.textDim,
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}


@Composable
private fun PlaylistDetail(playlist: PlaylistEntity, player: PlaybackViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val palette = app.settings.theme.palette()
    val scope = rememberCoroutineScope()

    val refs by app.database.dao().playlistTracks(playlist.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val allTracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val items = remember(refs, allTracks) {
        refs.mapNotNull { ref -> allTracks.firstOrNull { it.id == ref.trackId } }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = palette.text)
            }
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (items.isNotEmpty()) {
                IconButton(onClick = { player.play(items, 0) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play_all), tint = palette.accent)
                }
            }
        }

        if (items.isEmpty()) {
            Text(stringResource(R.string.empty_playlist), color = palette.textDim, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(items, key = { _, track -> track.id }) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { player.play(items, index) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Artwork(uri = track.artworkUri, size = 44.dp, corner = 6.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (track.subtitle.isNotBlank()) {
                                Text(track.subtitle, color = palette.textDim, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        TextButton(onClick = {
                            scope.launch { app.database.dao().removeFromPlaylist(playlist.id, track.id) }
                        }) {
                            Text(stringResource(R.string.remove), color = palette.textDim,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_playlist)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.playlist_name)) }
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
