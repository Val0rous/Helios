package com.ephemeris.helios.ui.composables.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalEclipseEvent
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipseType
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipseType
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared contact marker projected onto daily elevation/trajectory charts, the Azimuth Map,
 * Ground View, and AR Sky View.
 */
data class EclipseContactMarker(
    val label: String,
    val instantUtc: Instant,
    /** Elapsed hour in `[0, 24]` on the displayed local date (or `null` if on an adjacent day). */
    val elapsedHourOnDate: Float?,
    val azimuthDeg: Double,
    val altitudeDeg: Double,
    val isAboveHorizon: Boolean,
    val isPeak: Boolean,
    val isCoreContact: Boolean,
    val isSolar: Boolean,
)

/**
 * Extracts ordered local contact markers (`C1/C2/Max/C3/C4` or `P1/U1/U2/Max/U3/U4/P4`) for
 * [event], mapping each contact onto the displayed [localDate] in [zoneId].
 */
fun buildEclipseContactMarkers(
    event: LocalEclipseEvent?,
    zoneId: ZoneId,
    localDate: LocalDate,
): List<EclipseContactMarker> {
    if (event == null || event.visibility == EclipseEphemeris.LocalVisibility.NONE) {
        return emptyList()
    }
    val timeline = LocalDayTimeline(localDate, zoneId)
    val dayStart = timeline.startInstant
    val dayEnd = timeline.endInstant

    fun elapsedHourOrNull(instant: Instant): Float? {
        if (instant.isBefore(dayStart) || instant.isAfter(dayEnd)) return null
        val elapsedHours = java.time.Duration.between(dayStart, instant).toMillis() / 3_600_000.0
        val wallHour = timeline.elapsedHourToWallClockHour(elapsedHours).toFloat()
        return if (wallHour in 0f..24f) wallHour else null
    }

    val out = mutableListOf<EclipseContactMarker>()
    fun add(
        label: String,
        contact: EclipseEphemeris.EclipseContact?,
        isPeak: Boolean = false,
        isCore: Boolean = false,
        isSolar: Boolean,
    ) {
        if (contact == null) return
        out.add(
            EclipseContactMarker(
                label = label,
                instantUtc = contact.instantUtc,
                elapsedHourOnDate = elapsedHourOrNull(contact.instantUtc),
                azimuthDeg = contact.azimuthDeg,
                altitudeDeg = contact.altitudeDeg,
                isAboveHorizon = contact.isAboveHorizon,
                isPeak = isPeak,
                isCoreContact = isCore,
                isSolar = isSolar,
            ),
        )
    }

    when (event) {
        is LocalEclipseEvent.Solar -> {
            val d = event.details
            add("C1", d.c1, isSolar = true)
            add("C2", d.c2, isCore = true, isSolar = true)
            add("Max", d.maxEclipse, isPeak = true, isCore = true, isSolar = true)
            add("C3", d.c3, isCore = true, isSolar = true)
            add("C4", d.c4, isSolar = true)
        }

        is LocalEclipseEvent.Lunar -> {
            val d = event.details
            add("P1", d.p1, isSolar = false)
            add("U1", d.u1, isSolar = false)
            add("U2", d.u2, isCore = true, isSolar = false)
            add("Max", d.maxEclipse, isPeak = true, isCore = true, isSolar = false)
            add("U3", d.u3, isCore = true, isSolar = false)
            add("U4", d.u4, isSolar = false)
            add("P4", d.p4, isSolar = false)
        }
    }
    return out
}

/**
 * Renders an orientation-accurate eclipsed Sun disc (partial crescent, annular "ring of fire",
 * or total solar eclipse with pearly corona & subtle streamers) centered at [center].
 */
