package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared Material 3 Expressive connected segmented button row matching Helios's chart controls
 * and Exposure selector bars.
 */
@Composable
fun <T> HeliosSegmentedButtonRow(
    items: List<T>,
    selectedItem: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = true,
    minHeight: Dp = 36.dp,
    minSegmentWidth: Dp = 40.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    itemContent: @Composable (item: T, selected: Boolean) -> Unit,
) {
    val buttonColors = ToggleButtonDefaults.colors(
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    val buttonBorder = ButtonDefaults.outlinedButtonBorder()

    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (equalWidth) modifier.fillMaxWidth() else modifier,
        ) {
            items.forEachIndexed { index, item ->
                val selected = item == selectedItem
                val shapes = when {
                    items.size == 1 -> ToggleButtonShapes(
                        shape = CircleShape,
                        pressedShape = CircleShape,
                        checkedShape = CircleShape,
                    )
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                OutlinedToggleButton(
                    checked = selected,
                    onCheckedChange = { onSelect(item) },
                    shapes = shapes,
                    border = buttonBorder,
                    colors = buttonColors,
                    contentPadding = contentPadding,
                    modifier = if (equalWidth) {
                        Modifier
                            .weight(1f)
                            .heightIn(min = minHeight)
                    } else {
                        Modifier.defaultMinSize(minWidth = minSegmentWidth, minHeight = minHeight)
                    },
                ) {
                    itemContent(item, selected)
                }
            }
        }
    }
}
