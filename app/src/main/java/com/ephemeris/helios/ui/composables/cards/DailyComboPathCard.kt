package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.composables.ChartControlBar
import com.ephemeris.helios.ui.composables.charts.DailyComboChart
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.PeriodElevationChart
import com.ephemeris.helios.ui.composables.charts.PeriodTrajectoryChart
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ChartTimeframe
import com.ephemeris.helios.utils.calc.MetricSeries
import com.ephemeris.helios.utils.calc.PeriodTrajectoryData
import com.ephemeris.helios.utils.calc.RiseSetEvent
import com.ephemeris.helios.utils.calc.YearlyChartEngine
import com.ephemeris.helios.utils.charts.IS_APPARENT_ELEVATION_DEFAULT
import com.ephemeris.helios.utils.charts.toDecimalHour
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DailyComboPathCard(
    currentTime: ZonedDateTime,
    coordinates: Coordinates,
    dayLength: Double,
    moonDuration: Double,
    currentSunAltitude: Double,
    currentSunAzimuth: Double,
    sunPhase: String,
    currentMoonAltitude: Double,
    currentMoonAzimuth: Double,
    moonPhase: String,
    type: Charts,
    sunChartArrays: ChartArrays?,
    moonChartArrays: ChartArrays?,
    liveTime: ZonedDateTime = currentTime,
    moonPhaseAppearance: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    sunRiseSetEvents: List<RiseSetEvent> = emptyList(),
    moonRiseSetEvents: List<RiseSetEvent> = emptyList(),
    isMoonUpAllDay: Boolean = false,
) {
    var selectedChartType by rememberSaveable { mutableStateOf(type) }
    var selectedTimeframe by rememberSaveable { mutableStateOf(ChartTimeframe.DAILY) }
    var isApparentElevation by rememberSaveable { mutableStateOf(IS_APPARENT_ELEVATION_DEFAULT) }

    val currentHour: Float = currentTime.toDecimalHour()
    val liveHour: Float = liveTime.toDecimalHour()
    val isTrajectory = selectedChartType.javaClass.simpleName.contains("Trajectory")

    val periodElevationPair by produceState<Pair<MetricSeries, MetricSeries>?>(
        initialValue = null,
        selectedTimeframe,
        isTrajectory,
        currentTime.toLocalDate(),
        currentTime.zone,
        coordinates,
    ) {
        value = if (selectedTimeframe != ChartTimeframe.DAILY && !isTrajectory) {
            withContext(Dispatchers.Default) {
                val sun = YearlyChartEngine.computePeriodSunElevation(currentTime, coordinates, selectedTimeframe)
                val moon = YearlyChartEngine.computePeriodMoonElevation(currentTime, coordinates, selectedTimeframe)
                sun to moon
            }
        } else {
            null
        }
    }

    val periodTrajectoryPair by produceState<Pair<PeriodTrajectoryData, PeriodTrajectoryData>?>(
        initialValue = null,
        selectedTimeframe,
        isTrajectory,
        currentTime.toLocalDate(),
        currentTime.zone,
        coordinates,
    ) {
        value = if (selectedTimeframe != ChartTimeframe.DAILY && isTrajectory) {
            withContext(Dispatchers.Default) {
                val sun = YearlyChartEngine.computePeriodSunTrajectory(currentTime, coordinates, selectedTimeframe)
                val moon = YearlyChartEngine.computePeriodMoonTrajectory(currentTime, coordinates, selectedTimeframe)
                sun to moon
            }
        } else {
            null
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(
                topStart = 12.dp,
                topEnd = 12.dp,
                bottomStart = 5.dp,
                bottomEnd = 5.dp,
            ),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                val charts = listOf(
                    Charts.SunMoonCombo.Daily.Elevation,
                    Charts.SunMoonCombo.Daily.Trajectory,
                )
                ChartControlBar(
                    charts = charts,
                    selectedChart = selectedChartType,
                    onSelectedChartChange = { selectedChartType = it },
                    isApparentElevation = isApparentElevation,
                    onApparentElevationChange = { isApparentElevation = it },
                    selectedTimeframe = selectedTimeframe,
                    onTimeframeChange = { selectedTimeframe = it },
                )

                val bottomCornerRadius = 5.dp
                val clippedModifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f)
                    .clip(
                        RoundedCornerShape(
                            bottomStart = bottomCornerRadius,
                            bottomEnd = bottomCornerRadius,
                        ),
                    )

                if (selectedTimeframe != ChartTimeframe.DAILY) {
                    if (isTrajectory) {
                        PeriodTrajectoryChart(
                            sunData = periodTrajectoryPair?.first,
                            moonData = periodTrajectoryPair?.second,
                            currentSunAzimuth = currentSunAzimuth.toFloat(),
                            currentSunAltitude = currentSunAltitude.toFloat(),
                            currentMoonAzimuth = currentMoonAzimuth.toFloat(),
                            currentMoonAltitude = currentMoonAltitude.toFloat(),
                            isApparentElevation = isApparentElevation,
                            modifier = clippedModifier,
                        )
                    } else {
                        PeriodElevationChart(
                            primarySeries = periodElevationPair?.first,
                            secondarySeries = periodElevationPair?.second,
                            isPrimaryMoon = false,
                            horizonAltDeg = coordinates.sunApparentHorizonAlt.toFloat(),
                            isApparentElevation = isApparentElevation,
                            modifier = clippedModifier,
                        )
                    }
                } else if (sunChartArrays == null || moonChartArrays == null) {
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val primaryXValues = if (isTrajectory) {
                        sunChartArrays.xDataSets[Charts.Sun.Daily.Trajectory] ?: FloatArray(X_SIZE)
                    } else {
                        sunChartArrays.timeXValues
                    }

                    val secondaryXValues = if (isTrajectory) {
                        moonChartArrays.xDataSets[Charts.Moon.Daily.Trajectory] ?: FloatArray(X_SIZE)
                    } else {
                        moonChartArrays.timeXValues
                    }

                    val primaryYValues = when (selectedChartType) {
                        is Charts.SunMoonCombo.Daily.Elevation -> sunChartArrays.yDataSets[Charts.Sun.Daily.Elevation]
                        is Charts.SunMoonCombo.Daily.Trajectory -> sunChartArrays.yDataSets[Charts.Sun.Daily.Trajectory]
                        else -> sunChartArrays.yDataSets[selectedChartType]
                    } ?: FloatArray(X_SIZE)

                    val secondaryYValues = when (selectedChartType) {
                        is Charts.SunMoonCombo.Daily.Elevation -> moonChartArrays.yDataSets[Charts.Moon.Daily.Elevation]
                        is Charts.SunMoonCombo.Daily.Trajectory -> moonChartArrays.yDataSets[Charts.Moon.Daily.Trajectory]
                        else -> floatArrayOf()
                    } ?: FloatArray(X_SIZE)

                    DailyComboChart(
                        sunXValues = primaryXValues,
                        sunYValues = primaryYValues,
                        moonXValues = secondaryXValues,
                        moonYValues = secondaryYValues,
                        currentHour = currentHour,
                        liveHour = liveHour,
                        chartType = selectedChartType,
                        currentSunAzimuth = currentSunAzimuth.toFloat(),
                        currentSunAltitude = currentSunAltitude.toFloat(),
                        currentMoonAzimuth = currentMoonAzimuth.toFloat(),
                        currentMoonAltitude = currentMoonAltitude.toFloat(),
                        coordinates = coordinates,
                        isApparentElevation = isApparentElevation,
                        moonPhase = moonPhaseAppearance,
                        modifier = clippedModifier.padding(vertical = 0.dp)
                    )
                }
            }
        }
        ChartTelemetryRow(
            body = CelestialBodyTelemetry.SUN,
            altitude = currentSunAltitude,
            azimuth = currentSunAzimuth,
            phase = sunPhase,
            shape = RoundedCornerShape(5.dp),
        )
        ChartTelemetryRow(
            body = CelestialBodyTelemetry.MOON,
            altitude = currentMoonAltitude,
            azimuth = currentMoonAzimuth,
            phase = moonPhase,
            moonPhase = moonPhaseAppearance,
            shape = RoundedCornerShape(5.dp),
        )
        ComboDurationStrip(
            dayLength = dayLength,
            moonDuration = moonDuration,
            sunEvents = sunRiseSetEvents,
            moonEvents = moonRiseSetEvents,
            isMoonUpAllDay = isMoonUpAllDay,
        )
    }
}