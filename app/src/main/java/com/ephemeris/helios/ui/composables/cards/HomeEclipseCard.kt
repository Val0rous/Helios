package com.ephemeris.helios.ui.composables.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.drawEclipsePreviewEmblem
import com.ephemeris.helios.ui.composables.charts.rememberLunarSurfaceBitmap
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalEclipseEvent
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalVisibility
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipseType
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipseType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home Screen Eclipse Card positioned at the bottom of the Home feed.
 *
 * - On an eclipse day: highlights today's eclipse (with live status if happening now),
 *   local visibility, magnitude/obscuration/duration, and interactive contact chips
 *   (`C1/C2/Max/C3/C4` or `P1/U1/U2/Max/U3/U4/P4`) that jump TimeMachine directly to each contact.
 * - On normal days: displays the next locally visible eclipse in the same wide-tile visual
 *   rhythm as Photo & Exposure, with an expandable list of upcoming eclipses to jump to.
 */
@Composable
fun HomeEclipseCard(
    currentTime: ZonedDateTime,
    eclipseToday: LocalEclipseEvent?,
    liveEclipse: InstantEclipseState?,
    upcomingEclipses: List<LocalEclipseEvent>,
    onJumpToInstant: (Instant) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
) {
    val featuredEvent = eclipseToday ?: upcomingEclipses.firstOrNull()
    if (featuredEvent == null) {
        if (isLoading) {
            HomeEclipseLoadingCard(modifier = modifier)
        }
        return
    }
    val isTodayMode = eclipseToday != null
    var expandedUpcoming by rememberSaveable { mutableStateOf(false) }

    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val zoneId = currentTime.zone

    val surfaceColor = MaterialTheme.colorScheme.surface
    val sunIconColor = LocalCustomColors.current.sun
    val moonSurfaceBitmap = rememberLunarSurfaceBitmap(highRes = false)
    val isDarkSurface = surfaceColor.luminance() < 0.5f

    val isSolar = featuredEvent is LocalEclipseEvent.Solar
    val accentSeed = when {
        isSolar -> Color(0xFFFF8F00) // Warm amber/corona accent
        else -> Color(0xFFD84315)    // Deep Blood Moon crimson-copper accent
    }
    val accentColor = if (isDarkSurface) {
        if (isSolar) Color(0xFFFFCA28) else Color(0xFFFF8A65)
    } else {
        if (isSolar) Color(0xFFB25E00) else Color(0xFFB71C1C)
    }

    val badgeBacking = if (isDarkSurface) {
        Color(0xFF0A101E)
    } else {
        accentSeed.copy(alpha = 0.14f).compositeOver(Color(0xFF101828))
    }
    val cardBg = if (liveEclipse != null) {
        accentSeed.copy(alpha = if (isDarkSurface) 0.22f else 0.14f).compositeOver(surfaceColor)
    } else {
        surfaceColor
    }

    val title = eclipseHeadline(featuredEvent)
    val eyebrow = when {
        liveEclipse != null -> "ECLIPSE LIVE · ${livePhaseLabel(liveEclipse)}"
        isTodayMode && featuredEvent.visibility != LocalVisibility.NONE -> "ECLIPSE TODAY"
        isTodayMode -> "GLOBAL ECLIPSE TODAY"
        else -> "NEXT LOCAL ECLIPSE"
    }

    val countdownText = if (liveEclipse != null) {
        liveReadoutLabel(liveEclipse, locale)
    } else {
        formatCountdown(currentTime, featuredEvent.greatestEclipseUtc, zoneId)
    }

    val dateTimeSummary = formatEclipseDateTime(
        instantUtc = featuredEvent.greatestEclipseUtc,
        zoneId = zoneId,
        is24Hour = is24Hour,
        locale = locale,
        includeDate = !isTodayMode,
    )

    val metricSummary = formatEclipseMetricSummary(featuredEvent, liveEclipse, locale)
    val visibilityPill = when (featuredEvent.visibility) {
        LocalVisibility.FULL_VISIBILITY -> "Full view"
        LocalVisibility.PARTIAL_VISIBILITY -> "Partial view"
        LocalVisibility.NONE -> "Not visible here"
    }

    val contacts = if (isTodayMode) extractCardContacts(featuredEvent) else emptyList()
    val extraUpcoming = upcomingEclipses.filterNot { it.greatestEclipseUtc == featuredEvent.greatestEclipseUtc }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val baseTileHeight = (maxWidth - 16.dp) / 2f
        val emblemSize = ((baseTileHeight - 24.dp) * 0.90f).coerceAtLeast(126.dp)
        val headerRowHeight = emblemSize + 24.dp

        Card(
            onClick = {
                if (extraUpcoming.isNotEmpty()) {
                    expandedUpcoming = !expandedUpcoming
                } else {
                    onJumpToInstant(featuredEvent.greatestEclipseUtc)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = CardDefaults.shape,
            colors = CardDefaults.cardColors(containerColor = cardBg),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(headerRowHeight)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left: live/preview eclipse squircle matching HomePhotoWideTile & HomeExposureWideTile
                    Surface(
                        color = badgeBacking,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(2.dp, surfaceColor),
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f)
                            .clickable { onJumpToInstant(featuredEvent.greatestEclipseUtc) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painter = painterResource(
                                        id = if (isSolar) R.drawable.ic_wb_sunny_filled else R.drawable.ic_dark_mode_filled,
                                    ),
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (isSolar) "Solar" else "Lunar",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.92f),
                                    maxLines = 1,
                                )
                            }

                            Canvas(
                                modifier = Modifier.size(56.dp),
                            ) {
                                drawEclipsePreviewEmblem(
                                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                                    radiusPx = size.minDimension * 0.30f,
                                    event = featuredEvent,
                                    liveState = liveEclipse,
                                    backingColor = badgeBacking,
                                    sunColor = sunIconColor,
                                    moonPhase = moonPhase,
                                    moonSurfaceBitmap = moonSurfaceBitmap,
                                )
                            }

                            Text(
                                text = countdownText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (liveEclipse != null) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.86f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Right: title, max time, metrics, visibility + quick jump pill
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = eyebrow,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (extraUpcoming.isNotEmpty()) {
                                Icon(
                                    imageVector = if (expandedUpcoming) {
                                        Icons.Rounded.KeyboardArrowUp
                                    } else {
                                        Icons.Rounded.KeyboardArrowDown
                                    },
                                    contentDescription = "Toggle upcoming eclipses",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = GoogleSansFlexRounded,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = dateTimeSummary,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = metricSummary,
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Surface(
                                color = if (featuredEvent.visibility == LocalVisibility.NONE) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    accentSeed.copy(alpha = if (isDarkSurface) 0.24f else 0.16f)
                                        .compositeOver(surfaceColor)
                                },
                                shape = CircleShape,
                            ) {
                                Text(
                                    text = visibilityPill,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (featuredEvent.visibility == LocalVisibility.NONE) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        accentColor
                                    },
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = CircleShape,
                                modifier = Modifier.clickable {
                                    onJumpToInstant(featuredEvent.greatestEclipseUtc)
                                },
                            ) {
                                Text(
                                    text = if (isTodayMode) "Jump to Max" else "Preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Today's interactive contact timeline chips (C1..C4 / P1..P4)
                if (contacts.isNotEmpty()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        for (chip in contacts) {
                            val chipBg = when {
                                chip.isPeak -> accentSeed.copy(alpha = if (isDarkSurface) 0.28f else 0.18f)
                                    .compositeOver(surfaceColor)
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                            val textAlpha = if (chip.isAboveHorizon) 1f else 0.50f
                            Surface(
                                color = chipBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable { onJumpToInstant(chip.instantUtc) },
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = chip.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = (if (chip.isPeak) accentColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                            .copy(alpha = textAlpha),
                                    )
                                    Text(
                                        text = formatContactTime(chip.instantUtc, zoneId, is24Hour, locale),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = GoogleSansFlexRounded,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
                                    )
                                }
                            }
                        }
                    }
                }

                // Expandable upcoming local eclipses list
                AnimatedVisibility(visible = expandedUpcoming && extraUpcoming.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        Text(
                            text = "Upcoming visible from here",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (item in extraUpcoming) {
                            val itemSolar = item is LocalEclipseEvent.Solar
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToInstant(item.greatestEclipseUtc) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = eclipseHeadline(item),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = formatEclipseDateTime(
                                                instantUtc = item.greatestEclipseUtc,
                                                zoneId = zoneId,
                                                is24Hour = is24Hour,
                                                locale = locale,
                                                includeDate = true,
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = when (item) {
                                            is LocalEclipseEvent.Solar ->
                                                "${(item.details.visibleMaxObscuration * 100.0).roundToInt()}%"
                                            is LocalEclipseEvent.Lunar ->
                                                if (item.details.visibleMaxUmbralMagnitude > 0.0) {
                                                    String.format(locale, "Mag %.2f", item.details.visibleMaxUmbralMagnitude)
                                                } else {
                                                    String.format(locale, "Pen %.2f", item.details.visibleMaxPenumbralMagnitude)
                                                }
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = GoogleSansFlexRounded,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (itemSolar) {
                                            if (isDarkSurface) Color(0xFFFFCA28) else Color(0xFFB25E00)
                                        } else {
                                            if (isDarkSurface) Color(0xFFFF8A65) else Color(0xFFB71C1C)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeEclipseLoadingCard(
    modifier: Modifier = Modifier,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val badgeBacking = if (isDarkSurface) Color(0xFF0A101E) else Color(0xFF101828)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val baseTileHeight = (maxWidth - 16.dp) / 2f
        val emblemSize = ((baseTileHeight - 24.dp) * 0.90f).coerceAtLeast(126.dp)
        val headerRowHeight = emblemSize + 24.dp

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = CardDefaults.shape,
            colors = CardDefaults.cardColors(containerColor = surfaceColor),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerRowHeight)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = badgeBacking,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, surfaceColor),
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 2.5.dp,
                            color = Color(0xFFFFCA28),
                            trackColor = Color.White.copy(alpha = 0.14f),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "ECLIPSES",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Text(
                        text = "Loading eclipses…",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = GoogleSansFlexRounded,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = "Checking upcoming solar & lunar visibility",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

private data class CardContactItem(
    val label: String,
    val instantUtc: Instant,
    val isAboveHorizon: Boolean,
    val isPeak: Boolean = false,
)

private fun extractCardContacts(event: LocalEclipseEvent): List<CardContactItem> {
    val out = mutableListOf<CardContactItem>()
    fun add(label: String, c: EclipseEphemeris.EclipseContact?, isPeak: Boolean = false) {
        if (c != null) out.add(CardContactItem(label, c.instantUtc, c.isAboveHorizon, isPeak))
    }
    when (event) {
        is LocalEclipseEvent.Solar -> {
            val d = event.details
            add("C1", d.c1)
            add("C2", d.c2)
            add("Max", d.maxEclipse, isPeak = true)
            add("C3", d.c3)
            add("C4", d.c4)
        }
        is LocalEclipseEvent.Lunar -> {
            val d = event.details
            add("P1", d.p1)
            add("U1", d.u1)
            add("U2", d.u2)
            add("Max", d.maxEclipse, isPeak = true)
            add("U3", d.u3)
            add("U4", d.u4)
            add("P4", d.p4)
        }
    }
    return out
}

private fun eclipseHeadline(event: LocalEclipseEvent): String = when (event) {
    is LocalEclipseEvent.Solar -> {
        val localType = event.details.localType
        if (localType != SolarEclipseType.NONE) localType.displayName else event.details.global.type.displayName
    }
    is LocalEclipseEvent.Lunar -> {
        val visType = event.details.visibleType
        if (visType != LunarEclipseType.NONE) visType.displayName else event.details.global.type.displayName
    }
}

private fun livePhaseLabel(state: InstantEclipseState): String = when (state) {
    is InstantEclipseState.Solar -> when (state.phase) {
        SolarEclipsePhase.TOTAL -> "Totality"
        SolarEclipsePhase.ANNULAR -> "Annularity"
        SolarEclipsePhase.PARTIAL -> "Partial"
        SolarEclipsePhase.NONE -> "Eclipse"
    }
    is InstantEclipseState.Lunar -> when (state.phase) {
        LunarEclipsePhase.TOTAL -> "Blood Moon"
        LunarEclipsePhase.PARTIAL -> "Partial"
        LunarEclipsePhase.PENUMBRAL -> "Penumbral"
        LunarEclipsePhase.NONE -> "Eclipse"
    }
}

private fun liveReadoutLabel(state: InstantEclipseState, locale: Locale): String = when (state) {
    is InstantEclipseState.Solar -> "${(state.obscuration * 100.0).roundToInt()}% cov"
    is InstantEclipseState.Lunar -> if (state.umbralMagnitude > 0.0) {
        String.format(locale, "Mag %.2f", state.umbralMagnitude)
    } else {
        String.format(locale, "Pen %.2f", state.penumbralMagnitude)
    }
}

private fun formatCountdown(
    currentTime: ZonedDateTime,
    targetUtc: Instant,
    zoneId: ZoneId,
): String {
    val diff = Duration.between(currentTime.toInstant(), targetUtc)
    val totalMin = diff.toMinutes()
    if (totalMin in -180..180) {
        return when {
            totalMin in -2..2 -> "At Max"
            totalMin > 0 -> "in ${totalMin}m"
            else -> "${-totalMin}m ago"
        }
    }
    val today = currentTime.toLocalDate()
    val targetDate = targetUtc.atZone(zoneId).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, targetDate)
    return when {
        days == 0L -> "Today"
        days == 1L -> "Tomorrow"
        days < 0L -> "${-days}d ago"
        days < 60L -> "in ${days}d"
        days < 365L -> "in ${(days / 30.4).roundToInt()}mo"
        else -> {
            val yrs = days / 365.25
            String.format(Locale.US, "in %.1fy", yrs)
        }
    }
}

private fun formatEclipseDateTime(
    instantUtc: Instant,
    zoneId: ZoneId,
    is24Hour: Boolean,
    locale: Locale,
    includeDate: Boolean,
): String {
    val zdt = instantUtc.atZone(zoneId)
    val timePattern = if (is24Hour) "HH:mm" else "h:mm a"
    val timeStr = DateTimeFormatter.ofPattern(timePattern, locale).format(zdt)
    if (!includeDate) return "Max at $timeStr"
    val dateStr = DateTimeFormatter.ofPattern("MMM d, yyyy", locale).format(zdt)
    return "$dateStr · $timeStr"
}

private fun formatContactTime(
    instantUtc: Instant,
    zoneId: ZoneId,
    is24Hour: Boolean,
    locale: Locale,
): String {
    val zdt = instantUtc.atZone(zoneId)
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, locale).format(zdt)
}

private fun formatEclipseMetricSummary(
    event: LocalEclipseEvent,
    liveState: InstantEclipseState?,
    locale: Locale,
): String = when (event) {
    is LocalEclipseEvent.Solar -> {
        val d = event.details
        val obsPct = ((if (d.visibleMaxObscuration > 0.0) d.visibleMaxObscuration else d.global.obscuration) * 100.0).roundToInt()
        val mag = if (d.visibleMaxMagnitude > 0.0) d.visibleMaxMagnitude else d.global.magnitude
        val durSec = d.centralDurationSeconds.roundToInt()
        val liveNote = (liveState as? InstantEclipseState.Solar)?.let {
            "Now ${(it.obscuration * 100.0).roundToInt()}% · "
        } ?: ""
        if (durSec > 0 && d.visibility != LocalVisibility.NONE) {
            val mins = durSec / 60
            val secs = durSec % 60
            "${liveNote}Obs $obsPct% · ${mins}m ${secs}s · Mag ${String.format(locale, "%.2f", mag)}"
        } else {
            "${liveNote}Max obs $obsPct% · Mag ${String.format(locale, "%.2f", mag)}"
        }
    }
    is LocalEclipseEvent.Lunar -> {
        val d = event.details
        val umb = if (d.visibleMaxUmbralMagnitude > 0.0) d.visibleMaxUmbralMagnitude else d.global.umbralMagnitude
        val pen = if (d.visibleMaxPenumbralMagnitude > 0.0) d.visibleMaxPenumbralMagnitude else d.global.penumbralMagnitude
        val totMin = (d.global.totalDurationSeconds / 60.0).roundToInt()
        when {
            totMin > 0 && umb >= 1.0 -> "Umbral ${String.format(locale, "%.2f", umb)} · Totality ${totMin}m"
            umb > 0.0 -> "Umbral mag ${String.format(locale, "%.2f", umb)} · Pen ${String.format(locale, "%.2f", pen)}"
            else -> "Penumbral mag ${String.format(locale, "%.2f", pen)}"
        }
    }
}
