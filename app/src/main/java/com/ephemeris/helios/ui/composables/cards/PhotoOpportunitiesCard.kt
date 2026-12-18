package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CameraExposureCalculator
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.formatDirection
import com.ephemeris.helios.utils.formatDuration
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PhotoCategory(val label: String) {
    ALL("All"),
    SUN("Sun"),
    MOON("Moon"),
    NIGHT("Night"),
}

private enum class PhotoWindowKind(
    val category: PhotoCategory,
    val accentLight: Color,
    val accentDark: Color,
) {
    BLUE_HOUR(PhotoCategory.SUN, Color(0xFF1E40AF), Color(0xFF93C5FD)),
    ALPENGLOW(PhotoCategory.SUN, Color(0xFFAD1457), Color(0xFFF48FB1)),
    PINK_HOUR(PhotoCategory.SUN, Color(0xFFC2185B), Color(0xFFF8BBD0)),
    GOLDEN_HOUR(PhotoCategory.SUN, Color(0xFFB45309), Color(0xFFFCD34D)),
    LOW_MOON(PhotoCategory.MOON, Color(0xFF0F766E), Color(0xFF5EEAD4)),
    SUPERMOON(PhotoCategory.MOON, Color(0xFFC62828), Color(0xFFFF8A80)),
    MICROMOON(PhotoCategory.MOON, Color(0xFF0277BD), Color(0xFF81D4FA)),
    MILKY_WAY(PhotoCategory.NIGHT, Color(0xFF6A1B9A), Color(0xFFCE93D8)),
    PLANETS(PhotoCategory.NIGHT, Color(0xFF1565C0), Color(0xFF82B1FF)),
    DARK_SKY(PhotoCategory.NIGHT, Color(0xFF4527A0), Color(0xFFB39DDB)),
}

private data class PhotoOpportunityItem(
    val title: String,
    val subtitle: String,
    val kind: PhotoWindowKind,
    val startHour: Double?,
    val endHour: Double?,
    val durationHours: Double,
    val isActive: Boolean,
    val isAllDay: Boolean = false,
    val badgeText: String? = null,
    val sortHour: Double,
    val jumpHour: Double?,
)

private fun normalizeHour(hour: Double): Double {
    val mod = hour % 24.0
    return if (mod < 0.0) mod + 24.0 else mod
}

private fun isHourInsideWindow(currentHour: Double, startHour: Double?, endHour: Double?): Boolean {
    if (startHour == null || endHour == null || startHour.isNaN() || endHour.isNaN()) return false
    val cur = normalizeHour(currentHour)
    if (endHour >= 24.0 && startHour < 24.0) {
        val start = normalizeHour(startHour)
        val afterMidnight = endHour - 24.0
        return cur >= start || (afterMidnight > 0.0 && cur < afterMidnight)
    }
    val start = normalizeHour(startHour)
    val end = normalizeHour(endHour)
    return if (start <= end) cur in start..<end else cur >= start || cur < end
}

