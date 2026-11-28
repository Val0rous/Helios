package com.ephemeris.helios.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.ui.composables.cards.Alpenglow
import com.ephemeris.helios.ui.composables.cards.BlueHour
import com.ephemeris.helios.ui.composables.cards.ColorTemperature
import com.ephemeris.helios.ui.composables.cards.GoldenHour
import com.ephemeris.helios.ui.composables.cards.Illuminance
import com.ephemeris.helios.ui.composables.cards.LunarIllumination
import com.ephemeris.helios.ui.composables.cards.Night
import com.ephemeris.helios.ui.composables.cards.PhotoOpportunitiesCard
import com.ephemeris.helios.ui.composables.cards.PinkHour
import com.ephemeris.helios.ui.composables.cards.PlutoTime
import com.ephemeris.helios.ui.composables.cards.ShadowRatio
import com.ephemeris.helios.ui.composables.cards.SmallCardRow
import com.ephemeris.helios.ui.composables.cards.TwilightCard
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.viewmodels.PhotoViewModel
import com.ephemeris.helios.utils.datastore.ColorTempMode
import org.koin.androidx.compose.koinViewModel

@Composable
fun Photo(
    viewModel: PhotoViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return
    val sun = ui.sun
    val moon = ui.moon
    val moonPhase = MoonPhaseAppearance.from(moon.metrics, ui.coordinates)

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Spacer(modifier = Modifier.padding(top = 4.dp))
            PhotoOpportunitiesCard(
                sun = sun,
                moon = moon,
                coordinates = ui.coordinates,
                currentTime = ui.currentTime,
                atmosphericConditions = ui.atmosphericConditions,
                onJumpToHour = viewModel::jumpToDecimalHour,
            )
        }

        item {
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightFullBleed = true,
                forceSquare = true,
                leftCard = {
                    GoldenHour(
                        dawnLower = sun.events.dawnGoldenLower,
                        dawnUpper = sun.events.dawnGoldenUpper,
                        duskUpper = sun.events.duskGoldenUpper,
                        duskLower = sun.events.duskGoldenLower,
                        morningDuration = sun.durations.goldenHour.morning,
                        eveningDuration = sun.durations.goldenHour.evening,
                        currentTime = ui.currentTime,
                        phaseIntervals = sun.events.goldenIntervals,
                    )
                },
                rightCard = {
                    Alpenglow(
                        dawnLower = sun.events.dawnAlpenglowLower,
                        dawnUpper = sun.events.dawnAlpenglowUpper,
                        duskUpper = sun.events.duskAlpenglowUpper,
                        duskLower = sun.events.duskAlpenglowLower,
                        morningDuration = sun.durations.alpenglow.morning,
                        eveningDuration = sun.durations.alpenglow.evening,
                        currentTime = ui.currentTime,
                        phaseIntervals = sun.events.alpenglowIntervals,
                    )
                },
            )
        }

        item {
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightFullBleed = true,
                forceSquare = true,
                leftCard = {
                    PinkHour(
                        dawnLower = sun.events.dawnPinkLower,
                        dawnUpper = sun.events.dawnPinkUpper,
                        duskUpper = sun.events.duskPinkUpper,
                        duskLower = sun.events.duskPinkLower,
                        morningDuration = sun.durations.pinkHour.morning,
                        eveningDuration = sun.durations.pinkHour.evening,
                        currentTime = ui.currentTime,
                        phaseIntervals = sun.events.pinkIntervals,
                    )
                },
                rightCard = {
                    BlueHour(
                        dawnLower = sun.events.dawnBlueLower,
                        dawnUpper = sun.events.dawnBlueUpper,
                        duskUpper = sun.events.duskBlueUpper,
                        duskLower = sun.events.duskBlueLower,
                        morningDuration = sun.durations.blueHour.morning,
                        eveningDuration = sun.durations.blueHour.evening,
                        currentTime = ui.currentTime,
                        phaseIntervals = sun.events.blueIntervals,
                    )
                },
            )
        }

        item {
            TwilightCard(
                sunrise = sun.events.sunrise,
                sunset = sun.events.sunset,
                dawnCivil = sun.events.dawnCivil,
                duskCivil = sun.events.duskCivil,
                dawnNautical = sun.events.dawnNautical,
                duskNautical = sun.events.duskNautical,
                dawnAstronomical = sun.events.dawnAstronomical,
                duskAstronomical = sun.events.duskAstronomical,
                civilMorningDuration = sun.durations.civilTwilight.morning,
                civilEveningDuration = sun.durations.civilTwilight.evening,
                nauticalMorningDuration = sun.durations.nauticalTwilight.morning,
                nauticalEveningDuration = sun.durations.nauticalTwilight.evening,
                astroMorningDuration = sun.durations.astronomicalTwilight.morning,
                astroEveningDuration = sun.durations.astronomicalTwilight.evening,
                currentTime = ui.currentTime,
                civilIntervals = sun.events.civilIntervals,
                nauticalIntervals = sun.events.nauticalIntervals,
                astroIntervals = sun.events.astroIntervals,
            )
        }

        item {
            val (ctMinK, ctMaxK) = when (ui.colorTempMode) {
                ColorTempMode.DIRECT -> 1800f to 5800f
                ColorTempMode.GLOBAL -> 3500f to 14000f
                ColorTempMode.DIFFUSE -> 5500f to 14000f
            }
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightCircular = true,
                leftCard = {
                    ColorTemperature(
                        currentColorTemp = sun.metrics.colorTempFor(ui.colorTempMode),
                        peakColorTemp = sun.dailyPeakMetrics.colorTempFor(ui.colorTempMode),
                        minK = ctMinK,
                        maxK = ctMaxK,
                        modeLabel = ui.colorTempMode.label,
                        onToggleMode = viewModel::cycleColorTempMode,
                    )
                },
                rightCard = {
                    ShadowRatio(
                        currentShadowRatio = sun.metrics.shadowRatio,
                        peakShadowRatio = sun.dailyPeakMetrics.shadowRatio,
                    )
                },
            )
        }

        item {
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightFullBleed = true,
                forceSquare = true,
                leftCard = {
                    Illuminance(
                        currentIlluminance = sun.metrics.illuminanceFor(ui.illuminanceMode),
                        peakIlluminance = sun.dailyPeakMetrics.illuminanceFor(ui.illuminanceMode),
                        mode = ui.illuminanceMode,
                        onToggleMode = viewModel::cycleIlluminanceMode,
                    )
                },
                rightCard = {
                    Night(
                        durationHours = sun.durations.night.total,
                        midnightTime = sun.events.solarMidnight,
                        midnightAzimuth = sun.events.solarMidnightAzimuth,
                        midnightAltitude = sun.events.solarMidnightAltitude,
                        midnightEvents = sun.events.solarMidnights,
                        coordinates = ui.coordinates,
                        currentTime = ui.currentTime,
                        currentAltitude = sun.position.altitude,
                        onMidnightClick = if (sun.events.solarMidnights.isNotEmpty()) {
                            viewModel::jumpToSolarMidnight
                        } else {
                            null
                        },
                    )
                },
            )
        }

        item {
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                rightCircular = true,
                forceSquare = true,
                leftCard = {
                    PlutoTime(
                        dawnLower = sun.events.dawnPlutoLower,
                        dawnUpper = sun.events.dawnPlutoUpper,
                        duskUpper = sun.events.duskPlutoUpper,
                        duskLower = sun.events.duskPlutoLower,
                        morningDuration = sun.durations.plutoTime.morning,
                        eveningDuration = sun.durations.plutoTime.evening,
                        currentTime = ui.currentTime,
                        phaseIntervals = sun.events.plutoIntervals,
                    )
                },
                rightCard = {
                    LunarIllumination(
                        illuminationPercent = moon.metrics.illuminationPercent,
                        phase = moon.metrics.phase,
                        ageDays = moon.metrics.ageDays,
                        moonPhase = moonPhase,
                    )
                },
            )
        }

        item {
            Spacer(modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}
