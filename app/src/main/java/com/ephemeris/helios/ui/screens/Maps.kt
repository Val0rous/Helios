package com.ephemeris.helios.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.ui.composables.FloatingGpsButton
import com.ephemeris.helios.ui.composables.InfoPager
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.maps.FloatingCompassCalibrateButton
import com.ephemeris.helios.ui.composables.maps.FloatingMapLayerButton
import com.ephemeris.helios.ui.composables.maps.FullscreenArSkyView
import com.ephemeris.helios.ui.composables.maps.FullscreenAzimuthMap
import com.ephemeris.helios.ui.composables.maps.FullscreenCompass3D
import com.ephemeris.helios.ui.composables.maps.FullscreenGroundView
import com.ephemeris.helios.ui.composables.maps.FullscreenShadeMap
import com.ephemeris.helios.ui.composables.maps.GoogleMapLayer
import com.ephemeris.helios.ui.composables.maps.PolarProjectionMath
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
    var isGroundViewCompassFollow by remember { mutableStateOf(false) }
    var azimuthMapLayer by rememberSaveable { mutableStateOf(GoogleMapLayer.DEFAULT) }
    val showAzimuthLayerButton = selectedMapType == MapType.AZIMUTH &&
        !PolarProjectionMath.isPolarLatitude(ui.coordinates.latitude)

    val needsCompassSensor = selectedMapType == MapType.COMPASS ||
        selectedMapType == MapType.AR_VIEW ||
        (selectedMapType == MapType.STREET_VIEW && isGroundViewCompassFollow)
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
                    eclipseToday = ui.eclipseToday,
                    liveEclipse = ui.liveEclipse,
                    topContentPadding = topOverlayHeight,
                    mapLayer = azimuthMapLayer,
                    onMapCenterSettled = viewModel::onMapCenterSettled,
                )
            }

            MapType.SHADEMAP -> {
                FullscreenShadeMap(
                    location = ui.coordinates,
                    currentSolarPosition = sun.position,
                    currentLunarPosition = moon.position,
                    moonIlluminationFraction = moonPhase.illuminationFraction.toDouble(),
                    eclipseState = ui.liveEclipse,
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
                    eclipseToday = ui.eclipseToday,
                    liveEclipse = ui.liveEclipse,
                )
            }

            MapType.STREET_VIEW -> {
                FullscreenGroundView(
                    location = ui.coordinates,
                    timestampEpochMillis = sun.timestamp.toInstant().toEpochMilli(),
                    currentSolarPosition = sun.position,
                    currentLunarPosition = moon.position,
                    solarEvents = sun.events,
                    lunarEvents = moon.events,
                    sunChartArrays = sun.chartArrays,
                    moonChartArrays = moon.chartArrays,
                    moonPhase = moonPhase,
                    sensorState = compassSensorState,
                    isCompassFollow = isGroundViewCompassFollow,
                    onToggleCompassFollow = { isGroundViewCompassFollow = it },
                    useTrueNorth = useTrueNorth,
                    onToggleTrueNorth = { useTrueNorth = it },
                    showCalibrationSheet = showCompassCalibrationSheet,
                    onDismissCalibrationSheet = { showCompassCalibrationSheet = false },
                    onMapCenterSettled = viewModel::onMapCenterSettled,
                    topContentPadding = topOverlayHeight,
                    eclipseToday = ui.eclipseToday,
                    liveEclipse = ui.liveEclipse,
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
            sunHorizonAltitude = ui.coordinates.sunApparentHorizonAlt,
            moonHorizonAltitude = ui.coordinates.moonApparentHorizonAlt,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { size ->
                    topOverlayHeight = with(density) { size.height.toDp() }
                },
        )

        if (showAzimuthLayerButton || compassSensorState != null || (onLocationClick != null && onToggleTracking != null)) {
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
                if (showAzimuthLayerButton) {
                    FloatingMapLayerButton(
                        selectedLayer = azimuthMapLayer,
                        onSelectLayer = { azimuthMapLayer = it },
                    )
                }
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
