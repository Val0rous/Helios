package com.ephemeris.helios.ui.composables.maps

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import kotlin.math.pow

/**
 * Unified (light- and dark-mode-agnostic) photorealistic atmospheric lighting state for
 * [FullscreenShadeMap], driven by the Sun during daytime/twilight and seamlessly transitioning
 * to cool silvery moonlight when the sky is dark enough and the Moon is sufficiently bright.
 */
internal data class ShadeMapLightingState(
    val sunColor: Color,
    val directIntensity: Double,
    val ambientColor: Color,
    val ambientIntensity: Double,
    val buildingColor: Color,
    val terrainShadowColor: Color,
    val terrainShadowOpacity: Double,
    val buildingShadowColor: Color,
    val nativeBuildingShadowIntensity: Double,
    val customBuildingShadowOpacity: Double,
    val hillshadeShadowColor: Color,
    val hillshadeHighlightColor: Color,
    val hillshadeExaggeration: Double,
    val activeLightAzimuthDeg: Double = 180.0,
    val activeLightAltitudeDeg: Double = 0.0,
    val isLunarShadowActive: Boolean = false,
    val moonShadowStrength: Double = 0.0,
) {
    val castNativeShadows: Boolean
        get() = nativeBuildingShadowIntensity > 0.01

    val sunColorArgb: Int
        get() = sunColor.toArgb()

    val sunColorHex: String
        get() = sunColor.toHexRgb()

    val ambientColorArgb: Int
        get() = ambientColor.toArgb()

    val ambientColorHex: String
        get() = ambientColor.toHexRgb()

    val buildingColorHex: String
        get() = buildingColor.toHexRgb()

    val hillshadeShadowColorHex: String
        get() = hillshadeShadowColor.toHexRgb()

    val hillshadeHighlightColorHex: String
        get() = hillshadeHighlightColor.toHexRgb()
}

private data class LightingKeyframe(
    val altitudeDeg: Double,
    val sunColor: Color,
    val directIntensity: Double,
    val ambientColor: Color,
    val ambientIntensity: Double,
    val buildingColor: Color,
    val terrainShadowColor: Color,
    val terrainShadowOpacity: Double,
    val buildingShadowColor: Color,
    val hillshadeShadowColor: Color,
    val hillshadeHighlightColor: Color,
    val hillshadeExaggeration: Double,
)

/**
 * Physically inspired keyframes ordered from deepest night to high noon.
 *
 * Key design choices:
 * - Warm direct sunlight contrasts against cool sky-blue/lavender ambient light so sunlit building
 *   faces glow gold/amber/coral during golden hour while shadow sides stay luminous and richly tinted.
 * - Direct light and shadow opacities taper continuously across the horizon (+2° → 0° → -2.5°)
 *   so buildings never snap abruptly to black at sundown.
 * - Civil, nautical, and astronomical twilight transition smoothly through rose dusk → cobalt blue
 *   hour → deep indigo → legible moonlit midnight blue.
 */
