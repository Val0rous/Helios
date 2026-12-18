package com.ephemeris.helios.ui.viewmodels

import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Primary photography opportunities that may drive the Home Photo card countdown and tint
 * its inner squircle when active. Alpenglow is intentionally excluded because mountains are
 * location-dependent; it is surfaced separately via [HomeAlpenglowSummary] / [HomePhotoPill].
 */
enum class HomePhotoOpportunityKind(val priority: Int) {
    GOLDEN_HOUR(0),
    PINK_HOUR(1),
    BLUE_HOUR(2),
    MILKY_WAY(3),
    SUPERMOON(4),
    MICROMOON(5),
    LOW_MOON(6),
    PLANETS(7),
    DARK_SKY(8),
}

enum class HomePhotoPillKind {
    GOLDEN_HOUR,
    PINK_HOUR,
    BLUE_HOUR,
    ALPENGLOW,
    MILKY_WAY,
    SUPERMOON,
    MICROMOON,
    LOW_MOON,
    PLANETS,
    DARK_SKY,
}

enum class HomeAmbientLightKind {
    DAYLIGHT,
    PARTLY_CLOUDY,
    OVERCAST,
    TWILIGHT,
    NIGHT,
}

data class HomePhotoOpportunityFocus(
    val kind: HomePhotoOpportunityKind,
    val isActive: Boolean,
    val isAllDay: Boolean,
    val isTomorrowApprox: Boolean,
    val deltaMinutes: Int?,
    val startHour: Double?,
    val endHour: Double?,
    val planetNames: List<String> = emptyList(),
)

data class HomePhotoPill(
    val kind: HomePhotoPillKind,
    val isActive: Boolean,
    val isAllDay: Boolean = false,
    val deltaMinutes: Int? = null,
    val startHour: Double? = null,
    val endHour: Double? = null,
    val planetNames: List<String> = emptyList(),
)

data class HomeUpcomingNextPhase(
    val kind: HomePhotoOpportunityKind,
    val deltaMinutes: Int,
    val planetNames: List<String> = emptyList(),
)

enum class HomeAlpenglowState {
    ACTIVE,
    UPCOMING,
    DONE_TODAY,
    NONE,
}

data class HomeAlpenglowSummary(
    val state: HomeAlpenglowState,
    val isAllDay: Boolean = false,
    val deltaMinutes: Int? = null,
    val startHour: Double? = null,
    val endHour: Double? = null,
)

data class HomePhotoSummary(
    val focus: HomePhotoOpportunityFocus?,
    val ambientLight: HomeAmbientLightKind,
    val alpenglow: HomeAlpenglowSummary,
    val activeInnerTintKind: HomePhotoOpportunityKind?,
    val bottomPill: HomePhotoPill? = null,
    val comingUpSoon: HomeUpcomingNextPhase? = null,
    val activePlanetNames: List<String> = emptyList(),
)

private const val IMMINENT_WINDOW_MINUTES = 90

private data class PhotoWindowCandidate(
    val kind: HomePhotoOpportunityKind,
    val startHour: Double?,
    val endHour: Double?,
    val isActive: Boolean,
    val isAllDay: Boolean = false,
    val planetNames: List<String> = emptyList(),
)

private fun HomePhotoOpportunityKind.toPillKind(): HomePhotoPillKind = when (this) {
    HomePhotoOpportunityKind.GOLDEN_HOUR -> HomePhotoPillKind.GOLDEN_HOUR
    HomePhotoOpportunityKind.PINK_HOUR -> HomePhotoPillKind.PINK_HOUR
    HomePhotoOpportunityKind.BLUE_HOUR -> HomePhotoPillKind.BLUE_HOUR
    HomePhotoOpportunityKind.MILKY_WAY -> HomePhotoPillKind.MILKY_WAY
    HomePhotoOpportunityKind.SUPERMOON -> HomePhotoPillKind.SUPERMOON
    HomePhotoOpportunityKind.MICROMOON -> HomePhotoPillKind.MICROMOON
    HomePhotoOpportunityKind.LOW_MOON -> HomePhotoPillKind.LOW_MOON
    HomePhotoOpportunityKind.PLANETS -> HomePhotoPillKind.PLANETS
    HomePhotoOpportunityKind.DARK_SKY -> HomePhotoPillKind.DARK_SKY
}

