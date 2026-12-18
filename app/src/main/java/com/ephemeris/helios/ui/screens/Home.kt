package com.ephemeris.helios.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.ColorTemperature
import com.ephemeris.helios.ui.composables.cards.DailyComboPathCard
import com.ephemeris.helios.ui.composables.cards.HomeEclipseCard
import com.ephemeris.helios.ui.composables.cards.Illuminance
import com.ephemeris.helios.ui.composables.cards.SmallCardRow
import com.ephemeris.helios.ui.composables.cards.formatDecimalHourRange
import com.ephemeris.helios.ui.composables.charts.MetricDetailType
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.viewmodels.HomeAlpenglowState
import com.ephemeris.helios.ui.viewmodels.HomeAlpenglowSummary
import com.ephemeris.helios.ui.viewmodels.HomeAmbientLightKind
import com.ephemeris.helios.ui.viewmodels.HomePhotoOpportunityFocus
import com.ephemeris.helios.ui.viewmodels.HomePhotoOpportunityKind
import com.ephemeris.helios.ui.viewmodels.HomePhotoPill
import com.ephemeris.helios.ui.viewmodels.HomePhotoPillKind
import com.ephemeris.helios.ui.viewmodels.HomePhotoSummary
import com.ephemeris.helios.ui.viewmodels.HomeUiState
import com.ephemeris.helios.ui.viewmodels.HomeUpcomingNextPhase
import com.ephemeris.helios.ui.viewmodels.HomeViewModel
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.CameraExposureCalculator
import com.ephemeris.helios.utils.calc.CombinedLightMetrics
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.formatDecimalHours
import com.ephemeris.helios.utils.round
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

@Composable
fun Home(
    onOpenPhoto: () -> Unit = {},
    onOpenExposure: () -> Unit = {},
    onOpenDetail: (MetricDetailType) -> Unit = {},
    viewModel: HomeViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return
    val sun = ui.sun
    val moon = ui.moon
    val resolvedUnits = ui.unitSystem.resolve(
        locale = LocalLocale.current.platformLocale,
        customUnits = ui.customUnits,
    )

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 16.dp + LocalBottomDockHeight.current),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "home_daily_combo") {
            DailyComboPathCard(
                currentTime = ui.currentTime,
                liveTime = sun.timestamp,
                coordinates = ui.coordinates,
                dayLength = sun.events.dayLength,
                moonDuration = moon.events.moonDuration,
                currentSunAltitude = sun.altitude,
                currentSunAzimuth = sun.azimuth,
                sunPhase = sun.phase,
                currentMoonAltitude = moon.altitude,
                currentMoonAzimuth = moon.azimuth,
                moonPhase = moon.phase,
                type = Charts.SunMoonCombo.Daily.Elevation,
                sunChartArrays = sun.chartArrays,
                moonChartArrays = moon.chartArrays,
                moonPhaseAppearance = MoonPhaseAppearance.from(moon.metrics, ui.coordinates),
                sunRiseSetEvents = sun.events.riseSetEvents,
                moonRiseSetEvents = moon.events.riseSetEvents,
                isMoonUpAllDay = moon.events.isMoonUpAllDay,
                eclipseToday = ui.eclipseToday,
                liveEclipse = ui.liveEclipse,
            )
        }

        item(key = "home_light_metrics") {
            val (ctMinK, ctMaxK) = when (ui.colorTempMode) {
                ColorTempMode.DIRECT -> if (ui.combinedColorTempPurkinje) 1800f to 8000f else 1800f to 5800f
                ColorTempMode.GLOBAL -> 1800f to 14000f
                ColorTempMode.DIFFUSE -> if (ui.combinedColorTempPurkinje) 4000f to 14000f else 1800f to 14000f
            }
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightFullBleed = true,
                leftCard = {
                    Illuminance(
                        currentIlluminance = ui.combinedIlluminance,
                        peakIlluminance = ui.combinedPeakIlluminance,
                        mode = ui.illuminanceMode,
                        onToggleMode = viewModel::cycleIlluminanceMode,
                        resolvedUnits = resolvedUnits,
                    )
                },
                rightCard = {
                    ColorTemperature(
                        currentColorTemp = ui.combinedColorTemp,
                        peakColorTemp = ui.combinedPeakColorTemp,
                        minK = ctMinK,
                        maxK = ctMaxK,
                        modeLabel = ui.colorTempMode.label,
                        onToggleMode = viewModel::cycleColorTempMode,
                    )
                },
                onLeftClick = { onOpenDetail(MetricDetailType.COMBINED_ILLUMINANCE) },
                onRightClick = { onOpenDetail(MetricDetailType.COMBINED_COLOR_TEMP) },
            )
        }

        item(key = "home_photo_tile") {
            HomePhotoWideTile(
                ui = ui,
                onClick = onOpenPhoto,
            )
        }

        item(key = "home_exposure_tile") {
            HomeExposureWideTile(
                ui = ui,
                onClick = onOpenExposure,
            )
        }

        item(key = "home_eclipse_card") {
            HomeEclipseCard(
                currentTime = ui.currentTime,
                eclipseToday = ui.eclipseToday,
                liveEclipse = ui.liveEclipse,
                upcomingEclipses = ui.upcomingEclipses,
                isLoading = ui.isEclipseLoading,
                moonPhase = MoonPhaseAppearance.from(moon.metrics, ui.coordinates),
                onJumpToInstant = viewModel::jumpToEclipseInstant,
            )
        }
    }
}