private val LIGHTING_KEYFRAMES = listOf(
    LightingKeyframe(
        altitudeDeg = -18.0,
        sunColor = Color(0xFF283A66),
        directIntensity = 0.02,
        ambientColor = Color(0xFF2B3E6E),
        ambientIntensity = 0.24,
        buildingColor = Color(0xFF425273),
        terrainShadowColor = Color(0xFF0E1426),
        terrainShadowOpacity = 0.0,
        buildingShadowColor = Color(0xFF0F1629),
        hillshadeShadowColor = Color(0xFF101628),
        hillshadeHighlightColor = Color(0xFF2C3E68),
        hillshadeExaggeration = 0.06,
    ),
    LightingKeyframe(
        altitudeDeg = -12.0,
        sunColor = Color(0xFF364D85),
        directIntensity = 0.04,
        ambientColor = Color(0xFF3A5088),
        ambientIntensity = 0.28,
        buildingColor = Color(0xFF53658C),
        terrainShadowColor = Color(0xFF121832),
        terrainShadowOpacity = 0.0,
        buildingShadowColor = Color(0xFF131A33),
        hillshadeShadowColor = Color(0xFF141B34),
        hillshadeHighlightColor = Color(0xFF3A4E80),
        hillshadeExaggeration = 0.08,
    ),
    LightingKeyframe(
        altitudeDeg = -6.0,
        sunColor = Color(0xFF637BC2),
        directIntensity = 0.08,
        ambientColor = Color(0xFF5670B5),
        ambientIntensity = 0.34,
        buildingColor = Color(0xFF7487B5),
        terrainShadowColor = Color(0xFF181F3F),
        terrainShadowOpacity = 0.0,
        buildingShadowColor = Color(0xFF192040),
        hillshadeShadowColor = Color(0xFF1B2344),
        hillshadeHighlightColor = Color(0xFF5971AD),
        hillshadeExaggeration = 0.12,
    ),
    LightingKeyframe(
        altitudeDeg = -2.5,
        sunColor = Color(0xFFDE6E80),
        directIntensity = 0.20,
        ambientColor = Color(0xFF7782C4),
        ambientIntensity = 0.37,
        buildingColor = Color(0xFF9C9FC4),
        terrainShadowColor = Color(0xFF1E2246),
        terrainShadowOpacity = 0.0,
        buildingShadowColor = Color(0xFF1F2347),
        hillshadeShadowColor = Color(0xFF22264A),
        hillshadeHighlightColor = Color(0xFF948EBA),
        hillshadeExaggeration = 0.18,
    ),
    LightingKeyframe(
        altitudeDeg = 0.0,
        sunColor = Color(0xFFFF624A),
        directIntensity = 0.62,
        ambientColor = Color(0xFF918DC9),
        ambientIntensity = 0.38,
        buildingColor = Color(0xFFD6A4A2),
        terrainShadowColor = Color(0xFF232248),
        terrainShadowOpacity = 0.36,
        buildingShadowColor = Color(0xFF232248),
        hillshadeShadowColor = Color(0xFF26254A),
        hillshadeHighlightColor = Color(0xFFF08874),
        hillshadeExaggeration = 0.28,
    ),
    LightingKeyframe(
        altitudeDeg = 1.2,
        sunColor = Color(0xFFFF6F3C),
        directIntensity = 0.84,
        ambientColor = Color(0xFF9C97CE),
        ambientIntensity = 0.36,
        buildingColor = Color(0xFFE7B099),
        terrainShadowColor = Color(0xFF24234C),
        terrainShadowOpacity = 0.54,
        buildingShadowColor = Color(0xFF24244C),
        hillshadeShadowColor = Color(0xFF28264C),
        hillshadeHighlightColor = Color(0xFFFF906B),
        hillshadeExaggeration = 0.36,
    ),
    LightingKeyframe(
        altitudeDeg = 4.5,
        sunColor = Color(0xFFFF9C47),
        directIntensity = 0.98,
        ambientColor = Color(0xFFAAB4DF),
        ambientIntensity = 0.35,
        buildingColor = Color(0xFFF2CAA2),
        terrainShadowColor = Color(0xFF22264D),
        terrainShadowOpacity = 0.58,
        buildingShadowColor = Color(0xFF22274E),
        hillshadeShadowColor = Color(0xFF272A4D),
        hillshadeHighlightColor = Color(0xFFFFB570),
        hillshadeExaggeration = 0.42,
    ),
    LightingKeyframe(
        altitudeDeg = 10.0,
        sunColor = Color(0xFFFFD082),
        directIntensity = 0.94,
        ambientColor = Color(0xFFBCD0F2),
        ambientIntensity = 0.36,
        buildingColor = Color(0xFFF3E1C6),
        terrainShadowColor = Color(0xFF1E294C),
        terrainShadowOpacity = 0.56,
        buildingShadowColor = Color(0xFF1E2A4D),
        hillshadeShadowColor = Color(0xFF242F4C),
        hillshadeHighlightColor = Color(0xFFFFDDA4),
        // Stay strictly below 0.46 across all altitudes: Mapbox's hillshade.fragment.glsl computes
        // (pow(base, slope) - 1) / (pow(base, maxValue) - 1) where base = 1.875 - intensity * 1.75;
        // near intensity = 0.50 (base -> 1.0), mobile FP16 GPUs evaluate 0.0/0.0 = NaN ground patchwork!
        hillshadeExaggeration = 0.44,
    ),
    LightingKeyframe(
        altitudeDeg = 20.0,
        sunColor = Color(0xFFFFF4DF),
        directIntensity = 0.86,
        ambientColor = Color(0xFFD0E0FF),
        ambientIntensity = 0.37,
        buildingColor = Color(0xFFEEE8DF),
        terrainShadowColor = Color(0xFF1B2B4B),
        terrainShadowOpacity = 0.52,
        buildingShadowColor = Color(0xFF1C2C4B),
        hillshadeShadowColor = Color(0xFF25344A),
        hillshadeHighlightColor = Color(0xFFFFF6E3),
        hillshadeExaggeration = 0.40,
    ),
    LightingKeyframe(
        altitudeDeg = 45.0,
        sunColor = Color(0xFFFFFDF8),
        directIntensity = 0.78,
        ambientColor = Color(0xFFD9E8FF),
        ambientIntensity = 0.38,
        buildingColor = Color(0xFFEBE9E5),
        terrainShadowColor = Color(0xFF1A2B48),
        terrainShadowOpacity = 0.46,
        buildingShadowColor = Color(0xFF1A2B48),
        hillshadeShadowColor = Color(0xFF263549),
        hillshadeHighlightColor = Color(0xFFFFFDF7),
        hillshadeExaggeration = 0.36,
    ),
)

