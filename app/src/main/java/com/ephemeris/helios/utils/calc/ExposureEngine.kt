package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.estimateHistoricalOzone
import com.ephemeris.helios.utils.location.estimateRegionalAod550
import java.time.ZonedDateTime
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Fitzpatrick skin phototypes (I–VI) with CIE Minimal Erythemal Dose (MED) baselines in J/m²
 * and representative visual skin-tone swatch colors.
 */
enum class FitzpatrickSkinType(
    val typeNumber: Int,
    val roman: String,
    val label: String,
    val swatchColorHex: Long,
    val medJoulesPerSqM: Double,
    val reactionSummary: String,
) {
    TYPE_I(
        typeNumber = 1,
        roman = "I",
        label = "Very Fair",
        swatchColorHex = 0xFFFCE4D6,
        medJoulesPerSqM = 200.0,
        reactionSummary = "Always burns, rarely tans",
    ),
    TYPE_II(
        typeNumber = 2,
        roman = "II",
        label = "Fair",
        swatchColorHex = 0xFFF3CFAF,
        medJoulesPerSqM = 250.0,
        reactionSummary = "Burns easily, tans lightly",
    ),
    TYPE_III(
        typeNumber = 3,
        roman = "III",
        label = "Medium",
        swatchColorHex = 0xFFD9A97C,
        medJoulesPerSqM = 350.0,
        reactionSummary = "Occasionally burns, tans steadily",
    ),
    TYPE_IV(
        typeNumber = 4,
        roman = "IV",
        label = "Olive",
        swatchColorHex = 0xFFB67D4F,
        medJoulesPerSqM = 450.0,
        reactionSummary = "Rarely burns, tans easily",
    ),
    TYPE_V(
        typeNumber = 5,
        roman = "V",
        label = "Brown",
        swatchColorHex = 0xFF84502D,
        medJoulesPerSqM = 600.0,
        reactionSummary = "Seldom burns, tans deeply",
    ),
    TYPE_VI(
        typeNumber = 6,
        roman = "VI",
        label = "Deep",
        swatchColorHex = 0xFF4A2A19,
        medJoulesPerSqM = 1000.0,
        reactionSummary = "Deeply pigmented, minimal burn risk",
    );

    companion object {
        fun fromNumber(number: Int): FitzpatrickSkinType =
            entries.firstOrNull { it.typeNumber == number } ?: TYPE_III
    }
}

/**
 * Sunscreen SPF rating (`0`..`50+`, where `60` represents `SPF 50+`). Uses a real-world
 * application exponent (`SPF^0.55`) reflecting typical consumer application thickness
 * (`~1.1 mg/cm²`) vs. standardized lab testing (`2.0 mg/cm²`), consistent with Faurschou & Wulf
 * (2007) and Petersen & Wulf (2014). Ratings labeled SPF 70, 80, 100+ behave essentially the same
 * as SPF 50+ (~98–99% UVB blocked) and are normalized to [SPF_50_PLUS].
 */
data class SpfOption(val spfValue: Int) {
    val label: String
        get() = when {
            spfValue <= 1 -> "No SPF"
            spfValue >= 60 -> "SPF 50+"
            else -> "SPF $spfValue"
        }

    val shortLabel: String
        get() = when {
            spfValue <= 1 -> "None"
            spfValue >= 60 -> "50+"
            else -> "$spfValue"
        }

    val effectiveFactor: Double
        get() = if (spfValue <= 1) 1.0 else spfValue.coerceAtMost(MAX_SPF).toDouble().pow(0.55)

    fun reapplyIntervalMinutes(activity: OutdoorActivity): Int? = when {
        spfValue <= 0 -> null
        activity == OutdoorActivity.SWIMMING -> 60
        activity == OutdoorActivity.RUNNING || activity == OutdoorActivity.CYCLING -> 80
        else -> 120
    }

    companion object {
        const val MIN_SPF = 0
        const val MAX_SPF = 60

        val NONE = SpfOption(0)
        val SPF_15 = SpfOption(15)
        val SPF_30 = SpfOption(30)
        val SPF_50 = SpfOption(50)
        val SPF_50_PLUS = SpfOption(60)

        val presets: List<SpfOption> = listOf(NONE, SPF_15, SPF_30, SPF_50, SPF_50_PLUS)

        /** Discrete slider stops on the 0..60 scale (`60` = `50+`, visually separated past `50`). */
        val sliderValues: List<Int> = listOf(
            0, 4, 6, 8, 10, 12, 15, 20, 25, 30, 35, 40, 45, 50, 60,
        )

        fun fromValue(value: Int): SpfOption = when {
            value <= 1 -> NONE
            value > 50 -> SPF_50_PLUS
            else -> SpfOption(value)
        }

        fun exactPresetFor(spf: SpfOption): SpfOption? =
            presets.firstOrNull { it.spfValue == spf.spfValue }

        fun nearestSliderValue(rawValue: Float): Int {
            var bestValue = sliderValues.first()
            var bestDist = Float.MAX_VALUE
            for (candidate in sliderValues) {
                val d = kotlin.math.abs(candidate - rawValue)
                if (d < bestDist) {
                    bestDist = d
                    bestValue = candidate
                }
            }
            return bestValue
        }
    }
}

/**
 * Clothing coverage presets using approximate Wallace Rule-of-Nines body surface area percentages.
 */
enum class ClothingCoverage(
    val label: String,
    val shortLabel: String,
    val baseCoveredPercent: Int,
) {
    SWIMWEAR("Swimwear", "Swim", 18),
    SHORTS_AND_TEE("Shorts & Tee", "Shorts", 55),
    LONG_SLEEVES("Long Sleeves", "Long", 82),
    FULL_COVER("Full Cover", "Full", 92);

    companion object {
        fun fromName(name: String?): ClothingCoverage =
            entries.firstOrNull { it.name == name } ?: SHORTS_AND_TEE
    }
}

/**
 * Targeted protective gear toggles.
 */
enum class ProtectionAccessory(
    val label: String,
    val extraCoveredPercent: Int,
) {
    HAT("Hat", 4),
    SUNGLASSES("Sunglasses", 0),
    GLOVES("Gloves", 3),
    NECK_GAITER("Neck Gaiter", 3),
    LIP_BALM("SPF Lip Balm", 0);

    companion object {
        fun parseSet(raw: String?): Set<ProtectionAccessory> {
            if (raw.isNullOrBlank()) return emptySet()
            return raw.split(",")
                .mapNotNull { token -> entries.firstOrNull { it.name == token.trim() } }
                .toSet()
        }

        fun serializeSet(items: Set<ProtectionAccessory>): String =
            items.joinToString(",") { it.name }
    }
}

/**
 * Outdoor activities for tailored, actionable sun-protection focus advice.
 */
enum class OutdoorActivity(
    val label: String,
    val shortLabel: String,
) {
    SUNBATHING("Sunbathing", "Sunbathe"),
    TREKKING("Trekking", "Trek"),
    SWIMMING("Swimming", "Swim"),
    RUNNING("Running", "Run"),
    CYCLING("Cycling", "Cycle"),
    SKIING("Skiing / Snow", "Ski / Snow"),
    EVERYDAY("Everyday / Walk", "Walk");

    companion object {
        fun fromName(name: String?): OutdoorActivity =
            entries.firstOrNull { it.name == name } ?: SUNBATHING
    }
}