fun DrawScope.drawEclipsedSunDisc(
    center: Offset,
    radiusPx: Float,
    solarState: InstantEclipseState.Solar,
    isDimmed: Boolean = false,
    skyBackingColor: Color = Color(0xFF0A0F1D),
    drawCorona: Boolean = true,
) {
    if (radiusPx <= 0.5f) return
    val alpha = if (isDimmed) 0.45f else 1f
    val isTotal = solarState.phase == SolarEclipsePhase.TOTAL
    val isAnnular = solarState.phase == SolarEclipsePhase.ANNULAR
    val obscuration = solarState.obscuration.toFloat().coerceIn(0f, 1f)

    // 1. Solar corona (totality) or photosphere glow (partial/annular)
    if (drawCorona && !isDimmed) {
        if (isTotal) {
            val coronaOuter = radiusPx * 2.75f
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to Color.White.copy(alpha = 0.92f),
                    0.36f to Color(0xFFEAF2FF).copy(alpha = 0.65f),
                    0.58f to Color(0xFFBFD7FF).copy(alpha = 0.28f),
                    1.00f to Color.Transparent,
                    center = center,
                    radius = coronaOuter,
                ),
                radius = coronaOuter,
                center = center,
            )
            // Soft equatorial coronal streamers
            for (k in 0 until 6) {
                val angleRad = (k * 60.0 + 18.0) * PI / 180.0
                val len = radiusPx * if (k % 2 == 0) 2.55f else 1.85f
                val end = Offset(
                    x = center.x + (cos(angleRad) * len).toFloat(),
                    y = center.y + (sin(angleRad) * len).toFloat(),
                )
                drawLine(
                    brush = Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.48f),
                        1f to Color.Transparent,
                        start = center,
                        end = end,
                    ),
                    start = center,
                    end = end,
                    strokeWidth = radiusPx * 0.28f,
                    cap = StrokeCap.Round,
                )
            }
        } else {
            val glowScale = 1.65f + 0.45f * (1f - obscuration)
            val glowColor = if (isAnnular) Color(0xFFFFB74D) else Color(0xFFFFD54F)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to glowColor.copy(alpha = (0.48f * (1f - 0.55f * obscuration)).coerceAtLeast(0.18f)),
                    1f to Color.Transparent,
                    center = center,
                    radius = radiusPx * glowScale,
                ),
                radius = radiusPx * glowScale,
                center = center,
            )
        }
    }

    // 2. Solar photosphere disc
    val sunColor = if (isTotal) Color(0xFFFFF8E1) else Color(0xFFFFCA28)
    val sunInnerColor = Color(0xFFFFF9C4)
    drawCircle(
        brush = Brush.radialGradient(
            0f to sunInnerColor.copy(alpha = alpha),
            0.78f to sunColor.copy(alpha = alpha),
            1f to Color(0xFFFF9800).copy(alpha = alpha),
            center = center,
            radius = radiusPx,
        ),
        radius = radiusPx,
        center = center,
    )

    // 3. Occulting Moon silhouette at exact local zenith angle (0°=up, +90°=left CCW from Zenith)
    val zenithRad = Math.toRadians(solarState.zenithAngleDeg)
    val sepPx = (solarState.separationInSolarRadii * radiusPx).toFloat()
    val moonRadiusPx = (solarState.moonToSunRadiusRatio.coerceIn(0.85, 1.15) * radiusPx).toFloat()
    val moonCenter = Offset(
        x = center.x - (sin(zenithRad) * sepPx).toFloat(),
        y = center.y - (cos(zenithRad) * sepPx).toFloat(),
    )

    if (isTotal) {
        // Chromospheric rose-pearl rim just around the occulted solar limb
        drawCircle(
            color = Color(0xFFFFC1E3).copy(alpha = 0.55f * alpha),
            radius = radiusPx * 1.03f,
            center = center,
            style = Stroke(width = (radiusPx * 0.10f).coerceAtLeast(1f)),
        )
        drawCircle(
            color = Color(0xFF070B14).copy(alpha = alpha),
            radius = moonRadiusPx,
            center = moonCenter,
        )
    } else {
        // Clip the dark lunar bite cleanly to the Sun's disc so it never draws a floating black ball over sky/AR
        val sunClip = Path().apply {
            addOval(
                Rect(
                    left = center.x - radiusPx,
                    top = center.y - radiusPx,
                    right = center.x + radiusPx,
                    bottom = center.y + radiusPx,
                ),
            )
        }
        clipPath(sunClip) {
            drawCircle(
                color = skyBackingColor.copy(alpha = 0.94f * alpha),
                radius = moonRadiusPx,
                center = moonCenter,
            )
        }
        // Subtle crisp crescent / ring-of-fire rim
        drawCircle(
            color = Color(0xFFFFE082).copy(alpha = 0.50f * alpha),
            radius = radiusPx,
            center = center,
            style = Stroke(width = (radiusPx * 0.06f).coerceAtLeast(0.8f)),
        )
    }
}

/**
 * Renders an orientation-accurate eclipsed Moon disc showing Earth's penumbra, dark umbra,
 * and coppery-red Blood Moon illumination centered at [center].
 */