internal object ShadeMapLighting {
    const val SHADOW_CUTOFF_ALTITUDE_DEG = -1.5

    /** Sun altitude below which twilight sky has dimmed enough for moonlight shadows to emerge. */
    const val MOON_SHADOW_SUN_ONSET_DEG = -6.0

    /** Sun altitude at which twilight glow fades out and lunar shadows reach full night contrast. */
    const val MOON_SHADOW_SUN_FULL_DEG = -12.5

    /** Minimum illuminated lunar disc fraction (`0..1`) needed to cast discernible shadows. */
    const val MOON_SHADOW_MIN_ILLUMINATION = 0.20

    private val MOON_DIRECT_COLOR = Color(0xFFB8D0F5)
    private val MOON_AMBIENT_COLOR = Color(0xFF2D4378)
    private val MOON_BUILDING_COLOR = Color(0xFF8196BF)
    private val MOON_TERRAIN_SHADOW_COLOR = Color(0xFF0A1024)
    private val MOON_BUILDING_SHADOW_COLOR = Color(0xFF0A1126)
    private val MOON_HILLSHADE_SHADOW_COLOR = Color(0xFF0B1124)
    private val MOON_HILLSHADE_HIGHLIGHT_COLOR = Color(0xFF738EC4)

    fun evaluate(altitudeDeg: Double): ShadeMapLightingState = evaluate(
        sunAltitudeDeg = altitudeDeg,
        sunAzimuthDeg = 180.0,
        moonAltitudeDeg = null,
        moonAzimuthDeg = null,
        moonIlluminationFraction = 0.0,
    )

    fun evaluate(
        solarPosition: SolarEphemeris.SolarPosition,
        lunarPosition: LunarEphemeris.LunarPosition?,
        moonIlluminationFraction: Double,
    ): ShadeMapLightingState = evaluate(
        sunAltitudeDeg = solarPosition.altitude,
        sunAzimuthDeg = solarPosition.azimuth,
        moonAltitudeDeg = lunarPosition?.altitude,
        moonAzimuthDeg = lunarPosition?.azimuth,
        moonIlluminationFraction = moonIlluminationFraction,
    )

