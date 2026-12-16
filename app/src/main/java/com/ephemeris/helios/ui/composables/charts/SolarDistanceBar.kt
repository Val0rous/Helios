package com.ephemeris.helios.ui.composables.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.utils.Charts
import java.time.ZonedDateTime

@Composable
fun SolarDistanceBar(
    distanceAu: Float,
    currentTime: ZonedDateTime,
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.surface,
) {
    val colorScheme = MaterialTheme.colorScheme

    // Earth's orbital extremes (~1.0000 ± 0.0167 AU: perihelion to aphelion)
    val minAu = 0.98329f
    val maxAu = 1.01671f
    val rangeAu = maxAu - minAu

    // Position fraction (0.0 = Perihelion, 0.5 = Mean 1.0000 AU, 1.0 = Aphelion)
    val fraction = ((distanceAu - minAu) / rangeAu).coerceIn(0f, 1f)

    // Perihelion Red -> symmetric neutral mean zone -> Aphelion Blue
    val nearColor = Color(0xFFD32F2F)
    val farColor = Color(0xFF0288D1)
    val neutralColor = lerp(colorScheme.surface, colorScheme.onSurfaceVariant, 0.34f)

    val sunIconDrawer = rememberChartIconDrawer(Charts.Sun.Daily.Elevation)
    val earthGlobeBitmap = rememberEarthGlobeBitmap(currentTime)

    Canvas(modifier = modifier.fillMaxSize()) {
        val borderWidth = 2.dp.toPx()
        val trackHeight = 8.dp.toPx()
        val outerTrackHeight = trackHeight + borderWidth * 2f
        val sunIconSize = 20.dp.toPx()
        val sunGap = 8.dp.toPx()
        val earthSize = 18.dp.toPx()
        val earthRadius = earthSize * (10f / 24f)
        val thumbCutoutRadius = earthRadius + 2.dp.toPx()

        val centerY = size.height / 2f
        val trackTop = centerY - trackHeight / 2f
        val outerTrackTop = centerY - outerTrackHeight / 2f
        val trackStart = sunIconSize + sunGap
        val trackWidth = (size.width - trackStart).coerceAtLeast(0f)

        // Bind gradient explicitly to [trackStart + borderWidth, size.width - borderWidth] so red and blue are 100% symmetrical
        val gradientBrush = Brush.horizontalGradient(
            0.00f to nearColor,
            0.18f to lerp(nearColor, neutralColor, 0.35f),
            0.38f to neutralColor,
            0.62f to neutralColor,
            0.82f to lerp(farColor, neutralColor, 0.35f),
            1.00f to farColor,
            startX = trackStart + borderWidth,
            endX = size.width - borderWidth,
        )

        // Draw Sun Icon at the left (Perihelion side)
        translate(left = 0f, top = centerY - sunIconSize / 2f) {
            sunIconDrawer(sunIconSize, false)
        }

        // 1. Always draw the outer capsule border + inset track so track width never wobbles across card tint changes
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(trackStart, outerTrackTop),
            size = Size(trackWidth, outerTrackHeight),
            cornerRadius = CornerRadius(outerTrackHeight / 2f),
        )
        drawRoundRect(
            brush = gradientBrush,
            topLeft = Offset(trackStart + borderWidth, trackTop),
            size = Size((trackWidth - borderWidth * 2f).coerceAtLeast(0f), trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f),
        )

        // 2. Reference tick at 1.0000 AU (mean Earth–Sun distance, 149.60 mln km)
        val meanFraction = ((1.0f - minAu) / rangeAu).coerceIn(0f, 1f)
        val thumbTravel = (trackWidth - thumbCutoutRadius * 2f).coerceAtLeast(0f)
        val meanX = trackStart + thumbCutoutRadius + (thumbTravel * meanFraction)
        val tickHalfH = 6.5.dp.toPx()
        drawLine(
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.50f),
            start = Offset(meanX, centerY - tickHalfH),
            end = Offset(meanX, centerY + tickHalfH),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // 3. Draw the rotating, seasonally-tilted Earth Indicator Thumb (inset so it never clips or hits the Sun)
        val thumbX = trackStart + thumbCutoutRadius + (thumbTravel * fraction)
        val thumbCenter = Offset(thumbX, centerY)

        // Surface cutout ring so the track breaks cleanly around Earth
        drawCircle(
            color = borderColor,
            radius = thumbCutoutRadius,
            center = thumbCenter,
        )

        drawEarthGlobe(
            center = thumbCenter,
            radius = earthRadius,
            globeBitmap = earthGlobeBitmap,
        )
    }
}