private fun HomePhotoOpportunityKind.marqueeRank(): Int = when (this) {
    HomePhotoOpportunityKind.SUPERMOON -> 0
    HomePhotoOpportunityKind.MICROMOON -> 1
    HomePhotoOpportunityKind.MILKY_WAY -> 2
    HomePhotoOpportunityKind.PLANETS -> 3
    HomePhotoOpportunityKind.LOW_MOON -> 4
    HomePhotoOpportunityKind.GOLDEN_HOUR -> 5
    HomePhotoOpportunityKind.PINK_HOUR -> 6
    HomePhotoOpportunityKind.BLUE_HOUR -> 7
    HomePhotoOpportunityKind.DARK_SKY -> 8
}

private fun normalizeHour24(hour: Double): Double {
    val mod = hour % 24.0
    return if (mod < 0.0) mod + 24.0 else mod
}

internal fun isHourInsidePhotoWindow(
    currentHour: Double,
    startHour: Double?,
    endHour: Double?,
): Boolean {
    if (startHour == null || endHour == null || startHour.isNaN() || endHour.isNaN()) return false
    val cur = normalizeHour24(currentHour)
    if (endHour >= 24.0 && startHour < 24.0) {
        val start = normalizeHour24(startHour)
        val afterMidnight = endHour - 24.0
        return cur >= start || (afterMidnight > 0.0 && cur < afterMidnight)
    }
    val start = normalizeHour24(startHour)
    val end = normalizeHour24(endHour)
    return if (start <= end) cur in start..<end else cur >= start || cur < end
}

internal fun remainingHoursUntilWindowEnd(
    currentHour: Double,
    startHour: Double?,
    endHour: Double?,
): Double? {
    if (endHour == null || endHour.isNaN()) return null
    val cur = normalizeHour24(currentHour)
    if (startHour != null && !startHour.isNaN() && endHour >= 24.0 && startHour < 24.0) {
        val start = normalizeHour24(startHour)
        val afterMidnight = endHour - 24.0
        return if (cur >= start) {
            (endHour - cur).coerceAtLeast(0.0)
        } else {
            (afterMidnight - cur).coerceAtLeast(0.0)
        }
    }
    val end = normalizeHour24(endHour)
    return if (cur <= end) {
        end - cur
    } else {
        (24.0 - cur) + end
    }
}

private fun hoursToDisplayMinutes(hours: Double?): Int? {
    if (hours == null || !hours.isFinite()) return null
    return (hours * 60.0).roundToInt().coerceAtLeast(1)
}

/**
 * Resolves the Home screen Photo Opportunities tile state from today's solar light phases,
 * lunar/night photo astronomy windows, and live atmospheric conditions.
 */
fun buildHomePhotoSummary(
    sun: SunUiData,
    moon: MoonUiData,
    coordinates: Coordinates,
    astronomy: PhotoAstronomyEngine.DailyPhotoAstronomy,
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
): HomePhotoSummary = buildHomePhotoSummary(
    sunEvents = sun.events,
    sunAltitudeDeg = sun.position.altitude,
    nightDurationHours = sun.durations.night.total,
    moonIlluminationPercent = moon.metrics.illuminationPercent,
    astronomy = astronomy,
    currentTime = currentTime,
    atmosphericConditions = atmosphericConditions,
    moonAltitudeDeg = moon.position.altitude,
    moonHorizonAltDeg = coordinates.moonApparentHorizonAlt,
)