private fun buildPhotoOpportunities(
    sun: SunUiData,
    moon: MoonUiData,
    astronomy: PhotoAstronomyEngine.DailyPhotoAstronomy,
    coordinates: Coordinates,
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
    locale: Locale,
): List<PhotoOpportunityItem> {
    val currentHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
    val events = sun.events
    val items = mutableListOf<PhotoOpportunityItem>()

    fun addSunIntervals(
        intervals: List<SolarEphemeris.PhaseInterval>,
        kind: PhotoWindowKind,
        baseName: String,
        morningCue: String,
        eveningCue: String,
        continuousCue: String,
    ) {
        intervals.forEach { interval ->
            val title = when {
                interval.isAllDay -> "$baseName · All Day"
                interval.direction == SolarEphemeris.PhaseDirection.RISING -> "Morning $baseName"
                interval.direction == SolarEphemeris.PhaseDirection.SETTING -> "Evening $baseName"
                else -> baseName
            }
            val cue = when {
                interval.isAllDay -> continuousCue
                interval.direction == SolarEphemeris.PhaseDirection.RISING -> morningCue
                interval.direction == SolarEphemeris.PhaseDirection.SETTING -> eveningCue
                else -> continuousCue
            }
            val active = interval.isAllDay || isHourInsideWindow(currentHour, interval.startHour, interval.endHour)
            val start = interval.startHour
            val sortKey = start?.let(::normalizeHour) ?: 0.0
            items += PhotoOpportunityItem(
                title = title,
                subtitle = cue,
                kind = kind,
                startHour = interval.startHour,
                endHour = interval.endHour,
                durationHours = interval.durationHours,
                isActive = active,
                isAllDay = interval.isAllDay,
                sortHour = sortKey,
                jumpHour = start ?: interval.endHour,
            )
        }
    }

    val goldenCueSuffix = when {
        atmosphericConditions.cloudCoverPercent >= 80 -> "Diffused by heavy clouds"
        atmosphericConditions.cloudCoverPercent in 25..79 -> "Dramatic lit cloud textures"
        else -> null
    }

    // 1. Solar Golden / Pink / Alpenglow / Blue Hour windows
    addSunIntervals(
        intervals = events.blueIntervals,
        kind = PhotoWindowKind.BLUE_HOUR,
        baseName = "Blue Hour",
        morningCue = "Calm cobalt sky & city lights",
        eveningCue = "Balanced twilight & urban glow",
        continuousCue = "Extended deep blue twilight",
    )
    addSunIntervals(
        intervals = events.alpenglowIntervals,
        kind = PhotoWindowKind.ALPENGLOW,
        baseName = "Alpenglow",
        morningCue = "First crimson light on high peaks",
        eveningCue = "Warm ridge glow & Belt of Venus",
        continuousCue = "Grazing crimson horizon light",
    )
    addSunIntervals(
        intervals = events.pinkIntervals,
        kind = PhotoWindowKind.PINK_HOUR,
        baseName = "Pink Hour",
        morningCue = "Soft pastel horizon & reflections",
        eveningCue = "Rose sky gradient after sunset",
        continuousCue = "Continuous pastel horizon glow",
    )
    addSunIntervals(
        intervals = events.goldenIntervals,
        kind = PhotoWindowKind.GOLDEN_HOUR,
        baseName = "Golden Hour",
        morningCue = goldenCueSuffix ?: "Warm low-angle directional light",
        eveningCue = goldenCueSuffix ?: "Rich golden backlight & long shadows",
        continuousCue = goldenCueSuffix ?: "Low-angle warm sunlight all day",
    )

    // 2. Lunar Rise / Set & Low Moon (0°–12°) windows (+ Supermoon / Micromoon / Earthshine)
    val moonIllumPct = moon.metrics.illuminationPercent
    val moonIllumInt = moonIllumPct.roundToInt()
    val moonExtreme = astronomy.moonExtreme
    val isThinCrescent = moonIllumPct in 1.5..14.0
    val isNewMoon = moonIllumPct < 1.5

    if (!isNewMoon) {
        val isMoonInLowBand = PhotoAstronomyEngine.isAltitudeInLowMoonBand(
            altitudeDeg = moon.position.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
        )
        astronomy.lowMoonWindows.forEach { win ->
            val dir = win.azimuthDeg.formatDirection()
            val azInt = ((win.azimuthDeg % 360.0 + 360.0) % 360.0).roundToInt() % 360
            val kind = when (moonExtreme?.kind) {
                PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON -> PhotoWindowKind.SUPERMOON
                PhotoAstronomyEngine.MoonExtremeKind.MICROMOON -> PhotoWindowKind.MICROMOON
                null -> PhotoWindowKind.LOW_MOON
            }
            val title = when {
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON && win.isRising ->
                    "Supermoon Rise · Low"
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON ->
                    "Supermoon Set · Low"
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.MICROMOON && win.isRising ->
                    "Micromoon Rise · Low"
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.MICROMOON ->
                    "Micromoon Set · Low"
                win.isRising && win.horizonCrossingHour != null -> "Moonrise · Low Moon"
                !win.isRising && win.horizonCrossingHour != null -> "Moonset · Low Moon"
                win.isRising -> "Low Moon · Rising"
                else -> "Low Moon · Setting"
            }

            val cue = buildString {
                append("$dir ($azInt°)")
                when {
                    win.lightOverlapLabel != null -> append(" · Overlaps ${win.lightOverlapLabel}")
                    isThinCrescent && !win.isPureDaylight -> append(" · Thin crescent ($moonIllumInt%) · Earthshine")
                    win.isPureDaylight -> append(" · Daylight low moon ($moonIllumInt%)")
                    else -> append(" · Horizon compression ($moonIllumInt%)")
                }
            }

            val badge = when {
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON ->
                    String.format(locale, "+%.0f%%", moonExtreme.sizeDeltaPercent)
                moonExtreme?.kind == PhotoAstronomyEngine.MoonExtremeKind.MICROMOON ->
                    String.format(locale, "\u2212%.0f%%", abs(moonExtreme.sizeDeltaPercent))
                win.lightOverlapLabel != null -> "PRIME"
                else -> null
            }

            val active = isHourInsideWindow(currentHour, win.startHour, win.endHour) && isMoonInLowBand
            val jumpTarget = (win.startHour + minOf(1.0 / 60.0, win.durationHours * 0.25))
                .coerceAtMost(win.endHour)
            items += PhotoOpportunityItem(
                title = title,
                subtitle = cue,
                kind = kind,
                startHour = win.startHour,
                endHour = win.endHour,
                durationHours = win.durationHours,
                isActive = active,
                badgeText = badge,
                sortHour = normalizeHour(win.startHour),
                jumpHour = jumpTarget,
            )
        }
    }

    // 3. Milky Way Galactic Center (Sagittarius A*) Dark-Sky windows
    val mwWindows = astronomy.milkyWay.windows
    mwWindows.forEachIndexed { idx, mw ->
        val title = when {
            mwWindows.size == 1 -> "Milky Way Core"
            idx == 0 && mw.startHour < 6.0 -> "Milky Way Core · Early"
            else -> "Milky Way Core · Late"
        }
        val peakDir = mw.peakAzimuth.formatDirection()
        val peakAltInt = mw.peakAltitude.roundToInt()
        val geometryTag = when (mw.archShapeAtPeak) {
            MilkyWayEphemeris.ArchShape.IDEAL_ARCH -> "Arch ${mw.archApexAtPeakDeg.roundToInt()}°"
            MilkyWayEphemeris.ArchShape.LOW_ARCH -> "Low arch ${mw.archApexAtPeakDeg.roundToInt()}°"
            else -> "Tilt ${mw.coreTiltAtPeakDeg.roundToInt()}°"
        }

        val cue = when {
            atmosphericConditions.cloudCoverPercent >= 65 ->
                "Peak $peakAltInt° $peakDir · $geometryTag · ${atmosphericConditions.cloudCoverPercent}% clouds"
            mw.isFullyMoonless ->
                "Peak $peakAltInt° $peakDir · $geometryTag · Moonless"
            mw.isPartiallyMoonless && mw.moonlessStartHour != null && mw.moonlessEndHour != null -> {
                val (mlStart, mlEnd) = formatDecimalHourRange(mw.moonlessStartHour, mw.moonlessEndHour, locale)
                "Peak $peakAltInt° $peakDir · Moonless $mlStart–$mlEnd"
            }
            else -> {
                val sepSuffix = mw.minMoonSeparationDeg?.let { " (${it.roundToInt()}° away)" } ?: ""
                "Peak $peakAltInt° $peakDir · $moonIllumInt% Moon$sepSuffix"
            }
        }

        val badge = when {
            atmosphericConditions.cloudCoverPercent >= 65 -> "CLOUDY"
            mw.quality == MilkyWayEphemeris.VisibilityQuality.PRIME -> "PRIME"
            mw.quality == MilkyWayEphemeris.VisibilityQuality.LOW_CORE -> "LOW"
            else -> "MOONLIT"
        }

        val active = isHourInsideWindow(currentHour, mw.startHour, mw.endHour)
        val jumpTarget = mw.moonlessStartHour ?: mw.peakHour
        items += PhotoOpportunityItem(
            title = title,
            subtitle = cue,
            kind = PhotoWindowKind.MILKY_WAY,
            startHour = mw.startHour,
            endHour = mw.endHour,
            durationHours = mw.durationHours,
            isActive = active,
            badgeText = badge,
            sortHour = normalizeHour(mw.startHour),
            jumpHour = jumpTarget,
        )
    }

    // 4. Bright Visible Planets during Evening / Morning Twilight
    astronomy.twilightPlanets.forEach { tp ->
        val topPlanets = tp.planets.take(3)
        val title = if (tp.isEvening) "Evening Planets" else "Morning Planets"
        val subtitle = topPlanets.joinToString(" · ") { p ->
            val dir = p.azimuth.formatDirection()
            val magSign = if (p.visualMagnitude < 0.0) "\u2212" else "+"
            val magStr = String.format(locale, "%s%.1f", magSign, abs(p.visualMagnitude))
            "${p.planet.displayName} ($magStr, $dir ${p.altitude.roundToInt()}°)"
        }
        val active = isHourInsideWindow(currentHour, tp.startHour, tp.endHour)
        val duration = (tp.endHour - tp.startHour).coerceAtLeast(0.0)
        items += PhotoOpportunityItem(
            title = title,
            subtitle = subtitle,
            kind = PhotoWindowKind.PLANETS,
            startHour = tp.startHour,
            endHour = tp.endHour,
            durationHours = duration,
            isActive = active,
            sortHour = normalizeHour(tp.startHour),
            jumpHour = tp.sampleHour,
        )
    }

    // 5. Astrophotography / Dark Sky window (sun < -18°)
    val nightDuration = sun.durations.night.total
    if (nightDuration > 0.0) {
        val astroCue = when {
            atmosphericConditions.cloudCoverPercent >= 65 ->
                "Obscured by ${atmosphericConditions.cloudCoverPercent}% cloud cover"
            moonIllumInt <= 15 -> "Dark moonless sky ($moonIllumInt% moon) · ideal for deep sky"
            moonIllumInt <= 45 -> "Low moonlight ($moonIllumInt%) · good for stars & landscapes"
            else -> "Bright moonlit night ($moonIllumInt% moon) · great for nightscapes"
        }

        val duskAstro = events.duskAstronomical
        val dawnAstro = events.dawnAstronomical
        val isAllDayNight = nightDuration >= 23.95 && duskAstro == null && dawnAstro == null
        val isNightNow = sun.position.altitude <= -18.0

        val startHour: Double?
        val endHour: Double?
        val sortKey: Double
        val jumpHour: Double?

        when {
            isAllDayNight -> {
                startHour = null
                endHour = null
                sortKey = 24.0
                jumpHour = events.solarMidnight
            }
            duskAstro != null && dawnAstro != null -> {
                startHour = duskAstro
                endHour = dawnAstro
                sortKey = normalizeHour(duskAstro)
                jumpHour = duskAstro
            }
            duskAstro != null -> {
                startHour = duskAstro
                endHour = 24.0
                sortKey = normalizeHour(duskAstro)
                jumpHour = duskAstro
            }
            dawnAstro != null -> {
                startHour = 0.0
                endHour = dawnAstro
                sortKey = 0.0
                jumpHour = events.solarMidnight ?: 0.0
            }
            else -> {
                startHour = null
                endHour = null
                sortKey = 23.9
                jumpHour = events.solarMidnight
            }
        }

        items += PhotoOpportunityItem(
            title = "Dark Sky · Astro",
            subtitle = astroCue,
            kind = PhotoWindowKind.DARK_SKY,
            startHour = startHour,
            endHour = endHour,
            durationHours = nightDuration,
            isActive = isNightNow,
            isAllDay = isAllDayNight,
            sortHour = sortKey,
            jumpHour = jumpHour,
        )
    }

    return items.sortedBy { it.sortHour }
}

