package com.ephemeris.helios.ui.composables.cards

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.composables.maps.GoogleMapLayer
import com.ephemeris.helios.ui.composables.maps.PolarAzimuthalMap
import com.ephemeris.helios.ui.composables.maps.PolarProjectionMath
import com.ephemeris.helios.utils.location.Coordinates
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.delay

@Composable
fun MapCard(
    location: Coordinates,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    mapLayer: GoogleMapLayer = GoogleMapLayer.DEFAULT,
    onClick: (() -> Unit)? = null,
) {
    val effectiveIsDarkTheme = isSystemInDarkTheme()
    val isPolar = PolarProjectionMath.isPolarLatitude(location.latitude)
    var isGoogleMapMounted by remember { mutableStateOf(!isPolar) }
    LaunchedEffect(Unit) {
        if (!isGoogleMapMounted) {
            delay(180)
            isGoogleMapMounted = true
        }
    }
    val polarAlpha by animateFloatAsState(
        targetValue = if (isPolar) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "mapCardPolarAlpha",
    )

    val clampedTarget = LatLng(location.latitude.coerceIn(-84.9, 84.9), location.longitude)
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(clampedTarget, 15f)
    }
    val markerState = remember { MarkerState(position = clampedTarget) }

    LaunchedEffect(location.latitude, location.longitude, isGoogleMapMounted) {
        if (!isGoogleMapMounted || isPolar) return@LaunchedEffect
        val target = LatLng(location.latitude, location.longitude)
        markerState.position = target
        cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 15f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .height(218.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isGoogleMapMounted) {
            GoogleMap(
                modifier = Modifier.fillMaxWidth(),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(
                    mapType = mapLayer.googleMapType,
                ),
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

        if (isPolar || polarAlpha > 0.001f) {
            PolarAzimuthalMap(
                latitude = location.latitude,
                longitude = location.longitude,
                interactive = false,
                showCenterPin = true,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = polarAlpha },
            )
        }

        if (onClick != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                ),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PinDrop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Pick on map",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Choose location on map",
                        onClick = onClick,
                    ),
            )
        }
    }
}