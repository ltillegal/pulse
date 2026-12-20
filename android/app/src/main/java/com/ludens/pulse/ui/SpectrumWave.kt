package com.ludens.pulse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.R
import com.ludens.pulse.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/// Smooth now-playing spectrum wave, styled after LudensScope's GENRES view:
/// the live FFT as a soft wave, with the selected genre's reference corridor
/// (p10-p90 band + median) drawn in amber when the genre tag matches a profile.
@Composable
fun SpectrumWave(
    palette: Palette,
    genre: String,
    curveInsideSleeve: Boolean = false,
    modeLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val state by Spectrum.state.collectAsStateWithLifecycle()
    val profile = GenreProfiles.indexOf(genre)

    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val left = 18.dp.toPx()
            val right = size.width - 18.dp.toPx()
            val top = 56.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            if (right <= left || bottom <= top) return@Canvas

            // Quiet grid, like the analyser views.
            for (fraction in floatArrayOf(0.25f, 0.5f, 0.75f)) {
                val y = top + (bottom - top) * fraction
                drawLine(
                    color = palette.textDim.copy(alpha = 0.08f),
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            if (state.active && state.bars.isNotEmpty()) {
                if (profile >= 0) {
                    drawGenreCorridor(palette, profile, state.anchorDb, left, top, right, bottom)
                }
                drawLiveWave(
                    palette, state.bars, left, top, right, bottom,
                    profile, state.anchorDb, curveInsideSleeve
                )
            } else {
                drawIdleWave(palette, left, top, right, bottom)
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

private data class CorridorPoint(val x: Float, val low: Offset, val high: Offset, val median: Offset)

private fun DrawScope.drawLiveWave(
    palette: Palette,
    bars: FloatArray,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    profileIndex: Int,
    anchorDb: Float,
    curveInsideSleeve: Boolean
) {
    if (bars.isEmpty()) return
    val count = bars.size
    val points = ArrayList<Offset>(count)
    val clampToSleeve = curveInsideSleeve &&
        profileIndex in GenreProfiles.names.indices && anchorDb > -80f
    for (index in 0 until count) {
        val value = bars[index].coerceIn(0f, 1f)
        val fraction = index.toFloat() / (count - 1).coerceAtLeast(1)
        val x = left + (right - left) * fraction
        var y = bottom - value * (bottom - top)
        if (clampToSleeve) {
            val band = corridorBandY(profileIndex, anchorDb, fraction, top, bottom)
            if (band != null) y = y.coerceIn(band.first, band.second)
        }
        points += Offset(x, y)
    }
    val wave = smoothPath(points)
    val fill = Path().apply {
        addPath(wave)
        lineTo(right, bottom)
        lineTo(left, bottom)
        close()
    }
    drawPath(
        path = fill,
        brush = Brush.verticalGradient(
            colors = listOf(palette.accent.copy(alpha = 0.28f), palette.accent.copy(alpha = 0.015f)),
            startY = top,
            endY = bottom
        )
    )
    val line = palette.accent
    drawPath(wave, line.copy(alpha = 0.14f), style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(wave, line.copy(alpha = 0.32f), style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(wave, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/// The genre corridor follows the live level (LudensScope GENRES style): its
/// anchor is the live mean over 100 Hz - 10 kHz, so the live curve sits inside it.
private fun DrawScope.drawGenreCorridor(
    palette: Palette,
    profileIndex: Int,
    anchorDb: Float,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float
) {
    if (profileIndex < 0 || profileIndex >= GenreProfiles.names.size) return
    val medianCurve = GenreProfiles.median[profileIndex]
    val lowCurve = GenreProfiles.low[profileIndex]
    val highCurve = GenreProfiles.high[profileIndex]

    val points = ArrayList<CorridorPoint>(GenreProfiles.POINTS)
    for (index in 0 until GenreProfiles.POINTS) {
        val hz = 20f * (20000f / 20f).pow(index.toFloat() / (GenreProfiles.POINTS - 1))
        if (hz > 16000f) break
        val fraction = (ln(hz / 20f) / ln(16000f / 20f)).coerceIn(0f, 1f)
        val x = left + (right - left) * fraction
        val tilt = 1f + fraction * 0.8f
        fun y(db: Float): Float {
            val normalized = ((db + anchorDb + 60f) / 60f).coerceIn(0f, 1f)
            val value = (normalized * tilt).coerceIn(0f, 1f)
            return bottom - value * (bottom - top)
        }
        points += CorridorPoint(
            x = x,
            low = Offset(x, y(lowCurve[index])),
            high = Offset(x, y(highCurve[index])),
            median = Offset(x, y(medianCurve[index]))
        )
    }
    if (points.size < 2) return

    val band = Path().apply {
        moveTo(points.first().x, points.first().high.y)
        for (index in 1 until points.size) {
            val previous = points[index - 1].high
            val current = points[index].high
            val midX = (previous.x + current.x) / 2f
            val midY = (previous.y + current.y) / 2f
            quadraticBezierTo(previous.x, previous.y, midX, midY)
        }
        lineTo(points.last().x, points.last().high.y)
        for (index in points.indices.reversed()) {
            val point = points[index]
            lineTo(point.x, point.low.y)
        }
        close()
    }
    drawPath(
        band,
        brush = Brush.verticalGradient(
            colors = listOf(palette.accent2.copy(alpha = 0.13f), palette.accent2.copy(alpha = 0.015f)),
            startY = top,
            endY = bottom
        )
    )
    drawPath(band, palette.accent2.copy(alpha = 0.22f), style = Stroke(width = 0.9.dp.toPx()))

    val median = smoothPath(points.map { it.median })
    drawPath(median, palette.accent2.copy(alpha = 0.85f), style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawIdleWave(
    palette: Palette,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float
) {
    val points = ArrayList<Offset>(49)
    for (index in 0..48) {
        val fraction = index / 48f
        val value = (0.42f + 0.18f * sin(fraction * PI.toFloat() * 3.2f) + 0.07f * sin(fraction * PI.toFloat() * 8f + 0.8f))
            .coerceIn(0f, 1f)
        points += Offset(left + (right - left) * fraction, bottom - value * (bottom - top))
    }
    val wave = smoothPath(points)
    val fill = Path().apply {
        addPath(wave)
        lineTo(right, bottom)
        lineTo(left, bottom)
        close()
    }
    drawPath(
        path = fill,
        brush = Brush.verticalGradient(
            colors = listOf(palette.accent.copy(alpha = 0.10f), palette.accent.copy(alpha = 0.0f)),
            startY = top,
            endY = bottom
        )
    )
    drawPath(wave, palette.accent.copy(alpha = 0.35f), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/// Screen-space vertical band of the genre corridor at a horizontal fraction.
/// Used by the optional strict "curve inside sleeve" mode.
private fun DrawScope.corridorBandY(
    profileIndex: Int,
    anchorDb: Float,
    fraction: Float,
    top: Float,
    bottom: Float
): Pair<Float, Float>? {
    if (profileIndex !in GenreProfiles.names.indices) return null
    val position = fraction * (ln(16000f / 20f) / ln(20000f / 20f)) * (GenreProfiles.POINTS - 1)
    val i0 = position.toInt().coerceIn(0, GenreProfiles.POINTS - 1)
    val i1 = (i0 + 1).coerceAtMost(GenreProfiles.POINTS - 1)
    val t = (position - i0).coerceIn(0f, 1f)
    fun sample(curve: FloatArray): Float = curve[i0] * (1f - t) + curve[i1] * t
    val tilt = 1f + fraction * 0.8f
    fun y(db: Float): Float {
        val normalized = ((db + anchorDb + 60f) / 60f).coerceIn(0f, 1f)
        val value = (normalized * tilt).coerceIn(0f, 1f)
        return bottom - value * (bottom - top)
    }
    // high dB curve is higher on screen than the low curve
    return y(sample(GenreProfiles.high[profileIndex])) to y(sample(GenreProfiles.low[profileIndex]))
}

private fun smoothPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    if (points.size < 3) {
        for (index in 1 until points.size) path.lineTo(points[index].x, points[index].y)
        return path
    }
    for (index in 1 until points.size - 1) {
        val point = points[index]
        val next = points[index + 1]
        val mid = Offset((point.x + next.x) / 2f, (point.y + next.y) / 2f)
        path.quadraticBezierTo(point.x, point.y, mid.x, mid.y)
    }
    val last = points.last()
    path.lineTo(last.x, last.y)
    return path
}
