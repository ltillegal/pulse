package com.ludens.pulse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import com.ludens.pulse.R
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette

/// Poweramp-style now-playing screen: blurred cover backdrop, large elevated art,
/// accent transport controls, action chips and a slim "up next" line.
@Composable
fun PlayerOverlay(
    player: PlaybackViewModel,
    palette: Palette,
    onClose: () -> Unit,
    onOpenQueue: () -> Unit = {}
) {
    var showEqualizer by remember { mutableStateOf(false) }
    var spectrumShown by rememberSaveable { mutableStateOf(false) }
    val analyserActive by Spectrum.active.collectAsStateWithLifecycle()
    val showSpectrum = spectrumShown && analyserActive
    val track = player.current

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
    ) {
        track?.artworkUri?.let { uri ->
            SubcomposeAsyncImage(
                model = uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.24f,
                modifier = Modifier.fillMaxSize().blur(46.dp)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            palette.bg.copy(alpha = 0.64f),
                            palette.bg.copy(alpha = 0.9f),
                            palette.bgBottom
                        )
                    )
                )
        )

        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
            val artSize = minOf(maxHeight - 376.dp, maxWidth - 40.dp).coerceIn(120.dp, 320.dp)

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
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = stringResource(R.string.queue),
                        palette = palette,
                        tint = palette.text,
                        onClick = onOpenQueue
                    )
                }

                val artShape = RoundedCornerShape(22.dp)
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .size(artSize)
                        .shadow(28.dp, artShape, clip = false)
                        .clip(artShape)
                        .background(palette.panel.copy(alpha = 0.6f))
                        .clickable { spectrumShown = !spectrumShown },
                    contentAlignment = Alignment.Center
                ) {
                    if (showSpectrum) {
                        SpectrumBars(
                            palette,
                            Modifier.padding(horizontal = 16.dp, vertical = 36.dp).height(artSize * 0.6f)
                        )
                    } else {
                        Artwork(uri = track?.artworkUri, size = artSize, corner = 22.dp)
                    }
                    Icon(
                        imageVector = Icons.Filled.Equalizer,
                        contentDescription = null,
                        tint = if (showSpectrum) palette.accent else palette.textDim.copy(alpha = 0.65f),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp).size(20.dp)
                    )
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

                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { player.previous() }, modifier = Modifier.size(64.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = palette.text, modifier = Modifier.size(40.dp))
                    }
                    Spacer(Modifier.size(20.dp))
                    FilledIconButton(
                        onClick = { player.toggle() },
                        modifier = Modifier.size(76.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = palette.accent,
                            contentColor = palette.bg
                        )
                    ) {
                        Icon(
                            if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    Spacer(Modifier.size(20.dp))
                    IconButton(onClick = { player.next() }, modifier = Modifier.size(64.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null, tint = palette.text, modifier = Modifier.size(40.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerChip(
                        label = stringResource(R.string.queue),
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        active = false,
                        palette = palette,
                        onClick = onOpenQueue
                    )
                    PlayerChip(
                        label = stringResource(R.string.equalizer),
                        icon = Icons.Filled.Tune,
                        active = false,
                        palette = palette,
                        onClick = { showEqualizer = true }
                    )
                    PlayerChip(
                        label = stringResource(R.string.visualizer),
                        icon = Icons.Filled.Equalizer,
                        active = showSpectrum,
                        palette = palette,
                        onClick = { spectrumShown = !spectrumShown }
                    )
                }

                Spacer(Modifier.weight(1f))

                val next = player.queue.getOrNull(player.index + 1)
                if (next != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.up_next) + " · ",
                            color = palette.textDim,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            next.title,
                            color = palette.text,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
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
