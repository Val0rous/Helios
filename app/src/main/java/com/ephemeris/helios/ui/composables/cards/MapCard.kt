package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.composables.maps.PolarAzimuthalMap
import com.ephemeris.helios.ui.composables.maps.PolarProjectionMath
import com.ephemeris.helios.utils.location.Coordinates
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState

@Composable
fun MapCard(
    location: Coordinates,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    val effectiveIsDarkTheme = isSystemInDarkTheme()
    val isPolar = PolarProjectionMath.isPolarLatitude(location.latitude)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .height(218.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isPolar) {
            PolarAzimuthalMap(
                latitude = location.latitude,
                longitude = location.longitude,
                interactive = false,
                showCenterPin = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val coordinates = LatLng(location.latitude, location.longitude)
            val cameraPositionState = rememberCameraPositionState {
                position = CameraPosition.fromLatLngZoom(coordinates, 15f)
            }
            val markerState = remember { MarkerState(position = coordinates) }

            LaunchedEffect(location.latitude, location.longitude) {
                val target = LatLng(location.latitude, location.longitude)
                markerState.position = target
                cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 15f)
            }

            GoogleMap(
                modifier = Modifier.fillMaxWidth(),
                cameraPositionState = cameraPositionState,
                uiSettings = MapUiSettings(
                    compassEnabled = false,
                    mapToolbarEnabled = false,
                    myLocationButtonEnabled = false,
                    scrollGesturesEnabled = false,
                    tiltGesturesEnabled = false,
                    rotationGesturesEnabled = false,
                    zoomControlsEnabled = false,
                    zoomGesturesEnabled = false,
                ),
                googleMapOptionsFactory = {
                    GoogleMapOptions()
                        .mapColorScheme(
                            if (effectiveIsDarkTheme) {
                                MapColorScheme.DARK
                            } else {
                                MapColorScheme.LIGHT
                            },
                        )
                },
            ) {
                Marker(
                    state = markerState,
                    title = "",
                    snippet = "Latitude: ${location.latitude}, Longitude: ${location.longitude}",
                )
            }
        }
    }
}