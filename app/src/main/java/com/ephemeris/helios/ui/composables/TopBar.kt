package com.ephemeris.helios.ui.composables

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.R
import com.ephemeris.helios.SavedLocationsActivity
import com.ephemeris.helios.data.WeatherApiClient
import com.ephemeris.helios.data.WeatherCurrent
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.GroundSurface
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.datastore.CoordinateFormat
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.formatShortLatitude
import com.ephemeris.helios.utils.formatShortLongitude
import com.ephemeris.helios.utils.formatTimeZone
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    currentTime: ZonedDateTime,
    coordinates: Coordinates?,
    locationStatus: LocationStatus,
    coordinateFormat: CoordinateFormat,
    onToggleCoordinateFormat: () -> Unit,
    customTimezoneId: String?,
    onSelectCustomTimezone: (String?) -> Unit,
    onSaveCoordinates: (Coordinates, Boolean, Boolean) -> Unit,
    onLocationClick: () -> Unit,
    isTracking: Boolean,
    onToggleTracking: (Boolean) -> Unit,
    isCurrentLocationSaved: Boolean = false,
    onToggleSaveCurrentLocation: () -> Unit = {},
    onOpenLocationList: (() -> Unit)? = null,
    atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    effectiveAtmosphericConditions: AtmosphericConditions = atmosphericConditions,
    onAtmosphericConditionsChange: (AtmosphericConditions) -> Unit = {},
    useLiveWeather: Boolean = false,
    onUseLiveWeatherChange: (Boolean) -> Unit = {},
    weatherState: WeatherState = WeatherState.Idle,
    isLiveWeatherApplied: Boolean = false,
    isLiveWeatherPausedByTimeMachine: Boolean = false,
    liveHourlyCalibration: LiveHourlyCalibration? = null,
    isAutoUpdateEnabled: Boolean = true,
    onRefreshWeather: () -> Unit = {},
    resolvedUnits: ResolvedUnits = ResolvedUnits.METRIC,
    onSettingsClick: () -> Unit = {},
    @DrawableRes settingsIconRes: Int = R.drawable.ic_page_info,
    settingsContentDescription: String = "Settings",
    onBackClick: (() -> Unit)? = null,
    showLocationButton: Boolean = true,
) {
    var showBottomSheet by remember { mutableStateOf(false) }
    var showWeatherSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale

    val isThinking = locationStatus == LocationStatus.SEARCHING || isTracking
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alpha",
    )

    val barContainerColor = MaterialTheme.colorScheme.surfaceContainer

    TopAppBar(
        modifier = Modifier
            .background(barContainerColor)
            .padding(bottom = 6.dp),
        navigationIcon = {
            if (onBackClick != null) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            }
        },
        title = {
            if (coordinates != null) {
                val isDecimal = coordinateFormat == CoordinateFormat.DECIMAL
                val formattedLatitude = coordinates.latitude.formatShortLatitude(
                    isDecimal = isDecimal,
                    locale = locale,
                )
                val formattedLongitude = coordinates.longitude.formatShortLongitude(
                    isDecimal = isDecimal,
                    locale = locale,
                )
                val formattedTimeZone = remember(currentTime.zone, currentTime.offset, locale) {
                    currentTime.formatTimeZone(locale)
                }
                val formattedAlt = "${resolvedUnits.metersToAltitude(coordinates.altitude).roundToInt()}${resolvedUnits.altitudeShortLabel}"

                Surface(
                    onClick = { showBottomSheet = true },
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (showLocationButton) 0.dp else 4.dp,
                                end = 4.dp,
                            ),
                    ) {
                        if (showLocationButton) {
                            LocationStatusTonalIconButton(
                                locationStatus = locationStatus,
                                isThinking = isThinking,
                                isTracking = isTracking,
                                pulseAlpha = alpha,
                                onClick = onLocationClick,
                                onLongClick = { onToggleTracking(!isTracking) },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = coordinates.locationName ?: "Locating...",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$formattedLatitude, $formattedLongitude · ${formattedTimeZone.utcOffset} · $formattedAlt",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else if (showLocationButton) {
                LocationStatusTonalIconButton(
                    locationStatus = locationStatus,
                    isThinking = isThinking,
                    isTracking = isTracking,
                    pulseAlpha = alpha,
                    onClick = onLocationClick,
                    onLongClick = { onToggleTracking(!isTracking) },
                )
            }
        },
        actions = {
            val activeLiveSlot = if (isLiveWeatherApplied && !isAutoUpdateEnabled) {
                weatherState.snapshotOrNull?.nearestHourSlot(currentTime.toEpochSecond())
            } else {
                null
            }
            WeatherConditionIconButton(
                conditions = effectiveAtmosphericConditions,
                isLiveWeatherApplied = isLiveWeatherApplied,
                liveWeather = if (isLiveWeatherApplied) weatherState.snapshotOrNull?.current else null,
                liveHourSlot = activeLiveSlot,
                onClick = { showWeatherSheet = true },
                onLongClick = {
                    if (useLiveWeather) {
                        onUseLiveWeatherChange(false)
                    }
                    if (!atmosphericConditions.isDefault) {
                        onAtmosphericConditionsChange(AtmosphericConditions.DEFAULT)
                    }
                },
            )
            IconButton(
                onClick = onSettingsClick,
            ) {
                Icon(
                    painter = painterResource(id = settingsIconRes),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    contentDescription = settingsContentDescription,
                )
            }
        },
        expandedHeight = 48.dp,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = barContainerColor,
        ),
    )

    if (coordinates != null) {
        LocationBottomSheet(
            currentTime = currentTime,
            coordinates = coordinates,
            coordinateFormat = coordinateFormat,
            onToggleCoordinateFormat = onToggleCoordinateFormat,
            customTimezoneId = customTimezoneId,
            onSelectCustomTimezone = onSelectCustomTimezone,
            onSaveCoordinates = onSaveCoordinates,
            showBottomSheet = showBottomSheet,
            onShowBottomSheetChange = { showBottomSheet = it },
            isTracking = isTracking,
            onToggleTracking = onToggleTracking,
            locationStatus = locationStatus,
            onGetCurrentLocation = onLocationClick,
            isCurrentLocationSaved = isCurrentLocationSaved,
            onToggleSaveCurrentLocation = onToggleSaveCurrentLocation,
            onOpenLocationList = onOpenLocationList ?: {
                context.startActivity(Intent(context, SavedLocationsActivity::class.java))
            },
            resolvedUnits = resolvedUnits,
        )
    }

    WeatherBottomSheet(
        conditions = atmosphericConditions,
        onConditionsChange = onAtmosphericConditionsChange,
        showBottomSheet = showWeatherSheet,
        onShowBottomSheetChange = { showWeatherSheet = it },
        effectiveConditions = effectiveAtmosphericConditions,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeatherConditionIconButton(
    conditions: AtmosphericConditions,
    isLiveWeatherApplied: Boolean = false,
    liveWeather: WeatherCurrent? = null,
    liveHourSlot: com.ephemeris.helios.data.WeatherHourForecast? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isModified = !conditions.isDefault || isLiveWeatherApplied
    val containerColor by animateColorAsState(
        targetValue = if (isModified) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        label = "weatherButtonContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isModified) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "weatherButtonContent",
    )
    val targetIconRes = when {
        liveHourSlot != null -> WeatherApiClient.iconResForCondition(
            conditionCode = liveHourSlot.conditionCode,
            isDay = liveHourSlot.isDay,
            cloudCoverPercent = liveHourSlot.cloudCoverPercent,
        )
        liveWeather != null -> WeatherApiClient.iconResForCondition(
            conditionCode = liveWeather.conditionCode,
            isDay = liveWeather.isDay,
            cloudCoverPercent = liveWeather.cloudCoverPercent,
        )
        else -> conditions.weatherIconRes
    }
    val descriptionLabel = liveHourSlot?.conditionText ?: liveWeather?.conditionText ?: conditions.skyConditionLabel

    Box(
        modifier = Modifier.minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClickLabel = "Reset weather and ground to default",
                    onLongClick = {
                        if (isModified) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        }
                    },
                ),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = targetIconRes,
                    transitionSpec = {
                        fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                    },
                    label = "topBarWeatherIcon",
                ) { iconRes ->
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = "Weather & ground: $descriptionLabel",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(34.dp),
                    )
                }

                // Subtle accent dot when a non-default ground surface is active
                if (conditions.hasCustomGround) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
