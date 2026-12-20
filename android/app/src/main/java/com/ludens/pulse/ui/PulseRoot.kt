package com.ludens.pulse.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.R
import com.ludens.pulse.playback.PlaybackViewModel
import com.ludens.pulse.ui.theme.Palette
import com.ludens.pulse.ui.theme.PulseTheme
import com.ludens.pulse.ui.theme.palette

@Composable
fun PulseRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as PulseApplication
    val settings = app.settings
    val player: PlaybackViewModel = viewModel()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showPlayer by rememberSaveable { mutableStateOf(settings.lastTrackId != null) }
    var showPlaylist by rememberSaveable { mutableStateOf(false) }

    val openRequest = app.openRequest
    LaunchedEffect(openRequest) {
        val uri = openRequest ?: return@LaunchedEffect
        app.consumeOpenRequest()
        player.playUri(uri, null)
        showPlayer = true
    }

    // Do not pause on ON_START: normal app resume must keep playing. A file-open
    // request already replaces the current playback in LaunchedEffect(openRequest).

    // If restoration fails, fall back to the library.
    LaunchedEffect(player.restoring, player.hasTrack) {
        if (showPlayer && !player.restoring && !player.hasTrack) {
            showPlayer = false
        }
    }

    // A hidden player must not reopen with a stale queue/playlist overlay.
    LaunchedEffect(showPlayer) {
        if (!showPlayer) {
            showPlaylist = false
        }
    }

    // The player and playlist are Compose overlays, not separate screens:
    // make the system back button close them instead of the whole app.
    BackHandler(enabled = showPlayer) {
        when {
            showPlaylist -> showPlaylist = false
            else -> showPlayer = false
        }
    }


    PulseTheme(settings.theme) {
        val palette = settings.theme.palette()

        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(palette) {
            (view.context as? android.app.Activity)?.window?.let { window ->
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
                val lightBackground = palette.bg.luminance() > 0.5f
                controller.isAppearanceLightStatusBars = lightBackground
                controller.isAppearanceLightNavigationBars = lightBackground
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = palette.bg.toArgb()
            }
            onDispose {}
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
        ) {
            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                bottomBar = {
                    Column(Modifier.navigationBarsPadding()) {
                        if (player.hasTrack) {
                            MiniPlayer(
                                player = player,
                                palette = palette,
                                onOpen = { showPlayer = true }
                            )
                        }
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                        ) {
                        NavigationBar(containerColor = palette.panel) {
                            val itemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.accent,
                                selectedTextColor = palette.accent,
                                indicatorColor = palette.panelLine,
                                unselectedIconColor = palette.textDim,
                                unselectedTextColor = palette.textDim,
                                disabledIconColor = palette.textDim.copy(alpha = 0.4f),
                                disabledTextColor = palette.textDim.copy(alpha = 0.4f)
                            )
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Filled.LibraryMusic, contentDescription = null) },
                                label = { Text(stringResource(R.string.library)) },
                                colors = itemColors
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = { Icon(Icons.Filled.PlaylistPlay, contentDescription = null) },
                                label = { Text(stringResource(R.string.playlists)) },
                                colors = itemColors
                            )
                            NavigationBarItem(
                                selected = showPlayer,
                                onClick = { if (player.hasTrack) showPlayer = true },
                                enabled = player.hasTrack,
                                icon = { Icon(Icons.Filled.PlayCircle, contentDescription = null) },
                                label = { Text(stringResource(R.string.player)) },
                                colors = itemColors
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                label = { Text(stringResource(R.string.settings)) },
                                colors = itemColors
                            )
                        }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.padding(padding).fillMaxSize()) {
                    when (tab) {
                        0 -> LibraryScreen(player)
                        1 -> PlaylistsScreen(player)
                        else -> SettingsScreen()
                    }
                }
            }

            UpdatePrompt()

            if (showPlayer && player.restoring) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(palette.bg, palette.bgBottom)))
                        .pointerInput(Unit) { detectTapGestures { } },
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }

            if (showPlayer && !player.restoring && player.hasTrack) {
                when {
                    showPlaylist -> PlaylistOverlay(
                        player = player,
                        palette = palette,
                        onClose = { showPlaylist = false }
                    )
                    else -> PlayerOverlay(
                        player = player,
                        palette = palette,
                        onClose = { showPlayer = false },
                        onOpenPlaylist = { showPlaylist = true }
                    )
                }
            }
        }
    }
}
