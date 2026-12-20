package com.ludens.pulse.ui

import android.widget.Toast

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.GenreLookup
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette

/// Now-playing screen: the visual panel (wave, bars or VU) above the classic
/// five-key tape-deck transport, with an inline upcoming-track list.
@Composable
fun PlayerOverlay(
    player: PlaybackViewModel,
    palette: Palette,
    onClose: () -> Unit,
    onOpenPlaylist: () -> Unit = {}
) {
    var showEqualizer by remember { mutableStateOf(false) }
    val track = player.current
    val app = LocalContext.current.applicationContext as PulseApplication
    val tagGenre = track?.genre?.trim().orEmpty()
    val genre = if (GenreLookup.isUnknownGenre(tagGenre)) {
        player.resolvedGenre.orEmpty()
    } else {
        tagGenre
    }
    // Wave is always available. Bars and VU are Android Full extras; a Free
    // build falls back to Wave even if a paid build left one of them selected.
    val visualMode = if (app.settings.fullActive) app.settings.visualizationMode else "wave"
    val fullVisualsHint = stringResource(R.string.full_visuals_hint)
    val cycleVisual = {
        if (app.settings.fullActive) {
            val next = when (visualMode) {
                "wave" -> "bars"
                "bars" -> "vu"
                else -> "wave"
            }
            app.settings.selectVisualizationMode(next)
        } else {
            Toast.makeText(app, fullVisualsHint, Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
            // The player is an overlay above the tab Scaffold. Without a pointer
            // node here, taps on the non-interactive visual fall through to the
            // list behind and start a different track.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
            val waveHeight = minOf(maxHeight - 380.dp, 250.dp).coerceIn(140.dp, 250.dp)

            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundIconButton(
                        icon = Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.close),
                        palette = palette,
                        tint = palette.text,
                        onClick = onClose,
                        iconSize = 30.dp
                    )
                    Text(
                        stringResource(R.string.now_playing).uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp),
                        color = palette.textDim,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center
                    )
                    RoundIconButton(
                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                        contentDescription = stringResource(R.string.playlist),
                        palette = palette,
                        tint = palette.text,
                        onClick = onOpenPlaylist,
                        iconSize = 28.dp
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .height(waveHeight)
                        .clip(RoundedCornerShape(22.dp))
                        .background(palette.panel.copy(alpha = 0.55f))
                ) {
                    // Optional semi-transparent sleeve behind the visual. Without
                    // artwork the visual is shown on its own.
                    if (app.settings.activeSleeveOnTrack) {
                        track?.artworkUri?.let { uri ->
                            SubcomposeAsyncImage(
                                model = uri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alpha = 0.30f,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    when (visualMode) {
                        "bars" -> SpectrumBars(
                            palette = palette,
                            genre = genre,
                            modeLabel = "BARS",
                            modifier = Modifier.fillMaxSize()
                        )
                        "vu" -> VuVisualizer(
                            palette = palette,
                            playing = player.isPlaying,
                            modifier = Modifier.fillMaxSize()
                        )
                        else -> SpectrumWave(
                            palette = palette,
                            genre = genre,
                            curveInsideSleeve = app.settings.activeCurveInsideSleeve,
                            modeLabel = "WAVE",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Text(
                    track?.title.orEmpty(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp),
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    track?.subtitle.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(10.dp))
                SeekBar(
                    progress = player.progress,
                    palette = palette,
                    onSeek = { player.seekTo(it) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Text(formatDuration(player.positionMs), color = palette.textDim, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "-" + formatDuration((player.durationMs - player.positionMs).coerceAtLeast(0)),
                        color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Spacer(Modifier.height(8.dp))
                TapeDeck(
                    palette = palette,
                    isPlaying = player.isPlaying,
                    onQueue = onOpenPlaylist,
                    onRewind = { player.previous() },
                    onToggle = { player.toggle() },
                    onForward = { player.next() },
                    onVisual = cycleVisual
                )

                if (app.settings.fullActive) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerChip(
                            label = stringResource(R.string.equalizer),
                            icon = Icons.Filled.Tune,
                            active = false,
                            palette = palette,
                            onClick = { showEqualizer = true }
                        )
                    }
                }

                val upcoming = remember(player.queue, player.index) {
                    player.queue.drop(player.index + 1)
                }
                if (upcoming.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(bottom = 2.dp)
                    ) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.up_next).uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.5.sp),
                                    color = palette.textDim
                                )
                            }
                        }
                        itemsIndexed(upcoming) { index, next ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val target = player.index + 1 + index
                                        if (target in player.queue.indices) {
                                            player.play(player.queue, target)
                                        }
                                    }
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    (index + 1).toString().padStart(2, '0'),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textDim,
                                    modifier = Modifier.width(26.dp)
                                )
                                Text(
                                    next.title,
                                    color = palette.text,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    formatDuration(next.durationMs),
                                    color = palette.textDim,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    if (showEqualizer) {
        AlertDialog(
            onDismissRequest = { showEqualizer = false },
            title = { Text(stringResource(R.string.equalizer)) },
            text = { EqualizerPanel(palette) },
            confirmButton = {
                TextButton(onClick = { showEqualizer = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@Composable
private fun TapeDeck(
    palette: Palette,
    isPlaying: Boolean,
    onQueue: () -> Unit,
    onRewind: () -> Unit,
    onToggle: () -> Unit,
    onForward: () -> Unit,
    onVisual: () -> Unit
) {
    TapeDeckFrame(
        palette = palette,
        isPlaying = isPlaying
    ) {
        DeckKey(
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.queue).uppercase(),
            icon = Icons.AutoMirrored.Filled.QueueMusic,
            contentDescription = stringResource(R.string.queue),
            palette = palette,
            onClick = onQueue
        )
        DeckKey(
            modifier = Modifier.weight(1f),
            label = "REW",
            icon = Icons.Filled.FastRewind,
            contentDescription = stringResource(R.string.previous),
            palette = palette,
            onClick = onRewind
        )
        DeckKey(
            modifier = Modifier.weight(1f),
            label = "PLAY/PAUSE",
            icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
            palette = palette,
            active = true,
            fontSizeSp = 7f,
            onClick = onToggle
        )
        DeckKey(
            modifier = Modifier.weight(1f),
            label = "F.FWD",
            icon = Icons.Filled.FastForward,
            contentDescription = stringResource(R.string.next),
            palette = palette,
            onClick = onForward
        )
        DeckKey(
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.visual).uppercase(),
            icon = Icons.Filled.AutoAwesome,
            contentDescription = stringResource(R.string.visual),
            palette = palette,
            onClick = onVisual
        )
    }
}

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    palette: Palette,
    tint: Color,
    onClick: () -> Unit,
    iconSize: Dp = 24.dp
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = palette.panel.copy(alpha = 0.55f),
        contentColor = tint,
        modifier = Modifier.size(44.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun PlayerChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    palette: Palette,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (active) palette.accent.copy(alpha = 0.20f) else palette.panel.copy(alpha = 0.55f),
        contentColor = if (active) palette.accent else palette.text
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (active) palette.accent else palette.textDim, modifier = Modifier.size(16.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) palette.accent else palette.text,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/// Thin seek bar: 2dp track with a small 10dp thumb, draggable and tappable.
@Composable
private fun SeekBar(
    progress: Float,
    palette: Palette,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val value = (drag ?: progress).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        drag = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        drag?.let(onSeek)
                        drag = null
                    },
                    onDragCancel = { drag = null }
                ) { change, _ ->
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    ) {
        val y = size.height / 2f
        val radius = 4.5.dp.toPx()
        val trackHeight = 2.dp.toPx()
        val start = radius
        val end = size.width - radius
        val x = start + (end - start) * value

        drawRoundRect(
            color = palette.panelLine.copy(alpha = 0.55f),
            topLeft = Offset(start, y - trackHeight / 2),
            size = Size(end - start, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2)
        )
        drawRoundRect(
            color = palette.accent,
            topLeft = Offset(start, y - trackHeight / 2),
            size = Size((x - start).coerceAtLeast(0f), trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2)
        )
        drawCircle(color = palette.accent, radius = radius, center = Offset(x, y))
    }
}
