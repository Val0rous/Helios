package com.ephemeris.helios.ui.composables.maps

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.maps.android.compose.MapType as GoogleMapsType

enum class GoogleMapLayer(
    val label: String,
    val googleMapType: GoogleMapsType,
    val icon: ImageVector,
) {
    DEFAULT("Map", GoogleMapsType.NORMAL, Icons.Rounded.Map),
    SATELLITE("Satellite", GoogleMapsType.HYBRID, Icons.Rounded.SatelliteAlt),
    TERRAIN("Terrain", GoogleMapsType.TERRAIN, Icons.Rounded.Terrain),
}

@Composable
fun MapLayerChipButton(
    selectedLayer: GoogleMapLayer,
    onSelectLayer: (GoogleMapLayer) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val isAlternateLayer = selectedLayer != GoogleMapLayer.DEFAULT

    val chipContainer by animateColorAsState(
        targetValue = if (isAlternateLayer) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        },
        label = "mapLayerChipContainer",
    )
    val chipContent by animateColorAsState(
        targetValue = if (isAlternateLayer) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        label = "mapLayerChipContent",
    )

    Box(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = chipContainer,
            contentColor = chipContent,
            border = BorderStroke(
                1.dp,
                if (isAlternateLayer) {
                    chipContent.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                },
            ),
            shadowElevation = 2.dp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Select map layer",
                ) { expanded = true },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = selectedLayer.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        MapLayerDropdownMenu(
            expanded = expanded,
            selectedLayer = selectedLayer,
            onSelectLayer = { layer ->
                expanded = false
                onSelectLayer(layer)
            },
            onDismiss = { expanded = false },
        )
    }
}

/**
 * Floating map layer FAB matching Helios's circular map controls ([FloatingCompassCalibrateButton]
 * and [com.ephemeris.helios.ui.composables.FloatingGpsButton]).
 */
@Composable
fun FloatingMapLayerButton(
    selectedLayer: GoogleMapLayer,
    onSelectLayer: (GoogleMapLayer) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val isAlternateLayer = selectedLayer != GoogleMapLayer.DEFAULT

    val containerColor by animateColorAsState(
        targetValue = if (isAlternateLayer) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "mapLayerFabContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isAlternateLayer) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        label = "mapLayerFabContent",
    )

    Box(
        modifier = modifier.minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(
                width = 1.dp,
                color = if (isAlternateLayer) {
                    contentColor.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                },
            ),
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.size(52.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Map layer: ${selectedLayer.label}",
                    ) { expanded = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = "Map layer: ${selectedLayer.label}",
                )
            }
        }

        MapLayerDropdownMenu(
            expanded = expanded,
            selectedLayer = selectedLayer,
            onSelectLayer = { layer ->
                expanded = false
                onSelectLayer(layer)
            },
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun MapLayerDropdownMenu(
    expanded: Boolean,
    selectedLayer: GoogleMapLayer,
    onSelectLayer: (GoogleMapLayer) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        GoogleMapLayer.entries.forEach { layer ->
            val isSelected = layer == selectedLayer
            DropdownMenuItem(
                text = {
                    Text(
                        text = layer.label,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = layer.icon,
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    null
                },
                onClick = { onSelectLayer(layer) },
            )
        }
    }
}
