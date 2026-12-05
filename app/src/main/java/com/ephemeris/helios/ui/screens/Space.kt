package com.ephemeris.helios.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.viewmodels.PlanetRowUi
import com.ephemeris.helios.ui.viewmodels.SpaceUiState
import com.ephemeris.helios.ui.viewmodels.SpaceViewModel
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.formatDuration
import org.koin.androidx.compose.koinViewModel
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun Space(
    viewModel: SpaceViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return
    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val resolvedUnits = remember(ui.unitSystem, ui.customUnits, locale) {
        ui.unitSystem.resolve(locale = locale, customUnits = ui.customUnits)
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(
            top = 8.dp,
            bottom = 16.dp + LocalBottomDockHeight.current,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "space_milky_way") {
            MilkyWaySpaceCard(
                ui = ui,
                is24Hour = is24Hour,
                locale = locale,
                onJumpToHour = viewModel::jumpToDecimalHour,
            )
        }

        item(key = "space_planets") {
            PlanetsSpaceCard(
                planets = ui.planets,
                is24Hour = is24Hour,
                locale = locale,
                resolvedUnits = resolvedUnits,
                onJumpToHour = viewModel::jumpToDecimalHour,
            )
        }
    }
}

@Composable
private fun MilkyWaySpaceCard(
    ui: SpaceUiState,
    is24Hour: Boolean,
    locale: Locale,
    onJumpToHour: (Double) -> Unit,
) {
    val arch = ui.milkyWayArch
    val vis = ui.milkyWayVisibility
    val season = ui.milkyWaySeason
    val corePos = arch.corePosition

    val (statusLabel, statusBg, statusFg) = when (vis.overallQuality) {
        MilkyWayEphemeris.VisibilityQuality.PRIME -> Triple(
            "Prime Dark Sky",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        MilkyWayEphemeris.VisibilityQuality.LOW_CORE -> Triple(
            "Low Core",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        MilkyWayEphemeris.VisibilityQuality.MOONLIT -> Triple(
            "Moonlit",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        MilkyWayEphemeris.VisibilityQuality.NEVER_RISES -> Triple(
            "Below Horizon",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MilkyWayEphemeris.VisibilityQuality.NOT_VISIBLE_IN_DARK_SKY -> Triple(
            if (season.isInSeason(ui.currentTime.toLocalDate())) "Daytime Core" else "Off-Season",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val coreCardinal = remember(corePos.azimuth) { ExposureEngine.azimuthToCardinal(corePos.azimuth) }
    val coreAzNorm = ((corePos.azimuth % 360.0) + 360.0) % 360.0
    val dateFmt = remember(locale) { DateTimeFormatter.ofPattern("MMM d", locale) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_stars_2_filled),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.milky_way),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Surface(
                    color = statusBg,
                    contentColor = statusFg,
                    shape = CircleShape,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            // Live Galactic Center & Arch Geometry Metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpaceMetricPill(
                    label = "Core Alt",
                    value = String.format(locale, "%+.1f°", corePos.altitude),
                    modifier = Modifier.weight(1f),
                )
                SpaceMetricPill(
                    label = "Direction",
                    value = "${coreAzNorm.roundToInt()}° $coreCardinal",
                    modifier = Modifier.weight(1f),
                )
                SpaceMetricPill(
                    label = arch.shape.label,
                    value = if (arch.apexAltitudeDeg > 0.0) {
                        "Apex ${arch.apexAltitudeDeg.roundToInt()}°"
                    } else {
                        "Below"
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // Galactic Center Rise / Culmination / Set
            if (!vis.coreNeverRises) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EventTimeColumn(
                            label = "Core Rise",
                            value = formatClockHour(vis.coreRiseHour, is24Hour),
                            onClick = vis.coreRiseHour?.let { h -> { onJumpToHour(h) } },
                        )
                        EventTimeColumn(
                            label = "Culmination",
                            value = if (vis.coreCulminationHour != null) {
                                "${formatClockHour(vis.coreCulminationHour, is24Hour)} · ${vis.coreCulminationAltitude.roundToInt()}°"
                            } else {
                                "—"
                            },
                            highlight = true,
                            onClick = vis.coreCulminationHour?.let { h -> { onJumpToHour(h) } },
                        )
                        EventTimeColumn(
                            label = "Core Set",
                            value = formatClockHour(vis.coreSetHour, is24Hour),
                            onClick = vis.coreSetHour?.let { h -> { onJumpToHour(h) } },
                        )
                    }
                }
            }

            // Tonight's dark-sky visibility windows
            if (vis.windows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Dark-Sky Core Windows",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    vis.windows.forEach { window ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { onJumpToHour(window.peakHour) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = "${formatClockHour(window.startHour, is24Hour)} – ${formatClockHour(window.endHour, is24Hour)}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val moonNote = when {
                                        window.isFullyMoonless -> "Moonless · ${window.durationHours.formatDuration()}"
                                        window.isPartiallyMoonless -> "Moonless ${window.moonlessDurationHours.formatDuration()} of ${window.durationHours.formatDuration()}"
                                        else -> "Moonlit (${ui.moonIlluminationPercent.roundToInt()}% Moon)"
                                    }
                                    Text(
                                        text = "$moonNote · ${window.archShapeAtPeak.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Peak ${window.peakAltitude.roundToInt()}°",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "${window.peakAzimuth.roundToInt()}° ${ExposureEngine.azimuthToCardinal(window.peakAzimuth)}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = if (vis.coreNeverRises) {
                        "The Galactic Center stays below the horizon at this latitude."
                    } else {
                        "No dark-sky Galactic Center window tonight — core transits during daylight or twilight."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Annual season & next best New Moon night
            if (!season.coreNeverRises && season.seasonStartDate != null && season.seasonEndDate != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                val nextBest = remember(season, ui.currentTime.toLocalDate()) {
                    season.bestNewMoonNights.firstOrNull { !it.date.isBefore(ui.currentTime.toLocalDate()) }
                        ?: season.bestNewMoonNights.firstOrNull()
                }
                val seasonSummary = buildString {
                    append("${season.year} Core Season: ")
                    append(season.seasonStartDate.format(dateFmt))
                    append(" – ")
                    append(season.seasonEndDate.format(dateFmt))
                    if (season.peakSeasonDate != null) {
                        append(" · Peak ${season.peakSeasonDate.format(dateFmt)}")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = seasonSummary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (nextBest != null) {
                        Text(
                            text = "Best New Moon window: ${nextBest.date.format(dateFmt)} (${nextBest.darkMoonlessHours.formatDuration()} dark, peak ${nextBest.peakCoreAltitudeDeg.roundToInt()}°)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanetsSpaceCard(
    planets: List<PlanetRowUi>,
    is24Hour: Boolean,
    locale: Locale,
    resolvedUnits: ResolvedUnits,
    onJumpToHour: (Double) -> Unit,
) {
    val visibleCount = planets.count { it.isAboveHorizon }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_planet_filled),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.planets),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Surface(
                    color = if (visibleCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (visibleCount > 0) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = CircleShape,
                ) {
                    Text(
                        text = "$visibleCount/${planets.size} up",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            planets.forEach { item ->
                PlanetItemSurface(
                    item = item,
                    is24Hour = is24Hour,
                    locale = locale,
                    resolvedUnits = resolvedUnits,
                    onJumpToHour = onJumpToHour,
                )
            }
        }
    }
}

@Composable
private fun PlanetItemSurface(
    item: PlanetRowUi,
    is24Hour: Boolean,
    locale: Locale,
    resolvedUnits: ResolvedUnits,
    onJumpToHour: (Double) -> Unit,
) {
    val pos = item.position
    val ev = item.events
    val planetColor = planetAccentColor(item.planet)
    val cardinal = remember(pos.azimuth) { ExposureEngine.azimuthToCardinal(pos.azimuth) }
    val azNorm = ((pos.azimuth % 360.0) + 360.0) % 360.0
    val sideTag = if (pos.isEvening) "Evening" else "Morning"
    val elongDir = if (pos.isEvening) "E" else "W"
    val distText = if (pos.distanceAU >= 0.5) {
        String.format(locale, "%.2f AU", pos.distanceAU)
    } else {
        val mUnits = resolvedUnits.kmToDisplay(pos.distanceKm) / 1_000_000.0
        String.format(locale, "%.1fM %s", mUnits, resolvedUnits.distanceShortLabel)
    }

    val jumpTarget = ev.culmination ?: ev.rise

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (jumpTarget != null) {
                    Modifier.clickable(role = Role.Button) { onJumpToHour(jumpTarget) }
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(planetColor)
                            .border(
                                width = if (item.planet == PlanetaryEphemeris.Planet.SATURN) 2.dp else 1.dp,
                                color = if (item.planet == PlanetaryEphemeris.Planet.SATURN) {
                                    planetColor.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                },
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = item.planet.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        color = if (item.isAboveHorizon) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (item.isAboveHorizon) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        shape = CircleShape,
                    ) {
                        Text(
                            text = if (item.isAboveHorizon) "Up · $sideTag" else "Below · $sideTag",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }

                Text(
                    text = String.format(locale, "mag %+.1f", pos.visualMagnitude),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = String.format(locale, "Alt %+.1f° · %d° %s", pos.altitude, azNorm.roundToInt(), cardinal),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (item.isAboveHorizon) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                val extra = buildString {
                    append("${pos.elongationDeg.roundToInt()}° $elongDir · $distText")
                    pos.saturnRingTiltDeg?.let { tilt ->
                        append(" · Rings ${abs(tilt).roundToInt()}°")
                    }
                }
                Text(
                    text = extra,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val riseSetLine = when {
                    ev.isUpAllDay -> "Above horizon all day"
                    ev.isDownAllDay -> "Below horizon all day"
                    else -> buildString {
                        append("Rise ${formatClockHour(ev.rise, is24Hour)}")
                        append(" · Peak ${formatClockHour(ev.culmination, is24Hour)}")
                        ev.culminationAltitude?.let { alt -> append(" (${alt.roundToInt()}°)") }
                        append(" · Set ${formatClockHour(ev.set, is24Hour)}")
                    }
                }
                Text(
                    text = riseSetLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SpaceMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EventTimeColumn(
    label: String,
    value: String,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = GoogleSansFlexRounded,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun planetAccentColor(planet: PlanetaryEphemeris.Planet): Color = when (planet) {
    PlanetaryEphemeris.Planet.MERCURY -> Color(0xFFA8A39D)
    PlanetaryEphemeris.Planet.VENUS -> Color(0xFFF3D59B)
    PlanetaryEphemeris.Planet.MARS -> Color(0xFFD96B43)
    PlanetaryEphemeris.Planet.JUPITER -> Color(0xFFD4A373)
    PlanetaryEphemeris.Planet.SATURN -> Color(0xFFE5C478)
}

private fun formatClockHour(decimalHour: Double?, is24Hour: Boolean): String {
    if (decimalHour == null || !decimalHour.isFinite()) return "—"
    val norm = ((decimalHour % 24.0) + 24.0) % 24.0
    val totalMin = (norm * 60.0).roundToInt() % (24 * 60)
    val h = totalMin / 60
    val m = totalMin % 60
    return if (is24Hour) {
        "%02d:%02d".format(h, m)
    } else {
        val h12 = when (val mod = h % 12) {
            0 -> 12
            else -> mod
        }
        val suffix = if (h < 12) "a" else "p"
        "%d:%02d%s".format(h12, m, suffix)
    }
}