private data class PhotoOpportunityVisual(
    val label: String,
    @param:DrawableRes val iconRes: Int,
    val tintSeed: Color,
    val lightTintAlpha: Float,
    val darkTintAlpha: Float,
    val lightAccent: Color,
    val darkAccent: Color,
)

private fun HomePhotoOpportunityKind.visual(): PhotoOpportunityVisual = when (this) {
    HomePhotoOpportunityKind.GOLDEN_HOUR -> PhotoOpportunityVisual(
        label = "Golden Hour",
        iconRes = R.drawable.ic_wb_twilight_filled,
        tintSeed = Color(0xFFFFB300),
        lightTintAlpha = 0.36f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFF8C5200),
        darkAccent = Color(0xFFFFCA28),
    )
    HomePhotoOpportunityKind.PINK_HOUR -> PhotoOpportunityVisual(
        label = "Pink Hour",
        iconRes = R.drawable.ic_filter_drama_filled,
        tintSeed = Color(0xFFEC407A),
        lightTintAlpha = 0.26f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFFAD1457),
        darkAccent = Color(0xFFF48FB1),
    )
    HomePhotoOpportunityKind.BLUE_HOUR -> PhotoOpportunityVisual(
        label = "Blue Hour",
        iconRes = R.drawable.ic_partly_cloudy_night_filled,
        tintSeed = Color(0xFF1E88E5),
        lightTintAlpha = 0.24f,
        darkTintAlpha = 0.40f,
        lightAccent = Color(0xFF0D47A1),
        darkAccent = Color(0xFF64B5F6),
    )
    HomePhotoOpportunityKind.MILKY_WAY -> PhotoOpportunityVisual(
        label = "Milky Way",
        iconRes = R.drawable.ic_stars_2_filled,
        tintSeed = Color(0xFF8E24AA),
        lightTintAlpha = 0.22f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFF6A1B9A),
        darkAccent = Color(0xFFCE93D8),
    )
    HomePhotoOpportunityKind.SUPERMOON -> PhotoOpportunityVisual(
        label = "Supermoon",
        iconRes = R.drawable.ic_moon_stars_filled,
        tintSeed = Color(0xFFE53935),
        lightTintAlpha = 0.22f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFFC62828),
        darkAccent = Color(0xFFFF8A80),
    )
    HomePhotoOpportunityKind.MICROMOON -> PhotoOpportunityVisual(
        label = "Micromoon",
        iconRes = R.drawable.ic_moon_stars_filled,
        tintSeed = Color(0xFF0288D1),
        lightTintAlpha = 0.22f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFF0277BD),
        darkAccent = Color(0xFF81D4FA),
    )
    HomePhotoOpportunityKind.LOW_MOON -> PhotoOpportunityVisual(
        label = "Low Moon",
        iconRes = R.drawable.ic_moon_stars_filled,
        tintSeed = Color(0xFF00897B),
        lightTintAlpha = 0.24f,
        darkTintAlpha = 0.38f,
        lightAccent = Color(0xFF0F766E),
        darkAccent = Color(0xFF5EEAD4),
    )
    HomePhotoOpportunityKind.PLANETS -> PhotoOpportunityVisual(
        label = "Planets",
        iconRes = R.drawable.ic_planet_filled,
        tintSeed = Color(0xFF1565C0),
        lightTintAlpha = 0.22f,
        darkTintAlpha = 0.40f,
        lightAccent = Color(0xFF1565C0),
        darkAccent = Color(0xFF82B1FF),
    )
    HomePhotoOpportunityKind.DARK_SKY -> PhotoOpportunityVisual(
        label = "Dark Sky",
        iconRes = R.drawable.ic_dark_mode_filled,
        tintSeed = Color(0xFF5E5791),
        lightTintAlpha = 0.24f,
        darkTintAlpha = 0.40f,
        lightAccent = Color(0xFF4527A0),
        darkAccent = Color(0xFFB39DDB),
    )
}

