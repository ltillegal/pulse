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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.AppTheme
import com.ludens.pulse.ui.theme.palette
import java.util.Locale

private val languageOptions = listOf("system", "en", "ru")

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val settings = app.settings
    val palette = settings.theme.palette()

    val tracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())

    LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            SectionTitle(stringResource(R.string.theme), palette.textDim)
        }
        item {
            Column {
                AppTheme.entries.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { theme ->
                            ThemeSwatch(
                                theme = theme,
                                selected = settings.theme == theme,
                                modifier = Modifier.weight(1f)
                            ) { settings.selectTheme(theme) }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.language), palette.textDim)
        }
        items(languageOptions.size) { index ->
            val tag = languageOptions[index]
            val label = when (tag) {
                "system" -> stringResource(R.string.system)
                "en" -> "English"
                else -> "Русский"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { settings.selectLanguage(tag) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = settings.language == tag, onClick = { settings.selectLanguage(tag) })
                Spacer(Modifier.width(8.dp))
                Text(label, color = palette.text)
            }
        }

        item {
            SectionTitle(stringResource(R.string.storage), palette.textDim)
        }
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(R.string.tracks), color = palette.text, modifier = Modifier.weight(1f))
                Text(tracks.size.toString(), color = palette.textDim)
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(R.string.playlists), color = palette.text, modifier = Modifier.weight(1f))
                Text(playlists.size.toString(), color = palette.textDim)
            }
        }

        item {
            SectionTitle(stringResource(R.string.about), palette.textDim)
        }
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(R.string.version), color = palette.text, modifier = Modifier.weight(1f))
                Text(versionName(app), color = palette.textDim)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SectionTitle(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = Modifier.padding(top = 16.dp, bottom = 10.dp)
    )
}

@Composable
private fun ThemeSwatch(theme: AppTheme, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = theme.palette()
    Column(modifier = modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(palette.bg, palette.panel))),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = palette.accent)
            }
        }
        Text(
            theme.label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textDim,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun versionName(app: PulseApplication): String = runCatching {
    app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "1.0"
}.getOrDefault("1.0")
