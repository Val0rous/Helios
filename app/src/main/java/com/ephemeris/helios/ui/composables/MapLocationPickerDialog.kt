package com.ephemeris.helios.ui.composables

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ephemeris.helios.ui.composables.entries.MetricModePill
import com.ephemeris.helios.ui.composables.maps.PolarAzimuthalMap
import com.ephemeris.helios.ui.composables.maps.PolarProjectionMath
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.utils.datastore.CoordinateFormat
import com.ephemeris.helios.utils.formatDecimalDegrees
import com.ephemeris.helios.utils.formatLatitude
import com.ephemeris.helios.utils.formatLongitude
import com.ephemeris.helios.utils.location.Coordinates
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun MapLocationPickerDialog(
    initialCoordinates: Coordinates,
    coordinateFormat: CoordinateFormat,
    onToggleCoordinateFormat: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (latitude: Double, longitude: Double) -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val locale = LocalLocale.current.platformLocale
    val scope = rememberCoroutineScope()

    var pickedLat by remember { mutableDoubleStateOf(initialCoordinates.latitude) }
    var pickedLon by remember { mutableDoubleStateOf(initialCoordinates.longitude) }
    var useSatellite by remember { mutableStateOf(false) }

    val isPolar = PolarProjectionMath.isPolarLatitude(pickedLat)
    var isGoogleMapMounted by remember { mutableStateOf(!isPolar) }
    LaunchedEffect(Unit) {
        if (!isGoogleMapMounted) {
            delay(180.milliseconds)
            isGoogleMapMounted = true
        }
    }
    val polarAlpha by animateFloatAsState(
        targetValue = if (isPolar) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "pickerPolarAlpha",
    )

    val initialClamped = remember(initialCoordinates.latitude, initialCoordinates.longitude) {
        LatLng(initialCoordinates.latitude.coerceIn(-84.9, 84.9), initialCoordinates.longitude)
    }
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initialClamped, 13f)
    }

    LaunchedEffect(cameraPositionState.position.target, isPolar) {
        if (!isPolar) {
            val target = cameraPositionState.position.target
            pickedLat = target.latitude
            pickedLon = PolarProjectionMath.normalizeLongitude(target.longitude)
        }
    }

    val hasMovedFromInitial = abs(pickedLat - initialCoordinates.latitude) > 1e-4 ||
        abs(PolarProjectionMath.normalizeLongitude(pickedLon - initialCoordinates.longitude)) > 1e-4

    val pinLift by animateDpAsState(
        targetValue = if (cameraPositionState.isMoving && !isPolar) (-8).dp else 0.dp,
        animationSpec = tween(durationMillis = 140),
        label = "pickerPinLift",
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f)
                .widthIn(max = 560.dp)
                .heightIn(max = 780.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 14.dp, bottom = 18.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Choose Location",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Pan or tap the map to position the pin",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close map picker",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Interactive Map Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isGoogleMapMounted) {
                        GoogleMap(
                            modifier = Modifier.fillMaxSize(),
                            cameraPositionState = cameraPositionState,
                            properties = MapProperties(
                                mapType = if (useSatellite) MapType.HYBRID else MapType.NORMAL,
                            ),
                            uiSettings = MapUiSettings(
                                compassEnabled = false,
                                mapToolbarEnabled = false,
                                myLocationButtonEnabled = false,
                                scrollGesturesEnabled = !isPolar,
                                tiltGesturesEnabled = false,
                                rotationGesturesEnabled = !isPolar,
                                zoomControlsEnabled = false,
                                zoomGesturesEnabled = !isPolar,
                            ),
                            googleMapOptionsFactory = {
                                GoogleMapOptions().mapColorScheme(
                                    if (isDark) MapColorScheme.DARK else MapColorScheme.LIGHT,
                                )
                            },
                            onMapClick = { tapped ->
                                if (!isPolar) {
                                    scope.launch {
                                        cameraPositionState.animate(
                                            update = CameraUpdateFactory.newLatLng(tapped),
                                            durationMs = 260,
                                        )
                                    }
                                }
                            },
                        )
                    }

                    if (isPolar || polarAlpha > 0.001f) {
                        PolarAzimuthalMap(
                            latitude = pickedLat,
                            longitude = pickedLon,
                            interactive = isPolar,
                            showCenterPin = false,
                            onCenterSettled = { lat, lon ->
                                pickedLat = lat
                                pickedLon = PolarProjectionMath.normalizeLongitude(lon)
                                if (!PolarProjectionMath.isPolarLatitude(lat) && isGoogleMapMounted) {
                                    cameraPositionState.position = CameraPosition.fromLatLngZoom(
                                        LatLng(lat.coerceIn(-84.9, 84.9), pickedLon),
                                        11f,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = polarAlpha },
                        )
                    }

                    // Fixed Center Target Reticle + Animated Pin
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val pinStrokeColor = if (useSatellite || isDark) Color.Black.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.92f)
                    Box(
                        modifier = Modifier.align(Alignment.Center),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Exact target crosshair dot at the center pixel
                        Canvas(modifier = Modifier.size(22.dp)) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            drawCircle(
                                color = pinStrokeColor,
                                radius = 7.dp.toPx(),
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                            drawCircle(
                                color = primaryColor,
                                radius = 3.5.dp.toPx(),
                                center = center,
                            )
                        }
                        // Pin positioned so its bottom tip rests directly on the center dot
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier
                                .size(40.dp)
                                .offset(y = (-20).dp + pinLift),
                        )
                    }

                    // Floating top-end controls: Map type toggle + Recenter
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedVisibility(
                            visible = hasMovedFromInitial,
                            enter = fadeIn(tween(150)),
                            exit = fadeOut(tween(120)),
                        ) {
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
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        pickedLat = initialCoordinates.latitude
                                        pickedLon = initialCoordinates.longitude
                                        if (!PolarProjectionMath.isPolarLatitude(initialCoordinates.latitude)) {
                                            scope.launch {
                                                cameraPositionState.animate(
                                                    update = CameraUpdateFactory.newLatLngZoom(
                                                        initialClamped,
                                                        13f,
                                                    ),
                                                    durationMs = 280,
                                                )
                                            }
                                        }
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Reset to current location",
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }

                        if (!isPolar) {
                            val chipContainer = if (useSatellite) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                            }
                            val chipContent = if (useSatellite) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            Surface(
                                shape = CircleShape,
                                color = chipContainer,
                                contentColor = chipContent,
                                border = BorderStroke(
                                    1.dp,
                                    if (useSatellite) {
                                        chipContent.copy(alpha = 0.35f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    },
                                ),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { useSatellite = !useSatellite },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = if (useSatellite) "Map" else "Satellite",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Live Coordinate Readout Bar
                val useDmsFormat = coordinateFormat == CoordinateFormat.DMS
                val latText = if (useDmsFormat) {
                    pickedLat.formatLatitude()
                } else {
                    pickedLat.formatDecimalDegrees(decimals = 5, locale = locale)
                }
                val lonText = if (useDmsFormat) {
                    pickedLon.formatLongitude()
                } else {
                    pickedLon.formatDecimalDegrees(decimals = 5, locale = locale)
                }
                val valueStyle = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                )

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Latitude",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = latText,
                                style = valueStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        VerticalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Longitude",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = lonText,
                                style = valueStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        MetricModePill(
                            label = coordinateFormat.label,
                            onClick = onToggleCoordinateFormat,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Action buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onConfirm(pickedLat, pickedLon) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Set Location")
                    }
                }
            }
        }
    }
}