private fun HomePhotoPillKind.visual(): PhotoOpportunityVisual = when (this) {
    HomePhotoPillKind.GOLDEN_HOUR -> HomePhotoOpportunityKind.GOLDEN_HOUR.visual()
    HomePhotoPillKind.PINK_HOUR -> HomePhotoOpportunityKind.PINK_HOUR.visual()
    HomePhotoPillKind.BLUE_HOUR -> HomePhotoOpportunityKind.BLUE_HOUR.visual()
    HomePhotoPillKind.ALPENGLOW -> PhotoOpportunityVisual(
        label = "Alpenglow",
        iconRes = R.drawable.ic_landscape_filled,
        tintSeed = Color(0xFFE53935),
        lightTintAlpha = 0.20f,
        darkTintAlpha = 0.34f,
        lightAccent = Color(0xFFB71C1C),
        darkAccent = Color(0xFFFF8A80),
    )
    HomePhotoPillKind.MILKY_WAY -> HomePhotoOpportunityKind.MILKY_WAY.visual()
    HomePhotoPillKind.SUPERMOON -> HomePhotoOpportunityKind.SUPERMOON.visual()
    HomePhotoPillKind.MICROMOON -> HomePhotoOpportunityKind.MICROMOON.visual()
    HomePhotoPillKind.LOW_MOON -> HomePhotoOpportunityKind.LOW_MOON.visual()
    HomePhotoPillKind.PLANETS -> HomePhotoOpportunityKind.PLANETS.visual()
    HomePhotoPillKind.DARK_SKY -> HomePhotoOpportunityKind.DARK_SKY.visual()
}

private fun formatVisiblePlanets(names: List<String>, maxNames: Int = 3): String {
    if (names.isEmpty()) return ""
    return if (names.size <= maxNames) {
        names.joinToString(", ")
    } else {
        "${names.take(maxNames).joinToString(", ")} +${names.size - maxNames}"
    }
}

private fun HomeAmbientLightKind.labelAndIcon(): Pair<String, Int> = when (this) {
    HomeAmbientLightKind.DAYLIGHT -> "Daylight" to R.drawable.ic_wb_sunny_filled
    HomeAmbientLightKind.PARTLY_CLOUDY -> "Cloudy" to R.drawable.ic_partly_cloudy_day_filled
    HomeAmbientLightKind.OVERCAST -> "Overcast" to R.drawable.ic_cloud_filled
    HomeAmbientLightKind.TWILIGHT -> "Twilight" to R.drawable.ic_wb_twilight_filled
    HomeAmbientLightKind.NIGHT -> "Night" to R.drawable.ic_dark_mode_filled
}

