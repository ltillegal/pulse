package com.ludens.pulse.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.ludens.pulse.data.M3uImport
import com.ludens.pulse.data.PlaylistEntity
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.palette
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(player: PlaybackViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val palette = app.settings.theme.palette()

    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())
    val allTracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    var opened by remember { mutableStateOf<PlaylistEntity?>(null) }
    var creating by remember { mutableStateOf(false) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val entries = runCatching { M3uImport.readEntries(context, uri) }.getOrDefault(emptyList())
            val matched = M3uImport.match(allTracks, entries)
            val name = M3uImport.displayName(context, uri)
            if (matched.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.nothing_imported), Toast.LENGTH_LONG).show()
                return@launch
            }
            val id = app.database.dao().insertPlaylist(PlaylistEntity(name = name))
            matched.forEachIndexed { index, track ->
                app.database.dao().addToPlaylist(
                    com.ludens.pulse.data.PlaylistTrackEntity(playlistId = id, trackId = track.id, position = index)
                )
            }
            Toast.makeText(
                context,
                context.getString(R.string.imported_count, matched.size, entries.size),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val current = opened
    if (current != null) {
        PlaylistDetail(current, player, onBack = { opened = null })
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.playlists),
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    importer.launch(
                        arrayOf(
                            "audio/x-mpegurl",
                            "audio/mpegurl",
                            "application/vnd.apple.mpegurl",
                            "text/plain",
                            "application/octet-stream"
                        )
                    )
                }) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = stringResource(R.string.import_playlist),
                        tint = palette.textDim)
                }
                IconButton(onClick = { creating = true }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.new_playlist), tint = palette.accent)
                }
            }

            if (playlists.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Filled.PlaylistPlay, contentDescription = null, tint = palette.textDim)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.no_playlists), color = palette.textDim)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { creating = true }) { Text(stringResource(R.string.new_playlist)) }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(playlists, key = { it.id }) { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.panel.copy(alpha = 0.55f))
                                .clickable { opened = playlist }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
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
    }

    if (creating) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            initial = "",
            placeholder = stringResource(R.string.playlist_name),
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
            onConfirm = { name ->
                scope.launch { app.database.dao().insertPlaylist(PlaylistEntity(name = name)) }
                creating = false
            }
        )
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

    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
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
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = null, tint = palette.textDim)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = { menuOpen = false; renaming = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            onClick = { menuOpen = false; deleting = true }
                        )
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
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.panel.copy(alpha = 0.45f))
                                .clickable { player.play(items, index) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Artwork(uri = track.artworkUri, size = 44.dp, corner = 6.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(trackMeta(track), color = palette.textDim, maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(
                                onClick = {
                                    val target = index - 1
                                    if (target < 0) return@IconButton
                                    scope.launch {
                                        app.database.dao().updatePosition(playlist.id, refs[index].trackId, target)
                                        app.database.dao().updatePosition(playlist.id, refs[target].trackId, index)
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.move_up),
                                    tint = palette.textDim)
                            }
                            IconButton(
                                onClick = {
                                    val target = index + 1
                                    if (target >= refs.size) return@IconButton
                                    scope.launch {
                                        app.database.dao().updatePosition(playlist.id, refs[index].trackId, target)
                                        app.database.dao().updatePosition(playlist.id, refs[target].trackId, index)
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.move_down),
                                    tint = palette.textDim)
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

    if (renaming) {
        NameDialog(
            title = stringResource(R.string.rename),
            initial = playlist.name,
            placeholder = stringResource(R.string.playlist_name),
            confirm = stringResource(R.string.rename),
            onDismiss = { renaming = false },
            onConfirm = { name ->
                scope.launch { app.database.dao().renamePlaylist(playlist.id, name) }
                renaming = false
            }
        )
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(playlist.name) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.database.dao().deletePlaylistTracks(playlist.id)
                        app.database.dao().deletePlaylist(playlist.id)
                    }
                    deleting = false
                    onBack()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    placeholder: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(placeholder) }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
