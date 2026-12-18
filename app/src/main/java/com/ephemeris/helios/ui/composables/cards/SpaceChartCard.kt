package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.composables.charts.DailyBodySeries
import com.ephemeris.helios.ui.composables.charts.DailyChart
import com.ephemeris.helios.ui.composables.charts.PeriodElevationChart
import com.ephemeris.helios.ui.composables.charts.PeriodElevationSeries
import com.ephemeris.helios.ui.composables.charts.PeriodTrajectoryChart
import com.ephemeris.helios.ui.composables.charts.PeriodTrajectorySeries
import com.ephemeris.helios.ui.composables.charts.drawMilkyWayElevationBackground
import com.ephemeris.helios.ui.composables.charts.drawMilkyWayPeriodElevationBackground
import com.ephemeris.helios.ui.composables.charts.drawMilkyWayTrajectoryBackground
import com.ephemeris.helios.ui.composables.charts.drawPlanetIcon
import com.ephemeris.helios.ui.composables.charts.planetChartColor
import com.ephemeris.helios.ui.theme.CardCornerRadius
import com.ephemeris.helios.ui.viewmodels.PlanetRowUi
import com.ephemeris.helios.ui.viewmodels.SpaceDailyCurves
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ChartTimeframe
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PeriodTrajectoryData
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import com.ephemeris.helios.utils.calc.TrajectoryCurve
import com.ephemeris.helios.utils.calc.YearlyChartEngine
import com.ephemeris.helios.utils.charts.IS_APPARENT_ELEVATION_DEFAULT
import com.ephemeris.helios.utils.charts.toDecimalHour
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import kotlin.math.min

/**
 * Space celestial chart card displaying all 5 naked-eye planets (with procedural planet icons)
 * over a realistic, live-rotating Milky Way background band across Daily, Monthly, and Yearly
 * Elevation & Trajectory modes.
 */
