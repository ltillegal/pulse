package com.ludens.pulse.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ludens.pulse.data.TrackEntity
import com.ludens.pulse.ui.theme.Palette

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: TrackEntity,
    palette: Palette,
    selected: Boolean? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(palette.panel.copy(alpha = 0.55f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
            Spacer(Modifier.width(8.dp))
        }
        Artwork(uri = track.artworkUri, size = 48.dp, corner = 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
            Text(trackMeta(track), color = palette.textDim, maxLines = 1,
                style = MaterialTheme.typography.labelSmall)
        }
        Text(formatDuration(track.durationMs), color = palette.textDim, style = MaterialTheme.typography.labelSmall)
    }
}

fun formatQuality(track: TrackEntity): String {
    val rate = track.sampleRate
    val bits = track.bitsPerSample
    return when {
        track.format == "flac" && rate > 0 && bits > 0 -> "flac ${bits}/${rate / 1000}"
        track.format.isNotBlank() -> track.format
        else -> ""
    }
}

fun trackMeta(track: TrackEntity): String {
    val quality = formatQuality(track)
    return if (quality.isBlank()) formatDuration(track.durationMs)
    else "${formatDuration(track.durationMs)} | $quality"
}
