package com.ludens.pulse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.R
import com.ludens.pulse.playback.EqualizerManager
import com.ludens.pulse.ui.theme.Palette

@Composable
fun EqualizerPanel(palette: Palette) {
    val state by EqualizerManager.state.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }

    if (!state.available) {
        Text(stringResource(R.string.eq_unavailable), color = palette.textDim,
            style = MaterialTheme.typography.bodySmall)
        return
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.equalizer), color = palette.text,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = state.enabled, onCheckedChange = { EqualizerManager.setEnabled(it) })
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = { menuOpen = true }, enabled = state.enabled) {
                Text(state.presets.getOrNull(state.preset) ?: stringResource(R.string.equalizer))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                state.presets.forEachIndexed { index, name ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            EqualizerManager.usePreset(index)
                            menuOpen = false
                        }
                    )
                }
            }
            TextButton(onClick = { EqualizerManager.reset() }, enabled = state.enabled) {
                Text(stringResource(R.string.eq_reset), color = palette.textDim)
            }
        }

        state.levels.forEachIndexed { index, level ->
            val center = state.centersHz.getOrNull(index) ?: 0
            val label = if (center >= 1000) "${center / 1000} kHz" else "$center Hz"
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = palette.textDim, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(64.dp))
                EqSlider(
                    value = level.toInt(),
                    min = state.minLevel.toInt(),
                    max = state.maxLevel.toInt(),
                    enabled = state.enabled,
                    palette = palette,
                    onChange = { EqualizerManager.setBand(index, it.toShort()) },
                    modifier = Modifier.weight(1f)
                )
                Text("${level / 100}", color = palette.textDim, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(40.dp))
            }
        }
    }
}

/// Thin band slider with a small thumb and a centre (0 dB) tick, matching the seek bar.
@Composable
private fun EqSlider(
    value: Int,
    min: Int,
    max: Int,
    enabled: Boolean,
    palette: Palette,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val span = (max - min).coerceAtLeast(1)
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = (drag ?: ((value - min).toFloat() / span)).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val f = (offset.x / size.width).coerceIn(0f, 1f)
                    onChange((min + f * span).toInt())
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val f = (offset.x / size.width).coerceIn(0f, 1f)
                        drag = f
                        onChange((min + f * span).toInt())
                    },
                    onDragEnd = { drag = null },
                    onDragCancel = { drag = null }
                ) { change, _ ->
                    val f = (change.position.x / size.width).coerceIn(0f, 1f)
                    drag = f
                    onChange((min + f * span).toInt())
                }
            }
    ) {
        val alpha = if (enabled) 1f else 0.35f
        val y = size.height / 2f
        val radius = 4.5.dp.toPx()
        val trackHeight = 2.dp.toPx()
        val start = radius
        val end = size.width - radius
        val x = start + (end - start) * fraction
        val zero = start + (end - start) * ((0 - min).toFloat() / span).coerceIn(0f, 1f)

        drawRoundRect(
            color = palette.panelLine.copy(alpha = 0.55f * alpha),
            topLeft = Offset(start, y - trackHeight / 2),
            size = Size(end - start, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2)
        )
        drawLine(
            color = palette.textDim.copy(alpha = 0.45f * alpha),
            start = Offset(zero, y - 5.dp.toPx()),
            end = Offset(zero, y + 5.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )
        drawRoundRect(
            color = palette.accent.copy(alpha = alpha),
            topLeft = Offset(minOf(zero, x), y - trackHeight / 2),
            size = Size(abs(x - zero), trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2)
        )
        drawCircle(color = palette.accent.copy(alpha = alpha), radius = radius, center = Offset(x, y))
    }
}
