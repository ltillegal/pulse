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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.data.AppTheme
import com.ludens.pulse.data.FullPricing
import com.ludens.pulse.data.TagEncoding
import com.ludens.pulse.data.UpdateCenter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import com.ludens.pulse.ui.theme.palette
import java.util.Locale

import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

private const val DONATE_URL =
    "https://www.paypal.com/donate/?business=0eskimo0%40gmail.com&item_name=OndaPlayer&currency_code=EUR&amount=2"

private val languageOptions = listOf("system", "en", "ru", "fa", "es", "pt", "zh", "pl", "uk", "hi")

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val settings = app.settings
    val palette = settings.theme.palette()

    val tracks by app.database.dao().tracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by app.database.dao().playlists().collectAsStateWithLifecycle(initialValue = emptyList())
    val updateState by UpdateCenter.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var reindexing by remember { mutableStateOf(false) }
    var reindexError by remember { mutableStateOf(false) }
    var showFullDialog by remember { mutableStateOf(false) }
    var fullEmailInput by remember { mutableStateOf("") }
    var fullCodeInput by remember { mutableStateOf("") }
    var fullError by remember { mutableStateOf(false) }

    fun rescanForEncoding(option: TagEncoding) {
        if (settings.tagEncoding == option.id || reindexing) return
        settings.selectTagEncoding(option)
        scope.launch {
            reindexing = true
            reindexError = false
            val count = runCatching { app.scanner.scan() }.getOrNull()
            if (count == null) {
                reindexError = true
            } else {
                runCatching { app.scanner.extractMissingArtwork() }
            }
            reindexing = false
        }
    }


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
                "ru" -> "Русский"
                "fa" -> "فارسی"
                "es" -> "Español"
                "pt" -> "Português"
                "zh" -> "中文"
                "pl" -> "Polski"
                "uk" -> "Українська"
                "hi" -> "हिन्दी"
                else -> tag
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
            SectionTitle(stringResource(R.string.tag_encoding), palette.textDim)
        }
        items(TagEncoding.entries.size) { index ->
            val option = TagEncoding.entries[index]
            val selected = settings.tagEncoding == option.id
            val label = when (option) {
                TagEncoding.AUTO -> stringResource(R.string.encoding_auto)
                TagEncoding.UTF8 -> stringResource(R.string.encoding_utf8)
                TagEncoding.CP1251 -> stringResource(R.string.encoding_cp1251)
                TagEncoding.KOI8R -> stringResource(R.string.encoding_koi8r)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { rescanForEncoding(option) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected, onClick = { rescanForEncoding(option) })
                Spacer(Modifier.width(8.dp))
                Text(label, color = palette.text, modifier = Modifier.weight(1f))
                if (reindexing && selected) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }
        }
        item {
            val hint = when {
                reindexing -> stringResource(R.string.reindexing)
                reindexError -> stringResource(R.string.update_failed)
                else -> stringResource(R.string.encoding_hint)
            }
            Text(hint, color = palette.textDim, style = MaterialTheme.typography.labelSmall)
        }

        item {
            SectionTitle(stringResource(R.string.storage), palette.textDim)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            item {
                var granted by remember { mutableStateOf(android.os.Environment.isExternalStorageManager()) }
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            granted = android.os.Environment.isExternalStorageManager()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.all_files), color = palette.text)
                        Text(
                            if (granted) stringResource(R.string.all_files_granted) else stringResource(R.string.all_files_needed),
                            color = palette.textDim,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (!granted) {
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        android.net.Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        }) { Text(stringResource(R.string.grant), color = palette.accent) }
                    }
                }
            }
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
            SectionTitle(stringResource(R.string.full), palette.textDim)
        }
        item {
            if (settings.fullActive) {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(stringResource(R.string.full_active), color = palette.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        settings.fullEmail,
                        color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(stringResource(R.string.full_description), color = palette.textDim)
                    if (FullPricing.isHoliday()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.full_holiday, FullPricing.REGULAR_EUR),
                            color = palette.accent2,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(FullPricing.buyUrl()))
                            )
                        }
                    }) {
                        Text(stringResource(R.string.buy_full, FullPricing.priceEur()))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.full_buy_hint, FullPricing.CONTACT_EMAIL),
                        color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(Modifier.height(2.dp))
                    TextButton(onClick = { showFullDialog = true }) {
                        Text(stringResource(R.string.unlock_full), color = palette.accent)
                    }
                }
            }
        }
        if (settings.fullActive) {
        item {
            SectionTitle(stringResource(R.string.equalizer), palette.textDim)
        }
        item {
            EqualizerPanel(palette)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.replaygain), color = palette.text)
                    Text(stringResource(R.string.replaygain_hint), color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = settings.replayGain, onCheckedChange = { settings.selectReplayGain(it) })
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.crossfade), color = palette.text)
                    Text(stringResource(R.string.crossfade_hint), color = palette.textDim,
                        style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = settings.crossfade, onCheckedChange = { settings.selectCrossfade(it) })
            }
        }
        if (settings.crossfade) {
            items(listOf(1500, 3000, 6000)) { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { settings.selectCrossfadeMs(option) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.crossfadeMs == option,
                        onClick = { settings.selectCrossfadeMs(option) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.crossfade_seconds, option / 1000), color = palette.text)
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.visual), palette.textDim)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.sleeve_on_track),
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.sleeveOnTrack,
                    onCheckedChange = { settings.selectSleeveOnTrack(it) }
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.curve_inside_sleeve),
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.curveInsideSleeve,
                    onCheckedChange = { settings.selectCurveInsideSleeve(it) }
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.lookup_genre_online),
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.lookupGenreOnline,
                    onCheckedChange = { settings.selectLookupGenreOnline(it) }
                )
            }
        }
        }
        item {
            SectionTitle(stringResource(R.string.updates), palette.textDim)
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.version), color = palette.text, modifier = Modifier.weight(1f))
                    Text(versionName(app), color = palette.textDim)
                }

                val status = when (val state = updateState) {
                    is UpdateCenter.State.Available -> stringResource(R.string.update_available, state.info.versionName)
                    UpdateCenter.State.UpToDate -> stringResource(R.string.up_to_date)
                    UpdateCenter.State.Checking -> stringResource(R.string.checking)
                    UpdateCenter.State.Downloading -> stringResource(R.string.downloading)
                    is UpdateCenter.State.Failed -> when (state.message) {
                        "download" -> stringResource(R.string.download_failed)
                        "signature" -> stringResource(R.string.update_failed)
                        else -> stringResource(R.string.update_failed)
                    }
                    else -> ""
                }
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(status, color = palette.textDim, style = MaterialTheme.typography.labelSmall)
                }

                Spacer(Modifier.height(10.dp))
                val available = updateState as? UpdateCenter.State.Available
                if (available != null) {
                    Button(onClick = {
                        if (!UpdateCenter.canInstall(context)) {
                            UpdateCenter.requestInstallPermission(context)
                            Toast.makeText(context, context.getString(R.string.install_permission), Toast.LENGTH_LONG).show()
                        } else {
                            scope.launch { UpdateCenter.downloadAndInstall(context, available.info) }
                        }
                    }) {
                        Text(stringResource(R.string.update_button))
                    }
                } else {
                    Button(
                        onClick = { scope.launch { UpdateCenter.check(force = true) } },
                        enabled = updateState != UpdateCenter.State.Checking && updateState != UpdateCenter.State.Downloading
                    ) {
                        Text(stringResource(R.string.check_updates))
                    }
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.support), palette.textDim)
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DONATE_URL)))
                        }
                    }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = palette.accent2,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.donate),
                    color = palette.accent,
                    modifier = Modifier.weight(1f)
                )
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

    if (showFullDialog) {
        AlertDialog(
            onDismissRequest = { showFullDialog = false },
            title = { Text(stringResource(R.string.unlock_full)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = fullEmailInput,
                        onValueChange = { fullEmailInput = it; fullError = false },
                        label = { Text(stringResource(R.string.full_email)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = fullCodeInput,
                        onValueChange = { fullCodeInput = it; fullError = false },
                        label = { Text(stringResource(R.string.full_code)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (fullError) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.full_invalid),
                            color = palette.accent2,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (settings.unlockFull(fullEmailInput, fullCodeInput)) {
                        showFullDialog = false
                        fullError = false
                        fullEmailInput = ""
                        fullCodeInput = ""
                    } else {
                        fullError = true
                    }
                }) {
                    Text(stringResource(R.string.unlock), color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullDialog = false }) {
                    Text(stringResource(R.string.cancel), color = palette.textDim)
                }
            }
        )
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
