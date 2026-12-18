package com.ephemeris.helios.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.CameraSettingsCalculatorCard
import com.ephemeris.helios.ui.composables.cards.CelestialBodyTelemetry
import com.ephemeris.helios.ui.composables.cards.PhotoOpportunitiesCard
import com.ephemeris.helios.ui.composables.cards.PinnedCompactTelemetryHeader
import com.ephemeris.helios.ui.viewmodels.PhotoViewModel
import org.koin.androidx.compose.koinViewModel

@Composable
fun Photo(
    viewModel: PhotoViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return

    Column(modifier = Modifier.fillMaxSize()) {
        // Always-collapsed compact Sun telemetry recap row directly below TopBar
        PinnedCompactTelemetryHeader(
            currentAltitude = ui.sun.altitude,
            currentAzimuth = ui.sun.azimuth,
            body = CelestialBodyTelemetry.SUN,
            phase = ui.sun.phase,
            horizonAltitude = ui.coordinates.sunApparentHorizonAlt,
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(
                top = 10.dp,
                bottom = 12.dp + LocalBottomDockHeight.current,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            item(key = "photo_opportunities") {
                PhotoOpportunitiesCard(
                    sun = ui.sun,
                    moon = ui.moon,
                    astronomy = ui.astronomy,
                    coordinates = ui.coordinates,
                    currentTime = ui.currentTime,
                    atmosphericConditions = ui.atmosphericConditions,
                    onJumpToHour = viewModel::jumpToDecimalHour,
                )
            }

            item(key = "photo_camera_calculator") {
                CameraSettingsCalculatorCard(
                    sun = ui.sun,
                    moon = ui.moon,
                    coordinates = ui.coordinates,
                    atmosphericConditions = ui.atmosphericConditions,
                )
            }
        }
    }
}