fun DrawScope.drawEclipsedMoonDisc(
    center: Offset,
    radiusPx: Float,
    lunarState: InstantEclipseState.Lunar,
    isDimmed: Boolean = false,
    drawBloodGlow: Boolean = true,
) {
    if (radiusPx <= 0.5f) return
    val alpha = if (isDimmed) 0.45f else 1f
    val blood = lunarState.bloodMoonIntensity.toFloat().coerceIn(0f, 1f)
    val isTotal = lunarState.phase == LunarEclipsePhase.TOTAL

    // Soft coppery atmospheric glow around a deeply eclipsed Blood Moon
    if (drawBloodGlow && !isDimmed && blood > 0.08f) {
        val glowR = radiusPx * (1.55f + 0.65f * blood)
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color(0xFFD84315).copy(alpha = 0.46f * blood),
                0.55f to Color(0xFF8E1D0C).copy(alpha = 0.22f * blood),
                1f to Color.Transparent,
                center = center,
                radius = glowR,
            ),
            radius = glowR,
            center = center,
        )
    }

    // 1. Base Full Moon disc (all lunar eclipses happen at Full Moon)
    val baseLight = Color(0xFFE9EEF7).copy(alpha = alpha)
    val baseEdge = Color(0xFFC5D0E0).copy(alpha = alpha)
    drawCircle(
        brush = Brush.radialGradient(
            0f to baseLight,
            0.82f to baseEdge,
            1f to Color(0xFF9AA8BE).copy(alpha = alpha),
            center = center,
            radius = radiusPx,
        ),
        radius = radiusPx,
        center = center,
    )

    // 2. Project Earth's penumbra & umbra clipped strictly to the Moon's circular disc
    val zenithRad = Math.toRadians(lunarState.shadowZenithAngleDeg)
    val sepPx = (lunarState.shadowDistanceInLunarRadii * radiusPx).toFloat()
    val umbraR = (lunarState.umbraRadiusInLunarRadii * radiusPx).toFloat().coerceAtLeast(radiusPx * 1.2f)
    val penumbraR = (lunarState.penumbraRadiusInLunarRadii * radiusPx).toFloat().coerceAtLeast(umbraR * 1.3f)
    val shadowCenter = Offset(
        x = center.x - (sin(zenithRad) * sepPx).toFloat(),
        y = center.y - (cos(zenithRad) * sepPx).toFloat(),
    )

    val moonClip = Path().apply {
        addOval(
            Rect(
                left = center.x - radiusPx,
                top = center.y - radiusPx,
                right = center.x + radiusPx,
                bottom = center.y + radiusPx,
            ),
        )
    }
    clipPath(moonClip) {
        // Penumbral dusk shading
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color(0xFF4A2A1C).copy(alpha = 0.56f * alpha),
                0.58f to Color(0xFF3A241A).copy(alpha = 0.34f * alpha),
                1.00f to Color.Transparent,
                center = shadowCenter,
                radius = penumbraR,
            ),
            radius = penumbraR,
            center = shadowCenter,
        )

        // Earth's umbral cone: dark umbra core grading through glowing copper-red Danjon edge
        val coreColor = if (isTotal || blood > 0.35f) {
            Color(0xFF4B0F08).copy(alpha = 0.88f * alpha)
        } else {
            Color(0xFF2B0E0A).copy(alpha = 0.86f * alpha)
        }
        val midCopper = Color(0xFFB33214).copy(alpha = (0.76f + 0.14f * blood) * alpha)
        val edgeGlow = Color(0xFFE65100).copy(alpha = (0.48f + 0.22f * blood) * alpha)

        drawCircle(
            brush = Brush.radialGradient(
                0.00f to coreColor,
                0.70f to midCopper,
                0.93f to edgeGlow,
                1.00f to Color.Transparent,
                center = shadowCenter,
                radius = umbraR * 1.04f,
            ),
            radius = umbraR * 1.04f,
            center = shadowCenter,
        )
    }

    // Crisp rim outline
    val rimColor = if (blood > 0.3f) {
        Color(0xFFFF8A65).copy(alpha = 0.55f * alpha)
    } else {
        Color(0xFFE0E7F1).copy(alpha = 0.55f * alpha)
    }
    drawCircle(
        color = rimColor,
        radius = radiusPx,
        center = center,
        style = Stroke(width = (radiusPx * 0.06f).coerceAtLeast(0.8f)),
    )
}

/**
 * Draws a stylized max-eclipse preview emblem for [event] (or the exact live snapshot if
 * [liveState] is active) inside the Home Eclipse card's left squircle.
 */
