package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.cards.CelestialBodyTelemetry
import com.ephemeris.helios.ui.composables.cards.ChartTelemetryRow
import com.ephemeris.helios.ui.composables.cards.CompactLineHeightStyle
import com.ephemeris.helios.ui.composables.cards.RiseSetTelemetryStrip
import com.ephemeris.helios.ui.composables.cards.formatTelemetryAltitude
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.RiseSetEvent
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatDecimalHours
import com.ephemeris.helios.utils.formatDuration

private fun resolveSunRiseSetEvents(sunEvents: SolarEphemeris.DailyEvents): List<RiseSetEvent> {
    if (sunEvents.riseSetEvents.isNotEmpty()) return sunEvents.riseSetEvents
    return buildList {
        sunEvents.sunrise?.takeIf { !it.isNaN() }?.let { hour ->
            add(RiseSetEvent(timeHour = hour, azimuth = sunEvents.sunriseAzimuth ?: Double.NaN, isRise = true))
        }
        sunEvents.sunset?.takeIf { !it.isNaN() }?.let { hour ->
            add(RiseSetEvent(timeHour = hour, azimuth = sunEvents.sunsetAzimuth ?: Double.NaN, isRise = false))
        }
    }.sortedBy { it.timeHour }
}

private fun resolveMoonRiseSetEvents(moonEvents: LunarEphemeris.LunarDailyEvents): List<RiseSetEvent> {
    if (moonEvents.riseSetEvents.isNotEmpty()) return moonEvents.riseSetEvents
    return buildList {
        moonEvents.moonrise?.takeIf { !it.isNaN() }?.let { hour ->
            add(RiseSetEvent(timeHour = hour, azimuth = moonEvents.moonriseAzimuth ?: Double.NaN, isRise = true))
        }
        moonEvents.moonset?.takeIf { !it.isNaN() }?.let { hour ->
            add(RiseSetEvent(timeHour = hour, azimuth = moonEvents.moonsetAzimuth ?: Double.NaN, isRise = false))
        }
    }.sortedBy { it.timeHour }
}

/**
 * Floating top telemetry pager for the Maps screen. Each connected telemetry tier floats directly
 * over the map using the dock surface treatment (surfaceContainerLow, subtle outline border, and
 * elevation) while keeping Culmination & Day Length / Uptime integrated inside the upper card.
 */
@Composable
fun InfoPager(
    currentSunPosition: SolarEphemeris.SolarPosition,
    sunEvents: SolarEphemeris.DailyEvents,
    currentMoonPosition: LunarEphemeris.LunarPosition,
    moonEvents: LunarEphemeris.LunarDailyEvents,
    modifier: Modifier = Modifier,
    sunPhase: String = "",
    moonPhaseName: String = "",
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    sunHorizonAltitude: Double = SolarEphemeris.ALT_SUNRISE_SUNSET,
    moonHorizonAltitude: Double = LunarEphemeris.ALT_MOONRISE_MOONSET,
    initialPage: Int = 0,
) {
    val pagerState = rememberPagerState(initialPage = initialPage) { 2 }
    val resolvedSunEvents = resolveSunRiseSetEvents(sunEvents)
    val resolvedMoonEvents = resolveMoonRiseSetEvents(moonEvents)
    val isSunUpAllDay = resolvedSunEvents.isEmpty() && sunEvents.dayLength >= 12.0

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 12.dp),
            pageSpacing = 12.dp,
        ) { page ->
            when (page) {
                0 -> {
                    MapBodyTelemetryCard(
                        body = CelestialBodyTelemetry.SUN,
                        altitude = currentSunPosition.altitude,
                        azimuth = currentSunPosition.azimuth,
                        phase = sunPhase,
                        events = resolvedSunEvents,
                        isUpAllDay = isSunUpAllDay,
                        culminationTime = sunEvents.solarNoon,
                        culminationAltitude = sunEvents.solarNoonAltitude,
                        durationHours = sunEvents.dayLength,
                        horizonAltitude = sunHorizonAltitude,
                        modifier = Modifier.padding(top = 6.dp, bottom = 5.dp),
                    )
                }
                1 -> {
                    MapBodyTelemetryCard(
                        body = CelestialBodyTelemetry.MOON,
                        altitude = currentMoonPosition.altitude,
                        azimuth = currentMoonPosition.azimuth,
                        phase = moonPhaseName,
                        moonPhase = moonPhase,
                        events = resolvedMoonEvents,
                        isUpAllDay = moonEvents.isMoonUpAllDay,
                        culminationTime = moonEvents.culmination,
                        culminationAltitude = moonEvents.culminationAltitude,
                        durationHours = moonEvents.moonDuration,
                        horizonAltitude = moonHorizonAltitude,
                        modifier = Modifier.padding(top = 6.dp, bottom = 5.dp),
                    )
                }
            }
        }
        DotsIndicator(
            totalDots = 2,
            selectedIndex = pagerState.currentPage,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
        )
    }
}