private fun describeLiveLightQuality(
    sun: SunUiData,
    moon: MoonUiData,
    coordinates: Coordinates,
    atmosphericConditions: AtmosphericConditions,
): String {
    val sunAlt = sun.position.altitude
    val moonAlt = moon.position.altitude
    val cloudPct = atmosphericConditions.cloudCoverPercent
    return when {
        sunAlt <= -18.0 -> {
            if (moonAlt >= coordinates.moonApparentHorizonAlt && moon.metrics.illuminationPercent >= 25.0) {
                "Moonlit Night"
            } else {
                "Dark Sky"
            }
        }
        sunAlt in -18.0..-6.0 -> "Deep Twilight"
        sunAlt in -6.0..-4.0 -> "Blue Hour"
        sunAlt in -4.0..0.0 -> "Pink Hour"
        sunAlt in 0.0..6.0 -> "Golden Hour"
        cloudPct >= 75 -> "Soft Overcast"
        sunAlt >= 45.0 -> "Harsh Midday"
        sunAlt >= 20.0 -> if (cloudPct >= 35) "Diffused Daylight" else "Crisp Daylight"
        else -> "Warm Directional"
    }
}

private fun formatEv100(totalLux: Double, locale: Locale): String {
    if (!totalLux.isFinite() || totalLux < 0.002) return "—"
    val ev100 = CameraExposureCalculator.sceneEv100FromLux(totalLux)
    return CameraExposureCalculator.formatEv(ev100, locale)
}