internal fun buildHomePhotoSummary(
    sunEvents: SolarEphemeris.DailyEvents,
    sunAltitudeDeg: Double,
    nightDurationHours: Double,
    moonIlluminationPercent: Double,
    astronomy: PhotoAstronomyEngine.DailyPhotoAstronomy,
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
    moonAltitudeDeg: Double? = null,
    moonHorizonAltDeg: Double = LunarEphemeris.ALT_MOONRISE_MOONSET,
): HomePhotoSummary {
    val currentHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
    val candidates = mutableListOf<PhotoWindowCandidate>()

    fun addSolar(intervals: List<SolarEphemeris.PhaseInterval>, kind: HomePhotoOpportunityKind) {
        intervals.forEach { interval ->
            val active = interval.isAllDay ||
                isHourInsidePhotoWindow(currentHour, interval.startHour, interval.endHour)
            candidates += PhotoWindowCandidate(
                kind = kind,
                startHour = interval.startHour,
                endHour = interval.endHour,
                isActive = active,
                isAllDay = interval.isAllDay,
            )
        }
    }

    // Solar light phases (Alpenglow intentionally excluded from tinting/primary candidates)
    addSolar(sunEvents.goldenIntervals, HomePhotoOpportunityKind.GOLDEN_HOUR)
    addSolar(sunEvents.pinkIntervals, HomePhotoOpportunityKind.PINK_HOUR)
    addSolar(sunEvents.blueIntervals, HomePhotoOpportunityKind.BLUE_HOUR)

    // Milky Way Core dark-sky windows
    astronomy.milkyWay.windows.forEach { mw ->
        candidates += PhotoWindowCandidate(
            kind = HomePhotoOpportunityKind.MILKY_WAY,
            startHour = mw.startHour,
            endHour = mw.endHour,
            isActive = isHourInsidePhotoWindow(currentHour, mw.startHour, mw.endHour),
        )
    }

    // Low Moon / Supermoon / Micromoon windows
    if (moonIlluminationPercent >= 1.5) {
        val moonKind = when (astronomy.moonExtreme?.kind) {
            PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON -> HomePhotoOpportunityKind.SUPERMOON
            PhotoAstronomyEngine.MoonExtremeKind.MICROMOON -> HomePhotoOpportunityKind.MICROMOON
            null -> HomePhotoOpportunityKind.LOW_MOON
        }
        val isMoonInLowBand = moonAltitudeDeg == null ||
            PhotoAstronomyEngine.isAltitudeInLowMoonBand(moonAltitudeDeg, moonHorizonAltDeg)
        astronomy.lowMoonWindows.forEach { win ->
            candidates += PhotoWindowCandidate(
                kind = moonKind,
                startHour = win.startHour,
                endHour = win.endHour,
                isActive = isHourInsidePhotoWindow(currentHour, win.startHour, win.endHour) && isMoonInLowBand,
            )
        }
    }

    // Visible bright planets during twilight (ordered brightest-first)
    astronomy.twilightPlanets.forEach { tp ->
        candidates += PhotoWindowCandidate(
            kind = HomePhotoOpportunityKind.PLANETS,
            startHour = tp.startHour,
            endHour = tp.endHour,
            isActive = isHourInsidePhotoWindow(currentHour, tp.startHour, tp.endHour),
            planetNames = tp.planets.map { it.planet.displayName },
        )
    }

    // Astronomical Dark Sky (< -18°)
    if (nightDurationHours > 0.0) {
        val duskAstro = sunEvents.duskAstronomical
        val dawnAstro = sunEvents.dawnAstronomical
        val isAllDayNight = nightDurationHours >= 23.95 && duskAstro == null && dawnAstro == null
        val (startHour, endHour) = when {
            isAllDayNight -> null to null
            duskAstro != null && dawnAstro != null -> duskAstro to dawnAstro
            duskAstro != null -> duskAstro to 24.0
            dawnAstro != null -> 0.0 to dawnAstro
            else -> null to null
        }
        val isNightNow = isAllDayNight || sunAltitudeDeg <= -18.0
        candidates += PhotoWindowCandidate(
            kind = HomePhotoOpportunityKind.DARK_SKY,
            startHour = startHour,
            endHour = endHour,
            isActive = isNightNow,
            isAllDay = isAllDayNight,
        )
    }

    val activeCandidates = candidates
        .filter { it.isActive }
        .sortedBy { it.kind.priority }

    val focusCandidate: PhotoWindowCandidate?
    val focus: HomePhotoOpportunityFocus?

    if (activeCandidates.isNotEmpty()) {
        val primary = activeCandidates.first()
        focusCandidate = primary
        val remainingHours = if (primary.isAllDay) {
            null
        } else {
            remainingHoursUntilWindowEnd(currentHour, primary.startHour, primary.endHour)
        }
        focus = HomePhotoOpportunityFocus(
            kind = primary.kind,
            isActive = true,
            isAllDay = primary.isAllDay,
            isTomorrowApprox = false,
            deltaMinutes = hoursToDisplayMinutes(remainingHours),
            startHour = primary.startHour,
            endHour = primary.endHour,
            planetNames = primary.planetNames,
        )
    } else {
        val upcomingToday = candidates
            .filter { it.startHour != null && !it.startHour.isNaN() && normalizeHour24(it.startHour) > currentHour }
            .minWithOrNull(
                compareBy<PhotoWindowCandidate> { normalizeHour24(it.startHour!!) - currentHour }
                    .thenBy { it.kind.priority },
            )

        if (upcomingToday != null) {
            focusCandidate = upcomingToday
            val deltaHours = normalizeHour24(upcomingToday.startHour!!) - currentHour
            focus = HomePhotoOpportunityFocus(
                kind = upcomingToday.kind,
                isActive = false,
                isAllDay = false,
                isTomorrowApprox = false,
                deltaMinutes = hoursToDisplayMinutes(deltaHours),
                startHour = upcomingToday.startHour,
                endHour = upcomingToday.endHour,
                planetNames = upcomingToday.planetNames,
            )
        } else {
            // All of today's windows have already started/ended; wrap to earliest window for tomorrow.
            val earliestWrap = candidates
                .filter { it.startHour != null && !it.startHour.isNaN() }
                .minWithOrNull(
                    compareBy<PhotoWindowCandidate> { normalizeHour24(it.startHour!!) }
                        .thenBy { it.kind.priority },
                )
            focusCandidate = earliestWrap
            focus = earliestWrap?.let { wrap ->
                val deltaHours = (24.0 - currentHour) + normalizeHour24(wrap.startHour!!)
                HomePhotoOpportunityFocus(
                    kind = wrap.kind,
                    isActive = false,
                    isAllDay = false,
                    isTomorrowApprox = true,
                    deltaMinutes = hoursToDisplayMinutes(deltaHours),
                    startHour = wrap.startHour,
                    endHour = wrap.endHour,
                    planetNames = wrap.planetNames,
                )
            }
        }
    }

    val ambientLight = when {
        sunAltitudeDeg <= -18.0 -> HomeAmbientLightKind.NIGHT
        sunAltitudeDeg < -0.833 -> HomeAmbientLightKind.TWILIGHT
        atmosphericConditions.cloudCoverPercent >= 75 -> HomeAmbientLightKind.OVERCAST
        atmosphericConditions.cloudCoverPercent >= 35 -> HomeAmbientLightKind.PARTLY_CLOUDY
        else -> HomeAmbientLightKind.DAYLIGHT
    }

    val alpenglow = resolveAlpenglowSummary(sunEvents.alpenglowIntervals, currentHour)

    // Upcoming distinct windows later today (excluding the exact window already shown in focus)
    val otherUpcomingToday = candidates
        .filter { cand ->
            !cand.isActive &&
                cand !== focusCandidate &&
                cand.startHour != null &&
                !cand.startHour.isNaN() &&
                normalizeHour24(cand.startHour) > currentHour
        }
        .sortedWith(
            compareBy<PhotoWindowCandidate> { normalizeHour24(it.startHour!!) - currentHour }
                .thenBy { it.kind.priority },
        )

    val bottomPill = selectDynamicBottomPill(
        currentHour = currentHour,
        focus = focus,
        activeCandidates = activeCandidates,
        otherUpcomingToday = otherUpcomingToday,
        alpenglow = alpenglow,
    )

    // Surface the next phase coming up real soon in the card description when it adds
    // new information not already displayed by the bottom pill (or when focus is active).
    val comingUpSoon = selectComingUpSoon(
        currentHour = currentHour,
        focus = focus,
        otherUpcomingToday = otherUpcomingToday,
        bottomPill = bottomPill,
    )

    val activePlanetNames = activeCandidates
        .firstOrNull { it.kind == HomePhotoOpportunityKind.PLANETS && it.planetNames.isNotEmpty() }
        ?.planetNames
        .orEmpty()

    return HomePhotoSummary(
        focus = focus,
        ambientLight = ambientLight,
        alpenglow = alpenglow,
        activeInnerTintKind = if (focus?.isActive == true) focus.kind else null,
        bottomPill = bottomPill,
        comingUpSoon = comingUpSoon,
        activePlanetNames = activePlanetNames,
    )
}