@Composable
private fun HomePhotoWideTile(
    ui: HomeUiState,
    onClick: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val combinedLux = CombinedLightMetrics.combineIlluminance(
        sun = ui.sun.metrics,
        moon = ui.moon.metrics,
        mode = IlluminanceMode.GLOBAL,
    )
    val evFooterText = if (combinedLux >= 0.002) {
        val ev100 = CameraExposureCalculator.sceneEv100FromLux(combinedLux)
        "EV ${CameraExposureCalculator.formatEv(ev100, locale)}"
    } else {
        val moonPct = ui.moon.metrics.illuminationPercent.roundToInt()
        if (moonPct >= 1) "Moon $moonPct%" else "Dark sky"
    }

    HomePhotoWideTileContent(
        summary = ui.photoSummary,
        evFooterText = evFooterText,
        onClick = onClick,
    )
}

@Composable
private fun HomePhotoWideTileContent(
    summary: HomePhotoSummary,
    evFooterText: String,
    onClick: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f

    val activeTintVisual = summary.activeInnerTintKind?.visual()
    val innerBadgeBg = if (activeTintVisual != null) {
        val alpha = if (isDarkSurface) activeTintVisual.darkTintAlpha else activeTintVisual.lightTintAlpha
        activeTintVisual.tintSeed.copy(alpha = alpha).compositeOver(surfaceColor)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val innerAccent = if (activeTintVisual != null) {
        if (isDarkSurface) activeTintVisual.darkAccent else activeTintVisual.lightAccent
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val (ambientLabel, ambientIconRes) = summary.ambientLight.labelAndIcon()
    val innerPhaseLabel = activeTintVisual?.label ?: ambientLabel
    val innerIconRes = activeTintVisual?.iconRes ?: ambientIconRes

    val focus = summary.focus
    val focusVisual = focus?.kind?.visual()
    val focusAccent = if (focusVisual != null) {
        if (isDarkSurface) focusVisual.darkAccent else focusVisual.lightAccent
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val eyebrowText = when {
        focus == null || focusVisual == null -> "Photo Windows"
        focus.isActive && focus.isAllDay -> focusVisual.label
        focus.isActive -> "${focusVisual.label} ends in"
        else -> "${focusVisual.label} starts in"
    }

    val hasCountdown = focus != null && !focus.isAllDay && focus.deltaMinutes != null
    val primaryReadout = when {
        focus == null -> "None today"
        focus.isAllDay -> stringResource(R.string.all_day)
        focus.deltaMinutes != null -> ExposureEngine.formatDurationCompact(focus.deltaMinutes)
        else -> "—"
    }

    val comingUp = summary.comingUpSoon
    val bottomPill = summary.bottomPill
    val focusPlanetsText = if (focus?.kind == HomePhotoOpportunityKind.PLANETS) {
        formatVisiblePlanets(focus.planetNames, maxNames = 3)
    } else {
        ""
    }
    val extraActivePlanetsText = if (
        focus?.kind != HomePhotoOpportunityKind.PLANETS &&
        bottomPill?.kind != HomePhotoPillKind.PLANETS &&
        summary.activePlanetNames.isNotEmpty()
    ) {
        formatVisiblePlanets(summary.activePlanetNames, maxNames = 2)
    } else {
        ""
    }
    val comingUpText = comingUp?.let { next ->
        val nextName = if (next.kind == HomePhotoOpportunityKind.PLANETS && next.planetNames.isNotEmpty()) {
            formatVisiblePlanets(next.planetNames, maxNames = 2)
        } else {
            next.kind.visual().label
        }
        "Next: $nextName in ${ExposureEngine.formatDurationCompact(next.deltaMinutes)}"
    }

    val subLine = when {
        focus == null -> "No light transitions today"
        focus.isAllDay -> comingUpText ?: "Continuous today"
        focusPlanetsText.isNotEmpty() -> {
            if (comingUp != null) {
                val nextLabel = comingUp.kind.visual().label
                val compactPlanets = formatVisiblePlanets(focus.planetNames, maxNames = 2)
                "$compactPlanets · $nextLabel ${ExposureEngine.formatDurationCompact(comingUp.deltaMinutes)}"
            } else if (focus.startHour != null && focus.endHour != null) {
                val (startStr, endStr) = formatDecimalHourRange(focus.startHour, focus.endHour, locale, is24Hour)
                val compactPlanets = formatVisiblePlanets(focus.planetNames, maxNames = 2)
                buildString {
                    if (focus.isTomorrowApprox) append("Tomorrow · ")
                    append("$compactPlanets · $startStr – $endStr")
                }
            } else {
                focusPlanetsText
            }
        }
        extraActivePlanetsText.isNotEmpty() -> "$extraActivePlanetsText visible"
        comingUpText != null -> comingUpText
        focus.startHour != null && focus.endHour != null -> {
            val (startStr, endStr) = formatDecimalHourRange(focus.startHour, focus.endHour, locale, is24Hour)
            buildString {
                if (focus.isTomorrowApprox) append("Tomorrow · ")
                append("$startStr – $endStr")
            }
        }
        else -> ""
    }

    // Dynamic bottom pill: adapts icon, tint, and label just like the inner card does.
    // Always surfaces Alpenglow when active/imminent since Alpenglow never tints the inner squircle.
    val pillVisual = bottomPill?.kind?.visual()
    val pillAccent = if (pillVisual != null) {
        if (isDarkSurface) pillVisual.darkAccent else pillVisual.lightAccent
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val pillActive = bottomPill?.isActive == true
    val pillBgColor = if (pillActive && pillVisual != null) {
        val alpha = if (isDarkSurface) 0.28f else 0.18f
        pillVisual.tintSeed.copy(alpha = alpha).compositeOver(surfaceColor)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val pillIconRes = pillVisual?.iconRes ?: R.drawable.ic_schedule
    val pillLabel = if (bottomPill != null && pillVisual != null) {
        val subject = if (bottomPill.kind == HomePhotoPillKind.PLANETS && bottomPill.planetNames.isNotEmpty()) {
            formatVisiblePlanets(bottomPill.planetNames, maxNames = 2)
        } else {
            pillVisual.label
        }
        when {
            bottomPill.isActive && bottomPill.isAllDay -> "$subject · All day"
            bottomPill.isActive && bottomPill.deltaMinutes != null ->
                "$subject · ${ExposureEngine.formatDurationCompact(bottomPill.deltaMinutes)} left"
            bottomPill.isActive -> "$subject · Now"
            bottomPill.deltaMinutes != null && bottomPill.deltaMinutes <= 90 ->
                "$subject in ${ExposureEngine.formatDurationCompact(bottomPill.deltaMinutes)}"
            bottomPill.startHour != null ->
                "$subject · ${bottomPill.startHour.formatDecimalHours(is24Hour, locale)}"
            else -> subject
        }
    } else {
        "Today's windows done"
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val baseTileHeight = (maxWidth - 16.dp) / 2f
        val innerTileSize = ((baseTileHeight - 24.dp) * 0.90f).coerceAtLeast(126.dp)
        val cardHeight = innerTileSize + 24.dp

        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight),
            shape = CardDefaults.shape,
            colors = CardDefaults.cardColors(containerColor = surfaceColor),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: inner squircle matching Exposure's UV squircle geometry & border.
                // Tinted only for non-Alpenglow active photo windows; neutral otherwise.
                Surface(
                    color = innerBadgeBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, surfaceColor),
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f),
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
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (activeTintVisual != null) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(innerAccent),
                                )
                            }
                            Text(
                                text = if (activeTintVisual != null) "Now" else "Light",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (activeTintVisual != null) 0.92f else 0.78f,
                                ),
                                maxLines = 1,
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(id = innerIconRes),
                                contentDescription = null,
                                tint = innerAccent,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = innerPhaseLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Text(
                            text = evFooterText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }

                // Right: Photo Opportunities title, starts/ends countdown with matching icon, and Alpenglow pill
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_photo_camera_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.photo_opportunities),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open Photo Opportunities",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (focusVisual != null) {
                                Icon(
                                    painter = painterResource(id = focusVisual.iconRes),
                                    contentDescription = null,
                                    tint = focusAccent,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = eyebrowText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = primaryReadout,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = if (hasCountdown) 25.sp else 21.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subLine.isNotEmpty()) {
                            Text(
                                text = subLine,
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

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Surface(
                            color = pillBgColor,
                            shape = CircleShape,
                            border = if (pillActive) {
                                BorderStroke(1.dp, pillAccent.copy(alpha = 0.55f))
                            } else {
                                null
                            },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Icon(
                                    painter = painterResource(id = pillIconRes),
                                    contentDescription = null,
                                    tint = if (bottomPill != null) {
                                        pillAccent
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = pillLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (bottomPill != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun HomePhotoWideTileLightPreview() {
    HeliosTheme(darkTheme = false, dynamicColor = false) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(vertical = 12.dp),
        ) {
            HomePhotoWideTileContent(
                summary = HomePhotoSummary(
                    focus = HomePhotoOpportunityFocus(
                        kind = HomePhotoOpportunityKind.GOLDEN_HOUR,
                        isActive = true,
                        isAllDay = false,
                        isTomorrowApprox = false,
                        deltaMinutes = 34,
                        startHour = 18.2,
                        endHour = 19.167,
                    ),
                    ambientLight = HomeAmbientLightKind.DAYLIGHT,
                    alpenglow = HomeAlpenglowSummary(
                        state = HomeAlpenglowState.ACTIVE,
                        deltaMinutes = 14,
                        startHour = 18.85,
                        endHour = 19.25,
                    ),
                    activeInnerTintKind = HomePhotoOpportunityKind.GOLDEN_HOUR,
                    bottomPill = HomePhotoPill(
                        kind = HomePhotoPillKind.ALPENGLOW,
                        isActive = true,
                        deltaMinutes = 14,
                        startHour = 18.85,
                        endHour = 19.25,
                    ),
                    comingUpSoon = HomeUpcomingNextPhase(
                        kind = HomePhotoOpportunityKind.PINK_HOUR,
                        deltaMinutes = 34,
                    ),
                ),
                evFooterText = "EV 11.4",
                onClick = {},
            )
            HomePhotoWideTileContent(
                summary = HomePhotoSummary(
                    focus = HomePhotoOpportunityFocus(
                        kind = HomePhotoOpportunityKind.GOLDEN_HOUR,
                        isActive = false,
                        isAllDay = false,
                        isTomorrowApprox = false,
                        deltaMinutes = 34,
                        startHour = 18.2,
                        endHour = 19.167,
                    ),
                    ambientLight = HomeAmbientLightKind.DAYLIGHT,
                    alpenglow = HomeAlpenglowSummary(state = HomeAlpenglowState.NONE),
                    activeInnerTintKind = null,
                    bottomPill = HomePhotoPill(
                        kind = HomePhotoPillKind.PLANETS,
                        isActive = false,
                        deltaMinutes = 78,
                        startHour = 19.5,
                        endHour = 20.4,
                        planetNames = listOf("Venus", "Jupiter"),
                    ),
                ),
                evFooterText = "EV 14.2",
                onClick = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun HomePhotoWideTileDarkPreview() {
    HeliosTheme(darkTheme = true, dynamicColor = false) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(vertical = 12.dp),
        ) {
            HomePhotoWideTileContent(
                summary = HomePhotoSummary(
                    focus = HomePhotoOpportunityFocus(
                        kind = HomePhotoOpportunityKind.BLUE_HOUR,
                        isActive = true,
                        isAllDay = false,
                        isTomorrowApprox = false,
                        deltaMinutes = 18,
                        startHour = 19.45,
                        endHour = 20.0,
                    ),
                    ambientLight = HomeAmbientLightKind.TWILIGHT,
                    alpenglow = HomeAlpenglowSummary(
                        state = HomeAlpenglowState.DONE_TODAY,
                    ),
                    activeInnerTintKind = HomePhotoOpportunityKind.BLUE_HOUR,
                    bottomPill = HomePhotoPill(
                        kind = HomePhotoPillKind.PLANETS,
                        isActive = true,
                        deltaMinutes = 32,
                        startHour = 19.3,
                        endHour = 20.25,
                        planetNames = listOf("Venus", "Jupiter", "Saturn"),
                    ),
                    comingUpSoon = HomeUpcomingNextPhase(
                        kind = HomePhotoOpportunityKind.DARK_SKY,
                        deltaMinutes = 18,
                    ),
                ),
                evFooterText = "EV 4.8",
                onClick = {},
            )
            HomePhotoWideTileContent(
                summary = HomePhotoSummary(
                    focus = HomePhotoOpportunityFocus(
                        kind = HomePhotoOpportunityKind.PLANETS,
                        isActive = true,
                        isAllDay = false,
                        isTomorrowApprox = false,
                        deltaMinutes = 26,
                        startHour = 19.6,
                        endHour = 20.5,
                        planetNames = listOf("Venus", "Jupiter"),
                    ),
                    ambientLight = HomeAmbientLightKind.TWILIGHT,
                    alpenglow = HomeAlpenglowSummary(state = HomeAlpenglowState.DONE_TODAY),
                    activeInnerTintKind = HomePhotoOpportunityKind.PLANETS,
                    bottomPill = HomePhotoPill(
                        kind = HomePhotoPillKind.MILKY_WAY,
                        isActive = false,
                        deltaMinutes = 135,
                        startHour = 22.5,
                        endHour = 2.25,
                    ),
                ),
                evFooterText = "Moon 4%",
                onClick = {},
            )
        }
    }
}

@Composable
private fun HomeExposureWideTile(
    ui: HomeUiState,
    onClick: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val currentUvi = ui.sun.metrics.uvIntensity
    val peakUvi = ui.sun.dailyPeakMetrics.uvIntensity
    val uvFloat = currentUvi.round(1).toFloat()
    val isZeroUv = uvFloat < 0.05f

    val uvCategory = when {
        isZeroUv -> "None"
        uvFloat < 3f -> "Low"
        uvFloat < 6f -> "Moderate"
        uvFloat < 8f -> "High"
        uvFloat < 11f -> "Very High"
        else -> "Extreme"
    }

    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val fills = LocalCustomColors.current.fills
    val rawUvFill = when {
        isZeroUv -> MaterialTheme.colorScheme.surfaceContainerHigh
        uvFloat < 2f -> fills.uvDarkGreen
        uvFloat < 3f -> fills.uvGreen
        uvFloat < 5f -> fills.uvYellow
        uvFloat < 6f -> fills.uvAmber
        uvFloat < 8f -> fills.uvOrange
        uvFloat < 10f -> fills.uvRed
        uvFloat < 11f -> fills.uvDarkRed
        else -> fills.uvPurple
    }
    val uvBadgeBg = if (isZeroUv) {
        rawUvFill
    } else {
        rawUvFill.copy(alpha = if (isDarkSurface) 0.42f else 0.78f).compositeOver(surfaceColor)
    }

    val uvValueText = if (isZeroUv) "0" else String.format(locale, "%.1f", currentUvi)
    val peakUvText = if (peakUvi.round(1) < 0.05) {
        "Peak 0"
    } else {
        String.format(locale, "Peak %.1f", peakUvi)
    }

    val burn = ui.burnEstimate
    val hasBurnTime = burn.protectedMinutes != null
    val isLowUvNow = burn.isLowUvNow
    val isProtectedAllDay = !isLowUvNow && !hasBurnTime && ui.spf != SpfOption.NONE

    val burnPrimary = when {
        isLowUvNow -> if (burn.currentUvi < 0.05) "No UV" else "Low UV"
        hasBurnTime -> ExposureEngine.formatDurationCompact(burn.protectedMinutes)
        isProtectedAllDay -> "Protected"
        else -> "Safe today"
    }

    val burnSubLine = when {
        isLowUvNow -> "No burn risk"
        hasBurnTime && ui.spf != SpfOption.NONE -> {
            val bare = ExposureEngine.formatDurationCompact(
                burn.unprotectedMinutes ?: burn.instantaneousUnprotectedMinutes,
            )
            "Bare $bare · ${ui.spf.label}"
        }
        hasBurnTime -> "Type ${ui.skinType.roman} · Bare skin"
        isProtectedAllDay && burn.unprotectedMinutes != null -> {
            val bare = ExposureEngine.formatDurationCompact(burn.unprotectedMinutes)
            "Bare $bare · ${ui.spf.label}"
        }
        isProtectedAllDay -> "~${burn.remainingDayProtectedMedPercent}% dose · ${ui.spf.label}"
        else -> "~${burn.remainingDayProtectedMedPercent}% burn dose left"
    }

    val rawDangerFill = when {
        burn.protectedMinutes == null || burn.protectedMinutes > 90 -> null
        burn.protectedMinutes <= 20 -> fills.uvRed
        burn.protectedMinutes <= 45 -> fills.uvOrange
        else -> fills.uvAmber
    }
    val hasDangerBg = rawDangerFill != null
    val tileBg = if (rawDangerFill != null) {
        rawDangerFill.copy(alpha = if (isDarkSurface) 0.42f else 0.65f).compositeOver(surfaceColor)
    } else {
        surfaceColor
    }
    val secondaryTextColor = if (hasDangerBg) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val skySource = when {
        ui.isLiveWeatherApplied -> "Live"
        !ui.isAutoUpdateEnabled -> "TimeMachine"
        !ui.effectiveConditions.isDefault -> ui.effectiveConditions.skyConditionLabel
        else -> "Clear"
    }

    // Sized to hug the slightly shrunk UV squircle with uniform 12.dp padding so the
    // right-hand Exposure content aligns cleanly with the top and bottom of the UV block.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val baseTileHeight = (maxWidth - 16.dp) / 2f
        val uvTileSize = ((baseTileHeight - 24.dp) * 0.90f).coerceAtLeast(126.dp)
        val cardHeight = uvTileSize + 24.dp

        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight),
            shape = CardDefaults.shape,
            colors = CardDefaults.cardColors(containerColor = tileBg),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: slightly shrunk UV Index squircle with surface-colored border
                Surface(
                    color = uvBadgeBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, surfaceColor),
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f),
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
                                painter = painterResource(id = R.drawable.ic_wb_sunny_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.uv_index),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = uvValueText,
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontSize = 31.sp,
                                    lineHeight = 33.sp,
                                    fontWeight = FontWeight.Black,
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = uvCategory,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                maxLines = 1,
                            )
                        }

                        Text(
                            text = peakUvText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }

                // Right: Exposure title, Time to Burn summary, and Skin/SPF profile pills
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_beach_access_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.exposure),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open Exposure",
                            tint = secondaryTextColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Time to Burn",
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryTextColor,
                            maxLines = 1,
                        )
                        Text(
                            text = burnPrimary,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = if (hasBurnTime) 25.sp else 21.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = burnSubLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = secondaryTextColor,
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
                            color = if (hasDangerBg) {
                                surfaceColor.copy(alpha = 0.68f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = CircleShape,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(ui.skinType.swatchColorHex))
                                        .border(
                                            width = 0.75.dp,
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            shape = CircleShape,
                                        ),
                                )
                                Text(
                                    text = "Type ${ui.skinType.roman}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }

                        Surface(
                            color = when {
                                hasDangerBg -> surfaceColor.copy(alpha = 0.68f)
                                ui.isLiveWeatherApplied -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = when {
                                hasDangerBg -> MaterialTheme.colorScheme.onSurface
                                ui.isLiveWeatherApplied -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = CircleShape,
                        ) {
                            Text(
                                text = if (ui.spf != SpfOption.NONE) ui.spf.label else skySource,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
