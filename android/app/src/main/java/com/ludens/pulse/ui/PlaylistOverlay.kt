package com.ludens.pulse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ludens.pulse.R
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.playback.QueueSort
import com.ludens.pulse.ui.theme.Palette
import kotlin.math.roundToInt

private val PlaylistRowHeight = 36.dp
private val PlaylistRowGap = 6.dp

private data class PlaylistDragState(
    val trackId: String,
    val fromIndex: Int,
    val targetIndex: Int,
    val offsetY: Float
)

/// Full-screen, scrollable, drag-reorderable view of the whole queue. The
/// currently playing row is highlighted. Reordering is manual only.
@Composable
fun PlaylistOverlay(player: PlaybackViewModel, palette: Palette, onClose: () -> Unit) {
    var drag by remember { mutableStateOf<PlaylistDragState?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val rowSlotPx = with(density) { (PlaylistRowHeight + PlaylistRowGap).toPx() }
    val queue = player.queue
    val reorderHint = stringResource(R.string.reorder_hint)
    val folderLabel = remember(player.current?.id, player.current?.folder) {
        shortenedFolderName(player.current?.folder)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
            // Keep taps on the overlay's dead areas away from the screen below.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.playlist),
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
                Box {
                    TextButton(
                        onClick = { sortMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            stringResource(R.string.sort).uppercase(),
                            color = palette.text,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_track_name).uppercase()) },
                            onClick = {
                                sortMenuOpen = false
                                player.sortQueue(QueueSort.FILE_NAME)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_alphabetical).uppercase()) },
                            onClick = {
                                sortMenuOpen = false
                                player.sortQueue(QueueSort.TITLE)
                            }
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = palette.text
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    folderLabel,
                    color = palette.textDim,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    reorderHint,
                    color = palette.textDim,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(8.dp))

            if (queue.isEmpty()) {
                Text(
                    stringResource(R.string.queue_empty),
                    color = palette.textDim,
                    modifier = Modifier.padding(16.dp)
                )
                Spacer(Modifier.weight(1f))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(PlaylistRowGap)
                ) {
                    itemsIndexed(queue, key = { _, track -> track.id }) { index, track ->
                        val active = index == player.index
                        val dragging = drag?.trackId == track.id
                        val offsetY = if (dragging) drag?.offsetY ?: 0f else 0f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(PlaylistRowHeight)
                                .padding(horizontal = 10.dp)
                                .graphicsLayer { translationY = offsetY }
                                .zIndex(if (dragging) 1f else 0f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (active) palette.panelLine.copy(alpha = 0.55f)
                                    else palette.panel.copy(alpha = 0.45f)
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // The handle is deliberately outside the clickable
                            // content row so a tap on it never starts playback.
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .fillMaxHeight()
                                    .pointerInput(track.id, index) {
                                        detectDragGestures(
                                            onDragStart = {
                                                drag = PlaylistDragState(
                                                    trackId = track.id,
                                                    fromIndex = index,
                                                    targetIndex = index,
                                                    offsetY = 0f
                                                )
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                val current = drag ?: return@detectDragGestures
                                                if (current.trackId != track.id) {
                                                    return@detectDragGestures
                                                }
                                                val newOffset = current.offsetY + amount.y
                                                val target = (
                                                    current.fromIndex +
                                                        (newOffset / rowSlotPx).roundToInt()
                                                    ).coerceIn(0, player.queue.lastIndex)
                                                drag = current.copy(
                                                    targetIndex = target,
                                                    offsetY = newOffset
                                                )
                                            },
                                            onDragEnd = {
                                                val current = drag
                                                drag = null
                                                if (current != null && current.targetIndex != current.fromIndex) {
                                                    player.reorderQueue(
                                                        current.fromIndex,
                                                        current.targetIndex
                                                    )
                                                }
                                            },
                                            onDragCancel = { drag = null }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.DragHandle,
                                    contentDescription = reorderHint,
                                    tint = if (dragging) palette.accent else palette.textDim,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { player.play(player.queue, index) }
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${index + 1}",
                                    color = if (active) palette.accent else palette.textDim,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(24.dp)
                                )
                                Artwork(uri = track.artworkUri, size = 24.dp, corner = 5.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    track.title,
                                    color = if (active) palette.accent else palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    formatDuration(track.durationMs),
                                    color = palette.textDim,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            TapeDeckFrame(
                palette = palette,
                isPlaying = player.isPlaying
            ) {
                DeckKey(
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.player).uppercase(),
                    icon = Icons.Filled.Headphones,
                    contentDescription = stringResource(R.string.player),
                    palette = palette,
                    onClick = onClose
                )
                DeckKey(
                    modifier = Modifier.weight(1f),
                    label = "REW",
                    icon = Icons.Filled.FastRewind,
                    contentDescription = stringResource(R.string.previous),
                    palette = palette,
                    onClick = { player.previous() }
                )
                DeckKey(
                    modifier = Modifier.weight(1f),
                    label = "PLAY/PAUSE",
                    icon = if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (player.isPlaying) R.string.pause else R.string.play),
                    palette = palette,
                    active = true,
                    onClick = { player.toggle() }
                )
                DeckKey(
                    modifier = Modifier.weight(1f),
                    label = "F.FWD",
                    icon = Icons.Filled.FastForward,
                    contentDescription = stringResource(R.string.next),
                    palette = palette,
                    onClick = { player.next() }
                )
            }
        }
    }
}

/// The directory shown above the queue: the current track's folder name, with
/// bracketed release metadata stripped.  Width overflow is handled by the
/// single-line Text with ellipsis in the UI.
private fun shortenedFolderName(folder: String?): String {
    val original = folder
        ?.trim()
        ?.trimEnd('/')
        ?.substringAfterLast('/')
        ?.trim()
        .orEmpty()
    if (original.isEmpty()) return ""
    val stripped = original
        .replace(Regex("""\s*\([^()]*\)"""), "")
        .replace(Regex("""\s*\[[^\[\]]*\]"""), "")
        .trim()
    return stripped.ifEmpty { original }
}
