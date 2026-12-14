package com.ludens.pulse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Equalizer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ludens.pulse.R
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette

@Composable
fun PlayerOverlay(
    player: PlaybackViewModel,
    palette: Palette,
    onClose: () -> Unit,
    onOpenQueue: () -> Unit = {}
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
    ) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp).systemBarsPadding()) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenQueue) {
                            Icon(Icons.Filled.QueueMusic, contentDescription = stringResource(R.string.queue), tint = palette.textDim)
                        }
                        var showEqualizer by remember { mutableStateOf(false) }
                        IconButton(onClick = { showEqualizer = true }) {
                            Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.equalizer), tint = palette.textDim)
                        }
                        if (showEqualizer) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { showEqualizer = false },
                                title = { Text(stringResource(R.string.equalizer)) },
                                text = { EqualizerPanel(palette) },
                                confirmButton = {
                                    TextButton(onClick = { showEqualizer = false }) { Text(stringResource(R.string.close)) }
                                }
                            )
                        }
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = palette.text)
                    }
                }
            }

            item {
                var posterSpectrum by rememberSaveable { mutableStateOf(false) }
                val analyserActive by Spectrum.active.collectAsStateWithLifecycle()
                val showSpectrum = posterSpectrum && analyserActive

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { posterSpectrum = !posterSpectrum },
                    contentAlignment = Alignment.Center
                ) {
                    if (showSpectrum) {
                        Box(
                            modifier = Modifier
                                .size(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.panel.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            SpectrumBars(palette, Modifier.padding(horizontal = 10.dp).height(170.dp))
                        }
                    } else {
                        Artwork(uri = player.current?.artworkUri, size = 240.dp, corner = 16.dp)
                    }

                    // Small hint that the poster is tappable.
                    Icon(
                        imageVector = Icons.Filled.Equalizer,
                        contentDescription = null,
                        tint = palette.textDim.copy(alpha = 0.6f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                            .size(18.dp)
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        player.current?.title.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        player.current?.subtitle.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(10.dp))

                    Slider(
                        value = player.progress,
                        onValueChange = { player.seekTo(it) },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.panelLine
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(formatDuration(player.positionMs), color = palette.textDim, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "-" + formatDuration((player.durationMs - player.positionMs).coerceAtLeast(0)),
                            color = palette.textDim,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { player.previous() }) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = palette.text, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.size(18.dp))
                        FilledIconButton(onClick = { player.toggle() }, modifier = Modifier.size(72.dp)) {
                            Icon(
                                if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.size(18.dp))
                        IconButton(onClick = { player.next() }) {
                            Icon(Icons.Filled.SkipNext, contentDescription = null, tint = palette.text, modifier = Modifier.size(32.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.up_next),
                        color = palette.textDim,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start
                    )
                }
            }

            itemsIndexed(player.queue, key = { _, track -> track.id }) { index, track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { player.play(player.queue, index) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${index + 1}",
                        color = if (index == player.index) palette.accent else palette.textDim,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        track.title,
                        color = if (index == player.index) palette.accent else palette.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(formatDuration(track.durationMs), color = palette.textDim, style = MaterialTheme.typography.labelSmall)
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
