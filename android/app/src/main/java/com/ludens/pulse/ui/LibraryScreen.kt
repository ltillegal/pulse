package com.ludens.pulse.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.PlaylistEntity
import com.ludens.pulse.data.PlaylistTrackEntity
import com.ludens.pulse.data.TrackEntity
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette
import com.ludens.pulse.ui.theme.palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

private const val ROUTE_HOME = "home"

/// Huawei's CursorWindow occasionally invalidates a large live query while a
/// background scan commits. Retry the Room flow instead of crashing the app.
private fun <T> Flow<T>.retryCursorWindow(): Flow<T> = retryWhen { cause, _ ->
    val message = cause.message.orEmpty()
    if (cause is IllegalStateException && message.contains("CursorWindow")) {
        delay(250)
        true
    } else {
        false
    }
}

@Composable
fun LibraryScreen(player: PlaybackViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val palette = app.settings.theme.palette()

    val tracksFlow = remember(app.database) { app.database.dao().tracks().retryCursorWindow() }
    val tracks by tracksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    var route by rememberSaveable { mutableStateOf(ROUTE_HOME) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(TrackSort.TITLE.name) }
    var ascending by rememberSaveable { mutableStateOf(true) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addTracks by remember { mutableStateOf<List<TrackEntity>?>(null) }
    var scanning by remember { mutableStateOf(false) }

    fun hasPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun scan() {
        if (!hasPermission() || scanning) return
        scope.launch {
            scanning = true
            val count = try {
                app.scanner.scan()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                // The screen left the composition (for example on a language switch):
                // it is not a scan failure and the next composition retries if needed.
                scanning = false
                throw cancel
            } catch (error: Exception) {
                scanning = false
                val detail = error.message?.let { ": $it" } ?: ""
                Toast.makeText(context, context.getString(R.string.scan_failed) + detail, Toast.LENGTH_LONG).show()
                return@launch
            }
            scanning = false
            Toast.makeText(context, context.getString(R.string.scan_found, count), Toast.LENGTH_SHORT).show()
            launch { app.scanner.extractMissingArtwork() }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val mediaGranted = if (Build.VERSION.SDK_INT >= 33) {
            result[Manifest.permission.READ_MEDIA_AUDIO] ?: hasPermission()
        } else {
            result[Manifest.permission.READ_EXTERNAL_STORAGE] ?: hasPermission()
        }
        if (mediaGranted) scan() else Toast.makeText(context, context.getString(R.string.permission_needed), Toast.LENGTH_LONG).show()
    }

    fun requestScan() {
        val permissions = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (hasPermission()) scan() else permissionLauncher.launch(permissions)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    LaunchedEffect(Unit) {
        // Check the database directly: the collected flow starts empty on every
        // recreation and must not trigger a scan burst while it is loading.
        if (hasPermission() && app.database.dao().tracksOnce().isEmpty()) scan()
    }

    BackHandler(enabled = route != ROUTE_HOME) {
        route = ROUTE_HOME
    }

    when {
        route == ROUTE_HOME -> LibraryHome(
            tracks = tracks,
            scanning = scanning,
            palette = palette,
            onScan = { requestScan() },
            onOpenCategory = { route = "cat:${it.name}" },
            onOpenSmart = { route = "smart:${it.name}" }
        )
        route.startsWith("smart:") -> {
            val kind = SmartKind.valueOf(route.removePrefix("smart:"))
            SmartListContent(kind, tracks, player, palette, onBack = { route = ROUTE_HOME })
        }
        else -> {
            val category = LibraryCategory.valueOf(route.removePrefix("cat:"))
            CategoryContent(
                category = category,
                tracks = tracks,
                palette = palette,
                query = query,
                onQueryChange = { query = it },
                sortName = sortName,
                onSortChange = { sortName = it },
                ascending = ascending,
                onToggleDirection = { ascending = !ascending },
                player = player,
                onBack = { route = ROUTE_HOME },
                selection = selection,
                onSelectionChange = { selection = it },
                onAddToPlaylist = { addTracks = it }
            )
        }
    }

    val pending = addTracks
    if (pending != null) {
        AddToPlaylistDialog(
            playlists = playlists,
            onDismiss = { addTracks = null },
            onPick = { playlist ->
                scope.launch {
                    var position = app.database.dao().countInPlaylist(playlist.id)
                    pending.forEach { track ->
                        app.database.dao().addToPlaylist(
                            PlaylistTrackEntity(playlistId = playlist.id, trackId = track.id, position = position)
                        )
                        position += 1
                    }
                }
                addTracks = null
                selection = emptySet()
            },
            onCreate = {
                scope.launch {
                    val name = context.getString(R.string.playlist_default_name, playlists.size + 1)
                    val id = app.database.dao().insertPlaylist(PlaylistEntity(name = name))
                    pending.forEachIndexed { index, track ->
                        app.database.dao().addToPlaylist(
                            PlaylistTrackEntity(playlistId = id, trackId = track.id, position = index)
                        )
                    }
                }
                addTracks = null
                selection = emptySet()
            }
        )
    }
}

@Composable
private fun LibraryHome(
    tracks: List<TrackEntity>,
    scanning: Boolean,
    palette: Palette,
    onScan: () -> Unit,
    onOpenCategory: (LibraryCategory) -> Unit,
    onOpenSmart: (SmartKind) -> Unit
) {
    val unknownArtist = stringResource(R.string.unknown_artist)
    val unknownGenre = stringResource(R.string.unknown_genre)
    val unknownYear = stringResource(R.string.unknown_year)

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.library),
                style = MaterialTheme.typography.headlineMedium,
                color = palette.text,
                modifier = Modifier.weight(1f)
            )
            if (scanning) {
                CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            } else {
                IconButton(onClick = onScan) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.scan_library), tint = palette.accent)
                }
            }
        }

        if (tracks.isEmpty()) {
            EmptyLibrary(onScan)
            return@Column
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(LibraryCategory.entries, key = { it.name }) { category ->
                val count = when (category) {
                    LibraryCategory.SONGS -> tracks.size
                    LibraryCategory.ALBUMS -> tracks.map { it.album.ifBlank { unknownAlbum() } }.distinct().size
                    LibraryCategory.ARTISTS -> tracks.map { it.artist.ifBlank { unknownArtist } }.distinct().size
                    LibraryCategory.FOLDERS -> tracks.map { it.folder }.distinct().size
                    LibraryCategory.FOLDERS_HIERARCHY -> tracks.map { it.folder }.distinct().size
                    LibraryCategory.GENRES -> tracks.map { it.genre.ifBlank { unknownGenre } }.distinct().size
                    LibraryCategory.YEARS -> tracks.map { if (it.year > 0) it.year.toString() else unknownYear }.distinct().size
                }
                LibraryRow(category.icon, stringResource(category.labelRes), count, palette) {
                    onOpenCategory(category)
                }
            }

            items(SmartKind.entries, key = { it.name }) { kind ->
                LibraryRow(kind.icon, stringResource(kind.labelRes), smartTracks(kind, tracks).size, palette) {
                    onOpenSmart(kind)
                }
            }
        }
    }
}

