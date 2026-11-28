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
import com.ephemeris.helios.ui.composables.cards.CameraSettingsCalculatorCard
import com.ephemeris.helios.ui.composables.cards.PhotoOpportunitiesCard
import com.ephemeris.helios.ui.viewmodels.PhotoViewModel
import org.koin.androidx.compose.koinViewModel

@Composable
fun Photo(
    viewModel: PhotoViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ui = state ?: return

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Spacer(modifier = Modifier.padding(top = 4.dp))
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

        item {
            CameraSettingsCalculatorCard(
                sun = ui.sun,
                moon = ui.moon,
                coordinates = ui.coordinates,
                atmosphericConditions = ui.atmosphericConditions,
            )
        }

        item {
            Spacer(modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}
