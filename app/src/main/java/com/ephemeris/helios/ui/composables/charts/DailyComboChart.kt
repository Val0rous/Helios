package com.ephemeris.helios.ui.composables.charts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.charts.IS_APPARENT_ELEVATION_DEFAULT
import com.ephemeris.helios.utils.location.Coordinates

/**
 * Thin wrapper delegating Sun + Moon combo charts directly to the unified [DailyChart].
 */
@Composable
fun DailyComboChart(
    sunXValues: FloatArray,
    sunYValues: FloatArray,
    moonXValues: FloatArray,
    moonYValues: FloatArray,
    chartType: Charts,
    currentHour: Float,
    currentSunAzimuth: Float,
    currentSunAltitude: Float,
    currentMoonAzimuth: Float,
    currentMoonAltitude: Float,
    coordinates: Coordinates?,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
    liveHour: Float = currentHour,
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    eclipseMarkers: List<EclipseContactMarker> = emptyList(),
    liveEclipse: InstantEclipseState? = null,
) {
    val secondaryChartType = if (chartType.javaClass.simpleName.contains("Trajectory")) {
        Charts.Moon.Daily.Trajectory
    } else {
        Charts.Moon.Daily.Elevation
    }
    DailyChart(
        xValues = sunXValues,
        yValues = sunYValues,
        chartType = chartType,
        currentHour = currentHour,
        currentAzimuth = currentSunAzimuth,
        currentAltitude = currentSunAltitude,
        coordinates = coordinates,
        modifier = modifier,
        isApparentElevation = isApparentElevation,
        liveHour = liveHour,
        moonPhase = moonPhase,
        secondaryXValues = moonXValues,
        secondaryYValues = moonYValues,
        currentSecondaryAzimuth = currentMoonAzimuth,
        currentSecondaryAltitude = currentMoonAltitude,
        secondaryChartType = secondaryChartType,
        eclipseMarkers = eclipseMarkers,
        liveEclipse = liveEclipse,
    )
}