@Composable
private fun MapBodyTelemetryCard(
    body: CelestialBodyTelemetry,
    altitude: Double,
    azimuth: Double,
    phase: String,
    events: List<RiseSetEvent>,
    culminationTime: Double?,
    culminationAltitude: Double?,
    durationHours: Double,
    modifier: Modifier = Modifier,
    isUpAllDay: Boolean = false,
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    horizonAltitude: Double = when (body) {
        CelestialBodyTelemetry.SUN -> SolarEphemeris.ALT_SUNRISE_SUNSET
        CelestialBodyTelemetry.MOON -> LunarEphemeris.ALT_MOONRISE_MOONSET
    },
) {
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    val containerBorder = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    )
    val shadowElevation = 6.dp

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = 5.dp,
                bottomEnd = 5.dp,
            ),
            color = containerColor,
            border = containerBorder,
            shadowElevation = shadowElevation,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ChartTelemetryRow(
                    body = body,
                    altitude = altitude,
                    azimuth = azimuth,
                    phase = phase,
                    moonPhase = moonPhase,
                    horizonAltitude = horizonAltitude,
                    shape = RoundedCornerShape(0.dp),
                    containerColor = Color.Transparent,
                    drawBottomDivider = false,
                )
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                MapCulminationDurationFooter(
                    body = body,
                    culminationTime = culminationTime,
                    culminationAltitude = culminationAltitude,
                    durationHours = durationHours,
                )
            }
        }
        RiseSetTelemetryStrip(
            body = body,
            events = events,
            isUpAllDay = isUpAllDay,
            containerColor = containerColor,
            border = containerBorder,
            shadowElevation = shadowElevation,
        )
    }
}

