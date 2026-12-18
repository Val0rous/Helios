package com.ephemeris.helios.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Domain
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.ephemeris.helios.R
import com.ephemeris.helios.data.WeatherApiClient
import com.ephemeris.helios.data.WeatherHourForecast
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CloudType
import com.ephemeris.helios.utils.calc.GroundSurface
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.calc.SunMetrics
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.estimateHistoricalOzone
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private val CLOUD_PRESETS = listOf(
    "Clear" to 0,
    "Partly" to 35,
    "Cloudy" to 70,
    "Overcast" to 100,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherBottomSheet(
    conditions: AtmosphericConditions,
    onConditionsChange: (AtmosphericConditions) -> Unit,
    showBottomSheet: Boolean,
    onShowBottomSheetChange: (Boolean) -> Unit,
    effectiveConditions: AtmosphericConditions = conditions,
    useLiveWeather: Boolean = false,
    onUseLiveWeatherChange: (Boolean) -> Unit = {},
    weatherState: WeatherState = WeatherState.Idle,
    isLiveWeatherApplied: Boolean = false,
    isLiveWeatherPausedByTimeMachine: Boolean = false,
    resolvedUnits: ResolvedUnits = ResolvedUnits.METRIC,
    onRefreshWeather: () -> Unit = {},
    currentTime: ZonedDateTime = ZonedDateTime.now(),
    coordinates: Coordinates? = null,
    liveHourlyCalibration: LiveHourlyCalibration? = null,
    isAutoUpdateEnabled: Boolean = true,
) {
    if (showBottomSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()

        ModalBottomSheet(
            onDismissRequest = { onShowBottomSheetChange(false) },
            modifier = Modifier.statusBarsPadding(),
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
            properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
        ) {
            val navigationState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
            NavigationBackHandler(
                state = navigationState,
                isBackEnabled = true,
                onBackCompleted = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        if (!sheetState.isVisible) {
                            onShowBottomSheetChange(false)
                        }
                    }
                },
            )

            WeatherBottomSheetContent(
                conditions = conditions,
                onConditionsChange = onConditionsChange,
                effectiveConditions = effectiveConditions,
                useLiveWeather = useLiveWeather,
                onUseLiveWeatherChange = onUseLiveWeatherChange,
                weatherState = weatherState,
                isLiveWeatherApplied = isLiveWeatherApplied,
                isLiveWeatherPausedByTimeMachine = isLiveWeatherPausedByTimeMachine,
                resolvedUnits = resolvedUnits,
                onRefreshWeather = onRefreshWeather,
                currentTime = currentTime,
                coordinates = coordinates,
                liveHourlyCalibration = liveHourlyCalibration,
                isAutoUpdateEnabled = isAutoUpdateEnabled,
            )
        }
    }
}

