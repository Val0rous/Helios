package com.ephemeris.helios.ui.screens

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.DailyComboPathCard
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.viewmodels.HomeUiState
import com.ephemeris.helios.ui.viewmodels.HomeViewModel
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.round
import org.koin.androidx.compose.koinViewModel

@Composable
fun Home(
    onOpenExposure: () -> Unit = {},
    viewModel: HomeViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return
    val sun = ui.sun
    val moon = ui.moon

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
            )
        }

        item(key = "home_exposure_tile") {
            HomeExposureWideTile(
                ui = ui,
                onClick = onOpenExposure,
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