@Composable
private fun unknownAlbum(): String = stringResource(R.string.unknown_album)


@Composable
private fun LibraryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    count: Int?,
    palette: Palette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panel.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(palette.accent.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(title, color = palette.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (count != null) {
            Text("$count", color = palette.textDim, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun CategoryContent(
    category: LibraryCategory,
    tracks: List<TrackEntity>,
    palette: Palette,
    query: String,
    onQueryChange: (String) -> Unit,
    sortName: String,
    onSortChange: (String) -> Unit,
    ascending: Boolean,
    onToggleDirection: () -> Unit,
    player: PlaybackViewModel,
    onBack: () -> Unit,
    selection: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    onAddToPlaylist: (List<TrackEntity>) -> Unit
) {
    val sort = TrackSort.valueOf(sortName)
    var sortMenuOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(category) { onSelectionChange(emptySet()) }
    val unknownArtist = stringResource(R.string.unknown_artist)
    val unknownGenre = stringResource(R.string.unknown_genre)
    val unknownYear = stringResource(R.string.unknown_year)

    val filtered = remember(tracks, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) tracks else tracks.filter {
            it.title.lowercase().contains(needle) ||
                it.artist.lowercase().contains(needle) ||
                it.album.lowercase().contains(needle)
        }
    }
    val ordered = remember(filtered, sortName, ascending) { filtered.sortedBy(sort, ascending) }

    Column(Modifier.fillMaxSize()) {
        HeaderRow(icon = category.icon, title = stringResource(category.labelRes), count = ordered.size,
            palette = palette, onBack = onBack)

        if (selection.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.selected_count, selection.size),
                    color = palette.text,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
                IconButton(onClick = {
                    val chosen = ordered.filter { it.id in selection }
                    if (chosen.isNotEmpty()) player.play(chosen, 0)
                }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play_selected), tint = palette.accent)
                }
                IconButton(onClick = {
                    val chosen = ordered.filter { it.id in selection }
                    if (chosen.isNotEmpty()) onAddToPlaylist(chosen)
                }) {
                    Icon(Icons.Filled.PlaylistAdd, contentDescription = stringResource(R.string.add_selected_to_playlist),
                        tint = palette.accent)
                }
                IconButton(onClick = { onSelectionChange(ordered.map { it.id }.toSet()) }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all), tint = palette.textDim)
                }
                IconButton(onClick = { onSelectionChange(emptySet()) }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.clear_selection), tint = palette.textDim)
                }
            }
        } else {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { player.play(ordered.shuffled(), 0) }) {
                Icon(Icons.Filled.Shuffle, contentDescription = null, tint = palette.accent)
            }
            IconButton(onClick = { player.play(ordered, 0) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play_all), tint = palette.accent)
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search)) },
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.panelLine,
                    focusedTextColor = palette.text,
                    unfocusedTextColor = palette.text,
                    cursorColor = palette.accent
                ),
                modifier = Modifier.weight(1f)
            )
            val sortOptions = when (category) {
                LibraryCategory.SONGS -> TrackSort.entries.toList()
                LibraryCategory.FOLDERS -> listOf(TrackSort.TITLE, TrackSort.ADDED)
                else -> emptyList()
            }
            if (sortOptions.isNotEmpty()) {
                Box {
                    IconButton(onClick = { sortMenuOpen = true }) {
                        Icon(Icons.Filled.Sort, contentDescription = stringResource(R.string.sort_by), tint = palette.textDim)
                    }
                    DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                        sortOptions.forEach { option ->
                            val label = if (category == LibraryCategory.FOLDERS && option == TrackSort.TITLE) {
                                R.string.sort_name
                            } else {
                                option.labelRes
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                onClick = { onSortChange(option.name); sortMenuOpen = false }
                            )
                        }
                    }
                }
                IconButton(onClick = onToggleDirection) {
                    Icon(
                        if (ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                        contentDescription = null,
                        tint = palette.textDim
                    )
                }
            }
        }
        }

        Box(Modifier.weight(1f)) {
            when (category) {
                LibraryCategory.FOLDERS_HIERARCHY -> FoldersHierarchyContent(ordered, player, palette)
                LibraryCategory.SONGS -> SongsList(
                    tracks = ordered,
                    palette = palette,
                    selection = selection,
                    onPlay = { index -> player.play(ordered, index) },
                    onToggleSelection = { track ->
                        val next = selection.toMutableSet()
                        if (!next.add(track.id)) next.remove(track.id)
                        onSelectionChange(next)
                    }
                )
                LibraryCategory.ALBUMS -> AlbumsGrid(ordered) { albumTracks -> player.play(albumTracks, 0) }
                else -> GroupList(ordered, category, palette, unknownArtist, unknownGenre, unknownYear, sort, ascending) { group ->
                    player.play(group, 0)
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    count: Int,
    palette: Palette,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(color = palette.panel, shape = androidx.compose.foundation.shape.RoundedCornerShape(50)) {
            Row(
                modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = palette.text, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library), color = palette.text, style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier.size(40.dp).background(palette.accent.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            color = palette.text,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text("$count", color = palette.textDim, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SmartListContent(
    kind: SmartKind,
    allTracks: List<TrackEntity>,
    player: PlaybackViewModel,
    palette: Palette,
    onBack: () -> Unit
) {
    val tracks = remember(kind, allTracks) { smartTracks(kind, allTracks) }

    Column(Modifier.fillMaxSize()) {
        HeaderRow(icon = kind.icon, title = stringResource(kind.labelRes), count = tracks.size, palette = palette, onBack = onBack)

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
                            Text(trackMeta(track), color = palette.textDim, maxLines = 1,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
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
                            modifier = Modifier.fillMaxWidth().clickable { onPick(playlist) }.padding(vertical = 10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onCreate) { Text(stringResource(R.string.new_playlist)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun EmptyLibrary(onScan: () -> Unit) {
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
        Button(onClick = onScan) { Text(stringResource(R.string.scan_library)) }
    }
}

@Composable
private fun SongsList(
    tracks: List<TrackEntity>,
    palette: Palette,
    selection: Set<String>,
    onPlay: (Int) -> Unit,
    onToggleSelection: (TrackEntity) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val selecting = selection.isNotEmpty()

    val indexByLetter = remember(tracks) {
        val map = mutableMapOf<Char, Int>()
        tracks.forEachIndexed { index, track ->
            val first = track.title.firstOrNull()?.uppercaseChar() ?: '#'
            val key = when {
                first in 'A'..'Z' -> first
                first in 'А'..'Я' || first == 'Ё' -> first
                first == 'І' || first == 'Ї' || first == 'Є' || first == 'Ґ' -> first
                else -> '#'
            }
            map.putIfAbsent(key, index)
        }
        map
    }
    val letters = remember(indexByLetter) {
        indexByLetter.keys.sortedWith(compareBy({ it != '#' }, { it }))
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp, end = 22.dp)) {
            itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    palette = palette,
                    selected = if (selecting) track.id in selection else null,
                    onClick = {
                        if (selecting) onToggleSelection(track) else onPlay(index)
                    },
                    onLongClick = { onToggleSelection(track) }
                )
            }
        }

        if (!selecting) {
            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                letters.forEach { letter ->
                    Text(
                        letter.toString(),
                        color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .clickable {
                                indexByLetter[letter]?.let { target ->
                                    scope.launch { listState.scrollToItem(target) }
                                }
                            }
                            .padding(vertical = 1.dp, horizontal = 2.dp)
                    )
                }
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
                    uri = albumTracks.firstOrNull { it.artworkUri != null }?.artworkUri,
                    size = 160.dp,
                    corner = 10.dp
                )
                Spacer(Modifier.height(6.dp))
                Text(name, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.tracks_count, albumTracks.size), color = palette.textDim,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun GroupList(
    tracks: List<TrackEntity>,
    category: LibraryCategory,
    palette: Palette,
    unknownArtist: String,
    unknownGenre: String,
    unknownYear: String,
    sort: TrackSort,
    ascending: Boolean,
    onPlay: (List<TrackEntity>) -> Unit
) {
    val groups = remember(tracks, category, unknownArtist, unknownGenre, unknownYear, sort, ascending) {
        tracks.groupedBy(category, unknownArtist, unknownGenre, unknownYear, sort, ascending)
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        items(groups, key = { it.first }) { (name, groupTracks) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.panel.copy(alpha = 0.5f))
                    .clickable { onPlay(groupTracks) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(category.icon, contentDescription = null, tint = palette.accent)
                Spacer(Modifier.width(12.dp))
                Text(name, color = palette.text, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.tracks_count, groupTracks.size), color = palette.textDim,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
