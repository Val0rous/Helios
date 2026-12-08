package com.ephemeris.helios.ui.composables.maps

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

/**
 * Unified (light- and dark-mode-agnostic) photorealistic atmospheric lighting state for
 * [FullscreenShadeMap] driven strictly by the Sun's altitude.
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

    fun evaluate(altitudeDeg: Double): ShadeMapLightingState {
        val kf = interpolateKeyframe(altitudeDeg)

        // Permanently disable Mapbox's native CSM shadow maps (which clamp at ~15°, cause
        // 19° terrain cascade patchwork, and produce roof shadow-acne flickering). Our unified
        // BuildingShadowRenderer projects accurate building shadows continuously across 0°–90°
        // while Mapbox's directional + ambient PBR lights remain active for warm/cool facade tinting.
        val nativeShadowIntensity = 0.0

        // Smooth horizon fade-in (-1.5° -> +1.5°) and gentle daylight balance (0.54 low-sun -> 0.46 midday)
        val horizonGate = smoothstep(SHADOW_CUTOFF_ALTITUDE_DEG, 1.5, altitudeDeg)
        val highSunTaper = smoothstep(15.0, 45.0, altitudeDeg)
        val peakBuildingOpacity = lerpDouble(0.54, 0.46, highSunTaper)
        val customBuildingShadowOpacity = peakBuildingOpacity * horizonGate

        // Sync terrain shadow fade-out strictly to SHADOW_CUTOFF_ALTITUDE_DEG (-1.5°)
        val terrainHorizonGate = smoothstep(SHADOW_CUTOFF_ALTITUDE_DEG, 0.0, altitudeDeg)
        val terrainShadowOpacity = kf.terrainShadowOpacity * terrainHorizonGate

        return ShadeMapLightingState(
            sunColor = kf.sunColor,
            directIntensity = kf.directIntensity,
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
            hillshadeExaggeration = kf.hillshadeExaggeration,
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