fun DrawScope.drawEclipsePreviewEmblem(
    center: Offset,
    radiusPx: Float,
    event: LocalEclipseEvent,
    liveState: InstantEclipseState?,
    backingColor: Color,
) {
    if (liveState != null) {
        when (liveState) {
            is InstantEclipseState.Solar -> drawEclipsedSunDisc(
                center = center,
                radiusPx = radiusPx,
                solarState = liveState,
                skyBackingColor = backingColor,
            )

            is InstantEclipseState.Lunar -> drawEclipsedMoonDisc(
                center = center,
                radiusPx = radiusPx,
                lunarState = liveState,
            )
        }
        return
    }

    when (event) {
        is LocalEclipseEvent.Solar -> {
            val d = event.details
            val displayType = if (d.localType != SolarEclipseType.NONE) d.localType else d.global.type
            val mag = if (d.visibleMaxMagnitude > 0.0) d.visibleMaxMagnitude else d.global.magnitude
            val obs = if (d.visibleMaxObscuration > 0.0) d.visibleMaxObscuration else d.global.obscuration
            val ratio = when (displayType) {
                SolarEclipseType.TOTAL, SolarEclipseType.HYBRID -> 1.04
                SolarEclipseType.ANNULAR -> 0.94
                else -> 1.0
            }
            val phase = when (displayType) {
                SolarEclipseType.TOTAL, SolarEclipseType.HYBRID -> SolarEclipsePhase.TOTAL
                SolarEclipseType.ANNULAR -> SolarEclipsePhase.ANNULAR
                else -> SolarEclipsePhase.PARTIAL
            }
            val sepInRadii = when (phase) {
                SolarEclipsePhase.TOTAL, SolarEclipsePhase.ANNULAR -> 0.0
                else -> (1.0 + ratio - 2.0 * mag.coerceIn(0.05, 0.98)).coerceIn(0.08, 1.85)
            }
            drawEclipsedSunDisc(
                center = center,
                radiusPx = radiusPx,
                solarState = InstantEclipseState.Solar(
                    phase = phase,
                    magnitude = mag,
                    obscuration = obs,
                    moonToSunRadiusRatio = ratio,
                    separationInSolarRadii = sepInRadii,
                    positionAngleDeg = 42.0,
                    zenithAngleDeg = 42.0,
                    skyDimmingFactor = if (phase == SolarEclipsePhase.TOTAL) 1.0 else 0.3,
                    isAboveHorizon = true,
                ),
                skyBackingColor = backingColor,
            )
        }

        is LocalEclipseEvent.Lunar -> {
            val d = event.details
            val displayType = if (d.visibleType != LunarEclipseType.NONE) d.visibleType else d.global.type
            val umbMag = if (d.visibleMaxUmbralMagnitude > 0.0) d.visibleMaxUmbralMagnitude else d.global.umbralMagnitude
            val penMag = if (d.visibleMaxPenumbralMagnitude > 0.0) d.visibleMaxPenumbralMagnitude else d.global.penumbralMagnitude
            val phase = when (displayType) {
                LunarEclipseType.TOTAL -> LunarEclipsePhase.TOTAL
                LunarEclipseType.PARTIAL -> LunarEclipsePhase.PARTIAL
                else -> LunarEclipsePhase.PENUMBRAL
            }
            val umbraRadii = 2.55
            val penRadii = 4.65
            val sep = when (phase) {
                LunarEclipsePhase.TOTAL -> 1.15
                LunarEclipsePhase.PARTIAL -> (umbraRadii + 1.0 - 2.0 * umbMag.coerceIn(0.15, 0.95)).coerceIn(1.5, 3.3)
                else -> (penRadii + 1.0 - 2.0 * penMag.coerceIn(0.25, 0.95)).coerceIn(3.6, 5.1)
            }
            drawEclipsedMoonDisc(
                center = center,
                radiusPx = radiusPx,
                lunarState = InstantEclipseState.Lunar(
                    phase = phase,
                    penumbralMagnitude = penMag,
                    umbralMagnitude = umbMag,
                    umbralObscuration = if (phase == LunarEclipsePhase.TOTAL) 1.0 else umbMag.coerceIn(0.0, 1.0),
                    shadowDistanceInLunarRadii = sep,
                    umbraRadiusInLunarRadii = umbraRadii,
                    penumbraRadiusInLunarRadii = penRadii,
                    shadowPositionAngleDeg = 35.0,
                    shadowZenithAngleDeg = 35.0,
                    bloodMoonIntensity = when (phase) {
                        LunarEclipsePhase.TOTAL -> 0.95
                        LunarEclipsePhase.PARTIAL -> (umbMag * 0.65).coerceIn(0.0, 0.65)
                        else -> 0.0
                    },
                    isAboveHorizon = true,
                ),
            )
        }
    }
}
