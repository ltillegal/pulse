package com.ludens.pulse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ludens.pulse.R
import com.ludens.pulse.ui.theme.Palette

/// Shared cassette-deck faceplate used by both the Now Playing screen and the
/// full-screen Playlist.
@Composable
internal fun TapeDeckFrame(
    palette: Palette,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.panelLine.copy(alpha = 0.30f),
                        palette.panel.copy(alpha = 0.55f)
                    )
                )
            )
            .border(1.dp, palette.panelLine.copy(alpha = 0.50f), shape)
            .padding(horizontal = 7.dp, vertical = 6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                (stringResource(R.string.app_name) + " · TAPE DECK").uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                color = palette.textDim,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) palette.accent else palette.textDim.copy(alpha = 0.35f))
            )
        }
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}

@Composable
internal fun DeckKey(
    modifier: Modifier,
    label: String,
    icon: ImageVector,
    contentDescription: String?,
    palette: Palette,
    active: Boolean = false,
    fontSizeSp: Float = 8f,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(9.dp)
    val brush = if (active) {
        Brush.verticalGradient(listOf(palette.accent, palette.accent.copy(alpha = 0.78f)))
    } else {
        Brush.verticalGradient(
            listOf(
                palette.panelLine.copy(alpha = 0.80f),
                palette.panel.copy(alpha = 0.98f)
            )
        )
    }
    val content = if (active) palette.bg else palette.text
    Box(
        modifier = modifier
            .height(70.dp)
            .shadow(3.dp, shape)
            .clip(shape)
            .background(brush)
            .border(
                1.dp,
                if (active) palette.accent else palette.panelLine.copy(alpha = 0.65f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = content,
                modifier = Modifier.size(22.dp)
            )
            Text(
                label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = 10.sp,
                    letterSpacing = 0.4.sp
                ),
                color = content,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