@Composable
fun SpaceChartCard(
    currentTime: ZonedDateTime,
    coordinates: Coordinates,
    milkyWayArch: MilkyWayEphemeris.ArchGeometry,
    planets: List<PlanetRowUi>,
    dailyCurves: SpaceDailyCurves?,
    modifier: Modifier = Modifier,
) {
    var selectedChartType by rememberSaveable { mutableStateOf<Charts>(Charts.Space.Daily.Elevation) }
    var selectedTimeframe by rememberSaveable { mutableStateOf(ChartTimeframe.DAILY) }
    var isApparentElevation by rememberSaveable { mutableStateOf(IS_APPARENT_ELEVATION_DEFAULT) }

    val currentHour = currentTime.toDecimalHour()
    val isTrajectory = selectedChartType is Charts.Space.Daily.Trajectory
    val surfaceColor = MaterialTheme.colorScheme.surface
    val horizonAltDeg = (PlanetaryEphemeris.ALT_RISE_SET - coordinates.horizonDipDeg).toFloat()

    val periodElevationData by produceState<YearlyChartEngine.PeriodSpaceElevationData?>(
        initialValue = null,
        selectedTimeframe,
        isTrajectory,
        currentTime.toLocalDate(),
        currentTime.zone,
        coordinates,
    ) {
        value = if (selectedTimeframe != ChartTimeframe.DAILY && !isTrajectory) {
            withContext(Dispatchers.Default) {
                YearlyChartEngine.computePeriodSpaceElevations(currentTime, coordinates, selectedTimeframe)
            }
        } else {
            null
        }
    }

    val periodTrajectoryData by produceState<YearlyChartEngine.PeriodSpaceTrajectoryData?>(
        initialValue = null,
        selectedTimeframe,
        isTrajectory,
        currentTime.toLocalDate(),
        currentTime.zone,
        coordinates,
    ) {
        value = if (selectedTimeframe != ChartTimeframe.DAILY && isTrajectory) {
            withContext(Dispatchers.Default) {
                YearlyChartEngine.computePeriodSpaceTrajectories(currentTime, coordinates, selectedTimeframe)
            }
        } else {
            null
        }
    }

    val saturnRingTilt = remember(planets) {
        planets.firstOrNull { it.planet == PlanetaryEphemeris.Planet.SATURN }
            ?.position?.saturnRingTiltDeg?.toFloat() ?: 22f
    }

    CelestialChartCard(
        charts = Charts.Space.Daily.entries,
        selectedChart = selectedChartType,
        onSelectedChartChange = { selectedChartType = it },
        isApparentElevation = isApparentElevation,
        onApparentElevationChange = { isApparentElevation = it },
        selectedTimeframe = selectedTimeframe,
        onTimeframeChange = { selectedTimeframe = it },
        topCornerRadius = CardCornerRadius,
        bottomCornerRadius = CardCornerRadius,
        modifier = modifier.padding(horizontal = 16.dp),
    ) { chartModifier ->
        when {
            selectedTimeframe != ChartTimeframe.DAILY && !isTrajectory -> {
                val data = periodElevationData
                if (data == null) {
                    Box(modifier = chartModifier, contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val seriesList = remember(data, saturnRingTilt) {
                        PlanetaryEphemeris.Planet.entries.mapNotNull { planet ->
                            val metricSeries = data.planetSeries[planet] ?: return@mapNotNull null
                            val color = planetChartColor(planet)
                            PeriodElevationSeries(
                                series = metricSeries,
                                strokeColor = color,
                                fillTopColor = null,
                                strokeWidthDp = 1.85f,
                                drawIcon = { iconSize, isBelow ->
                                    drawPlanetIcon(
                                        planet = planet,
                                        iconSize = iconSize,
                                        isBelow = isBelow,
                                        saturnRingTiltDeg = saturnRingTilt,
                                    )
                                },
                            )
                        }
                    }
                    val minAlt = remember(data) {
                        var m = -23.44f
                        for (s in data.planetSeries.values) {
                            for (v in s.yValues) {
                                if (v.isFinite()) m = min(m, v - 5f)
                            }
                        }
                        if (data.milkyWayPeakSeries.currentY.isFinite()) {
                            m = min(m, data.milkyWayPeakSeries.currentY - 5f)
                        }
                        m.coerceIn(-90f, -23.44f)
                    }
                    PeriodElevationChart(
                        seriesList = seriesList,
                        horizonAltDeg = horizonAltDeg,
                        isApparentElevation = isApparentElevation,
                        minDegOverride = minAlt,
                        backgroundUnderlay = { scope ->
                            drawMilkyWayPeriodElevationBackground(
                                xValues = data.milkyWayPeakSeries.xValues,
                                yValues = data.milkyWayPeakSeries.yValues,
                                darkSkyWeights = data.milkyWayDarkSkyFraction,
                                surfaceColor = surfaceColor,
                                zeroYPixel = scope.zeroYPixel,
                                mapX = scope.mapX,
                                mapY = scope.mapYDeg,
                            )
                        },
                        modifier = chartModifier,
                    )
                }
            }

            selectedTimeframe != ChartTimeframe.DAILY && isTrajectory -> {
                val data = periodTrajectoryData
                if (data == null) {
                    Box(modifier = chartModifier, contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val planetRowByEnum = remember(planets) { planets.associateBy { it.planet } }
                    val seriesList = remember(data, planetRowByEnum, saturnRingTilt) {
                        PlanetaryEphemeris.Planet.entries.mapNotNull { planet ->
                            val traj = data.planetTrajectories[planet] ?: return@mapNotNull null
                            val color = planetChartColor(planet)
                            val row = planetRowByEnum[planet]
                            PeriodTrajectorySeries(
                                data = traj,
                                bandColor = color.copy(alpha = 0.06f),
                                extremeColor = color.copy(alpha = 0.28f),
                                equinoxColor = color.copy(alpha = 0.18f),
                                todayColor = color,
                                currentAzimuth = row?.position?.azimuth?.toFloat(),
                                currentAltitude = row?.position?.altitude?.toFloat(),
                                showBand = false,
                                showExtremeLines = false,
                                showApexLabels = false,
                                todayStrokeWidthDp = 1.9f,
                                drawIcon = { iconSize, isBelow ->
                                    drawPlanetIcon(
                                        planet = planet,
                                        iconSize = iconSize,
                                        isBelow = isBelow,
                                        saturnRingTiltDeg = saturnRingTilt,
                                    )
                                },
                            )
                        }
                    }
                    // Shared translucent Ecliptic corridor across the Month/Year (clean, uncluttered)
                    val sharedEclipticBand = remember(data, coordinates, horizonAltDeg) {
                        val emptyCurve = TrajectoryCurve("", floatArrayOf(), floatArrayOf())
                        PeriodTrajectoryData(
                            highExtreme = emptyCurve,
                            lowExtreme = emptyCurve,
                            middleCurve = null,
                            todayCurve = emptyCurve,
                            shiftToNorthCenter = data.shiftToNorthCenter,
                            horizonAltDeg = horizonAltDeg,
                            latitudeDeg = coordinates.latitude.toFloat(),
                            minDeclinationDeg = data.eclipticMinDecDeg,
                            maxDeclinationDeg = data.eclipticMaxDecDeg,
                        )
                    }
                    val bandTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)

                    PeriodTrajectoryChart(
                        seriesList = seriesList,
                        isApparentElevation = isApparentElevation,
                        sharedBandData = sharedEclipticBand,
                        sharedBandColor = bandTint,
                        backgroundUnderlay = { scope ->
                            drawMilkyWayTrajectoryBackground(
                                arch = milkyWayArch,
                                surfaceColor = surfaceColor,
                                zeroYPixel = scope.zeroYPixel,
                                shiftAz = scope.shiftAz,
                                mapX = scope.mapX,
                                mapY = scope.mapYDeg,
                            )
                        },
                        modifier = chartModifier,
                    )
                }
            }

            dailyCurves == null -> {
                Box(modifier = chartModifier, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            else -> {
                val dailySeries = remember(dailyCurves, planets, isTrajectory, horizonAltDeg, saturnRingTilt) {
                    planets.mapNotNull { row ->
                        val curve = dailyCurves.planetCurves[row.planet] ?: return@mapNotNull null
                        val color = planetChartColor(row.planet)
                        DailyBodySeries(
                            id = row.planet.name,
                            xValues = if (isTrajectory) curve.azimuths else curve.timeHours,
                            yValues = curve.altitudes,
                            currentAzimuth = row.position.azimuth.toFloat(),
                            currentAltitude = row.position.altitude.toFloat(),
                            horizonAltDeg = horizonAltDeg,
                            strokeColor = color,
                            iconScale = if (row.planet == PlanetaryEphemeris.Planet.SATURN) 1.05f else 0.90f,
                            drawIcon = { iconSize, isBelow ->
                                drawPlanetIcon(
                                    planet = row.planet,
                                    iconSize = iconSize,
                                    isBelow = isBelow,
                                    saturnRingTiltDeg = saturnRingTilt,
                                )
                            },
                        )
                    }
                }

                DailyChart(
                    series = dailySeries,
                    chartType = selectedChartType,
                    currentHour = currentHour,
                    liveHour = currentHour,
                    coordinates = coordinates,
                    isApparentElevation = isApparentElevation,
                    backgroundUnderlay = { scope ->
                        if (isTrajectory) {
                            drawMilkyWayTrajectoryBackground(
                                arch = milkyWayArch,
                                surfaceColor = surfaceColor,
                                zeroYPixel = scope.zeroYPixel,
                                shiftAz = scope.shiftAz,
                                mapX = scope.mapX,
                                mapY = scope.mapYDeg,
                            )
                        } else {
                            drawMilkyWayElevationBackground(
                                dailyCurve = dailyCurves.milkyWayCurve,
                                arch = milkyWayArch,
                                currentHour = currentHour,
                                surfaceColor = surfaceColor,
                                zeroYPixel = scope.zeroYPixel,
                                mapX = scope.mapX,
                                mapY = scope.mapYDeg,
                            )
                        }
                    },
                    modifier = chartModifier,
                )
            }
        }
    }
}
