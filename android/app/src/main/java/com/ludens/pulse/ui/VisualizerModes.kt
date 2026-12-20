package com.ludens.pulse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.R
import com.ludens.pulse.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/// Bar spectrum for the alternate visual mode. It deliberately has no genre
/// corridor: only the GENRE caption and the live bars.
@Composable
fun SpectrumBars(
    palette: Palette,
    genre: String,
    modeLabel: String? = "BARS",
    modifier: Modifier = Modifier
) {
    val state by Spectrum.state.collectAsStateWithLifecycle()

    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val left = 18.dp.toPx()
            val right = size.width - 18.dp.toPx()
            val top = 64.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            if (right <= left || bottom <= top) return@Canvas

            val values = if (state.active) state.bars else FloatArray(48)
            if (values.isEmpty()) return@Canvas
            val slot = (right - left) / values.size
            val barWidth = (slot * 0.62f).coerceAtLeast(1.5.dp.toPx())
            val radius = CornerRadius(barWidth / 2f)
            val minHeight = 2.dp.toPx()
            for (index in values.indices) {
                val value = values[index].coerceIn(0f, 1f)
                val barHeight = (value * (bottom - top)).coerceAtLeast(minHeight)
                val x = left + slot * index + (slot - barWidth) / 2f
                // Alternating cyan/amber bars echo the reference analyser views.
                val colour = if (index % 7 == 3) palette.accent2 else palette.accent
                drawRoundRect(
                    color = colour.copy(alpha = if (state.active) 0.92f else 0.28f),
                    topLeft = Offset(x, bottom - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius
                )
            }
        }

        Row(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(start = 18.dp, top = 16.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.genre).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = palette.textDim
            )
            Spacer(Modifier.width(8.dp))
            Text(
                genre.trim().ifEmpty { stringResource(R.string.unknown_genre) },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (modeLabel != null) {
                Text(
                    modeLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                    color = palette.textDim
                )
            }
        }
    }
}

/// Two moving-coil VU meters. The face/mechanics are a static drawn asset; only
/// the needles move, driven by per-channel RMS from the same PCM tap as the FFT.
/// Channel labels and calibration captions are intentionally omitted.
@Composable
fun VuVisualizer(
    palette: Palette,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val state by Spectrum.state.collectAsStateWithLifecycle()
    val leftDb = if (playing) state.vuLeftDb else -20f
    val rightDb = if (playing) state.vuRightDb else -20f

    BoxWithConstraints(modifier) {
        val gap = 10.dp
        val availableWidth = (maxWidth - gap) / 2f
        val naturalHeight = availableWidth * (400f / 430f)
        val unitHeight = minOf(maxHeight, naturalHeight).coerceAtLeast(1.dp)
        val unitWidth = unitHeight * (430f / 400f)

        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VuMeter(vuDb = leftDb, width = unitWidth, height = unitHeight)
            Spacer(Modifier.width(gap))
            VuMeter(vuDb = rightDb, width = unitWidth, height = unitHeight)
        }
    }
}

@Composable
private fun VuMeter(vuDb: Float, width: Dp, height: Dp) {
    val face = painterResource(R.drawable.vu_meter)
    Box(Modifier.size(width, height)) {
        Image(
            painter = face,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(Modifier.matchParentSize()) {
            val pivot = Offset(size.width * 0.5f, size.height * 0.57f)
            val radius = size.width * (154f / 430f)
            val radians = vuAngleDegrees(vuDb) * PI / 180.0
            val end = Offset(
                pivot.x + cos(radians).toFloat() * radius,
                pivot.y - sin(radians).toFloat() * radius
            )
            val stroke = (size.width * 0.0085f).coerceAtLeast(1.2.dp.toPx())
            // Soft shadow, then the dark needle.
            drawLine(
                color = Color(0x55000000),
                start = pivot + Offset(stroke * 0.4f, stroke * 0.7f),
                end = end + Offset(stroke * 0.4f, stroke * 0.7f),
                strokeWidth = stroke * 1.25f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xFF15120F),
                start = pivot,
                end = end,
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            // The small red hub is visible under the needle in the reference.
            drawCircle(Color(0xFFB01B17), radius = size.width * 0.020f, center = pivot)
            drawCircle(Color(0xFF5B0908), radius = size.width * 0.007f, center = pivot)
        }
    }
}

private val VU_VALUES = floatArrayOf(-20f, -10f, -7f, -5f, -3f, -2f, -1f, 0f, 1f, 2f, 3f)
private val VU_ANGLES = floatArrayOf(160f, 146f, 132f, 118f, 104f, 90f, 76f, 62f, 48f, 34f, 20f)

/// Maps a VU dB reading to the angle used by the dial artwork. The marks on the
/// face are evenly spaced, so the scale is interpolated between those marks.
private fun vuAngleDegrees(db: Float): Float {
    if (db <= VU_VALUES.first()) return VU_ANGLES.first()
    if (db >= VU_VALUES.last()) return VU_ANGLES.last()
    for (index in 1 until VU_VALUES.size) {
        if (db <= VU_VALUES[index]) {
            val span = VU_VALUES[index] - VU_VALUES[index - 1]
            val fraction = if (span <= 0f) 0f else (db - VU_VALUES[index - 1]) / span
            return VU_ANGLES[index - 1] + (VU_ANGLES[index] - VU_ANGLES[index - 1]) * fraction
        }
    }
    return VU_ANGLES.last()
}