@Composable
internal fun WeatherBottomSheetContent(
    conditions: AtmosphericConditions,
    onConditionsChange: (AtmosphericConditions) -> Unit,
    effectiveConditions: AtmosphericConditions = conditions,
    useLiveWeather: Boolean = false,
    onUseLiveWeatherChange: (Boolean) -> Unit = {},
    weatherState: WeatherState = WeatherState.Idle,
    isLiveWeatherApplied: Boolean = false,
    isLiveWeatherPausedByTimeMachine: Boolean = false,
    resolvedUnits: ResolvedUnits = ResolvedUnits.METRIC,
    onRefreshWeather: () -> Unit = {},
    currentTime: ZonedDateTime = ZonedDateTime.now(),
    coordinates: Coordinates? = null,
    liveHourlyCalibration: LiveHourlyCalibration? = null,
    isAutoUpdateEnabled: Boolean = true,
) {
    var draft by remember { mutableStateOf(conditions) }
    LaunchedEffect(conditions) {
        draft = conditions
    }

    // Resolve live-applied state atomically with `useLiveWeather` so toggling Live Weather never
    // renders an intermediate frame where the title, LIVE badge, icon, or live card disagree.
    val liveSnapshot = weatherState.snapshotOrNull
    val effectiveLiveApplied = useLiveWeather && !isLiveWeatherPausedByTimeMachine && liveSnapshot != null

    val sheetDate = currentTime.toLocalDate()
    val sheetZone = currentTime.zone
    val sheetMinuteOfDay = currentTime.hour * 60 + currentTime.minute
    val activeWallHour = sheetMinuteOfDay / 60.0
    val activeLiveCal = remember(liveHourlyCalibration, effectiveLiveApplied, sheetDate, sheetZone) {
        liveHourlyCalibration?.takeIf {
            effectiveLiveApplied && it.appliesTo(sheetDate, sheetZone)
        }
    }
    val activeLiveSlot = remember(liveSnapshot, effectiveLiveApplied, isAutoUpdateEnabled, sheetDate, sheetMinuteOfDay, sheetZone) {
        if (effectiveLiveApplied && !isAutoUpdateEnabled) {
            liveSnapshot.nearestHourSlot(currentTime.withSecond(0).withNano(0).toEpochSecond())
        } else {
            null
        }
    }

    val displayedSky = remember(
        effectiveLiveApplied,
        isLiveWeatherApplied,
        effectiveConditions,
        liveSnapshot,
        activeLiveCal,
        isAutoUpdateEnabled,
        activeWallHour,
        draft,
    ) {
        if (effectiveLiveApplied) {
            when {
                isLiveWeatherApplied -> effectiveConditions
                !isAutoUpdateEnabled && activeLiveCal != null -> activeLiveCal.conditionsAt(activeWallHour)
                else -> liveSnapshot.toAtmosphericConditions(groundSurface = draft.groundSurface)
            }
        } else {
            draft
        }
    }

    val modelOzoneDu = remember(coordinates, sheetDate) {
        val raw = if (coordinates != null) {
            estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = sheetDate,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
        } else {
            300.0
        }
        raw.coerceIn(AtmosphericConditions.MIN_OZONE_DU, AtmosphericConditions.MAX_OZONE_DU)
    }

    // Default ozone the app uses at this time prior to user modifications (shown as `|` on the slider)
    val defaultOzoneDu = remember(activeLiveCal, activeWallHour, modelOzoneDu) {
        (activeLiveCal?.ozoneAt(activeWallHour) ?: modelOzoneDu)
            .coerceIn(AtmosphericConditions.MIN_OZONE_DU, AtmosphericConditions.MAX_OZONE_DU)
    }

    val displayedOzoneDu = if (effectiveLiveApplied && activeLiveCal != null) {
        defaultOzoneDu
    } else {
        (draft.manualOzoneDu ?: defaultOzoneDu)
            .coerceIn(AtmosphericConditions.MIN_OZONE_DU, AtmosphericConditions.MAX_OZONE_DU)
    }

    val displayedHumidityPercent = if (effectiveLiveApplied) {
        activeLiveSlot?.humidityPercent
            ?: activeLiveCal?.humidityPercentAt(activeWallHour)
            ?: liveSnapshot.current.humidityPercent
    } else {
        draft.effectiveManualHumidityPercent
    }.coerceIn(0, 100)

    val displayedTempC = if (effectiveLiveApplied) {
        activeLiveSlot?.tempC
            ?: activeLiveCal?.tempCAt(activeWallHour)
            ?: liveSnapshot.current.tempC
    } else {
        draft.effectiveManualTemperatureC
    }.coerceIn(AtmosphericConditions.MIN_TEMPERATURE_C, AtmosphericConditions.MAX_TEMPERATURE_C)

    val displayedPwvCm = when {
        effectiveLiveApplied && activeLiveCal != null -> activeLiveCal.precipitableWaterCmAt(activeWallHour)
        !effectiveLiveApplied && draft.hasCustomMoisture ->
            SunMetrics.estimatePrecipitableWaterCm(displayedTempC, displayedHumidityPercent)
        else -> SunMetrics.BASELINE_PWV_CM
    }

    val commitSkyManual: (AtmosphericConditions) -> Unit = { updated ->
        draft = updated
        if (useLiveWeather) {
            onUseLiveWeatherChange(false)
        }
        onConditionsChange(updated)
    }

    val commitGround: (AtmosphericConditions) -> Unit = { updated ->
        draft = updated
        onConditionsChange(updated)
    }

    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxWidth()) {
        // Pinned header row (kept outside verticalScroll so dragging the header always dismisses
        // the ModalBottomSheet cleanly and toggling Live Weather never shifts header scroll).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                val isModified = !displayedSky.isDefault || effectiveLiveApplied
                val badgeContainer by animateColorAsState(
                    targetValue = if (!isModified) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    label = "weatherHeaderBadgeContainer",
                )
                val badgeContent by animateColorAsState(
                    targetValue = if (!isModified) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    label = "weatherHeaderBadgeContent",
                )
                val liveCurrent = if (effectiveLiveApplied) liveSnapshot.current else null
                val headerIconRes = when {
                    activeLiveSlot != null -> WeatherApiClient.iconResForCondition(
                        conditionCode = activeLiveSlot.conditionCode,
                        isDay = activeLiveSlot.isDay,
                        cloudCoverPercent = activeLiveSlot.cloudCoverPercent,
                    )
                    liveCurrent != null -> WeatherApiClient.iconResForCondition(
                        conditionCode = liveCurrent.conditionCode,
                        isDay = liveCurrent.isDay,
                        cloudCoverPercent = liveCurrent.cloudCoverPercent,
                    )
                    else -> displayedSky.weatherIconFilledRes
                }
                val headerIconDescription = activeLiveSlot?.conditionText
                    ?: liveCurrent?.conditionText
                    ?: displayedSky.skyConditionLabel
                Surface(
                    color = badgeContainer,
                    contentColor = badgeContent,
                    shape = CircleShape,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = headerIconRes,
                            transitionSpec = {
                                fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                            },
                            label = "weatherHeaderIcon",
                        ) { iconRes ->
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = headerIconDescription,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = displayedSky.skyConditionLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (effectiveLiveApplied) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                shape = CircleShape,
                            ) {
                                Text(
                                    text = "LIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    val subtitle = if (!effectiveLiveApplied && displayedSky.isDefault) {
                        "Clear sky · Default ground"
                    } else {
                        buildString {
                            if (displayedSky.hasClouds) {
                                append("${displayedSky.clampedCloudCover}% ${displayedSky.cloudType.label.lowercase()} clouds")
                            } else {
                                append("0% clouds")
                            }
                            append(" · ")
                            append(displayedSky.groundSurface.label)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!draft.isDefault || useLiveWeather) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            commitSkyManual(AtmosphericConditions.DEFAULT)
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset weather and ground",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Scrollable cards body
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
        ) {
            // Standalone Live Weather expressive toggle + separated active summary (mirrors Location sheet's Continuous Tracking)
            LiveWeatherSettingsCard(
                useLiveWeather = useLiveWeather,
                onUseLiveWeatherChange = onUseLiveWeatherChange,
                weatherState = weatherState,
                isLiveWeatherApplied = effectiveLiveApplied,
                isLiveWeatherPausedByTimeMachine = isLiveWeatherPausedByTimeMachine,
                isAutoUpdateEnabled = isAutoUpdateEnabled,
                currentTime = currentTime,
                activeLiveSlot = activeLiveSlot,
                resolvedUnits = resolvedUnits,
                onRefreshWeather = onRefreshWeather,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Connected M3 cards matching LocationBottomSheet
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
            // Card 1: Cloud Cover Slider + Quick Presets
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = 5.dp,
                    bottomEnd = 5.dp,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_cloud),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Cloud Cover",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Surface(
                            color = if (displayedSky.hasClouds) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            contentColor = if (displayedSky.hasClouds) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "${displayedSky.clampedCloudCover}%",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Slider(
                        value = displayedSky.clampedCloudCover.toFloat(),
                        onValueChange = { raw ->
                            val pct = raw.roundToInt().coerceIn(0, 100)
                            if (useLiveWeather) {
                                onUseLiveWeatherChange(false)
                            }
                            if (pct != draft.clampedCloudCover) {
                                draft = displayedSky.copy(cloudCoverPercent = pct)
                            }
                        },
                        onValueChangeFinished = {
                            commitSkyManual(draft)
                        },
                        valueRange = 0f..100f,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    val selectedCloudPreset = if (!effectiveLiveApplied) {
                        CLOUD_PRESETS.firstOrNull { draft.clampedCloudCover == it.second }
                    } else {
                        null
                    }
                    HeliosSegmentedButtonRow(
                        items = CLOUD_PRESETS,
                        selectedItem = selectedCloudPreset,
                        onSelect = { (_, presetPct) ->
                            commitSkyManual(draft.copy(cloudCoverPercent = presetPct))
                        },
                        minHeight = 34.dp,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) { (label, _), isSelected ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Card 2: Cloud Layer / Thickness
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(5.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_filter_drama),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Cloud Density",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = displayedSky.cloudType.layerLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    HeliosSegmentedButtonRow(
                        items = CloudType.entries,
                        selectedItem = displayedSky.cloudType,
                        onSelect = { type ->
                            commitSkyManual(displayedSky.copy(cloudType = type))
                        },
                        minHeight = 46.dp,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp),
                        modifier = Modifier.alpha(if (displayedSky.hasClouds) 1f else 0.55f),
                    ) { type, isSelected ->
                        val shortLayer = when (type) {
                            CloudType.HIGH_THIN -> "High"
                            CloudType.MID_MODERATE -> "Mid"
                            CloudType.LOW_THICK -> "Low"
                            CloudType.STORM_HEAVY -> "Storm"
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = type.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = shortLayer,
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalContentColor.current.copy(alpha = 0.78f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (displayedSky.hasClouds) {
                            displayedSky.cloudType.description
                        } else {
                            "Applies when cloud cover is above 0%"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Card 3: Ground Surface / Albedo
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(
                    topStart = 5.dp,
                    topEnd = 5.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_landscape_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ground Surface",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val albedoTag = when (draft.groundSurface) {
                            GroundSurface.DEFAULT -> "No modifier"
                            GroundSurface.WATER -> "Fresnel 6–36%"
                            else -> "Albedo ${(draft.groundSurface.shortwaveAlbedo * 100).roundToInt()}%"
                        }
                        Text(
                            text = albedoTag,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val surfaceRows = remember { GroundSurface.entries.chunked(3) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        surfaceRows.forEach { rowItems ->
                            HeliosSegmentedButtonRow(
                                items = rowItems,
                                selectedItem = draft.groundSurface,
                                onSelect = { surface ->
                                    commitGround(draft.copy(groundSurface = surface))
                                },
                                minHeight = 40.dp,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) { surface, isSelected ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    GroundSurfaceIcon(
                                        surface = surface,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = surface.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = draft.groundSurface.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Live optical impact summary at nominal high-sun (60° elevation, sin = 0.866)
        OpticalImpactSummaryRow(
            conditions = displayedSky,
            pwvCm = displayedPwvCm,
            ozoneDu = displayedOzoneDu,
            baselineOzoneDu = modelOzoneDu,
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Collapsible Advanced Options: Relative Humidity, Temperature, and Ozone (Dobson Units)
        AdvancedAtmosphereCard(
            draft = draft,
            displayedSky = displayedSky,
            isLiveWeatherApplied = effectiveLiveApplied,
            displayedHumidityPercent = displayedHumidityPercent,
            displayedTempC = displayedTempC,
            displayedPwvCm = displayedPwvCm,
            displayedOzoneDu = displayedOzoneDu,
            defaultOzoneDu = defaultOzoneDu,
            resolvedUnits = resolvedUnits,
            onDraftChange = { updated ->
                if (useLiveWeather) {
                    onUseLiveWeatherChange(false)
                }
                draft = updated
            },
            onCommit = commitSkyManual,
        )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedAtmosphereCard(
    draft: AtmosphericConditions,
    displayedSky: AtmosphericConditions,
    isLiveWeatherApplied: Boolean,
    displayedHumidityPercent: Int,
    displayedTempC: Double,
    displayedPwvCm: Double,
    displayedOzoneDu: Double,
    defaultOzoneDu: Double,
    resolvedUnits: ResolvedUnits,
    onDraftChange: (AtmosphericConditions) -> Unit,
    onCommit: (AtmosphericConditions) -> Unit,
) {
    var expanded by remember { mutableStateOf(draft.hasAdvancedOverrides) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "advancedChevron",
    )

    val hasManualOverride = !isLiveWeatherApplied && draft.hasAdvancedOverrides
    val useFahrenheit = resolvedUnits.useFahrenheit
    val displayTemp = if (useFahrenheit) {
        (displayedTempC * 9.0 / 5.0 + 32.0).roundToInt()
    } else {
        displayedTempC.roundToInt()
    }
    val defaultTempC = AtmosphericConditions.DEFAULT_TEMPERATURE_C
    val defaultTempDisplay = if (useFahrenheit) {
        (defaultTempC * 9.0 / 5.0 + 32.0).roundToInt()
    } else {
        defaultTempC.roundToInt()
    }

    val pwvRatioPct = (SunMetrics.waterVaporBroadbandRatio(displayedPwvCm, 1.153) - 1.0) * 100.0

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Advanced Options",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (hasManualOverride || isLiveWeatherApplied) {
                                "RH $displayedHumidityPercent% · $displayTemp${resolvedUnits.tempShortLabel} · ${displayedOzoneDu.roundToInt()} DU"
                            } else {
                                "Humidity, temperature & ozone"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hasManualOverride) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Custom",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse advanced options" else "Expand advanced options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(chevronRotation),
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    // 1. Relative Humidity (RH %)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.WaterDrop,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Relative Humidity",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Surface(
                                color = if (!isLiveWeatherApplied && draft.manualHumidityPercent != null) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                contentColor = if (!isLiveWeatherApplied && draft.manualHumidityPercent != null) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                shape = CircleShape,
                            ) {
                                Text(
                                    text = "$displayedHumidityPercent%",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }

                        MarkerSlider(
                            value = displayedHumidityPercent.toFloat(),
                            onValueChange = { raw ->
                                val rh = raw.roundToInt().coerceIn(0, 100)
                                val base = if (isLiveWeatherApplied) {
                                    displayedSky.copy(
                                        manualTemperatureC = displayedTempC.roundToInt().toDouble(),
                                        manualHumidityPercent = rh,
                                    )
                                } else {
                                    draft.copy(manualHumidityPercent = rh)
                                }
                                onDraftChange(base)
                            },
                            onValueChangeFinished = {
                                onCommit(draft)
                            },
                            valueRange = 0f..100f,
                            markerValue = AtmosphericConditions.DEFAULT_HUMIDITY_PERCENT.toFloat(),
                            markerAlpha = 0.55f,
                        )
                    }

                    // 2. Ambient Temperature (°C / °F — paired with RH for precipitable water vapor)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Thermostat,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Temperature",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Surface(
                                color = if (!isLiveWeatherApplied && draft.manualTemperatureC != null) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                contentColor = if (!isLiveWeatherApplied && draft.manualTemperatureC != null) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                shape = CircleShape,
                            ) {
                                Text(
                                    text = "$displayTemp${resolvedUnits.tempShortLabel}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }

                        MarkerSlider(
                            value = displayedTempC.toFloat(),
                            onValueChange = { raw ->
                                val tempC = raw.roundToInt().toDouble().coerceIn(
                                    AtmosphericConditions.MIN_TEMPERATURE_C,
                                    AtmosphericConditions.MAX_TEMPERATURE_C,
                                )
                                val base = if (isLiveWeatherApplied) {
                                    displayedSky.copy(
                                        manualHumidityPercent = displayedHumidityPercent,
                                        manualTemperatureC = tempC,
                                    )
                                } else {
                                    draft.copy(manualTemperatureC = tempC)
                                }
                                onDraftChange(base)
                            },
                            onValueChangeFinished = {
                                onCommit(draft)
                            },
                            valueRange = AtmosphericConditions.MIN_TEMPERATURE_C.toFloat()..AtmosphericConditions.MAX_TEMPERATURE_C.toFloat(),
                            markerValue = defaultTempC.toFloat(),
                            markerAlpha = 0.55f,
                        )

                        val nirSign = if (pwvRatioPct >= 0.0) "+" else ""
                        Text(
                            text = "Water vapor ~${"%.2f".format(displayedPwvCm)} cm · Broadband irradiance $nirSign${"%.1f".format(pwvRatioPct)}% (baseline ${AtmosphericConditions.DEFAULT_HUMIDITY_PERCENT}% / $defaultTempDisplay${resolvedUnits.tempShortLabel})",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    // 3. Ozone Column (Dobson Units) with dynamic `|` marker at app default
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_airwave),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Ozone Column",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (!isLiveWeatherApplied && draft.manualOzoneDu != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                onCommit(draft.copy(manualOzoneDu = null))
                                            },
                                    ) {
                                        Text(
                                            text = "Default · ${defaultOzoneDu.roundToInt()}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Surface(
                                    color = if (!isLiveWeatherApplied && draft.manualOzoneDu != null) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                    contentColor = if (!isLiveWeatherApplied && draft.manualOzoneDu != null) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    shape = CircleShape,
                                ) {
                                    Text(
                                        text = "${displayedOzoneDu.roundToInt()} DU",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        MarkerSlider(
                            value = displayedOzoneDu.toFloat(),
                            onValueChange = { raw ->
                                val du = raw.roundToInt().toDouble().coerceIn(
                                    AtmosphericConditions.MIN_OZONE_DU,
                                    AtmosphericConditions.MAX_OZONE_DU,
                                )
                                val base = if (isLiveWeatherApplied) {
                                    displayedSky.copy(manualOzoneDu = du)
                                } else {
                                    draft.copy(manualOzoneDu = du)
                                }
                                onDraftChange(base)
                            },
                            onValueChangeFinished = {
                                val chosen = draft.manualOzoneDu
                                val snapped = if (chosen != null && abs(chosen - defaultOzoneDu) < 1.5) {
                                    draft.copy(manualOzoneDu = null)
                                } else {
                                    draft
                                }
                                onCommit(snapped)
                            },
                            valueRange = AtmosphericConditions.MIN_OZONE_DU.toFloat()..AtmosphericConditions.MAX_OZONE_DU.toFloat(),
                            markerValue = defaultOzoneDu.toFloat(),
                            markerAlpha = 0.95f,
                        )

                        Text(
                            text = "Marker | shows this date & location's default (${defaultOzoneDu.roundToInt()} DU). Lower ozone increases UV-B.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (hasManualOverride) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        onCommit(
                                            draft.copy(
                                                manualHumidityPercent = null,
                                                manualTemperatureC = null,
                                                manualOzoneDu = null,
                                            ),
                                        )
                                    },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Reset advanced atmosphere overrides",
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Reset advanced",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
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

/**
 * Material 3 [Slider] with a crisp vertical `|` reference marker rendered directly on the track
 * at [markerValue] (e.g. showing the app's dynamic model ozone or standard moisture baseline).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarkerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    markerValue: Float,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    markerAlpha: Float = 0.9f,
) {
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val markerFraction = ((markerValue - valueRange.start) / span).coerceIn(0f, 1f)
    val markerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = markerAlpha)
    val markerHaloColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val sliderState = remember(valueRange, steps) {
        SliderState(
            value = clampedValue,
            steps = steps,
            trackRange = valueRange,
        )
    }
    sliderState.value = clampedValue

    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        track = { state ->
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                SliderDefaults.Track(
                    sliderState = state,
                    drawStopIndicator = null,
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp),
                ) {
                    val x = size.width * markerFraction
                    val thumbX = size.width * state.coercedValueAsFraction
                    if (abs(x - thumbX) > 6.dp.toPx()) {
                        // Subtle M3-style cutout halo so the `|` marker has crisp contrast over
                        // both active and inactive tracks in light and dark themes.
                        drawLine(
                            color = markerHaloColor,
                            start = Offset(x, 3.dp.toPx()),
                            end = Offset(x, size.height - 3.dp.toPx()),
                            strokeWidth = 4.5.dp.toPx(),
                            cap = StrokeCap.Butt,
                        )
                        drawLine(
                            color = markerColor,
                            start = Offset(x, 1.dp.toPx()),
                            end = Offset(x, size.height - 1.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun LiveWeatherSettingsCard(
    useLiveWeather: Boolean,
    onUseLiveWeatherChange: (Boolean) -> Unit,
    weatherState: WeatherState,
    isLiveWeatherApplied: Boolean,
    isLiveWeatherPausedByTimeMachine: Boolean,
    isAutoUpdateEnabled: Boolean,
    currentTime: ZonedDateTime,
    activeLiveSlot: WeatherHourForecast?,
    resolvedUnits: ResolvedUnits,
    onRefreshWeather: () -> Unit,
) {
    val snapshot = weatherState.snapshotOrNull
    val isMissingKey = weatherState is WeatherState.MissingApiKey
    val isLoading = weatherState is WeatherState.Loading
    val isChecked = useLiveWeather && !isMissingKey
    val showActiveDetails = isLiveWeatherPausedByTimeMachine ||
        (useLiveWeather && (snapshot != null || isLoading || weatherState is WeatherState.Error))

    val toggleSurfaceColor by animateColorAsState(
        targetValue = if (isChecked) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "liveWeatherSurfaceColor",
    )
    val toggleContentColor by animateColorAsState(
        targetValue = if (isChecked) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        label = "liveWeatherContentColor",
    )
    val toggleSubtitleColor by animateColorAsState(
        targetValue = if (isChecked) {
            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "liveWeatherSubtitleColor",
    )
    val toggleIconTint by animateColorAsState(
        targetValue = if (isChecked) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.primary
        },
        label = "liveWeatherIconTint",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        // Standalone Expressive Toggle Pill (matches Continuous Tracking in LocationBottomSheet)
        Surface(
            color = toggleSurfaceColor,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = isChecked,
                        enabled = !isMissingKey,
                        onValueChange = onUseLiveWeatherChange,
                        role = Role.Switch,
                    )
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_partly_cloudy_day),
                        contentDescription = null,
                        tint = toggleIconTint,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Weather (WeatherAPI)",
                            style = MaterialTheme.typography.titleMedium,
                            color = toggleContentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when {
                                isMissingKey -> "Add CLOUDFLARE_WORKER_URL in secrets.properties"
                                isLiveWeatherPausedByTimeMachine -> "Paused on other dates (applies to today only)"
                                isLiveWeatherApplied && !isAutoUpdateEnabled -> "Applying today's hourly weather at selected hour"
                                isLiveWeatherApplied -> "Applying today's live hourly conditions"
                                else -> "Pull today's live weather & hourly conditions"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = toggleSubtitleColor,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                val switchIcon: @Composable () -> Unit = if (isChecked) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                }
                Switch(
                    checked = isChecked,
                    onCheckedChange = null,
                    enabled = !isMissingKey,
                    thumbContent = switchIcon,
                )
            }
        }

        // Separated active Live Weather details card
        AnimatedVisibility(
            visible = showActiveDetails,
            enter = expandVertically(tween(200)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(10.dp))
                when {
                    isLiveWeatherPausedByTimeMachine -> {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "TimeMachine on another date — live weather applies to today only. Return to today or reset to Now.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    useLiveWeather && snapshot != null -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    val previewCode = activeLiveSlot?.conditionCode ?: snapshot.current.conditionCode
                                    val previewIsDay = activeLiveSlot?.isDay ?: snapshot.current.isDay
                                    val previewCloud = activeLiveSlot?.cloudCoverPercent ?: snapshot.current.cloudCoverPercent
                                    val previewText = activeLiveSlot?.conditionText ?: snapshot.current.conditionText
                                    val previewHumidity = activeLiveSlot?.humidityPercent ?: snapshot.current.humidityPercent
                                    val previewUv = activeLiveSlot?.uv ?: snapshot.current.uv
                                    val previewTemp = if (resolvedUnits.useFahrenheit) {
                                        (activeLiveSlot?.tempF ?: snapshot.current.tempF).roundToInt()
                                    } else {
                                        (activeLiveSlot?.tempC ?: snapshot.current.tempC).roundToInt()
                                    }
                                    val iconRes = WeatherApiClient.iconResForCondition(
                                        conditionCode = previewCode,
                                        isDay = previewIsDay,
                                        cloudCoverPercent = previewCloud,
                                    )
                                    Icon(
                                        painter = painterResource(id = iconRes),
                                        contentDescription = previewText,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        val timePrefix = if (activeLiveSlot != null && !isAutoUpdateEnabled) {
                                            "${currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))} · "
                                        } else {
                                            ""
                                        }
                                        Text(
                                            text = "$timePrefix$previewTemp${resolvedUnits.tempShortLabel} · $previewText",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Clouds $previewCloud% · Humidity $previewHumidity% · UV ${"%.1f".format(previewUv)}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                if (isLoading) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp)
                                            .size(18.dp),
                                    )
                                } else {
                                    IconButton(
                                        onClick = onRefreshWeather,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh live weather",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    useLiveWeather && isLoading -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Fetching live conditions from WeatherAPI…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    useLiveWeather && weatherState is WeatherState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = weatherState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(role = Role.Button, onClick = onRefreshWeather),
                                ) {
                                    Text(
                                        text = "Retry",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
private fun GroundSurfaceIcon(
    surface: GroundSurface,
    modifier: Modifier = Modifier,
) {
    when (surface) {
        GroundSurface.DEFAULT -> Icon(
            painter = painterResource(id = R.drawable.ic_landscape_filled),
            contentDescription = null,
            modifier = modifier,
        )
        GroundSurface.WATER -> Icon(
            painter = painterResource(id = R.drawable.ic_airwave),
            contentDescription = null,
            modifier = modifier,
        )
        GroundSurface.GRASS -> Icon(
            painter = painterResource(id = R.drawable.ic_eco),
            contentDescription = null,
            modifier = modifier,
        )
        GroundSurface.CONCRETE -> Icon(
            imageVector = Icons.Rounded.Domain,
            contentDescription = null,
            modifier = modifier,
        )
        GroundSurface.BEACH -> Icon(
            painter = painterResource(id = R.drawable.ic_beach_access),
            contentDescription = null,
            modifier = modifier,
        )
        GroundSurface.SNOW -> Icon(
            painter = painterResource(id = R.drawable.ic_snowflake),
            contentDescription = null,
            modifier = modifier,
        )
    }
}

@Composable
private fun OpticalImpactSummaryRow(
    conditions: AtmosphericConditions,
    pwvCm: Double = SunMetrics.BASELINE_PWV_CM,
    ozoneDu: Double = 300.0,
    baselineOzoneDu: Double = ozoneDu,
) {
    val refSinElev = 0.8660254 // 60° reference elevation (AM ≈ 1.153)
    val pwvRatio = SunMetrics.waterVaporBroadbandRatio(pwvCm, 1.153)
    val beamPct = (conditions.directBeamTransmittance() * pwvRatio * 100.0).roundToInt()
    val swCloudT = conditions.globalSwTransmittance()
    val swTotalFactor = swCloudT + conditions.groundSwExtraDiffuse(swCloudT, refSinElev)
    val globalPct = (swTotalFactor * pwvRatio * 100.0).roundToInt()
    val ozoneRatio = if (abs(ozoneDu - baselineOzoneDu) > 0.5) {
        val baseUv = SunMetrics.calculateClearSkyUvi(60.0, 0.0, ozoneDU = baselineOzoneDu)
        val curUv = SunMetrics.calculateClearSkyUvi(60.0, 0.0, ozoneDU = ozoneDu)
        if (baseUv > 0.0) curUv / baseUv else 1.0
    } else {
        1.0
    }
    val uvFactor = conditions.uvCloudModificationFactor() *
        conditions.uvSurfaceMultiplier(refSinElev) *
        ozoneRatio
    val uvPct = (uvFactor * 100.0).roundToInt()

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImpactStatItem(label = "Direct Beam", value = "$beamPct%")
            ImpactStatItem(label = "Global Light", value = "$globalPct%")
            ImpactStatItem(label = "UV Index", value = "$uvPct%")
        }
    }
}

@Composable
private fun ImpactStatItem(
    label: String,
    value: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = GoogleSansFlexRounded,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun WeatherBottomSheetDefaultPreview() {
    HeliosTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WeatherBottomSheetContent(
                conditions = AtmosphericConditions.DEFAULT,
                onConditionsChange = {},
            )
        }
    }
}

@Preview(showBackground = true, heightDp = 1280)
@Composable
private fun WeatherBottomSheetCustomPreview() {
    HeliosTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WeatherBottomSheetContent(
                conditions = AtmosphericConditions(
                    cloudCoverPercent = 55,
                    cloudType = CloudType.MID_MODERATE,
                    groundSurface = GroundSurface.BEACH,
                    manualHumidityPercent = 78,
                    manualTemperatureC = 28.0,
                    manualOzoneDu = 240.0,
                ),
                onConditionsChange = {},
            )
        }
    }
}

@Preview(name = "Helios Icons Light", showBackground = true, widthDp = 420)
@Preview(name = "Helios Icons Dark", showBackground = true, widthDp = 420, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WeatherIconGalleryPreview() {
    val icons = listOf(
        "Clear D" to R.drawable.ic_weather_clear_day,
        "M.Clear D" to R.drawable.ic_weather_mostly_clear_day,
        "Partly D" to R.drawable.ic_weather_partly_cloudy_day,
        "M.Cloudy D" to R.drawable.ic_weather_overcast_day,
        "Overcast" to R.drawable.ic_weather_overcast,
        "Clear N" to R.drawable.ic_weather_clear_night,
        "M.Clear N" to R.drawable.ic_weather_mostly_clear_night,
        "Partly N" to R.drawable.ic_weather_partly_cloudy_night,
        "M.Cloudy N" to R.drawable.ic_weather_overcast_night,
        "Mist" to R.drawable.ic_weather_mist,
        "Fog D" to R.drawable.ic_weather_fog_day,
        "Fog N" to R.drawable.ic_weather_fog_night,
        "Drizzle" to R.drawable.ic_weather_drizzle,
        "Rain D" to R.drawable.ic_weather_partly_cloudy_day_rain,
        "Rain N" to R.drawable.ic_weather_partly_cloudy_night_rain,
        "Rain" to R.drawable.ic_weather_rain,
        "H.Rain" to R.drawable.ic_weather_extreme_rain,
        "Snow D" to R.drawable.ic_weather_partly_cloudy_day_snow,
        "Snow N" to R.drawable.ic_weather_partly_cloudy_night_snow,
        "Snow" to R.drawable.ic_weather_snow,
        "H.Snow" to R.drawable.ic_weather_extreme_snow,
        "Sleet" to R.drawable.ic_weather_sleet,
        "Hail" to R.drawable.ic_weather_hail,
        "Storm D" to R.drawable.ic_weather_thunderstorms_day,
        "Storm N" to R.drawable.ic_weather_thunderstorms_night,
        "StmRain D" to R.drawable.ic_weather_thunderstorms_day_rain,
        "StmRain N" to R.drawable.ic_weather_thunderstorms_night_rain,
        "StmSnow D" to R.drawable.ic_weather_thunderstorms_day_snow,
        "StmSnow N" to R.drawable.ic_weather_thunderstorms_night_snow,
        "Storm X" to R.drawable.ic_weather_thunderstorms_extreme,
        "StmRain X" to R.drawable.ic_weather_thunderstorms_extreme_rain,
        "StmSnow X" to R.drawable.ic_weather_thunderstorms_extreme_snow,
    )
    HeliosTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                icons.chunked(5).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        row.forEach { (label, res) ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(id = res),
                                        contentDescription = label,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(36.dp),
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        repeat(5 - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

