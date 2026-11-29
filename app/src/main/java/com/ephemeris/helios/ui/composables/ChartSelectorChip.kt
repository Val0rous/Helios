package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ChartTimeframe

@Composable
private fun chartControlLabelStyle() = MaterialTheme.typography.labelLarge.copy(
    fontSize = 13.sp,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChartControlBar(
    charts: List<Charts>,
    selectedChart: Charts,
    onSelectedChartChange: (Charts) -> Unit,
    isApparentElevation: Boolean,
    onApparentElevationChange: (Boolean) -> Unit,
    selectedTimeframe: ChartTimeframe,
    onTimeframeChange: (ChartTimeframe) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelStyle = chartControlLabelStyle()
    val buttonColors = ToggleButtonDefaults.colors(
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    val buttonBorder = ButtonDefaults.outlinedButtonBorder()

    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        // Left: Elevation / Trajectory segmented buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            charts.forEachIndexed { index, chart ->
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    charts.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ChartSelectorChip(
                    chartType = chart,
                    isSelected = chart == selectedChart,
                    onSelectedChartTypeChange = onSelectedChartChange,
                    shapes = shapes,
                )
            }
        }

        // Center: sin / lin projection toggle matching exact typography & pill silhouette
        OutlinedToggleButton(
            checked = isApparentElevation,
            onCheckedChange = onApparentElevationChange,
            shapes = ToggleButtonShapes(
                shape = CircleShape,
                pressedShape = CircleShape,
                checkedShape = CircleShape,
            ),
            border = buttonBorder,
            colors = buttonColors,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier
                .height(32.dp)
                .widthIn(min = 50.dp),
        ) {
            Text(
                text = if (isApparentElevation) "sin" else "lin",
                style = labelStyle,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }

        // Right: D / M / Y timeframe segmented buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChartTimeframe.entries.forEachIndexed { index, tf ->
                OutlinedToggleButton(
                    checked = tf == selectedTimeframe,
                    onCheckedChange = { onTimeframeChange(tf) },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        ChartTimeframe.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    border = buttonBorder,
                    colors = buttonColors,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(32.dp),
                ) {
                    Text(
                        text = tf.shortLabel,
                        style = labelStyle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChartSelectorChip(
    chartType: Charts,
    isSelected: Boolean,
    onSelectedChartTypeChange: (Charts) -> Unit,
    shapes: ToggleButtonShapes,
) {
    val iconModifier = Modifier.size(16.dp)
    OutlinedToggleButton(
        checked = isSelected,
        onCheckedChange = { onSelectedChartTypeChange(chartType) },
        shapes = shapes,
        border = ButtonDefaults.outlinedButtonBorder(),
        colors = ToggleButtonDefaults.colors(
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp),
    ) {
        Icon(
            painter = painterResource(id = if (isSelected) chartType.filledIcon else chartType.icon),
            contentDescription = null,
            modifier = iconModifier,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = stringResource(chartType.label),
            style = chartControlLabelStyle(),
            maxLines = 1,
            softWrap = false,
        )
    }
}