@Composable
private fun MapCulminationDurationFooter(
    body: CelestialBodyTelemetry,
    culminationTime: Double?,
    culminationAltitude: Double?,
    durationHours: Double,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val customColors = LocalCustomColors.current
    val bodyAccent = when (body) {
        CelestialBodyTelemetry.SUN -> customColors.sunPath
        CelestialBodyTelemetry.MOON -> customColors.moonPath
    }
    val culminationIconRes = when (body) {
        CelestialBodyTelemetry.SUN -> R.drawable.ic_brightness_7_filled
        CelestialBodyTelemetry.MOON -> R.drawable.ic_brightness_4_filled
    }
    val culminationLabel = when (body) {
        CelestialBodyTelemetry.SUN -> stringResource(R.string.solar_noon)
        CelestialBodyTelemetry.MOON -> stringResource(R.string.lunar_culmination)
    }
    val durationLabel = when (body) {
        CelestialBodyTelemetry.SUN -> stringResource(R.string.day_length)
        CelestialBodyTelemetry.MOON -> stringResource(R.string.uptime)
    }
    val altShortLabel = stringResource(R.string.alt_short)
    val hasCulmination = culminationTime != null && !culminationTime.isNaN()
    val culminationTimeText = if (hasCulmination) {
        culminationTime.formatDecimalHours(LocalIs24HourFormat.current, locale)
    } else {
        ""
    }
    val culminationAltText = formatTelemetryAltitude(culminationAltitude ?: Double.NaN, locale)
    val durationText = if (durationHours.isNaN()) "--" else durationHours.formatDuration(showSeconds = false)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = 10.dp),
    ) {
        // Left half: Culmination (time + peak altitude)
        if (hasCulmination) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "$culminationLabel, $culminationTimeText, $culminationAltText"
                    },
            ) {
                Icon(
                    painter = painterResource(culminationIconRes),
                    contentDescription = null,
                    tint = bodyAccent,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = culminationTimeText,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.25).sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = CompactLineHeightStyle,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 9.5.sp,
                        maxFontSize = 12.5.sp,
                        stepSize = 0.5.sp,
                    ),
                )
                Spacer(modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = buildAnnotatedString {
                        append(culminationAltText)
                        append(" ")
                        withStyle(
                            SpanStyle(
                                color = bodyAccent.copy(alpha = 0.90f),
                                fontWeight = FontWeight.Bold,
                            ),
                        ) {
                            append(altShortLabel)
                        }
                    },
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.2).sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = CompactLineHeightStyle,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 8.5.sp,
                        maxFontSize = 11.sp,
                        stepSize = 0.5.sp,
                    ),
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "$culminationLabel, No transit"
                    },
            ) {
                Icon(
                    painter = painterResource(culminationIconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(12.5.dp),
                )
                Text(
                    text = "No transit",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = CompactLineHeightStyle,
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))
        VerticalDivider(
            thickness = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f),
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 6.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))

        // Right half: Day Length / Uptime
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics(mergeDescendants = true) {
                    contentDescription = "$durationLabel, $durationText"
                },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_timelapse),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = durationText,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum",
                    letterSpacing = (-0.25).sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = CompactLineHeightStyle,
                ),
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 9.5.sp,
                    maxFontSize = 12.5.sp,
                    stepSize = 0.5.sp,
                ),
            )
            Spacer(modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = durationLabel,
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = CompactLineHeightStyle,
                ),
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 8.5.sp,
                    maxFontSize = 11.sp,
                    stepSize = 0.5.sp,
                ),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun InfoPagerCompactLightPreview() {
    HeliosTheme(darkTheme = false, dynamicColor = false) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
        ) {
            // Standard 2-event Sun
            MapBodyTelemetryCard(
                body = CelestialBodyTelemetry.SUN,
                altitude = 54.3,
                azimuth = 178.6,
                phase = "Daylight",
                events = listOf(
                    RiseSetEvent(timeHour = 6.2, azimuth = 62.3, isRise = true),
                    RiseSetEvent(timeHour = 20.78, azimuth = 297.6, isRise = false),
                ),
                culminationTime = 13.49,
                culminationAltitude = 67.8,
                durationHours = 14.58,
            )
            // 3-event Arctic / near-midnight Moon
            MapBodyTelemetryCard(
                body = CelestialBodyTelemetry.MOON,
                altitude = -12.4,
                azimuth = 287.4,
                phase = "Waxing Gibbous",
                moonPhase = MoonPhaseAppearance(illuminationFraction = 0.78f, isWaxing = true),
                events = listOf(
                    RiseSetEvent(timeHour = 0.18, azimuth = 351.2, isRise = true),
                    RiseSetEvent(timeHour = 10.42, azimuth = 228.5, isRise = false),
                    RiseSetEvent(timeHour = 23.86, azimuth = 349.8, isRise = true),
                ),
                culminationTime = 5.31,
                culminationAltitude = 41.2,
                durationHours = 10.38,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun InfoPagerDarkPreview() {
    HeliosTheme(darkTheme = true, dynamicColor = false) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
        ) {
            // 0-event Polar Night Sun
            MapBodyTelemetryCard(
                body = CelestialBodyTelemetry.SUN,
                altitude = -14.8,
                azimuth = 307.2,
                phase = "Astronomical Twilight",
                events = emptyList(),
                isUpAllDay = false,
                culminationTime = 12.18,
                culminationAltitude = -4.2,
                durationHours = 0.0,
            )
            // 1-event Moon (only Moonset today, skipped culmination)
            MapBodyTelemetryCard(
                body = CelestialBodyTelemetry.MOON,
                altitude = 38.9,
                azimuth = 234.7,
                phase = "Waning Crescent",
                moonPhase = MoonPhaseAppearance(illuminationFraction = 0.22f, isWaxing = false),
                events = listOf(
                    RiseSetEvent(timeHour = 14.32, azimuth = 247.1, isRise = false),
                ),
                culminationTime = null,
                culminationAltitude = null,
                durationHours = 14.32,
            )
        }
    }
}
