package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ChartTimeframe

@Composable
private fun chartControlLabelStyle() = MaterialTheme.typography.labelLarge.copy(
    fontSize = 12.5.sp,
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
    horizontalPadding: Dp = 12.dp,
    topPadding: Dp = 12.dp,
    bottomPadding: Dp = 8.dp,
) {
    val labelStyle = chartControlLabelStyle()
    val buttonColors = ToggleButtonDefaults.colors(
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    val buttonBorder = ButtonDefaults.outlinedButtonBorder()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = topPadding,
                bottom = bottomPadding,
            ),
    ) {
        val isCompactWidth = maxWidth < 332.dp
        val chipHorizontalPadding = if (isCompactWidth) 7.dp else 11.dp
        val chipIconSpacing = if (isCompactWidth) 3.dp else 4.dp
        val projectionHorizontalPadding = if (isCompactWidth) 7.5.dp else 10.dp
        val projectionMinWidth = if (isCompactWidth) 32.dp else 38.dp
        val timeframeHorizontalPadding = if (isCompactWidth) 8.dp else 10.dp
        val timeframeMinWidth = if (isCompactWidth) 48.dp else 54.dp

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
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
                        horizontalPadding = chipHorizontalPadding,
                        iconSpacing = chipIconSpacing,
                    )
                }
            }

            // Center: sin / lin projection segmented buttons.
            // Disable Material's 48.dp horizontal minimum interactive padding on these narrow
            // segments so `ConnectedSpaceBetween` (2.dp) stays tight without crowding phones.
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedToggleButton(
                        checked = isApparentElevation,
                        onCheckedChange = { if (it) onApparentElevationChange(true) },
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        border = buttonBorder,
                        colors = buttonColors,
                        contentPadding = PaddingValues(horizontal = projectionHorizontalPadding, vertical = 0.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .widthIn(min = projectionMinWidth),
                    ) {
                        Text(
                            text = "sin",
                            style = labelStyle,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedToggleButton(
                        checked = !isApparentElevation,
                        onCheckedChange = { if (it) onApparentElevationChange(false) },
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        border = buttonBorder,
                        colors = buttonColors,
                        contentPadding = PaddingValues(horizontal = projectionHorizontalPadding, vertical = 0.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .widthIn(min = projectionMinWidth),
                    ) {
                        Text(
                            text = "lin",
                            style = labelStyle,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Right: Single bordered tonal timeframe toggle (Day -> Month -> Year)
            FilledTonalButton(
                onClick = { onTimeframeChange(selectedTimeframe.next()) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                border = buttonBorder,
                contentPadding = PaddingValues(horizontal = timeframeHorizontalPadding, vertical = 0.dp),
                modifier = Modifier
                    .height(32.dp)
                    .widthIn(min = timeframeMinWidth),
            ) {
                Text(
                    text = selectedTimeframe.label,
                    style = labelStyle,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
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
    horizontalPadding: Dp = 11.dp,
    iconSpacing: Dp = 4.dp,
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
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 0.dp),
        modifier = Modifier.height(32.dp),
    ) {
        Icon(
            painter = painterResource(id = if (isSelected) chartType.filledIcon else chartType.icon),
            contentDescription = null,
            modifier = iconModifier,
        )
        Spacer(Modifier.width(iconSpacing))
        Text(
            text = stringResource(chartType.label),
            style = chartControlLabelStyle(),
            maxLines = 1,
            softWrap = false,
        )
    }
}