/**
 * Horizontal body alignment on the towel/mat relative to the Sun's azimuth.
 */
enum class HorizontalSunAlignment(
    val label: String,
    val description: String,
) {
    INLINE("Inline with Sun", "Head & feet axis pointed toward the Sun"),
    SIDEWAYS("Sideways to Sun", "Lying broadside — left & right sides alternate toward Sun");

    companion object {
        fun fromName(name: String?): HorizontalSunAlignment =
            entries.firstOrNull { it.name == name } ?: INLINE
    }
}

/**
 * Up to 4 customizable sunbathing orientations combining body side (Front/Back)
 * and directional orientation relative to the Sun.
 */
enum class SunbathingPosition(
    val isFront: Boolean,
    val inlineLabel: String,
    val sidewaysLabel: String,
    val inlineShort: String,
    val sidewaysShort: String,
) {
    FRONT_PRIMARY(
        isFront = true,
        inlineLabel = "Front · Head → Sun",
        sidewaysLabel = "Front · Left → Sun",
        inlineShort = "Front (Head)",
        sidewaysShort = "Front (Left)",
    ),
    BACK_PRIMARY(
        isFront = false,
        inlineLabel = "Back · Head → Sun",
        sidewaysLabel = "Back · Left → Sun",
        inlineShort = "Back (Head)",
        sidewaysShort = "Back (Left)",
    ),
    FRONT_REVERSED(
        isFront = true,
        inlineLabel = "Front · Feet → Sun",
        sidewaysLabel = "Front · Right → Sun",
        inlineShort = "Front (Feet)",
        sidewaysShort = "Front (Right)",
    ),
    BACK_REVERSED(
        isFront = false,
        inlineLabel = "Back · Feet → Sun",
        sidewaysLabel = "Back · Right → Sun",
        inlineShort = "Back (Feet)",
        sidewaysShort = "Back (Right)",
    );

    fun labelFor(alignment: HorizontalSunAlignment): String = when (alignment) {
        HorizontalSunAlignment.INLINE -> inlineLabel
        HorizontalSunAlignment.SIDEWAYS -> sidewaysLabel
    }

    fun shortLabelFor(alignment: HorizontalSunAlignment): String = when (alignment) {
        HorizontalSunAlignment.INLINE -> inlineShort
        HorizontalSunAlignment.SIDEWAYS -> sidewaysShort
    }

    companion object {
        fun parseList(raw: String?): List<SunbathingPosition> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(",")
                .mapNotNull { token -> entries.firstOrNull { it.name == token.trim() } }
                .distinct()
        }

        fun serializeList(items: List<SunbathingPosition>): String =
            items.distinct().joinToString(",") { it.name }
    }
}

enum class RotationTimerMode(val label: String) {
    FIXED("Fixed"),
    DYNAMIC_UV("Dynamic UV");

    companion object {
        fun fromName(name: String?): RotationTimerMode =
            entries.firstOrNull { it.name == name } ?: FIXED
    }
}

data class CoverageSummary(
    val coveredPercent: Int,
    val exposedPercent: Int,
    val stillExposedZones: List<String>,
)

data class BurnTimeEstimate(
    val currentUvi: Double,
    val unprotectedMinutes: Int?,
    val protectedMinutes: Int?,
    val unprotectedNoBurnToday: Boolean,
    val protectedNoBurnToday: Boolean,
    val reapplyMinutes: Int?,
    val peakUpcomingUvi: Double,
    val isLowUvNow: Boolean = false,
    val instantaneousUnprotectedMinutes: Int? = null,
    val instantaneousProtectedMinutes: Int? = null,
    val remainingDayUnprotectedMedPercent: Int = 0,
    val remainingDayProtectedMedPercent: Int = 0,
    val medMultiplier: Double = 1.0,
    val targetMedJoulesPerSqM: Double = 0.0,
)

/**
 * Erythemal dose threshold presets expressed as multiples of 1 MED (Minimal Erythemal Dose).
 * Users can also pick any continuous value between [ExposureEngine.MIN_MED_MULTIPLIER] and
 * [ExposureEngine.MAX_MED_MULTIPLIER].
 */
enum class MedDosePreset(
    val multiplier: Double,
    val shortLabel: String,
    val label: String,
    val summary: String,
) {
    SUB_ERYTHEMAL(0.5, "0.5×", "Sub-MED", "Conservative margin well below visible redness"),
    STANDARD(1.0, "1.0×", "Minimal (1 MED)", "Standard threshold of barely perceptible pinkness"),
    MODERATE(1.5, "1.5×", "Moderate", "Distinct redness on untanned skin, or ~1 MED when acclimated"),
    MAXIMAL(2.0, "2.0×", "Maximal", "Strong erythema / maximal dose for deeply acclimated skin"),
    BEYOND(3.0, "3.0×", "Beyond Max", "Severe sunburn dose threshold beyond maximal MED");

    companion object {
        fun exactFor(multiplier: Double): MedDosePreset? =
            entries.firstOrNull { kotlin.math.abs(it.multiplier - multiplier) < 0.025 }

        fun describe(multiplier: Double): Pair<String, String> = when {
            multiplier < 0.75 -> "Sub-MED" to "Conservative buffer below minimal redness"
            multiplier < 1.15 -> "Minimal (1 MED)" to "Standard threshold where faint pinkness begins"
            multiplier < 1.75 -> "Moderate MED" to "Clear erythema on untanned skin, or ~1 MED if tanned"
            multiplier < 2.25 -> "Maximal MED" to "Strong erythema / upper limit for acclimated skin"
            else -> "Beyond Maximal" to "High-dose severe erythema threshold beyond maximal MED"
        }
    }
}

enum class TanningSuitability {
    NOT_ADVISABLE,
    NARROW_MARGIN,
    GOOD,
    HIGH_PIGMENT,
}

/**
 * Photobiological tanning exposure window per exposed side based on Fitzpatrick skin type's
 * Minimal Melanogenic Dose (MMD) relative to Minimal Erythemal Dose (MED).
 */
data class TanningEstimate(
    val skinType: FitzpatrickSkinType,
    val suitability: TanningSuitability,
    val isAdvisable: Boolean,
    val minMinutes: Int?,
    val optimalMinutes: Int?,
    val elevatedMinutes: Int?,
    val maxMinutes: Int?,
    val selectedMinutes: Int?,
    val minMedPercent: Int,
    val optimalMedPercent: Int,
    val elevatedMedPercent: Int = 80,
    val maxMedPercent: Int = 100,
    val selectedMedFraction: Double = optimalMedPercent / 100.0,
    val isUvTooLowNow: Boolean,
    val isUnreachableToday: Boolean,
    val note: String,
) {
    val selectedMedPercent: Int
        get() = (selectedMedFraction * 100.0).roundToInt()
}

data class ActivityAdvice(
    val activity: OutdoorActivity,
    val headline: String,
    val priorityBodyAreas: List<String>,
    val tips: List<String>,
)

data class SunbathingSegment(
    val position: SunbathingPosition?,
    val durationSeconds: Int,
    val avgUvi: Double,
    val estimatedMedPercent: Double,
    val isBreak: Boolean = false,
)

