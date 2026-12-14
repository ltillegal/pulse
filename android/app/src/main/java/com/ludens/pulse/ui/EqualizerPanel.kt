package com.ludens.pulse.ui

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
import androidx.compose.material3.Slider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
                Slider(
                    value = level.toFloat(),
                    onValueChange = { EqualizerManager.setBand(index, it.toInt().toShort()) },
                    valueRange = state.minLevel.toFloat()..state.maxLevel.toFloat(),
                    enabled = state.enabled,
                    modifier = Modifier.weight(1f)
                )
                Text("${level / 100}", color = palette.textDim, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(40.dp))
            }
        }
    }
}