private fun selectDynamicBottomPill(
    currentHour: Double,
    focus: HomePhotoOpportunityFocus?,
    activeCandidates: List<PhotoWindowCandidate>,
    otherUpcomingToday: List<PhotoWindowCandidate>,
    alpenglow: HomeAlpenglowSummary,
): HomePhotoPill? {
    // 1. Active Alpenglow always takes the pill since it intentionally never tints the inner card.
    if (alpenglow.state == HomeAlpenglowState.ACTIVE) {
        return HomePhotoPill(
            kind = HomePhotoPillKind.ALPENGLOW,
            isActive = true,
            isAllDay = alpenglow.isAllDay,
            deltaMinutes = alpenglow.deltaMinutes,
            startHour = alpenglow.startHour,
            endHour = alpenglow.endHour,
        )
    }

    // 2. Concurrent active non-Dark-Sky opportunity (e.g. Planets during Blue Hour, Low Moon during Golden Hour).
    val concurrentActive = activeCandidates
        .drop(1)
        .firstOrNull { other ->
            other.kind != focus?.kind && other.kind != HomePhotoOpportunityKind.DARK_SKY
        }
    if (concurrentActive != null) {
        val remHours = if (concurrentActive.isAllDay) {
            null
        } else {
            remainingHoursUntilWindowEnd(currentHour, concurrentActive.startHour, concurrentActive.endHour)
        }
        return HomePhotoPill(
            kind = concurrentActive.kind.toPillKind(),
            isActive = true,
            isAllDay = concurrentActive.isAllDay,
            deltaMinutes = hoursToDisplayMinutes(remHours),
            startHour = concurrentActive.startHour,
            endHour = concurrentActive.endHour,
            planetNames = concurrentActive.planetNames,
        )
    }

    // 3. Alpenglow starting very soon (within 90 mins).
    if (alpenglow.state == HomeAlpenglowState.UPCOMING &&
        alpenglow.deltaMinutes != null &&
        alpenglow.deltaMinutes <= IMMINENT_WINDOW_MINUTES
    ) {
        return HomePhotoPill(
            kind = HomePhotoPillKind.ALPENGLOW,
            isActive = false,
            deltaMinutes = alpenglow.deltaMinutes,
            startHour = alpenglow.startHour,
            endHour = alpenglow.endHour,
        )
    }

    // 4. Another distinct photo window starting very soon (within 90 mins).
    val imminentOther = otherUpcomingToday.firstOrNull { cand ->
        cand.kind != focus?.kind &&
            hoursToDisplayMinutes(normalizeHour24(cand.startHour!!) - currentHour)
                ?.let { it <= IMMINENT_WINDOW_MINUTES } == true
    }
    if (imminentOther != null) {
        val deltaMins = hoursToDisplayMinutes(normalizeHour24(imminentOther.startHour!!) - currentHour)
        return HomePhotoPill(
            kind = imminentOther.kind.toPillKind(),
            isActive = false,
            deltaMinutes = deltaMins,
            startHour = imminentOther.startHour,
            endHour = imminentOther.endHour,
            planetNames = imminentOther.planetNames,
        )
    }

    // 5. Marquee upcoming highlight later today (Supermoon/Micromoon, Milky Way, Planets, Low Moon, or Alpenglow).
    val marqueeAstronomy = otherUpcomingToday
        .filter { it.kind != focus?.kind && it.kind.marqueeRank() <= HomePhotoOpportunityKind.LOW_MOON.marqueeRank() }
        .minWithOrNull(
            compareBy<PhotoWindowCandidate> { it.kind.marqueeRank() }
                .thenBy { normalizeHour24(it.startHour!!) - currentHour },
        )
    if (marqueeAstronomy != null) {
        val deltaMins = hoursToDisplayMinutes(normalizeHour24(marqueeAstronomy.startHour!!) - currentHour)
        return HomePhotoPill(
            kind = marqueeAstronomy.kind.toPillKind(),
            isActive = false,
            deltaMinutes = deltaMins,
            startHour = marqueeAstronomy.startHour,
            endHour = marqueeAstronomy.endHour,
            planetNames = marqueeAstronomy.planetNames,
        )
    }

    if (alpenglow.state == HomeAlpenglowState.UPCOMING) {
        return HomePhotoPill(
            kind = HomePhotoPillKind.ALPENGLOW,
            isActive = false,
            deltaMinutes = alpenglow.deltaMinutes,
            startHour = alpenglow.startHour,
            endHour = alpenglow.endHour,
        )
    }

    val nextDistinctToday = otherUpcomingToday.firstOrNull { it.kind != focus?.kind }
    if (nextDistinctToday != null) {
        val deltaMins = hoursToDisplayMinutes(normalizeHour24(nextDistinctToday.startHour!!) - currentHour)
        return HomePhotoPill(
            kind = nextDistinctToday.kind.toPillKind(),
            isActive = false,
            deltaMinutes = deltaMins,
            startHour = nextDistinctToday.startHour,
            endHour = nextDistinctToday.endHour,
            planetNames = nextDistinctToday.planetNames,
        )
    }

    return null
}

