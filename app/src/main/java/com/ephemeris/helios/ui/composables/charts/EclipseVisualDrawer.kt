package com.ephemeris.helios.ui.composables.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlin.math.abs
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
 * Renders an orientation-accurate eclipsed Sun disc (flat single-color photosphere matching
 * [drawSunIcon] with black lunar disk coverage for partial/annular, and pearly corona for
 * totality) centered at [center].
 */
fun DrawScope.drawEclipsedSunDisc(
    center: Offset,
    radiusPx: Float,
    solarState: InstantEclipseState.Solar,
    sunColor: Color = Color(0xFFFFB300),
    isDimmed: Boolean = false,
    skyBackingColor: Color = Color(0xFF070B14),
    drawCorona: Boolean = true,
) {
    if (radiusPx <= 0.5f) return
    val alpha = if (isDimmed) 0.45f else 1f
    val isTotal = solarState.phase == SolarEclipsePhase.TOTAL

    // 1. Pearly white solar corona during totality only (partial & annular stay completely flat)
    if (isTotal && drawCorona && !isDimmed) {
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
    }

    // 2. Flat single-color Sun disc (using the inner Sun color, borderless)
    drawCircle(
        color = sunColor.copy(alpha = sunColor.alpha * alpha),
        radius = radiusPx,
        center = center,
    )

    // 3. Occulting black Moon silhouette at exact local zenith angle (0°=up, +90°=left CCW from Zenith)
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
            color = skyBackingColor.copy(alpha = alpha),
            radius = moonRadiusPx,
            center = moonCenter,
        )
    } else {
        // Clip the black lunar bite cleanly to the Sun's disc so it never draws a floating black ball over sky/AR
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
                color = skyBackingColor.copy(alpha = 0.96f * alpha),
                radius = moonRadiusPx,
                center = moonCenter,
            )
        }
    }
}

/**
 * Renders an orientation-accurate eclipsed Moon disc using the usual photorealistic lunar
 * surface texture (from [drawMoonPhaseIcon]) shaded multiplicatively by Earth's penumbra and
 * coppery-crimson umbra so maria & craters remain authentically visible across penumbral,
 * partial, and total (Blood Moon) phases.
 */
fun DrawScope.drawEclipsedMoonDisc(
    center: Offset,
    radiusPx: Float,
    lunarState: InstantEclipseState.Lunar,
    isDimmed: Boolean = false,
    drawBloodGlow: Boolean = true,
    moonPhase: MoonPhaseAppearance? = null,
    applyRealLifeTilt: Boolean = false,
    surfaceBitmap: ImageBitmap? = null,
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

    val zenithRad = Math.toRadians(lunarState.shadowZenithAngleDeg)
    val sepPx = (lunarState.shadowDistanceInLunarRadii * radiusPx).toFloat()
    val umbraR = (lunarState.umbraRadiusInLunarRadii * radiusPx).toFloat().coerceAtLeast(radiusPx * 1.2f)
    val penumbraR = (lunarState.penumbraRadiusInLunarRadii * radiusPx).toFloat().coerceAtLeast(umbraR * 1.3f)
    val shadowCenter = Offset(
        x = center.x - (sin(zenithRad) * sepPx).toFloat(),
        y = center.y - (cos(zenithRad) * sepPx).toFloat(),
    )

    val moonBounds = Rect(
        left = center.x - radiusPx,
        top = center.y - radiusPx,
        right = center.x + radiusPx,
        bottom = center.y + radiusPx,
    )
    val moonClip = Path().apply { addOval(moonBounds) }

    val surfaceRotationDeg = resolveLunarSurfaceRotationDeg(
        phase = moonPhase,
        applyRealLifeTilt = applyRealLifeTilt,
    )

    // Isolate lunar disc in an offscreen layer so BlendMode.Multiply shades ONLY the lunar surface
    // texture (preserving maria, highlands, and craters) without interacting with the background.
    val layerPaint = Paint().apply { this.alpha = alpha }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(moonBounds.inflate(2f), layerPaint)
        try {
            clipPath(moonClip) {
                // 1. Usual Full Moon NASA LRO surface texture rotated to exact Lunar North (P - q)
                if (abs(surfaceRotationDeg) > 0.01f) {
                    rotate(degrees = surfaceRotationDeg, pivot = center) {
                        drawLunarSurfaceTexture(
                            cx = center.x,
                            cy = center.y,
                            radius = radiusPx,
                            alpha = 1f,
                            surfaceBitmap = surfaceBitmap,
                        )
                    }
                } else {
                    drawLunarSurfaceTexture(
                        cx = center.x,
                        cy = center.y,
                        radius = radiusPx,
                        alpha = 1f,
                        surfaceBitmap = surfaceBitmap,
                    )
                }

                // 2. Penumbral dusk shading (multiplicative so lunar topography stays crisp)
                drawCircle(
                    brush = Brush.radialGradient(
                        0.00f to Color(0xFF755D50).copy(alpha = 0.72f),
                        0.58f to Color(0xFF9C897E).copy(alpha = 0.46f),
                        1.00f to Color.Transparent,
                        center = shadowCenter,
                        radius = penumbraR,
                    ),
                    radius = penumbraR,
                    center = shadowCenter,
                    blendMode = BlendMode.Multiply,
                )

                // 3. Earth's umbral cone: deep crimson-umber core grading to glowing Danjon copper edge
                val coreColor = if (isTotal || blood > 0.35f) {
                    Color(0xFF6B180B).copy(alpha = 0.96f)
                } else {
                    Color(0xFF3E120A).copy(alpha = 0.94f)
                }
                val midCopper = Color(0xFFC43B16).copy(alpha = (0.90f + 0.08f * blood).coerceAtMost(0.98f))
                val edgeGlow = Color(0xFFE65C14).copy(alpha = (0.62f + 0.20f * blood).coerceAtMost(0.86f))

                drawCircle(
                    brush = Brush.radialGradient(
                        0.00f to coreColor,
                        0.68f to midCopper,
                        0.92f to edgeGlow,
                        1.00f to Color.Transparent,
                        center = shadowCenter,
                        radius = umbraR * 1.04f,
                    ),
                    radius = umbraR * 1.04f,
                    center = shadowCenter,
                    blendMode = BlendMode.Multiply,
                )
            }
        } finally {
            canvas.restore()
        }
    }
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
    sunColor: Color = Color(0xFFFFB300),
    moonPhase: MoonPhaseAppearance? = null,
    moonSurfaceBitmap: ImageBitmap? = null,
) {
    if (liveState != null) {
        when (liveState) {
            is InstantEclipseState.Solar -> drawEclipsedSunDisc(
                center = center,
                radiusPx = radiusPx,
                solarState = liveState,
                sunColor = sunColor,
                skyBackingColor = backingColor,
            )

            is InstantEclipseState.Lunar -> drawEclipsedMoonDisc(
                center = center,
                radiusPx = radiusPx,
                lunarState = liveState,
                moonPhase = moonPhase,
                applyRealLifeTilt = true,
                surfaceBitmap = moonSurfaceBitmap,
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
                sunColor = sunColor,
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
                moonPhase = moonPhase,
                applyRealLifeTilt = false,
                surfaceBitmap = moonSurfaceBitmap,
            )
        }
    }
}