fun FloatingGpsButton(
    locationStatus: LocationStatus,
    isTracking: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isThinking = (locationStatus == LocationStatus.SEARCHING) || isTracking
    val infiniteTransition = rememberInfiniteTransition(label = "floatingGpsPulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "floatingGpsAlpha",
    )

    LocationStatusTonalIconButton(
        locationStatus = locationStatus,
        isThinking = isThinking,
        isTracking = isTracking,
        pulseAlpha = alpha,
        onClick = onClick,
        onLongClick = onLongClick,
        buttonSize = 52.dp,
        progressSize = 44.dp,
        shadowElevation = 6.dp,
        tonalElevation = 0.dp,
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocationStatusTonalIconButton(
    locationStatus: LocationStatus,
    isThinking: Boolean,
    isTracking: Boolean,
    pulseAlpha: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    buttonSize: Dp = 40.dp,
    progressSize: Dp = 34.dp,
    shadowElevation: Dp = 0.dp,
    tonalElevation: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val containerColor by animateColorAsState(
        targetValue = when {
            isTracking -> MaterialTheme.colorScheme.primaryContainer
            locationStatus != LocationStatus.DISABLED -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "locationButtonContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isTracking -> MaterialTheme.colorScheme.onPrimaryContainer
            locationStatus != LocationStatus.DISABLED -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "locationButtonContent",
    )

    Box(
        modifier = modifier.minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            border = if (shadowElevation > 0.dp) {
                BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                )
            } else {
                null
            },
            shadowElevation = shadowElevation,
            tonalElevation = tonalElevation,
            modifier = Modifier.size(buttonSize),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onClick = onClick,
                        onLongClickLabel = if (isTracking) {
                            "Disable continuous tracking"
                        } else {
                            "Enable continuous tracking"
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = locationStatus.icon),
                    contentDescription = stringResource(locationStatus.desc),
                )
                if (isThinking) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_my_location),
                        tint = contentColor.copy(alpha = pulseAlpha),
                        contentDescription = null,
                    )
                    if (!isTracking) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = contentColor,
                            modifier = Modifier.size(progressSize),
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TopBarPreview() {
    HeliosTheme {
        TopBar(
            currentTime = ZonedDateTime.of(2026, 7, 15, 14, 30, 0, 0, ZoneId.of("Europe/Rome")),
            coordinates = Coordinates(41.902782, 12.496366, 37.0, "Rome"),
            locationStatus = LocationStatus.CURRENT,
            coordinateFormat = CoordinateFormat.DECIMAL,
            onToggleCoordinateFormat = {},
            customTimezoneId = null,
            onSelectCustomTimezone = {},
            onSaveCoordinates = { _, _, _ -> },
            onLocationClick = {},
            isTracking = false,
            onToggleTracking = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TopBarDmsPreview() {
    HeliosTheme {
        TopBar(
            currentTime = ZonedDateTime.of(2026, 7, 15, 14, 30, 0, 0, ZoneId.of("Europe/Rome")),
            coordinates = Coordinates(33.0, 12.0, 37.0, "Rome"),
            locationStatus = LocationStatus.CURRENT,
            coordinateFormat = CoordinateFormat.DMS,
            onToggleCoordinateFormat = {},
            customTimezoneId = null,
            onSelectCustomTimezone = {},
            onSaveCoordinates = { _, _, _ -> },
            onLocationClick = {},
            isTracking = false,
            onToggleTracking = {},
            atmosphericConditions = AtmosphericConditions(
                cloudCoverPercent = 40,
                groundSurface = GroundSurface.BEACH,
            ),
        )
    }
}