private fun selectComingUpSoon(
    currentHour: Double,
    focus: HomePhotoOpportunityFocus?,
    otherUpcomingToday: List<PhotoWindowCandidate>,
    bottomPill: HomePhotoPill?,
): HomeUpcomingNextPhase? {
    if (focus == null) return null
    val focusIsSoon = !focus.isActive && focus.deltaMinutes != null && focus.deltaMinutes <= IMMINENT_WINDOW_MINUTES
    if (!focus.isActive && !focusIsSoon) return null

    // Surface the next phase coming up real soon when it adds new information not already
    // shown by the dynamic bottom pill.
    val candidate = otherUpcomingToday.firstOrNull { cand ->
        if (cand.kind == focus.kind) return@firstOrNull false
        if (cand.kind.toPillKind() == bottomPill?.kind) return@firstOrNull false
        val deltaMins = hoursToDisplayMinutes(normalizeHour24(cand.startHour!!) - currentHour)
            ?: return@firstOrNull false
        deltaMins <= IMMINENT_WINDOW_MINUTES
    } ?: return null

    val deltaMins = hoursToDisplayMinutes(normalizeHour24(candidate.startHour!!) - currentHour)
        ?: return null
    return HomeUpcomingNextPhase(
        kind = candidate.kind,
        deltaMinutes = deltaMins,
        planetNames = candidate.planetNames,
    )
}