    /**
     * Evaluates atmospheric lighting and active cast-shadow parameters from the Sun's position
     * and (once twilight is dark enough) the Moon's position & illuminated fraction.
     *
     * Lunar shadows only emerge when all three physical conditions hold:
     * 1. Sky darkness: Sun below [MOON_SHADOW_SUN_ONSET_DEG] (`-6°`, ramping to full contrast by `-12.5°`).
     * 2. Lunar brightness: illuminated disc fraction above [MOON_SHADOW_MIN_ILLUMINATION] (`20%`),
     *    weighted by a mild opposition-surge curve from Quarter → Gibbous → Full Moon.
     * 3. Lunar elevation: Moon above the geometric horizon (`> 0°`), ramping to full clarity by `10°`
     *    to model horizon atmospheric extinction.
     */
    fun evaluate(
        sunAltitudeDeg: Double,
        sunAzimuthDeg: Double,
        moonAltitudeDeg: Double?,
        moonAzimuthDeg: Double?,
        moonIlluminationFraction: Double,
    ): ShadeMapLightingState {
        val kf = interpolateKeyframe(sunAltitudeDeg)

        // Permanently disable Mapbox's native CSM shadow maps (which clamp at ~15°, cause
        // 19° terrain cascade patchwork, and produce roof shadow-acne flickering). Our unified
        // BuildingShadowRenderer projects accurate building shadows continuously across 0°–90°
        // while Mapbox's directional + ambient PBR lights remain active for warm/cool facade tinting.
        val nativeShadowIntensity = 0.0

        // Smooth lunar shadow gating: sky darkness × opposition-weighted phase × horizon extinction
        val skyDarknessGate = smoothstep(MOON_SHADOW_SUN_ONSET_DEG, MOON_SHADOW_SUN_FULL_DEG, sunAltitudeDeg)
        val clampedIllum = moonIlluminationFraction.coerceIn(0.0, 1.0)
        val phaseNorm = ((clampedIllum - MOON_SHADOW_MIN_ILLUMINATION) / (1.0 - MOON_SHADOW_MIN_ILLUMINATION))
            .coerceIn(0.0, 1.0)
        val phaseGate = if (phaseNorm <= 0.0) {
            0.0
        } else {
            phaseNorm.pow(1.35) * smoothstep(0.0, 0.20, phaseNorm)
        }
        val moonAltGate = if (moonAltitudeDeg != null) {
            smoothstep(0.0, 10.0, moonAltitudeDeg)
        } else {
            0.0
        }
        val moonPotential = phaseGate * moonAltGate
        val moonShadowStrength = skyDarknessGate * moonPotential
        val isLunarShadowActive = moonAltitudeDeg != null &&
            moonAzimuthDeg != null &&
            moonShadowStrength > 0.001

        // Smoothly taper the tiny residual twilight sun directional term (-4° -> -6°) when a
        // shadow-casting Moon is up so switching light direction from Sun to Moon at -6° has zero pop.
        val sunHandoffFade = 1.0 -
            smoothstep(-4.0, MOON_SHADOW_SUN_ONSET_DEG, sunAltitudeDeg) *
            smoothstep(0.0, 0.05, moonPotential)

        if (isLunarShadowActive) {
            val moonAlt = moonAltitudeDeg
            val moonAz = moonAzimuthDeg
            val moonColorT = smoothstep(0.0, 0.22, moonShadowStrength).toFloat()
            val moonTintT = moonShadowStrength.toFloat()

            val highMoonTaper = smoothstep(15.0, 45.0, moonAlt)
            val peakLunarBuildingOpacity = lerpDouble(0.40, 0.34, highMoonTaper)
            val lunarBuildingOpacity = peakLunarBuildingOpacity * moonShadowStrength
            val lunarTerrainOpacity = 0.38 * moonShadowStrength

            val directIntensity = (kf.directIntensity * sunHandoffFade + 0.44 * moonShadowStrength)
                .coerceIn(0.0, 1.0)
            val ambientIntensity = lerpDouble(kf.ambientIntensity, 0.26, moonShadowStrength)
                .coerceIn(0.0, 1.0)
            // Stay strictly <= 0.45 to avoid Mapbox's hillshade FP16 0/0 singularity near 0.50
            val hillshadeExaggeration = (kf.hillshadeExaggeration * sunHandoffFade + 0.26 * moonShadowStrength)
                .coerceIn(0.0, 0.45)

            return ShadeMapLightingState(
                sunColor = lerp(kf.sunColor, MOON_DIRECT_COLOR, moonColorT),
                directIntensity = directIntensity,
                ambientColor = lerp(kf.ambientColor, MOON_AMBIENT_COLOR, moonTintT),
                ambientIntensity = ambientIntensity,
                buildingColor = lerp(kf.buildingColor, MOON_BUILDING_COLOR, moonTintT * 0.85f),
                terrainShadowColor = lerp(kf.terrainShadowColor, MOON_TERRAIN_SHADOW_COLOR, moonColorT),
                terrainShadowOpacity = lunarTerrainOpacity,
                buildingShadowColor = lerp(kf.buildingShadowColor, MOON_BUILDING_SHADOW_COLOR, moonColorT),
                nativeBuildingShadowIntensity = nativeShadowIntensity,
                customBuildingShadowOpacity = lunarBuildingOpacity,
                hillshadeShadowColor = lerp(kf.hillshadeShadowColor, MOON_HILLSHADE_SHADOW_COLOR, moonColorT),
                hillshadeHighlightColor = lerp(kf.hillshadeHighlightColor, MOON_HILLSHADE_HIGHLIGHT_COLOR, moonColorT),
                hillshadeExaggeration = hillshadeExaggeration,
                activeLightAzimuthDeg = moonAz,
                activeLightAltitudeDeg = moonAlt,
                isLunarShadowActive = true,
                moonShadowStrength = moonShadowStrength,
            )
        }

        // Smooth horizon fade-in (-1.5° -> +1.5°) and gentle daylight balance (0.54 low-sun -> 0.46 midday)
        val horizonGate = smoothstep(SHADOW_CUTOFF_ALTITUDE_DEG, 1.5, sunAltitudeDeg)
        val highSunTaper = smoothstep(15.0, 45.0, sunAltitudeDeg)
        val peakBuildingOpacity = lerpDouble(0.54, 0.46, highSunTaper)
        val customBuildingShadowOpacity = peakBuildingOpacity * horizonGate

        // Sync terrain shadow fade-out strictly to SHADOW_CUTOFF_ALTITUDE_DEG (-1.5°)
        val terrainHorizonGate = smoothstep(SHADOW_CUTOFF_ALTITUDE_DEG, 0.0, sunAltitudeDeg)
        val terrainShadowOpacity = kf.terrainShadowOpacity * terrainHorizonGate

        return ShadeMapLightingState(
            sunColor = kf.sunColor,
            directIntensity = kf.directIntensity * sunHandoffFade,
            ambientColor = kf.ambientColor,
            ambientIntensity = kf.ambientIntensity,
            buildingColor = kf.buildingColor,
            terrainShadowColor = kf.terrainShadowColor,
            terrainShadowOpacity = terrainShadowOpacity,
            buildingShadowColor = kf.buildingShadowColor,
            nativeBuildingShadowIntensity = nativeShadowIntensity,
            customBuildingShadowOpacity = customBuildingShadowOpacity,
            hillshadeShadowColor = kf.hillshadeShadowColor,
            hillshadeHighlightColor = kf.hillshadeHighlightColor,
            hillshadeExaggeration = kf.hillshadeExaggeration * sunHandoffFade,
            activeLightAzimuthDeg = sunAzimuthDeg,
            activeLightAltitudeDeg = sunAltitudeDeg,
            isLunarShadowActive = false,
            moonShadowStrength = 0.0,
        )
    }

