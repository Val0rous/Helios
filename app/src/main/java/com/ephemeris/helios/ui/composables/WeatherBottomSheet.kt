package com.ephemeris.helios.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Domain
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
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
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CloudType
import com.ephemeris.helios.utils.calc.GroundSurface
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import kotlinx.coroutines.launch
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
) {
    if (showBottomSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()

        ModalBottomSheet(
            onDismissRequest = { onShowBottomSheetChange(false) },
            sheetState = sheetState,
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
) {
    var draft by remember { mutableStateOf(conditions) }
    LaunchedEffect(conditions) {
        draft = conditions
    }

    val displayedSky = if (isLiveWeatherApplied) effectiveConditions else draft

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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .padding(bottom = 28.dp),
    ) {
        // Header row: dynamic weather icon + condition summary + Reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                val isModified = !displayedSky.isDefault || isLiveWeatherApplied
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
                val liveCurrent = if (isLiveWeatherApplied) weatherState.snapshotOrNull?.current else null
                val headerIconRes = if (liveCurrent != null) {
                    WeatherApiClient.iconResForCondition(
                        conditionCode = liveCurrent.conditionCode,
                        isDay = liveCurrent.isDay,
                        cloudCoverPercent = liveCurrent.cloudCoverPercent,
                    )
                } else {
                    displayedSky.weatherIconFilledRes
                }
                val headerIconDescription = liveCurrent?.conditionText ?: displayedSky.skyConditionLabel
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
                        if (isLiveWeatherApplied) {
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
                    val subtitle = if (!isLiveWeatherApplied && displayedSky.isDefault) {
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

            AnimatedVisibility(
                visible = !draft.isDefault || useLiveWeather,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
            ) {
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

        Spacer(modifier = Modifier.height(16.dp))

        // Connected M3 cards matching LocationBottomSheet
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Card 0: Live Current Weather (WeatherAPI)
            LiveWeatherSettingsCard(
                useLiveWeather = useLiveWeather,
                onUseLiveWeatherChange = onUseLiveWeatherChange,
                weatherState = weatherState,
                isLiveWeatherApplied = isLiveWeatherApplied,
                isLiveWeatherPausedByTimeMachine = isLiveWeatherPausedByTimeMachine,
                resolvedUnits = resolvedUnits,
                onRefreshWeather = onRefreshWeather,
            )

            // Card 1: Cloud Cover Slider + Quick Presets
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

                    val selectedCloudPreset = if (!isLiveWeatherApplied) {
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
        OpticalImpactSummaryRow(conditions = displayedSky)
    }
}

@Composable
private fun LiveWeatherSettingsCard(
    useLiveWeather: Boolean,
    onUseLiveWeatherChange: (Boolean) -> Unit,
    weatherState: WeatherState,
    isLiveWeatherApplied: Boolean,
    isLiveWeatherPausedByTimeMachine: Boolean,
    resolvedUnits: ResolvedUnits,
    onRefreshWeather: () -> Unit,
) {
    val snapshot = weatherState.snapshotOrNull
    val isMissingKey = weatherState is WeatherState.MissingApiKey
    val isLoading = weatherState is WeatherState.Loading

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_partly_cloudy_day),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Weather (WeatherAPI)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                isMissingKey -> "Add CLOUDFLARE_WORKER_URL in secrets.properties"
                                isLiveWeatherPausedByTimeMachine -> "Auto-disabled while using TimeMachine"
                                isLiveWeatherApplied -> "Applying current sky conditions (Now only)"
                                else -> "Pull current weather when TimeMachine is Now"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Switch(
                    checked = useLiveWeather && !isMissingKey,
                    onCheckedChange = onUseLiveWeatherChange,
                    enabled = !isMissingKey,
                )
            }

            if (isLiveWeatherPausedByTimeMachine) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "TimeMachine active — live weather paused. Reset to Now to resume.",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            } else if (useLiveWeather && snapshot != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            val iconRes = WeatherApiClient.iconResForCondition(
                                conditionCode = snapshot.current.conditionCode,
                                isDay = snapshot.current.isDay,
                                cloudCoverPercent = snapshot.current.cloudCoverPercent,
                            )
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = snapshot.current.conditionText,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val tempVal = if (resolvedUnits.useFahrenheit) {
                                    snapshot.current.tempF.roundToInt()
                                } else {
                                    snapshot.current.tempC.roundToInt()
                                }
                                Text(
                                    text = "$tempVal${resolvedUnits.tempShortLabel} · ${snapshot.current.conditionText}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Clouds ${snapshot.current.cloudCoverPercent}% · Humidity ${snapshot.current.humidityPercent}% · UV ${"%.1f".format(snapshot.current.uv)}",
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
                                modifier = Modifier.size(32.dp),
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
            } else if (useLiveWeather && isLoading) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Text(
                        text = "Fetching live conditions from WeatherAPI…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (useLiveWeather && weatherState is WeatherState.Error) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
) {
    val refSinElev = 0.8660254 // 60° reference elevation
    val beamPct = (conditions.directBeamTransmittance() * 100.0).roundToInt()
    val swCloudT = conditions.globalSwTransmittance()
    val swTotalFactor = swCloudT + conditions.groundSwExtraDiffuse(swCloudT, refSinElev)
    val globalPct = (swTotalFactor * 100.0).roundToInt()
    val uvFactor = conditions.uvCloudModificationFactor() * conditions.uvSurfaceMultiplier(refSinElev)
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

@Preview(showBackground = true)
@Composable
private fun WeatherBottomSheetCustomPreview() {
    HeliosTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WeatherBottomSheetContent(
                conditions = AtmosphericConditions(
                    cloudCoverPercent = 55,
                    cloudType = CloudType.MID_MODERATE,
                    groundSurface = GroundSurface.BEACH,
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