private fun resolveAlpenglowSummary(
    intervals: List<SolarEphemeris.PhaseInterval>,
    currentHour: Double,
): HomeAlpenglowSummary {
    if (intervals.isEmpty()) {
        return HomeAlpenglowSummary(state = HomeAlpenglowState.NONE)
    }

    val active = intervals.firstOrNull { interval ->
        interval.isAllDay || isHourInsidePhotoWindow(currentHour, interval.startHour, interval.endHour)
    }
    if (active != null) {
        val remaining = if (active.isAllDay) {
            null
        } else {
            remainingHoursUntilWindowEnd(currentHour, active.startHour, active.endHour)
        }
        return HomeAlpenglowSummary(
            state = HomeAlpenglowState.ACTIVE,
            isAllDay = active.isAllDay,
            deltaMinutes = hoursToDisplayMinutes(remaining),
            startHour = active.startHour,
            endHour = active.endHour,
        )
    }

    val upcoming = intervals
        .filter { it.startHour != null && !it.startHour.isNaN() && normalizeHour24(it.startHour) > currentHour }
        .minByOrNull { normalizeHour24(it.startHour!!) - currentHour }
    if (upcoming != null) {
        val delta = normalizeHour24(upcoming.startHour!!) - currentHour
        return HomeAlpenglowSummary(
            state = HomeAlpenglowState.UPCOMING,
            deltaMinutes = hoursToDisplayMinutes(delta),
            startHour = upcoming.startHour,
            endHour = upcoming.endHour,
        )
    }

    return HomeAlpenglowSummary(state = HomeAlpenglowState.DONE_TODAY)
}