data class SunbathingSchedule(
    val mode: RotationTimerMode,
    val alignment: HorizontalSunAlignment,
    val segments: List<SunbathingSegment>,
    val startSunAzimuthDeg: Double,
    val endSunAzimuthDeg: Double,
    val startSunAltitudeDeg: Double,
) {
    val totalDurationSeconds: Int get() = segments.sumOf { it.durationSeconds }
    val exposureDurationSeconds: Int get() = segments.filter { !it.isBreak }.sumOf { it.durationSeconds }
}

/**
 * Evidence-based daily Vitamin D intake / synthesis goal presets spanning 400 IU to 5,000 IU.
 */
enum class VitaminDGoalPreset(
    val iu: Int,
    val shortLabel: String,
    val guideline: String,
    val summary: String,
) {
    NHS_400(400, "400", "UK NHS / SACN", "Minimum daily baseline"),
    NIH_600(600, "600", "NIH / IOM RDA", "US & Canada adults 1–70 RDA"),
    EFSA_800(800, "800", "EFSA / 70+", "EU guideline & ages 70+"),
    STANDARD_1000(1000, "1,000", "Standard Daily", "Common clinical daily target"),
    ENDOCRINE_1500(1500, "1,500", "Endocrine Society", "Daily maintenance floor"),
    OPTIMAL_2000(2000, "2,000", "Optimal Daily", "Endocrine maintenance / active"),
    HIGH_3000(3000, "3,000", "High Daily", "Low-sun / winter recovery"),
    UPPER_4000(4000, "4,000", "NIH Upper Limit", "NIH & EFSA daily upper limit"),
    REPLETION_5000(5000, "5,000", "High Repletion", "Short-term repletion target");

    val mcgLabel: String
        get() = ExposureEngine.formatMcgFromIu(iu)

    companion object {
        fun nearestFor(iu: Int): VitaminDGoalPreset =
            entries.minByOrNull { kotlin.math.abs(it.iu - iu) } ?: STANDARD_1000
    }
}

/**
 * Modeled cutaneous Vitamin D3 synthesis estimate starting at a given time under active sky
 * conditions, skin phototype, sunscreen SPF, and exposed body surface area.
 */
data class VitaminDEstimate(
    val goalIu: Int,
    val currentRateIuPerMin: Double,
    val minutesToGoal: Int?,
    val goalUnreachableToday: Boolean,
    val iuIn15Min: Int,
    val iuIn30Min: Int,
    val maxRemainingTodayIu: Int,
    val iuBeforeBurnLimit: Int?,
    val reachesGoalBeforeBurn: Boolean,
    val isUvbSufficientNow: Boolean,
)

object ExposureEngine {
    // WHO / CIE definition: 1 UVI = 0.025 W/m² = 1.5 J / (min · m²) of erythemal irradiance.
    const val ERYTHEMAL_JOULES_PER_MIN_PER_UVI = 1.5
    const val MIN_MED_MULTIPLIER = 0.25
    const val MAX_MED_MULTIPLIER = 4.0
    const val MED_MULTIPLIER_STEP = 0.05
    const val VITAMIN_D_MIN_GOAL_IU = 400
    const val VITAMIN_D_MAX_GOAL_IU = 5000
    const val VITAMIN_D_STEP_IU = 200
    const val VITAMIN_D_DAILY_SYNTHESIS_CAP_IU = 15_000.0
    // Calibrated to Holick / Webb & Engelsen: ~25% BSA at 0.25–0.28 UVB-MED yields ~1,000 IU.
    private const val VITAMIN_D_IU_PER_FULL_BODY_UVB_MED = 14_400.0
    private const val MIDDAY_UVB_ERYTHEMAL_FRACTION = 0.82
    private const val MIN_SIGNIFICANT_UVB_UVI = 0.03
    // WHO UVI < 0.5 corresponds to night, twilight, and low sun (< ~15°) with negligible burn risk.
    const val MIN_SIGNIFICANT_UVI = 0.5
    private const val MAX_SCAN_MINUTES = 720
    private const val DYNAMIC_SEGMENT_MIN_MINUTES = 5
    private const val DYNAMIC_SEGMENT_MAX_MINUTES = 60

    fun clampMedMultiplier(multiplier: Double): Double =
        multiplier.coerceIn(MIN_MED_MULTIPLIER, MAX_MED_MULTIPLIER)

    fun formatMedMultiplier(multiplier: Double): String {
        val clamped = clampMedMultiplier(multiplier)
        val hundredths = (clamped * 100.0).roundToInt()
        return if (hundredths % 10 == 0) {
            "%.1f×".format(java.util.Locale.US, hundredths / 100.0)
        } else {
            "%.2f×".format(java.util.Locale.US, hundredths / 100.0)
        }
    }

    fun formatMcgFromIu(iu: Int): String {
        val tenths = ((iu.coerceAtLeast(0) / 40.0) * 10.0).roundToInt()
        return if (tenths % 10 == 0) {
            "${tenths / 10} µg"
        } else {
            "%.1f µg".format(java.util.Locale.US, tenths / 10.0)
        }
    }

    /**
     * Instantaneous time to [medMultiplier] × MED (minutes) at a constant [uvIndex].
     * Returns `null` when UV is negligible (`< 0.5`).
     */
    fun instantaneousBurnMinutes(
        uvIndex: Double,
        skinType: FitzpatrickSkinType,
        spf: SpfOption = SpfOption.NONE,
        medMultiplier: Double = 1.0,
    ): Double? {
        if (!uvIndex.isFinite() || uvIndex < MIN_SIGNIFICANT_UVI) return null
        val safeMult = clampMedMultiplier(medMultiplier)
        val doseRatePerMin = uvIndex * ERYTHEMAL_JOULES_PER_MIN_PER_UVI
        val effectiveMed = skinType.medJoulesPerSqM * safeMult * spf.effectiveFactor
        return effectiveMed / doseRatePerMin
    }

    /**
     * Integrates predicted erythemal UV dose forward minute-by-minute from [startTime]
     * using real solar ephemeris + active [conditions], accurately reflecting rising morning UV
     * or falling afternoon UV.
     *
     * When current UV is negligible (`< 0.5`), returns `isLowUvNow = true` immediately instead of
     * integrating across distant midday hours, preventing inverted burn estimates at low sun angles.
     */
    fun calculateBurnTime(
        startTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        activity: OutdoorActivity,
        currentUviOverride: Double? = null,
        medMultiplier: Double = 1.0,
        liveCalibration: LiveHourlyCalibration? = null,
    ): BurnTimeEstimate {
        val safeMult = clampMedMultiplier(medMultiplier)
        val targetUnprotected = skinType.medJoulesPerSqM * safeMult
        val targetProtected = targetUnprotected * spf.effectiveFactor
        val startDate = startTime.toLocalDate()
        val dailyOzone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = startDate,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val dailyAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, startDate)

