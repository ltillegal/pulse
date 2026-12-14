package com.ludens.pulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.ludens.pulse.data.AppTheme

data class Palette(
    val bg: Color,
    val bgBottom: Color,
    val panel: Color,
    val panelLine: Color,
    val text: Color,
    val textDim: Color,
    val accent: Color,
    val accent2: Color,
    val light: Boolean = false
)

fun AppTheme.palette(): Palette = when (this) {
    AppTheme.BLUE -> Palette(
        bg = Color(0xFF012D3A), bgBottom = Color(0xFF013746), panel = Color(0xFF014E68),
        panelLine = Color(0xFF0D6A86), text = Color(0xFFEAF8FB), textDim = Color(0xFFA9CDD8),
        accent = Color(0xFF7BEEFF), accent2 = Color(0xFFFFC46B)
    )
    AppTheme.DARK -> Palette(
        bg = Color(0xFF07080A), bgBottom = Color(0xFF0C0F14), panel = Color(0xFF0E1116),
        panelLine = Color(0xFF1F262F), text = Color(0xFFC3CCD6), textDim = Color(0xFF6E7884),
        accent = Color(0xFF5EE1CF), accent2 = Color(0xFFF0B45E)
    )
    AppTheme.LIGHT -> Palette(
        bg = Color(0xFFDFE6EA), bgBottom = Color(0xFFEEF3F6), panel = Color(0xFFF7F9FB),
        panelLine = Color(0xFF8EA2AC), text = Color(0xFF17262E), textDim = Color(0xFF4F626D),
        accent = Color(0xFF076B7F), accent2 = Color(0xFF8C5500), light = true
    )
    AppTheme.MAGENTA -> Palette(
        bg = Color(0xFF1A0A15), bgBottom = Color(0xFF240D1C), panel = Color(0xFF33132A),
        panelLine = Color(0xFF5A2448), text = Color(0xFFF6D9EA), textDim = Color(0xFFB07F9B),
        accent = Color(0xFFFF5FBF), accent2 = Color(0xFFFFC46B)
    )
    AppTheme.GREEN -> Palette(
        bg = Color(0xFF071A10), bgBottom = Color(0xFF0B2418), panel = Color(0xFF0F2E1F),
        panelLine = Color(0xFF1F5338), text = Color(0xFFD6F2E0), textDim = Color(0xFF7FAE94),
        accent = Color(0xFF4FE08A), accent2 = Color(0xFFFFD166)
    )
    AppTheme.RED -> Palette(
        bg = Color(0xFF1A0808), bgBottom = Color(0xFF260C0C), panel = Color(0xFF331111),
        panelLine = Color(0xFF5A2020), text = Color(0xFFF6DADA), textDim = Color(0xFFB08080),
        accent = Color(0xFFFF7A5C), accent2 = Color(0xFFFFC46B)
    )
    AppTheme.ORANGE -> Palette(
        bg = Color(0xFF1A0F05), bgBottom = Color(0xFF241507), panel = Color(0xFF33200C),
        panelLine = Color(0xFF5A3F1F), text = Color(0xFFF6E6D2), textDim = Color(0xFFB09072),
        accent = Color(0xFFFF9F43), accent2 = Color(0xFFFFD166)
    )
}

@Composable
fun PulseTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val palette = theme.palette()
    val scheme = if (palette.light) {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.bg,
            secondary = palette.accent2, background = palette.bg, onBackground = palette.text,
            surface = palette.panel, onSurface = palette.text, surfaceVariant = palette.panel,
            onSurfaceVariant = palette.textDim
        )
    } else {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.bg,
            secondary = palette.accent2, background = palette.bg, onBackground = palette.text,
            surface = palette.panel, onSurface = palette.text, surfaceVariant = palette.panel,
            onSurfaceVariant = palette.textDim
        )
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
        ),
        content = content
    )
}
