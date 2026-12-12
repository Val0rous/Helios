package com.ephemeris.helios.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.FloatingGpsButton
import com.ephemeris.helios.ui.composables.InfoPager
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.maps.FloatingCompassCalibrateButton
import com.ephemeris.helios.ui.composables.maps.FullscreenArSkyView
import com.ephemeris.helios.ui.composables.maps.FullscreenAzimuthMap
import com.ephemeris.helios.ui.composables.maps.FullscreenCompass3D
import com.ephemeris.helios.ui.composables.maps.FullscreenShadeMap
import com.ephemeris.helios.ui.composables.maps.rememberCompassSensorState
import com.ephemeris.helios.ui.viewmodels.MapsViewModel
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.MapType
import org.koin.androidx.compose.koinViewModel

@Composable
fun Maps(
    selectedMapType: MapType = MapType.AZIMUTH,
    locationStatus: LocationStatus = LocationStatus.DISABLED,
    isTracking: Boolean = false,
    onLocationClick: (() -> Unit)? = null,
    onToggleTracking: ((Boolean) -> Unit)? = null,
    viewModel: MapsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return
    val sun = ui.sun
    val moon = ui.moon
    val moonPhase = MoonPhaseAppearance.from(moon.metrics, ui.coordinates)
    val density = LocalDensity.current
    var topOverlayHeight by remember { mutableStateOf(0.dp) }
    var useTrueNorth by remember { mutableStateOf(true) }
    var showCompassCalibrationSheet by remember { mutableStateOf(false) }

    val needsCompassSensor = selectedMapType == MapType.COMPASS || selectedMapType == MapType.AR_VIEW
    val compassSensorState = if (needsCompassSensor) {
        rememberCompassSensorState(location = ui.coordinates)
    } else {
        null
    }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        when (selectedMapType) {
            MapType.AZIMUTH -> {
                FullscreenAzimuthMap(
                    location = ui.coordinates,
                    currentSolarPosition = sun.position,
                    currentLunarPosition = moon.position,
                    solarEvents = sun.events,
                    lunarEvents = moon.events,
                    sunChartArrays = sun.chartArrays,
                    moonChartArrays = moon.chartArrays,
                    moonPhase = moonPhase,
                    topContentPadding = topOverlayHeight,
                    onMapCenterSettled = viewModel::onMapCenterSettled,
                )
            }

            MapType.SHADEMAP -> {
                FullscreenShadeMap(
                    location = ui.coordinates,
                    currentSolarPosition = sun.position,
                    topContentPadding = topOverlayHeight,
                    onMapCenterSettled = viewModel::onMapCenterSettled,
                )
            }

            MapType.COMPASS -> {
                FullscreenCompass3D(
                    location = ui.coordinates,
                    currentSolarPosition = sun.position,
                    currentLunarPosition = moon.position,
                    solarEvents = sun.events,
                    lunarEvents = moon.events,
                    sunChartArrays = sun.chartArrays,
                    moonChartArrays = moon.chartArrays,
                    moonPhase = moonPhase,
                    sensorState = compassSensorState!!,
                    useTrueNorth = useTrueNorth,
                    onToggleTrueNorth = { useTrueNorth = it },
                    showCalibrationSheet = showCompassCalibrationSheet,
                    onDismissCalibrationSheet = { showCompassCalibrationSheet = false },
                    topContentPadding = topOverlayHeight,
                )
            }

            MapType.AR_VIEW -> {
                FullscreenArSkyView(
                    location = ui.coordinates,
                    currentSolarPosition = sun.position,
                    currentLunarPosition = moon.position,
                    solarEvents = sun.events,
                    lunarEvents = moon.events,
                    sunChartArrays = sun.chartArrays,
                    moonChartArrays = moon.chartArrays,
                    moonPhase = moonPhase,
                    sensorState = compassSensorState!!,
                    useTrueNorth = useTrueNorth,
                    onToggleTrueNorth = { useTrueNorth = it },
                    showCalibrationSheet = showCompassCalibrationSheet,
                    onDismissCalibrationSheet = { showCompassCalibrationSheet = false },
                    topContentPadding = topOverlayHeight,
                )
            }

            MapType.STREET_VIEW -> {
                MapFeaturePlaceholder(
                    iconRes = R.drawable.ic_streetview_filled,
                    title = stringResource(R.string.street_view),
                    description = "360° street-level panorama preview with Sun and Moon paths aligned to real horizons.",
                    topOverlayHeight = topOverlayHeight,
                )
            }
        }

        InfoPager(
            currentSunPosition = sun.position,
            sunEvents = sun.events,
            currentMoonPosition = moon.position,
            moonEvents = moon.events,
            sunPhase = sun.phase,
            moonPhaseName = moon.phase,
            moonPhase = moonPhase,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { size ->
                    topOverlayHeight = with(density) { size.height.toDp() }
                },
        )

        if (compassSensorState != null || (onLocationClick != null && onToggleTracking != null)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 16.dp,
                        bottom = 12.dp + LocalBottomDockHeight.current,
                    ),
            ) {
                if (compassSensorState != null) {
                    FloatingCompassCalibrateButton(
                        accuracy = compassSensorState.accuracy,
                        onClick = { showCompassCalibrationSheet = true },
                    )
                }
                if (onLocationClick != null && onToggleTracking != null) {
                    FloatingGpsButton(
                        locationStatus = locationStatus,
                        isTracking = isTracking,
                        onClick = onLocationClick,
                        onLongClick = { onToggleTracking(!isTracking) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MapFeaturePlaceholder(
    @DrawableRes iconRes: Int,
    title: String,
    description: String,
    topOverlayHeight: Dp = 0.dp,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = 24.dp,
                end = 24.dp,
                top = 24.dp + topOverlayHeight,
                bottom = 24.dp + LocalBottomDockHeight.current,
            ),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Text(
                        text = "Coming Soon",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