    private fun interpolateKeyframe(altitudeDeg: Double): LightingKeyframe {
        if (altitudeDeg <= LIGHTING_KEYFRAMES.first().altitudeDeg) {
            return LIGHTING_KEYFRAMES.first()
        }
        if (altitudeDeg >= LIGHTING_KEYFRAMES.last().altitudeDeg) {
            return LIGHTING_KEYFRAMES.last()
        }
        for (i in 0 until LIGHTING_KEYFRAMES.lastIndex) {
            val a = LIGHTING_KEYFRAMES[i]
            val b = LIGHTING_KEYFRAMES[i + 1]
            if (altitudeDeg <= b.altitudeDeg) {
                val rawT = ((altitudeDeg - a.altitudeDeg) / (b.altitudeDeg - a.altitudeDeg))
                    .coerceIn(0.0, 1.0)
                val t = rawT * rawT * (3.0 - 2.0 * rawT)
                val tf = t.toFloat()
                return LightingKeyframe(
                    altitudeDeg = altitudeDeg,
                    sunColor = lerp(a.sunColor, b.sunColor, tf),
                    directIntensity = lerpDouble(a.directIntensity, b.directIntensity, t),
                    ambientColor = lerp(a.ambientColor, b.ambientColor, tf),
                    ambientIntensity = lerpDouble(a.ambientIntensity, b.ambientIntensity, t),
                    buildingColor = lerp(a.buildingColor, b.buildingColor, tf),
                    terrainShadowColor = lerp(a.terrainShadowColor, b.terrainShadowColor, tf),
                    terrainShadowOpacity = lerpDouble(a.terrainShadowOpacity, b.terrainShadowOpacity, t),
                    buildingShadowColor = lerp(a.buildingShadowColor, b.buildingShadowColor, tf),
                    hillshadeShadowColor = lerp(a.hillshadeShadowColor, b.hillshadeShadowColor, tf),
                    hillshadeHighlightColor = lerp(a.hillshadeHighlightColor, b.hillshadeHighlightColor, tf),
                    hillshadeExaggeration = lerpDouble(a.hillshadeExaggeration, b.hillshadeExaggeration, t),
                )
            }
        }
        return LIGHTING_KEYFRAMES.last()
    }

    private fun lerpDouble(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}

private fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and toArgb())
