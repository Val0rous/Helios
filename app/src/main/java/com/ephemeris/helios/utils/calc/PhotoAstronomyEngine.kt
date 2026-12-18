package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * Computes photography-specific daily astronomy windows that blend with solar light phases:
 * - Low Moon windows (Moonrise & Moonset between apparent horizon and `12°` altitude),
 *   annotating Golden / Pink / Blue Hour overlaps for balanced foreground + Moon exposures.
 * - Supermoon & Micromoon detection (matching Helios's perigee/apogee full-moon thresholds).
 * - Milky Way Galactic Center (Sagittarius A*) dark-sky & moonless prime windows.
 * - Bright naked-eye planet visibility during evening & morning twilight.
 */
object PhotoAstronomyEngine {

    /** Upper altitude threshold for "Low Moon" telephoto/landscape compression windows. */
    const val LOW_MOON_MAX_ALT_DEG = 12.0

    /**
     * Returns whether a live lunar altitude lies inside the Low Moon photography band
     * (`horizonAltDeg .. LOW_MOON_MAX_ALT_DEG`), with an optional small [toleranceDeg]
     * to absorb 12-second live-tick drift and boundary interpolation rounding.
     */
    fun isAltitudeInLowMoonBand(
        altitudeDeg: Double,
        horizonAltDeg: Double,
        toleranceDeg: Double = 0.15,
    ): Boolean = altitudeDeg.isFinite() &&
        altitudeDeg >= (horizonAltDeg - toleranceDeg) &&
        altitudeDeg <= (LOW_MOON_MAX_ALT_DEG + toleranceDeg)

    /** Nominal mean Earth–Moon distance (IAU/NASA convention). */
    const val MEAN_LUNAR_DISTANCE_KM = 384_400.0
    const val SUPERMOON_MAX_DISTANCE_KM = 360_000.0
    const val MICROMOON_MIN_DISTANCE_KM = 405_000.0

    enum class MoonExtremeKind {
        SUPERMOON,
        MICROMOON,
    }

    data class MoonExtremeStatus(
        val kind: MoonExtremeKind,
        val distanceKm: Double,
        val sizeDeltaPercent: Double,
        val brightnessDeltaPercent: Double,
        val illuminationPercent: Double,
    )

    data class LowMoonWindow(
        val isRising: Boolean,
        val startHour: Double,
        val endHour: Double,
        val durationHours: Double,
        val horizonCrossingHour: Double?,
        val azimuthDeg: Double,
        val lightOverlapLabel: String?,
        val isPureDaylight: Boolean,
    )

    data class VisiblePlanetSnapshot(
        val planet: PlanetaryEphemeris.Planet,
        val altitude: Double,
        val azimuth: Double,
        val visualMagnitude: Double,
        val elongationDeg: Double,
    )

    data class TwilightPlanetOpportunity(
        val isEvening: Boolean,
        val startHour: Double,
        val endHour: Double,
        val sampleHour: Double,
        val planets: List<VisiblePlanetSnapshot>,
    )

    data class DailyPhotoAstronomy(
        val milkyWay: MilkyWayEphemeris.DailyVisibility,
        val milkyWaySeason: MilkyWayEphemeris.SeasonInfo? = null,
        val lowMoonWindows: List<LowMoonWindow>,
        val moonExtreme: MoonExtremeStatus?,
        val twilightPlanets: List<TwilightPlanetOpportunity>,
    )

    /**
     * Evaluates whether the Moon is currently in a Supermoon or Micromoon full-moon extreme.
     */
    fun evaluateMoonExtreme(
        distanceKm: Double,
        illuminationPercent: Double,
        phase: MoonMetrics.LunarPhase,
    ): MoonExtremeStatus? {
        if (!distanceKm.isFinite() || distanceKm <= 0.0) return null
        val isFullWindow = phase == MoonMetrics.LunarPhase.FULL_MOON || illuminationPercent >= 98.0
        if (!isFullWindow) return null

        val kind = when {
            distanceKm <= SUPERMOON_MAX_DISTANCE_KM -> MoonExtremeKind.SUPERMOON
            distanceKm >= MICROMOON_MIN_DISTANCE_KM -> MoonExtremeKind.MICROMOON
            else -> return null
        }

        val ratio = MEAN_LUNAR_DISTANCE_KM / distanceKm
        return MoonExtremeStatus(
            kind = kind,
            distanceKm = distanceKm,
            sizeDeltaPercent = (ratio - 1.0) * 100.0,
            brightnessDeltaPercent = (ratio * ratio - 1.0) * 100.0,
            illuminationPercent = illuminationPercent,
        )
    }

    /**
     * Computes all daily photography astronomy opportunities for [date] in [zoneId].
     */
    fun calculateDaily(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        sunEvents: SolarEphemeris.DailyEvents,
        sunChartArrays: ChartArrays,
        moonChartArrays: ChartArrays,
        moonDistanceKm: Double,
        moonIlluminationPercent: Double,
        moonPhase: MoonMetrics.LunarPhase,
    ): DailyPhotoAstronomy {
        val sunAltSampler = createChartSampler(sunChartArrays.timeXValues, sunChartArrays.yDataSets[Charts.Sun.Daily.Elevation], isCircularAzimuth = false)
        val moonAltSampler = createChartSampler(moonChartArrays.timeXValues, moonChartArrays.yDataSets[Charts.Moon.Daily.Elevation], isCircularAzimuth = false)
        val moonAzSampler = createChartSampler(moonChartArrays.timeXValues, moonChartArrays.xDataSets[Charts.Moon.Daily.Trajectory], isCircularAzimuth = true)

        val milkyWay = MilkyWayEphemeris.calculateDailyVisibility(
            date = date,
            zoneId = zoneId,
            coordinates = coordinates,
            moonIlluminationPercent = moonIlluminationPercent,
            sunAltitudeAtWallHour = sunAltSampler,
            moonAltitudeAtWallHour = moonAltSampler,
            moonAzimuthAtWallHour = moonAzSampler,
        )

        val lowMoonWindows = extractLowMoonWindows(
            coordinates = coordinates,
            sunAltAtHour = sunAltSampler,
            moonAltAtHour = moonAltSampler,
            moonAzAtHour = moonAzSampler,
        )

        val moonExtreme = evaluateMoonExtreme(
            distanceKm = moonDistanceKm,
            illuminationPercent = moonIlluminationPercent,
            phase = moonPhase,
        )

        val twilightPlanets = calculateTwilightPlanets(
            date = date,
            zoneId = zoneId,
            coordinates = coordinates,
            sunEvents = sunEvents,
        )

        return DailyPhotoAstronomy(
            milkyWay = milkyWay,
            lowMoonWindows = lowMoonWindows,
            moonExtreme = moonExtreme,
            twilightPlanets = twilightPlanets,
        )
    }

    /**
     * Scans the day's lunar altitude curve to find **Low Moon** photography windows
     * (`moonApparentHorizonAlt .. LOW_MOON_MAX_ALT_DEG`), separating Moonrise (rising) and
     * Moonset (setting) arcs and annotating any Golden / Pink / Blue Hour lighting overlap.
     */
    internal fun extractLowMoonWindows(
        coordinates: Coordinates,
        sunAltAtHour: (Double) -> Double,
        moonAltAtHour: (Double) -> Double,
        moonAzAtHour: (Double) -> Double,
    ): List<LowMoonWindow> {
        val horizonAlt = coordinates.moonApparentHorizonAlt
        val stepMinutes = 2.0
        val steps = (24.0 * 60.0 / stepMinutes).toInt()

        val hours = DoubleArray(steps + 1) { (it * stepMinutes / 60.0).coerceAtMost(24.0) }
        val moonAlts = DoubleArray(steps + 1) { moonAltAtHour(hours[it]) }
        val inBand = BooleanArray(steps + 1) { i ->
            moonAlts[i] >= horizonAlt && moonAlts[i] <= LOW_MOON_MAX_ALT_DEG
        }

        val windows = mutableListOf<LowMoonWindow>()
        var i = 0
        while (i <= steps) {
            if (!inBand[i]) {
                i++
                continue
            }
            val s = i
            while (i + 1 <= steps && inBand[i + 1]) {
                i++
            }
            val e = i
            val duration = hours[e] - hours[s]
            if (duration >= 6.0 / 60.0) {
                // Determine whether this low-moon arc is rising (Moonrise) or setting (Moonset).
                // If the Moon rises, peaks below 12°, and sets within one contiguous low arc,
                // split at the local apex into a rising arc and a setting arc!
                var apexIdx = s
                for (k in s..e) {
                    if (moonAlts[k] > moonAlts[apexIdx]) apexIdx = k
                }
                val crossesHorizonAtStart = s > 0 && moonAlts[s - 1] < horizonAlt
                val crossesHorizonAtEnd = e < steps && moonAlts[e + 1] < horizonAlt

                if (crossesHorizonAtStart && crossesHorizonAtEnd && apexIdx > s + 2 && apexIdx < e - 2) {
                    // Split into Moonrise arc (s..apex) and Moonset arc (apex..e)
                    buildLowMoonSegment(
                        startIdx = s,
                        endIdx = apexIdx,
                        isRising = true,
                        crossesHorizon = true,
                        hours = hours,
                        moonAlts = moonAlts,
                        horizonAlt = horizonAlt,
                        sunAltAtHour = sunAltAtHour,
                        moonAzAtHour = moonAzAtHour,
                    )?.let(windows::add)
                    buildLowMoonSegment(
                        startIdx = apexIdx,
                        endIdx = e,
                        isRising = false,
                        crossesHorizon = true,
                        hours = hours,
                        moonAlts = moonAlts,
                        horizonAlt = horizonAlt,
                        sunAltAtHour = sunAltAtHour,
                        moonAzAtHour = moonAzAtHour,
                    )?.let(windows::add)
                } else {
                    val isRising = when {
                        crossesHorizonAtStart && !crossesHorizonAtEnd -> true
                        crossesHorizonAtEnd && !crossesHorizonAtStart -> false
                        else -> moonAlts[e] >= moonAlts[s]
                    }
                    buildLowMoonSegment(
                        startIdx = s,
                        endIdx = e,
                        isRising = isRising,
                        crossesHorizon = if (isRising) crossesHorizonAtStart else crossesHorizonAtEnd,
                        hours = hours,
                        moonAlts = moonAlts,
                        horizonAlt = horizonAlt,
                        sunAltAtHour = sunAltAtHour,
                        moonAzAtHour = moonAzAtHour,
                    )?.let(windows::add)
                }
            }
            i++
        }

        return windows
    }

    private fun buildLowMoonSegment(
        startIdx: Int,
        endIdx: Int,
        isRising: Boolean,
        crossesHorizon: Boolean,
        hours: DoubleArray,
        moonAlts: DoubleArray,
        horizonAlt: Double,
        sunAltAtHour: (Double) -> Double,
        moonAzAtHour: (Double) -> Double,
    ): LowMoonWindow? {
        val horizonCrossingHour = when {
            isRising && crossesHorizon && startIdx > 0 -> {
                val a0 = moonAlts[startIdx - 1]
                val a1 = moonAlts[startIdx]
                val frac = ((horizonAlt - a0) / (a1 - a0).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                hours[startIdx - 1] + frac * (hours[startIdx] - hours[startIdx - 1])
            }
            !isRising && crossesHorizon && endIdx + 1 < hours.size -> {
                val a0 = moonAlts[endIdx]
                val a1 = moonAlts[endIdx + 1]
                val frac = ((a0 - horizonAlt) / (a0 - a1).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                hours[endIdx] + frac * (hours[endIdx + 1] - hours[endIdx])
            }
            else -> null
        }

        val upperCrossingHour = when {
            isRising && endIdx + 1 < hours.size && moonAlts[endIdx + 1] > LOW_MOON_MAX_ALT_DEG -> {
                val a0 = moonAlts[endIdx]
                val a1 = moonAlts[endIdx + 1]
                val frac = ((LOW_MOON_MAX_ALT_DEG - a0) / (a1 - a0).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                hours[endIdx] + frac * (hours[endIdx + 1] - hours[endIdx])
            }
            !isRising && startIdx > 0 && moonAlts[startIdx - 1] > LOW_MOON_MAX_ALT_DEG -> {
                val a0 = moonAlts[startIdx - 1]
                val a1 = moonAlts[startIdx]
                val frac = ((a0 - LOW_MOON_MAX_ALT_DEG) / (a0 - a1).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                hours[startIdx - 1] + frac * (hours[startIdx] - hours[startIdx - 1])
            }
            else -> null
        }

        val startHour = if (isRising) {
            horizonCrossingHour ?: hours[startIdx]
        } else {
            upperCrossingHour ?: hours[startIdx]
        }
        val endHour = if (isRising) {
            upperCrossingHour ?: hours[endIdx]
        } else {
            horizonCrossingHour ?: hours[endIdx]
        }
        val exactDuration = (endHour - startHour).coerceAtLeast(0.0)
        if (exactDuration < 5.0 / 60.0) return null

        val azSampleHour = horizonCrossingHour ?: if (isRising) startHour else endHour
        val azimuth = moonAzAtHour(azSampleHour)

        // Inspect solar altitude across the low-moon window to identify Golden/Pink/Blue overlap
        var hasGolden = false
        var hasPink = false
        var hasBlue = false
        var allDaylight = true
        for (k in startIdx..endIdx) {
            val sAlt = sunAltAtHour(hours[k])
            if (sAlt <= 6.0) allDaylight = false
            when {
                sAlt in 0.0..6.0 -> hasGolden = true
                sAlt in -4.0..<0.0 -> hasPink = true
                sAlt in -6.0..<-4.0 -> hasBlue = true
            }
        }
        val overlap = when {
            hasGolden && hasPink -> "Golden & Pink Hour"
            hasGolden -> "Golden Hour"
            hasPink -> "Pink Hour"
            hasBlue -> "Blue Hour"
            else -> null
        }

        return LowMoonWindow(
            isRising = isRising,
            startHour = startHour,
            endHour = endHour,
            durationHours = exactDuration,
            horizonCrossingHour = horizonCrossingHour,
            azimuthDeg = azimuth,
            lightOverlapLabel = overlap,
            isPureDaylight = allDaylight,
        )
    }

    private fun calculateTwilightPlanets(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        sunEvents: SolarEphemeris.DailyEvents,
    ): List<TwilightPlanetOpportunity> {
        val timeline = LocalDayTimeline(date, zoneId)
        val result = mutableListOf<TwilightPlanetOpportunity>()

        fun evaluateWindow(
            isEvening: Boolean,
            startWallHour: Double,
            endWallHour: Double,
            sampleWallHour: Double,
        ) {
            val elapsed = timeline.wallClockHourToElapsedHour(sampleWallHour)
            val zdt = timeline.elapsedHourToZonedDateTime(elapsed)
            val visible = PlanetaryEphemeris.Planet.entries.mapNotNull { planet ->
                val pos = PlanetaryEphemeris.calculatePosition(planet, zdt, coordinates)
                val minAlt = if (planet == PlanetaryEphemeris.Planet.MERCURY) 6.0 else 8.0
                val minElong = if (planet == PlanetaryEphemeris.Planet.MERCURY) 14.0 else 18.0
                if (pos.altitude >= minAlt && pos.elongationDeg >= minElong && pos.visualMagnitude <= 1.5) {
                    VisiblePlanetSnapshot(
                        planet = planet,
                        altitude = pos.altitude,
                        azimuth = pos.azimuth,
                        visualMagnitude = pos.visualMagnitude,
                        elongationDeg = pos.elongationDeg,
                    )
                } else {
                    null
                }
            }.sortedBy { it.visualMagnitude }

            if (visible.isNotEmpty()) {
                result += TwilightPlanetOpportunity(
                    isEvening = isEvening,
                    startHour = startWallHour,
                    endHour = endWallHour,
                    sampleHour = sampleWallHour,
                    planets = visible,
                )
            }
        }

        // Morning twilight planet window (between nautical dawn and civil dawn)
        val morningStart = sunEvents.dawnNautical
        val morningEnd = sunEvents.dawnCivil ?: sunEvents.sunrise
        if (morningStart != null && morningEnd != null && morningEnd > morningStart) {
            val mid = (morningStart + morningEnd) * 0.5
            evaluateWindow(
                isEvening = false,
                startWallHour = morningStart,
                endWallHour = morningEnd,
                sampleWallHour = mid,
            )
        }

        // Evening twilight planet window (between civil dusk and nautical dusk)
        val eveningStart = sunEvents.duskCivil ?: sunEvents.sunset
        val eveningEnd = sunEvents.duskNautical
        if (eveningStart != null && eveningEnd != null && eveningEnd > eveningStart) {
            val mid = (eveningStart + eveningEnd) * 0.5
            evaluateWindow(
                isEvening = true,
                startWallHour = eveningStart,
                endWallHour = eveningEnd,
                sampleWallHour = mid,
            )
        }

        return result
    }

    /**
     * Builds an O(1) linearly-interpolated sampler over Helios's precomputed daily [ChartArrays].
     */
    private fun createChartSampler(
        xs: FloatArray,
        ys: FloatArray?,
        isCircularAzimuth: Boolean,
    ): (Double) -> Double {
        if (xs.isEmpty() || ys == null || ys.isEmpty()) return { Double.NaN }
        val lastIdx = minOf(xs.lastIndex, ys.lastIndex)

        return { wallHour ->
            val clamped = wallHour.coerceIn(xs[0].toDouble(), xs[lastIdx].toDouble())
            val maxX = xs[lastIdx].toDouble().coerceAtLeast(1e-6)
            val approxIdx = ((clamped / maxX) * lastIdx).toInt().coerceIn(0, lastIdx)
            var lo = approxIdx
            while (lo > 0 && xs[lo] > clamped) lo--
            while (lo < lastIdx && xs[lo + 1] < clamped) lo++
            val hi = (lo + 1).coerceAtMost(lastIdx)
            if (lo == hi) {
                ys[lo].toDouble()
            } else {
                val span = (xs[hi] - xs[lo]).toDouble()
                val t = if (span > 1e-9) ((clamped - xs[lo]) / span).coerceIn(0.0, 1.0) else 0.0
                val y0 = ys[lo].toDouble()
                val y1 = ys[hi].toDouble()
                if (isCircularAzimuth && abs(y1 - y0) > 180.0) {
                    val delta = ((y1 - y0 + 540.0) % 360.0) - 180.0
                    ((y0 + t * delta) % 360.0 + 360.0) % 360.0
                } else {
                    y0 + t * (y1 - y0)
                }
            }
        }
    }
}