        fun uviAtOffsetMinutes(offsetMin: Int): Double {
            if (offsetMin == 0 && currentUviOverride != null && currentUviOverride.isFinite()) {
                return currentUviOverride.coerceAtLeast(0.0)
            }
            val t = startTime.plusMinutes(offsetMin.toLong())
            val pos = SolarEphemeris.calculatePosition(t, coordinates)
            if (pos.altitude <= -12.0) return 0.0
            val cal = liveCalibration?.takeIf { it.appliesTo(t.toLocalDate(), t.zone) }
            val wallHour = t.hour + t.minute / 60.0 + t.second / 3600.0
            val m = SunMetrics.calculateMetrics(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = dailyOzone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt(pos.distanceAu),
                conditions = conditions,
                aod550 = dailyAod,
                liveCalibration = cal,
                wallClockHour = wallHour,
            )
            return m.uvIntensity.coerceAtLeast(0.0)
        }

        val uviNow = uviAtOffsetMinutes(0)
        val reapply = spf.reapplyIntervalMinutes(activity)

        if (uviNow < MIN_SIGNIFICANT_UVI) {
            return BurnTimeEstimate(
                currentUvi = uviNow,
                unprotectedMinutes = null,
                protectedMinutes = null,
                unprotectedNoBurnToday = true,
                protectedNoBurnToday = true,
                reapplyMinutes = reapply,
                peakUpcomingUvi = uviNow,
                isLowUvNow = true,
                instantaneousUnprotectedMinutes = null,
                instantaneousProtectedMinutes = null,
                remainingDayUnprotectedMedPercent = 0,
                remainingDayProtectedMedPercent = 0,
                medMultiplier = safeMult,
                targetMedJoulesPerSqM = targetUnprotected,
            )
        }

        val instantUnprot = instantaneousBurnMinutes(uviNow, skinType, SpfOption.NONE, safeMult)
            ?.roundToInt()?.coerceAtLeast(1)
        val instantProt = instantaneousBurnMinutes(uviNow, skinType, spf, safeMult)
            ?.roundToInt()?.coerceAtLeast(1)

        var cumDose = 0.0
        var unprotMin: Int? = null
        var protMin: Int? = null
        var peakUvi = uviNow
        var consecutiveZero = 0

