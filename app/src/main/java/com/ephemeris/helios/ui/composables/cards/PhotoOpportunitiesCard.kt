package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.ui.composables.entries.HeaderEntry
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatDuration
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

private enum class PhotoWindowKind(
    val accentLight: Color,
    val accentDark: Color,
) {
    BLUE_HOUR(Color(0xFF1E40AF), Color(0xFF93C5FD)),
    ALPENGLOW(Color(0xFFAD1457), Color(0xFFF48FB1)),
    PINK_HOUR(Color(0xFFC2185B), Color(0xFFF8BBD0)),
    GOLDEN_HOUR(Color(0xFFB45309), Color(0xFFFCD34D)),
    DARK_SKY(Color(0xFF4527A0), Color(0xFFB39DDB)),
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
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
): List<PhotoOpportunityItem> {
    val currentHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
    val events = sun.events
    val items = mutableListOf<PhotoOpportunityItem>()

    fun addIntervals(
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

    addIntervals(
        intervals = events.blueIntervals,
        kind = PhotoWindowKind.BLUE_HOUR,
        baseName = "Blue Hour",
        morningCue = "Calm cobalt sky & city lights",
        eveningCue = "Balanced twilight & urban glow",
        continuousCue = "Extended deep blue twilight",
    )
    addIntervals(
        intervals = events.alpenglowIntervals,
        kind = PhotoWindowKind.ALPENGLOW,
        baseName = "Alpenglow",
        morningCue = "First crimson light on high peaks",
        eveningCue = "Warm ridge glow & Belt of Venus",
        continuousCue = "Grazing crimson horizon light",
    )
    addIntervals(
        intervals = events.pinkIntervals,
        kind = PhotoWindowKind.PINK_HOUR,
        baseName = "Pink Hour",
        morningCue = "Soft pastel horizon & reflections",
        eveningCue = "Rose sky gradient after sunset",
        continuousCue = "Continuous pastel horizon glow",
    )
    addIntervals(
        intervals = events.goldenIntervals,
        kind = PhotoWindowKind.GOLDEN_HOUR,
        baseName = "Golden Hour",
        morningCue = goldenCueSuffix ?: "Warm low-angle directional light",
        eveningCue = goldenCueSuffix ?: "Rich golden backlight & long shadows",
        continuousCue = goldenCueSuffix ?: "Low-angle warm sunlight all day",
    )

    // Astrophotography / Dark Sky window (sun < -18°)
    val nightDuration = sun.durations.night.total
    if (nightDuration > 0.0) {
        val moonIllum = moon.metrics.illuminationPercent.roundToInt()
        val astroCue = when {
            atmosphericConditions.cloudCoverPercent >= 65 -> "Obscured by ${atmosphericConditions.cloudCoverPercent}% cloud cover"
            moonIllum <= 15 -> "Dark moonless sky ($moonIllum% moon) · ideal for Milky Way"
            moonIllum <= 45 -> "Low moonlight ($moonIllum%) · good for stars & landscapes"
            else -> "Bright moonlit night ($moonIllum% moon) · great for nightscapes"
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
    // Standard incident light meter equation: EV100 = log2(E / 2.5)
    val ev100 = ln(totalLux / 2.5) / ln(2.0)
    return String.format(locale, "%.1f", ev100)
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
    coordinates: Coordinates,
    currentTime: ZonedDateTime,
    atmosphericConditions: AtmosphericConditions,
    onJumpToHour: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f

    val opportunities = buildPhotoOpportunities(
        sun = sun,
        moon = moon,
        currentTime = currentTime,
        atmosphericConditions = atmosphericConditions,
    )

    val currentHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
    val nextUpcomingIndex = opportunities.indexOfFirst { item ->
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
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                HeaderEntry(
                    text = stringResource(R.string.photo_opportunities),
                    textColor = MaterialTheme.colorScheme.primary,
                    icon = R.drawable.ic_photo_camera_filled,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconSize = 20.dp,
                    textSize = 15.5.sp,
                    spacing = 6.dp,
                )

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

            Spacer(modifier = Modifier.height(12.dp))

            if (opportunities.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No twilight or golden hour transitions today",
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
                    opportunities.forEachIndexed { index, item ->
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

    val timeLabel = when {
        item.isAllDay -> stringResource(R.string.all_day)
        item.startHour != null && item.endHour != null -> {
            val (startStr, endStr) = formatDecimalHourRange(item.startHour, item.endHour, locale)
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
                    }
                }
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    maxLines = 1,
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