private fun formatKelvin(kelvin: Double, locale: Locale): String {
    if (!kelvin.isFinite() || kelvin <= 0.0) return "—"
    val rounded = ((kelvin / 50.0).roundToInt() * 50)
    return String.format(locale, "%,d K", rounded)
}

private fun formatCountdown(hoursDelta: Double): String {
    val totalMinutes = (hoursDelta * 60.0).roundToInt().coerceAtLeast(1)
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return when {
        h == 0 -> "in ${m}m"
        m == 0 -> "in ${h}h"
        else -> "in ${h}h ${m}m"
    }
}

@Composable
fun PhotoOpportunitiesCard(
    sun: SunUiData,
    moon: MoonUiData,
    astronomy: PhotoAstronomyEngine.DailyPhotoAstronomy,
    coordinates: Coordinates,
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
    onJumpToHour: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f

    var selectedCategory by rememberSaveable { mutableStateOf(PhotoCategory.ALL) }

    val allOpportunities = buildPhotoOpportunities(
        sun = sun,
        moon = moon,
        astronomy = astronomy,
        coordinates = coordinates,
        currentTime = currentTime,
        atmosphericConditions = atmosphericConditions,
        locale = locale,
    )

    val filteredOpportunities = if (selectedCategory == PhotoCategory.ALL) {
        allOpportunities
    } else {
        allOpportunities.filter { it.kind.category == selectedCategory }
    }

    val currentHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
    val nextUpcomingIndex = filteredOpportunities.indexOfFirst { item ->
        !item.isActive && item.startHour != null && normalizeHour(item.startHour) > currentHour
    }

    val lightQualityLabel = describeLiveLightQuality(sun, moon, coordinates, atmosphericConditions)

    // Combined incident illuminance for EV100 (sun + moon)
    val combinedLux = (sun.metrics.globalIlluminance.takeIf { it.isFinite() && it > 0.0 } ?: 0.0) +
        (moon.metrics.globalIlluminanceLux.takeIf { it.isFinite() && it > 0.0 } ?: 0.0)
    val evText = formatEv100(combinedLux, locale)

    val effectiveKelvin = when {
        sun.metrics.globalColorTemp.isFinite() && sun.metrics.globalColorTemp > 0.0 -> sun.metrics.globalColorTemp
        sun.metrics.diffuseColorTemp.isFinite() && sun.metrics.diffuseColorTemp > 0.0 -> sun.metrics.diffuseColorTemp
        moon.position.altitude >= coordinates.moonApparentHorizonAlt && moon.metrics.colorTempKelvin.isFinite() -> moon.metrics.colorTempKelvin
        else -> Double.NaN
    }
    val wbText = formatKelvin(effectiveKelvin, locale)

    val shadowText = when {
        sun.position.altitude < coordinates.sunApparentHorizonAlt -> {
            if (moon.position.altitude >= coordinates.moonApparentHorizonAlt &&
                !atmosphericConditions.isDirectShadowOccluded() &&
                moon.metrics.shadowRatio.isFinite()
            ) {
                String.format(locale, "%.1f×", moon.metrics.shadowRatio)
            } else {
                "None"
            }
        }
        atmosphericConditions.isDirectShadowOccluded() -> "Diffused"
        sun.metrics.shadowRatio.isFinite() && sun.metrics.shadowRatio > 0.0 ->
            String.format(locale, "%.1f×", sun.metrics.shadowRatio)
        else -> "—"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_photo_camera_filled),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.photo_opportunities),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = lightQualityLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live camera telemetry strip: EV100 · White Balance · Shadow Ratio
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LivePhotoMetricChip(
                    label = "EV100",
                    value = evText,
                    modifier = Modifier.weight(1f),
                )
                LivePhotoMetricChip(
                    label = "White Bal.",
                    value = wbText,
                    modifier = Modifier.weight(1f),
                )
                LivePhotoMetricChip(
                    label = "Shadows",
                    value = shadowText,
                    modifier = Modifier.weight(1f),
                )
            }

            if (!atmosphericConditions.isDefault) {
                Spacer(modifier = Modifier.height(8.dp))
                val envText = buildString {
                    append(atmosphericConditions.skyConditionLabel)
                    if (atmosphericConditions.hasClouds) {
                        append(" (${atmosphericConditions.cloudCoverPercent}%)")
                    }
                    if (atmosphericConditions.hasCustomGround) {
                        append(" · ${atmosphericConditions.groundSurface.label} ground")
                    }
                }
                Text(
                    text = "Adjusted for $envText",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Supermoon / Micromoon banner when active
            astronomy.moonExtreme?.let { extreme ->
                Spacer(modifier = Modifier.height(10.dp))
                val isSuper = extreme.kind == PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON
                val accent = if (isSuper) {
                    if (isDarkSurface) Color(0xFFFF8A80) else Color(0xFFC62828)
                } else {
                    if (isDarkSurface) Color(0xFF81D4FA) else Color(0xFF0277BD)
                }
                val sizeStr = if (isSuper) {
                    String.format(locale, "+%.1f%% larger", extreme.sizeDeltaPercent)
                } else {
                    String.format(locale, "\u2212%.1f%% smaller", abs(extreme.sizeDeltaPercent))
                }
                val brightStr = if (isSuper) {
                    String.format(locale, "+%.0f%% brighter", extreme.brightnessDeltaPercent)
                } else {
                    String.format(locale, "\u2212%.0f%% dimmer", abs(extreme.brightnessDeltaPercent))
                }
                val distStr = String.format(locale, "%,d km", extreme.distanceKm.roundToInt())
                val firstMoonJump = astronomy.lowMoonWindows.firstOrNull()?.let { win ->
                    (win.startHour + minOf(1.0 / 60.0, win.durationHours * 0.25)).coerceAtMost(win.endHour)
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = if (isDarkSurface) 0.18f else 0.11f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (firstMoonJump != null) Modifier.clickable { onJumpToHour(firstMoonJump) } else Modifier
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_moon_stars_filled),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSuper) "Supermoon Today" else "Micromoon Today",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                ),
                                maxLines = 1,
                            )
                            Text(
                                text = "$sizeStr · $brightStr · $distStr",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Compact category filter pills: All · Sun · Moon · Night
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                PhotoCategory.entries.forEach { category ->
                    val isSelected = selectedCategory == category
                    val count = if (category == PhotoCategory.ALL) {
                        allOpportunities.size
                    } else {
                        allOpportunities.count { it.kind.category == category }
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { selectedCategory = category },
                    ) {
                        Text(
                            text = if (category == PhotoCategory.ALL) category.label else "${category.label} · $count",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filteredOpportunities.isEmpty()) {
                val emptyMessage = when (selectedCategory) {
                    PhotoCategory.MOON -> when {
                        moon.metrics.illuminationPercent < 1.5 -> "New Moon today — wait for a waxing crescent"
                        moon.events.isMoonDownAllDay -> "Moon stays below the horizon all day"
                        else -> "No low-horizon Moon transitions today"
                    }
                    PhotoCategory.NIGHT -> "No astronomical dark-sky or bright twilight planet windows today"
                    PhotoCategory.SUN -> "No twilight or golden hour transitions today"
                    PhotoCategory.ALL -> "No photography light transitions today"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    )
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    filteredOpportunities.forEachIndexed { index, item ->
                        val accent = if (isDarkSurface) item.kind.accentDark else item.kind.accentLight
                        val isNext = index == nextUpcomingIndex
                        val countdown = if (isNext && item.startHour != null) {
                            formatCountdown(normalizeHour(item.startHour) - currentHour)
                        } else {
                            null
                        }

                        PhotoOpportunityRow(
                            item = item,
                            accentColor = accent,
                            isDarkSurface = isDarkSurface,
                            countdownText = countdown,
                            locale = locale,
                            onClick = item.jumpHour?.let { targetHour ->
                                { onJumpToHour(targetHour) }
                            },
                        )
                    }
                }
            }

            // Milky Way season & status footer when viewing Night tab
            if (selectedCategory == PhotoCategory.NIGHT) {
                val season = astronomy.milkyWaySeason
                val dateFmt = DateTimeFormatter.ofPattern("MMM d", locale)
                val seasonSummary = if (season != null && season.seasonStartDate != null && season.seasonEndDate != null) {
                    val startStr = season.seasonStartDate.format(dateFmt)
                    val endStr = season.seasonEndDate.format(dateFmt)
                    val peakStr = season.peakSeasonDate?.let { " · Peak ${it.format(dateFmt)}" } ?: ""
                    "Core season: $startStr – $endStr$peakStr"
                } else {
                    null
                }
                val mwNote = when {
                    astronomy.milkyWay.windows.isNotEmpty() -> seasonSummary
                    astronomy.milkyWay.coreNeverRises ->
                        "Milky Way Core (Sgr A*) never rises above the horizon at this latitude."
                    !astronomy.milkyWay.hasAstronomicalNight ->
                        listOfNotNull("No astronomical dark sky (< −18°) today.", seasonSummary).joinToString(" ")
                    astronomy.milkyWay.coreCulminationHour != null -> {
                        val is24Hour = LocalIs24HourFormat.current
                        val (peakTime, _) = formatDecimalHourRange(
                            astronomy.milkyWay.coreCulminationHour,
                            astronomy.milkyWay.coreCulminationHour,
                            locale,
                            is24Hour,
                        )
                        val base = "Core peaks in daylight ($peakTime, ${astronomy.milkyWay.coreCulminationAltitude.roundToInt()}°)."
                        listOfNotNull(base, seasonSummary).joinToString(" ")
                    }
                    else -> seasonSummary ?: "Milky Way Core is not visible in dark sky today."
                }
                if (mwNote != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_stars_2_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = mwNote,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LivePhotoMetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun PhotoOpportunityRow(
    item: PhotoOpportunityItem,
    accentColor: Color,
    isDarkSurface: Boolean,
    countdownText: String?,
    locale: Locale,
    onClick: (() -> Unit)?,
) {
    val containerColor = when {
        item.isActive -> accentColor.copy(alpha = if (isDarkSurface) 0.22f else 0.14f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (item.isActive) {
        BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
    } else {
        null
    }

    val is24Hour = LocalIs24HourFormat.current
    val timeLabel = when {
        item.isAllDay -> stringResource(R.string.all_day)
        item.startHour != null && item.endHour != null -> {
            val (startStr, endStr) = formatDecimalHourRange(item.startHour, item.endHour, locale, is24Hour)
            "$startStr – $endStr"
        }
        else -> item.durationHours.formatDuration()
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (item.isActive) accentColor else MaterialTheme.colorScheme.onSurface,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.isActive) {
                        Surface(
                            shape = CircleShape,
                            color = accentColor,
                        ) {
                            Text(
                                text = "NOW",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDarkSurface) Color(0xFF101014) else Color.White,
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    } else if (countdownText != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = countdownText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    } else if (item.badgeText != null) {
                        Surface(
                            shape = CircleShape,
                            color = accentColor.copy(alpha = if (isDarkSurface) 0.24f else 0.14f),
                        ) {
                            Text(
                                text = item.badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                    color = accentColor,
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 15.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
                if (!item.isAllDay && item.durationHours > 0.0) {
                    Text(
                        text = item.durationHours.formatDuration(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