        // Coarse-fine 2-minute step integration (fast ~3ms max while exact to ±1 min)
        val stepMin = 2
        var minute = 0
        while (minute < MAX_SCAN_MINUTES) {
            val uvi = uviAtOffsetMinutes(minute + stepMin / 2)
            if (uvi > peakUvi) peakUvi = uvi

            if (uvi < 0.01) {
                consecutiveZero++
                if (consecutiveZero >= 15) break // sun has set
            } else {
                consecutiveZero = 0
                val deltaDose = uvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI * stepMin
                val prevDose = cumDose
                cumDose += deltaDose

                if (unprotMin == null && cumDose >= targetUnprotected) {
                    val frac = ((targetUnprotected - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    unprotMin = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (spf != SpfOption.NONE && protMin == null && cumDose >= targetProtected) {
                    val frac = ((targetProtected - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    protMin = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (unprotMin != null && (spf == SpfOption.NONE || protMin != null)) {
                    break
                }
            }
            minute += stepMin
        }

        val finalProtMin = if (spf == SpfOption.NONE) unprotMin else protMin
        val remUnprotPct = if (unprotMin != null) {
            100
        } else {
            ((cumDose / targetUnprotected) * 100.0).roundToInt().coerceIn(0, 99)
        }
        val remProtPct = if (finalProtMin != null) {
            100
        } else {
            ((cumDose / targetProtected) * 100.0).roundToInt().coerceIn(0, 99)
        }

        return BurnTimeEstimate(
            currentUvi = uviNow,
            unprotectedMinutes = unprotMin,
            protectedMinutes = finalProtMin,
            unprotectedNoBurnToday = unprotMin == null,
            protectedNoBurnToday = finalProtMin == null,
            reapplyMinutes = reapply,
            peakUpcomingUvi = peakUvi,
            isLowUvNow = false,
            instantaneousUnprotectedMinutes = instantUnprot,
            instantaneousProtectedMinutes = instantProt,
            remainingDayUnprotectedMedPercent = remUnprotPct,
            remainingDayProtectedMedPercent = remProtPct,
            medMultiplier = safeMult,
            targetMedJoulesPerSqM = targetUnprotected,
        )
    }

    /**
     * Estimates minimum and optimal sub-erythemal exposure times (per exposed side) to trigger
     * delayed melanogenesis (tanning) based on Fitzpatrick skin type, active SPF, and predicted
     * solar UV trajectory.
     *
     * Fitzpatrick Type I burns before producing meaningful melanin (`MMD > MED`), so tanning is
     * flagged as not advisable.
     */
    fun calculateTanningWindow(
        startTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        currentUviOverride: Double? = null,
        selectedFraction: Double? = null,
        medMultiplier: Double = 1.0,
        liveCalibration: LiveHourlyCalibration? = null,
    ): TanningEstimate {
        val (suitability, minFrac, optFrac) = when (skinType) {
            FitzpatrickSkinType.TYPE_I -> return TanningEstimate(
                skinType = skinType,
                suitability = TanningSuitability.NOT_ADVISABLE,
                isAdvisable = false,
                minMinutes = null,
                optimalMinutes = null,
                elevatedMinutes = null,
                maxMinutes = null,
                selectedMinutes = null,
                minMedPercent = 0,
                optimalMedPercent = 0,
                elevatedMedPercent = 80,
                maxMedPercent = 100,
                selectedMedFraction = 0.0,
                isUvTooLowNow = false,
                isUnreachableToday = false,
                note = "Type I skin burns before triggering melanin synthesis, so tanning isn't advisable. Enjoy the sun with SPF 30–50+, shade breaks, and light cover.",
            )
            FitzpatrickSkinType.TYPE_II -> Triple(TanningSuitability.NARROW_MARGIN, 0.50, 0.65)
            FitzpatrickSkinType.TYPE_III -> Triple(TanningSuitability.GOOD, 0.45, 0.65)
            FitzpatrickSkinType.TYPE_IV -> Triple(TanningSuitability.GOOD, 0.40, 0.60)
            FitzpatrickSkinType.TYPE_V -> Triple(TanningSuitability.GOOD, 0.35, 0.55)
            FitzpatrickSkinType.TYPE_VI -> Triple(TanningSuitability.HIGH_PIGMENT, 0.30, 0.50)
        }
        val elevFrac = 0.80
        val maxFrac = 1.00
        val effectiveSelectedFrac = (selectedFraction ?: optFrac).coerceIn(minFrac, maxFrac)
        val minPct = (minFrac * 100.0).roundToInt()
        val optPct = (optFrac * 100.0).roundToInt()

        val startDate = startTime.toLocalDate()
        val dailyOzone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = startDate,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val dailyAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, startDate)

        fun uviAtOffsetMinutes(offsetMin: Int): Double {
            if (offsetMin == 0 && currentUviOverride != null && currentUviOverride.isFinite()) {
                return currentUviOverride.coerceAtLeast(0.0)
            }
            val t = startTime.plusMinutes(offsetMin.toLong())
            val pos = SolarEphemeris.calculatePosition(t, coordinates)
            if (pos.altitude <= -12.0) return 0.0
            val cal = liveCalibration?.takeIf { it.appliesTo(t.toLocalDate(), t.zone) }
            val wallHour = t.hour + t.minute / 60.0 + t.second / 3600.0
            return SunMetrics.calculateMetrics(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = dailyOzone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt(pos.distanceAu),
                conditions = conditions,
                aod550 = dailyAod,
                liveCalibration = cal,
                wallClockHour = wallHour,
            ).uvIntensity.coerceAtLeast(0.0)
        }

        val uviNow = uviAtOffsetMinutes(0)
        if (uviNow < MIN_SIGNIFICANT_UVI) {
            return TanningEstimate(
                skinType = skinType,
                suitability = suitability,
                isAdvisable = true,
                minMinutes = null,
                optimalMinutes = null,
                elevatedMinutes = null,
                maxMinutes = null,
                selectedMinutes = null,
                minMedPercent = minPct,
                optimalMedPercent = optPct,
                elevatedMedPercent = 80,
                maxMedPercent = 100,
                selectedMedFraction = effectiveSelectedFrac,
                isUvTooLowNow = true,
                isUnreachableToday = true,
                note = "UV is too low right now to trigger tanning — best window is closer to midday.",
            )
        }

        val effectiveMed = skinType.medJoulesPerSqM * clampMedMultiplier(medMultiplier) * spf.effectiveFactor
        val targetMinDose = effectiveMed * minFrac
        val targetOptDose = effectiveMed * optFrac
        val targetElevDose = effectiveMed * elevFrac
        val targetMaxDose = effectiveMed * maxFrac
        val targetSelectedDose = effectiveMed * effectiveSelectedFrac

        var cumDose = 0.0
        var minMinutes: Int? = null
        var optMinutes: Int? = null
        var elevMinutes: Int? = null
        var maxMinutes: Int? = null
        var selectedMinutes: Int? = null
        var consecutiveZero = 0

        val stepMin = 2
        var minute = 0
        while (minute < MAX_SCAN_MINUTES) {
            val uvi = uviAtOffsetMinutes(minute + stepMin / 2)
            if (uvi < 0.01) {
                consecutiveZero++
                if (consecutiveZero >= 15) break
            } else {
                consecutiveZero = 0
                val deltaDose = uvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI * stepMin
                val prevDose = cumDose
                cumDose += deltaDose

                if (minMinutes == null && cumDose >= targetMinDose) {
                    val frac = ((targetMinDose - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    minMinutes = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (optMinutes == null && cumDose >= targetOptDose) {
                    val frac = ((targetOptDose - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    optMinutes = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (elevMinutes == null && cumDose >= targetElevDose) {
                    val frac = ((targetElevDose - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    elevMinutes = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (selectedMinutes == null && cumDose >= targetSelectedDose) {
                    val frac = ((targetSelectedDose - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    selectedMinutes = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
                if (cumDose >= targetMaxDose) {
                    val frac = ((targetMaxDose - prevDose) / deltaDose).coerceIn(0.0, 1.0)
                    maxMinutes = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                    break
                }
            }
            minute += stepMin
        }

        val note = when {
            minMinutes == null -> "Remaining daylight UV is below your tanning threshold today."
            optMinutes == null -> "Enough daylight left for a light base (~${formatDurationCompact(minMinutes)}), below optimal target."
            effectiveSelectedFrac >= 0.95 ->
                "At 100% MED you are right at the burn threshold — rotate promptly and avoid overrunning."
            effectiveSelectedFrac >= 0.78 ->
                "Elevated dose (80%+) pushes close to redness — watch shoulders, nose, and tops of feet."
            skinType == FitzpatrickSkinType.TYPE_II ->
                "Light tan only — narrow margin before burning; rotate sides and stop well before burn time."
            skinType == FitzpatrickSkinType.TYPE_III ->
                "Steady tanning window — build color gradually over sessions while staying safely below burn time."
            skinType == FitzpatrickSkinType.TYPE_IV ->
                "Tans easily with a comfortable buffer below burn time."
            skinType == FitzpatrickSkinType.TYPE_V ->
                "Tans readily — gradual sessions give even tone while protecting your skin barrier."
            else ->
                "Deep natural melanin baseline — optional subtle darkening; SPF still helps guard against photoaging."
        }

        return TanningEstimate(
            skinType = skinType,
            suitability = suitability,
            isAdvisable = true,
            minMinutes = minMinutes,
            optimalMinutes = optMinutes,
            elevatedMinutes = elevMinutes,
            maxMinutes = maxMinutes,
            selectedMinutes = selectedMinutes,
            minMedPercent = minPct,
            optimalMedPercent = optPct,
            elevatedMedPercent = 80,
            maxMedPercent = 100,
            selectedMedFraction = effectiveSelectedFrac,
            isUvTooLowNow = false,
            isUnreachableToday = minMinutes == null,
            note = note,
        )
    }

    /**
     * Computes covered/exposed body surface area % and lists zones still needing sunscreen or gear.
     */
    fun calculateCoverage(
        clothing: ClothingCoverage,
        accessories: Set<ProtectionAccessory>,
    ): CoverageSummary {
        val extra = accessories.sumOf { it.extraCoveredPercent }
        val covered = (clothing.baseCoveredPercent + extra).coerceIn(0, 98)
        val exposed = (100 - covered).coerceIn(2, 100)

        val zones = mutableListOf<String>()
        if (ProtectionAccessory.HAT !in accessories) {
            zones.add("Face & ears")
        }
        if (ProtectionAccessory.LIP_BALM !in accessories) {
            zones.add("Lips")
        }
        if (ProtectionAccessory.NECK_GAITER !in accessories && ProtectionAccessory.HAT !in accessories) {
            zones.add("Back of neck")
        }
        if (ProtectionAccessory.SUNGLASSES !in accessories) {
            zones.add("Eyes")
        }
        when (clothing) {
            ClothingCoverage.SWIMWEAR -> {
                zones.addAll(listOf("Shoulders", "Torso & back", "Arms", "Legs & feet"))
            }
            ClothingCoverage.SHORTS_AND_TEE -> {
                zones.addAll(listOf("Forearms", "Lower legs"))
                if (ProtectionAccessory.GLOVES !in accessories) zones.add("Hands")
            }
            ClothingCoverage.LONG_SLEEVES -> {
                if (ProtectionAccessory.GLOVES !in accessories) zones.add("Hands & wrists")
            }
            ClothingCoverage.FULL_COVER -> {
                if (ProtectionAccessory.GLOVES !in accessories) zones.add("Backs of hands")
            }
        }

        return CoverageSummary(
            coveredPercent = covered,
            exposedPercent = exposed,
            stillExposedZones = zones.distinct(),
        )
    }

    /**
     * Produces actionable, non-preachy protection advice tailored to the user's chosen activity,
     * current atmospheric/terrain conditions, altitude, and selected gear.
     *
     * Never discourages going outside — focuses purely on hotspots and practical protection.
     */
    fun buildActivityAdvice(
        activity: OutdoorActivity,
        currentUvIndex: Double,
        altitudeMeters: Double,
        conditions: AtmosphericConditions,
        clothing: ClothingCoverage,
        accessories: Set<ProtectionAccessory>,
        spf: SpfOption,
    ): ActivityAdvice {
        val areas = mutableListOf<String>()
        val tips = mutableListOf<String>()

        when (activity) {
            OutdoorActivity.SUNBATHING -> {
                areas += listOf("Shoulders", "Nose bridge", "Chest & lower back", "Tops of feet", "Knees", "Lips")
                tips += "Lying flat maximizes overhead UV angle — coat shoulders, collarbones, shins, and the tops of your feet."
                tips += "Rotate sides on a schedule so no single surface quietly accumulates a full burn dose."
            }
            OutdoorActivity.TREKKING -> {
                areas += listOf("Back of neck", "Ears", "Nose & cheeks", "Forearms", "Calves")
                tips += "Backpack straps rub sunscreen off shoulders and upper chest — layer extra SPF or UPF fabric under straps."
                if (altitudeMeters >= 600.0) {
                    val boostPct = ((altitudeMeters / 1000.0) * 6.5).roundToInt().coerceAtLeast(4)
                    tips += "At ${altitudeMeters.roundToInt()} m elevation, thinner air boosts UV by roughly +$boostPct% compared to sea level."
                } else {
                    tips += "Cover the back of your neck and ear rims, which catch steady sun even when facing away from it."
                }
            }
            OutdoorActivity.SWIMMING -> {
                areas += listOf("Shoulders & upper back", "Nose & cheeks", "Back of knees", "Calves", "Parted scalp")
                tips += "Water droplets act like tiny lenses and wash sunscreen away — use water-resistant SPF and reapply every 40–80 min and after toweling."
                tips += "Surface glare reflects UV onto your face, chin, and shoulders even while floating."
            }
            OutdoorActivity.RUNNING -> {
                areas += listOf("Forehead & brow", "Ears", "Shoulders", "Back of neck", "Backs of hands")
                tips += "Pick a sweat-resistant sport formula or mineral stick around your brow so perspiration doesn't carry it into your eyes."
                tips += "Ears, collarbones, and the back of the neck take constant exposure when running in a single direction."
            }
            OutdoorActivity.CYCLING -> {
                areas += listOf("Back of neck", "Backs of hands", "Forearms", "Knees & thighs", "Ears & nose")
                tips += "Forward riding posture exposes your forearms, knees, and neck continuously — don't forget helmet vents on thin hair."
                tips += "Wind chill hides skin heat, so track exposure by time rather than how warm your skin feels."
            }
            OutdoorActivity.SKIING -> {
                areas += listOf("Under chin & nose", "Lips", "Cheeks", "Eyelids / eyes", "Wrists")
                tips += "Fresh snow reflects up to 80% of UV upward — apply SPF under your chin, nostrils, and lower lip."
                if (altitudeMeters >= 800.0) {
                    val boostPct = ((altitudeMeters / 1000.0) * 7.0).roundToInt()
                    tips += "High-altitude thin air (+$boostPct% UV) plus cold wind dries skin quickly; use a thick SPF balm on lips and cheeks."
                } else {
                    tips += "Use UV400 wraparound goggles or sunglasses to protect eyes from intense snow glare."
                }
            }
            OutdoorActivity.EVERYDAY -> {
                areas += listOf("Face & nose", "Lips", "Neck & collarbone", "Backs of hands", "Forearms")
                tips += "The nose, cheekbones, neck, and backs of hands collect the majority of daily cumulative UV."
                tips += "Keep a compact SPF lip balm and sunglasses handy for bright midday errands."
            }
        }

        // Remove areas already covered by selected clothing or accessories to keep priority focus sharp
        if (clothing == ClothingCoverage.LONG_SLEEVES || clothing == ClothingCoverage.FULL_COVER) {
            areas.removeAll {
                it.contains("shoulder", ignoreCase = true) ||
                    it.contains("forearm", ignoreCase = true) ||
                    it.contains("chest", ignoreCase = true) ||
                    it.contains("back", ignoreCase = true) ||
                    it.contains("calves", ignoreCase = true) ||
                    it.contains("knee", ignoreCase = true)
            }
        }
        if (ProtectionAccessory.GLOVES in accessories) {
            areas.removeAll { it.contains("hand", ignoreCase = true) || it.contains("wrist", ignoreCase = true) }
        }
        if (ProtectionAccessory.LIP_BALM in accessories) {
            areas.removeAll { it.equals("Lips", ignoreCase = true) }
        }
        if (ProtectionAccessory.NECK_GAITER in accessories) {
            areas.removeAll { it.contains("neck", ignoreCase = true) }
        }
        if (ProtectionAccessory.HAT in accessories) {
            areas.removeAll { it.contains("scalp", ignoreCase = true) }
        }

        // Add contextual environment / gear tips
        if (conditions.hasClouds && currentUvIndex >= 1.5) {
            val uvPassPct = (conditions.uvCloudModificationFactor() * 100.0).roundToInt()
            tips += "Clouds cut visible glare more than UV — roughly $uvPassPct% of clear-sky UV is still reaching the ground."
        }
        if (conditions.groundSurface == GroundSurface.BEACH || conditions.groundSurface == GroundSurface.WATER) {
            tips += "${conditions.groundSurface.label} reflection adds extra UV from below — cover under-chin and under-brim areas too."
        }
        if (spf == SpfOption.NONE && currentUvIndex >= 3.0) {
            tips += "Apply broad-spectrum SPF 30+ to exposed zones about 15 min before peak sun to extend comfortable outdoor time."
        } else if (spf != SpfOption.NONE && ProtectionAccessory.SUNGLASSES !in accessories && currentUvIndex >= 3.0) {
            tips += "Pair your ${spf.label} with UV400 sunglasses to shield your eyes and the thin skin around your eyelids."
        }

        val headline = when {
            currentUvIndex < 1.0 -> "Minimal UV right now — easy conditions for ${activity.label.lowercase()}."
            currentUvIndex < 3.0 -> "Gentle UV — light targeted protection keeps ${activity.label.lowercase()} effortless."
            currentUvIndex < 6.0 -> "Moderate UV — focus coverage on the key ${activity.label.lowercase()} hotspots below."
            currentUvIndex < 8.0 -> "Strong UV — dial in coverage and reapplication on exposed zones."
            else -> "Intense UV — prioritize high-exposure hotspots and keep reapplication steady."
        }

        return ActivityAdvice(
            activity = activity,
            headline = headline,
            priorityBodyAreas = areas.distinct().take(6),
            tips = tips.distinct().take(4),
        )
    }

    /**
     * Generates a sunbathing rotation schedule for the chosen [orderedPositions].
     *
     * - [RotationTimerMode.FIXED]: assigns [fixedMinutesPerSegment] to every enabled orientation.
     * - [RotationTimerMode.DYNAMIC_UV]: integrates real erythemal UV Index over upcoming minutes so
     *   every segment on a given body side (Front or Back) receives an equal safe erythemal UV dose
     *   ([targetMedFraction] of the user's effective MED split evenly across that side's orientations).
     */
    fun buildSunbathingSchedule(
        mode: RotationTimerMode,
        orderedPositions: List<SunbathingPosition>,
        alignment: HorizontalSunAlignment,
        fixedMinutesPerSegment: Int,
        startTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        targetMedFraction: Double = 0.65,
        medMultiplier: Double = 1.0,
        breakAfterEachMinutes: Int = 0,
        liveCalibration: LiveHourlyCalibration? = null,
    ): SunbathingSchedule {
        val startPos = SolarEphemeris.calculatePosition(startTime, coordinates)
        if (orderedPositions.isEmpty()) {
            return SunbathingSchedule(
                mode = mode,
                alignment = alignment,
                segments = emptyList(),
                startSunAzimuthDeg = startPos.azimuth,
                endSunAzimuthDeg = startPos.azimuth,
                startSunAltitudeDeg = startPos.altitude,
            )
        }

        val startDate = startTime.toLocalDate()
        val dailyOzone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = startDate,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val dailyAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, startDate)
        val effectiveMed = skinType.medJoulesPerSqM * clampMedMultiplier(medMultiplier) * spf.effectiveFactor
        val safeBreakMinutes = breakAfterEachMinutes.coerceIn(0, 180)

        fun uviAt(time: ZonedDateTime): Double {
            val pos = SolarEphemeris.calculatePosition(time, coordinates)
            if (pos.altitude <= -12.0) return 0.0
            val cal = liveCalibration?.takeIf { it.appliesTo(time.toLocalDate(), time.zone) }
            val wallHour = time.hour + time.minute / 60.0 + time.second / 3600.0
            return SunMetrics.calculateMetrics(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = dailyOzone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt(pos.distanceAu),
                conditions = conditions,
                aod550 = dailyAod,
                liveCalibration = cal,
                wallClockHour = wallHour,
            ).uvIntensity.coerceAtLeast(0.0)
        }

        val frontCount = orderedPositions.count { it.isFront }.coerceAtLeast(1)
        val backCount = orderedPositions.count { !it.isFront }.coerceAtLeast(1)
        val minSegmentMinutes = fixedMinutesPerSegment.coerceIn(DYNAMIC_SEGMENT_MIN_MINUTES, DYNAMIC_SEGMENT_MAX_MINUTES)
        val maxDynamicMinutes = maxOf(90, minSegmentMinutes * 3).coerceAtMost(180)

        val sessionPeakUvi = if (mode == RotationTimerMode.DYNAMIC_UV) {
            val breakSpan = (orderedPositions.size - 1).coerceAtLeast(0) * safeBreakMinutes
            val scanMinutes = (orderedPositions.size * minSegmentMinutes * 2 + breakSpan).coerceIn(60, 300)
            var peak = uviAt(startTime)
            var offset = 5
            while (offset <= scanMinutes) {
                peak = maxOf(peak, uviAt(startTime.plusMinutes(offset.toLong())))
                offset += 5
            }
            peak
        } else {
            0.0
        }
        val minWindowPeakDose = minSegmentMinutes * sessionPeakUvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI

        val segments = mutableListOf<SunbathingSegment>()
        var cursorTime = startTime

        orderedPositions.forEachIndexed { posIdx, position ->
            if (mode == RotationTimerMode.FIXED) {
                val mins = fixedMinutesPerSegment.coerceIn(1, 120)
                val midUvi = uviAt(cursorTime.plusMinutes((mins / 2).toLong()))
                val dose = midUvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI * mins
                val medPct = (dose / effectiveMed * 100.0).coerceAtLeast(0.0)
                segments += SunbathingSegment(
                    position = position,
                    durationSeconds = mins * 60,
                    avgUvi = midUvi,
                    estimatedMedPercent = medPct,
                )
                cursorTime = cursorTime.plusMinutes(mins.toLong())
            } else if (sessionPeakUvi < 0.1) {
                segments += SunbathingSegment(
                    position = position,
                    durationSeconds = minSegmentMinutes * 60,
                    avgUvi = 0.0,
                    estimatedMedPercent = 0.0,
                )
                cursorTime = cursorTime.plusMinutes(minSegmentMinutes.toLong())
            } else {
                // Guarantee at least the user's chosen minimum window, lengthening dynamically
                // whenever UVI is lower or the target erythemal dose requires more time.
                val sameSideCount = if (position.isFront) frontCount else backCount
                val doseFromMedTarget = (effectiveMed * targetMedFraction.coerceIn(0.20, 1.0)) / sameSideCount
                val targetDose = maxOf(doseFromMedTarget, minWindowPeakDose)

                var doseAccum = 0.0
                var uviSum = 0.0
                var elapsedMin = 0

                while (elapsedMin < maxDynamicMinutes && (elapsedMin < minSegmentMinutes || doseAccum < targetDose)) {
                    val uvi = uviAt(cursorTime.plusMinutes(elapsedMin.toLong()))
                    uviSum += uvi
                    doseAccum += uvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI
                    elapsedMin++
                }

                val finalMin = elapsedMin.coerceIn(minSegmentMinutes, maxDynamicMinutes)
                val avgUvi = if (finalMin > 0) uviSum / finalMin else 0.0
                val medPct = (doseAccum / effectiveMed * 100.0).coerceAtLeast(0.0)
                segments += SunbathingSegment(
                    position = position,
                    durationSeconds = finalMin * 60,
                    avgUvi = avgUvi,
                    estimatedMedPercent = medPct,
                )
                cursorTime = cursorTime.plusMinutes(finalMin.toLong())
            }

            if (safeBreakMinutes > 0 && posIdx < orderedPositions.lastIndex) {
                segments += SunbathingSegment(
                    position = null,
                    durationSeconds = safeBreakMinutes * 60,
                    avgUvi = 0.0,
                    estimatedMedPercent = 0.0,
                    isBreak = true,
                )
                cursorTime = cursorTime.plusMinutes(safeBreakMinutes.toLong())
            }
        }

        val endPos = SolarEphemeris.calculatePosition(cursorTime, coordinates)
        return SunbathingSchedule(
            mode = mode,
            alignment = alignment,
            segments = segments,
            startSunAzimuthDeg = startPos.azimuth,
            endSunAzimuthDeg = endPos.azimuth,
            startSunAltitudeDeg = startPos.altitude,
        )
    }

    /**
     * Instantaneous cutaneous Vitamin D3 synthesis rate (IU/min) driven by UVB erythemal UV Index,
     * Fitzpatrick phototype melanin attenuation, sunscreen SPF attenuation, and exposed BSA %.
     */
    fun instantaneousVitaminDRateIuPerMin(
        uvbUvi: Double,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        exposedPercent: Int,
    ): Double {
        if (!uvbUvi.isFinite() || uvbUvi < MIN_SIGNIFICANT_UVB_UVI) return 0.0
        val exposedFraction = exposedPercent.coerceIn(2, 100) / 100.0
        val uvbDoseRatePerMin = uvbUvi * ERYTHEMAL_JOULES_PER_MIN_PER_UVI
        val effectiveUvbMed = skinType.medJoulesPerSqM * MIDDAY_UVB_ERYTHEMAL_FRACTION * spf.effectiveFactor
        return (VITAMIN_D_IU_PER_FULL_BODY_UVB_MED * exposedFraction * (uvbDoseRatePerMin / effectiveUvbMed))
            .coerceAtLeast(0.0)
    }

    /**
     * Integrates UVB-driven cutaneous Vitamin D3 synthesis forward from [startTime] over remaining
     * daylight to estimate synthesis rate, time to reach [goalIu], 15m/30m yields, and safe yield
     * within [protectedBurnMinutes].
     */
    fun calculateVitaminD(
        startTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        exposedPercent: Int,
        goalIu: Int,
        protectedBurnMinutes: Int? = null,
        liveCalibration: LiveHourlyCalibration? = null,
    ): VitaminDEstimate {
        val safeGoal = goalIu.coerceIn(VITAMIN_D_MIN_GOAL_IU, VITAMIN_D_MAX_GOAL_IU)
        val startDate = startTime.toLocalDate()
        val dailyOzone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = startDate,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val dailyAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, startDate)

        fun rateAtOffsetMinutes(offsetMin: Int): Double {
            val t = startTime.plusMinutes(offsetMin.toLong())
            val pos = SolarEphemeris.calculatePosition(t, coordinates)
            if (pos.altitude <= -6.0) return 0.0
            val cal = liveCalibration?.takeIf { it.appliesTo(t.toLocalDate(), t.zone) }
            val wallHour = t.hour + t.minute / 60.0 + t.second / 3600.0
            val uv = SunMetrics.calculateUvaUvb(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = dailyOzone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt(pos.distanceAu),
                conditions = conditions,
                aod550 = dailyAod,
                liveCalibration = cal,
                wallClockHour = wallHour,
            )
            return instantaneousVitaminDRateIuPerMin(
                uvbUvi = uv.uvbUvi,
                skinType = skinType,
                spf = spf,
                exposedPercent = exposedPercent,
            )
        }

        val currentRate = rateAtOffsetMinutes(0)
        var cumIu = 0.0
        var minutesToGoal: Int? = null
        var iu15: Double? = null
        var iu30: Double? = null
        var iuAtBurn: Double? = null
        var consecutiveZero = 0

        val stepMin = 2
        var minute = 0
        while (minute < MAX_SCAN_MINUTES) {
            val rate = rateAtOffsetMinutes(minute + stepMin / 2)
            val prevIu = cumIu
            if (rate < 0.05) {
                consecutiveZero++
                if (consecutiveZero >= 20 && minute >= 30) break
            } else {
                consecutiveZero = 0
                val deltaIu = rate * stepMin
                cumIu = (cumIu + deltaIu).coerceAtMost(VITAMIN_D_DAILY_SYNTHESIS_CAP_IU)

                if (minutesToGoal == null && cumIu >= safeGoal && deltaIu > 0.0) {
                    val frac = ((safeGoal - prevIu) / deltaIu).coerceIn(0.0, 1.0)
                    minutesToGoal = (minute + frac * stepMin).roundToInt().coerceAtLeast(1)
                }
            }

            val nextMin = minute + stepMin
            if (iu15 == null && nextMin >= 15) {
                val frac = ((15 - minute).toDouble() / stepMin).coerceIn(0.0, 1.0)
                iu15 = prevIu + (cumIu - prevIu) * frac
            }
            if (iu30 == null && nextMin >= 30) {
                val frac = ((30 - minute).toDouble() / stepMin).coerceIn(0.0, 1.0)
                iu30 = prevIu + (cumIu - prevIu) * frac
            }
            if (protectedBurnMinutes != null && iuAtBurn == null && nextMin >= protectedBurnMinutes) {
                val frac = ((protectedBurnMinutes - minute).toDouble() / stepMin).coerceIn(0.0, 1.0)
                iuAtBurn = prevIu + (cumIu - prevIu) * frac
            }

            if (cumIu >= VITAMIN_D_DAILY_SYNTHESIS_CAP_IU && nextMin >= 30 &&
                (protectedBurnMinutes == null || iuAtBurn != null)
            ) {
                break
            }
            minute = nextMin
        }

        val maxToday = cumIu.roundToInt()
        val finalIu15 = (iu15 ?: cumIu).roundToInt()
        val finalIu30 = (iu30 ?: cumIu).roundToInt()
        val finalIuBurn = protectedBurnMinutes?.let { (iuAtBurn ?: cumIu).roundToInt() }
        val reachesBeforeBurn = minutesToGoal != null &&
            (protectedBurnMinutes == null || minutesToGoal <= protectedBurnMinutes)

        return VitaminDEstimate(
            goalIu = safeGoal,
            currentRateIuPerMin = currentRate,
            minutesToGoal = minutesToGoal,
            goalUnreachableToday = minutesToGoal == null,
            iuIn15Min = finalIu15,
            iuIn30Min = finalIu30,
            maxRemainingTodayIu = maxToday,
            iuBeforeBurnLimit = finalIuBurn,
            reachesGoalBeforeBurn = reachesBeforeBurn,
            isUvbSufficientNow = currentRate >= 1.0,
        )
    }

    /**
     * Estimates Vitamin D3 synthesized (IU) over a planned [durationMinutes] exposure window
     * starting at [startTime].
     */
    fun estimateVitaminDForDuration(
        startTime: ZonedDateTime,
        durationMinutes: Int,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        skinType: FitzpatrickSkinType,
        spf: SpfOption,
        exposedPercent: Int,
        liveCalibration: LiveHourlyCalibration? = null,
    ): Int {
        val safeMinutes = durationMinutes.coerceIn(0, MAX_SCAN_MINUTES)
        if (safeMinutes == 0) return 0
        val startDate = startTime.toLocalDate()
        val dailyOzone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = startDate,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val dailyAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, startDate)
        var totalIu = 0.0
        val step = 2
        var m = 0
        while (m < safeMinutes) {
            val dt = minOf(step, safeMinutes - m)
            val t = startTime.plusMinutes((m + dt / 2).toLong())
            val pos = SolarEphemeris.calculatePosition(t, coordinates)
            if (pos.altitude > -6.0) {
                val cal = liveCalibration?.takeIf { it.appliesTo(t.toLocalDate(), t.zone) }
                val wallHour = t.hour + t.minute / 60.0 + t.second / 3600.0
                val uv = SunMetrics.calculateUvaUvb(
                    sunElevationDeg = pos.altitude,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = pos.distanceAu,
                    ozoneDU = dailyOzone,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt(pos.distanceAu),
                    conditions = conditions,
                    aod550 = dailyAod,
                    liveCalibration = cal,
                    wallClockHour = wallHour,
                )
                totalIu += instantaneousVitaminDRateIuPerMin(
                    uvbUvi = uv.uvbUvi,
                    skinType = skinType,
                    spf = spf,
                    exposedPercent = exposedPercent,
                ) * dt
            }
            m += dt
        }
        return totalIu.coerceAtMost(VITAMIN_D_DAILY_SYNTHESIS_CAP_IU).roundToInt()
    }

    fun formatIu(iu: Int): String = "%,d IU".format(java.util.Locale.US, iu.coerceAtLeast(0))

    fun formatDurationCompact(minutes: Int?): String {
        if (minutes == null) return "—"
        val m = minutes.coerceAtLeast(1)
        val hours = m / 60
        val rem = m % 60
        return when {
            hours == 0 -> "${rem}m"
            rem == 0 -> "${hours}h"
            else -> "${hours}h ${rem}m"
        }
    }

    fun formatTimerClock(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%02d:%02d".format(mins, secs)
    }

    fun azimuthToCardinal(azimuthDeg: Double): String {
        val dirs = arrayOf(
            "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
        )
        val norm = ((azimuthDeg % 360.0) + 360.0) % 360.0
        val idx = ((norm + 11.25) / 22.5).toInt() % 16
        return dirs[idx]
    }
}
