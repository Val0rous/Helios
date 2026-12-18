package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.composables.ChartControlBar
import com.ephemeris.helios.ui.theme.CardCornerRadius
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.ChartTimeframe

/**
 * Unified chart card shell shared across Sun, Moon, Sun+Moon Combo, and Space (Planets & Milky Way)
 * screens. Owns the [Card], [ChartControlBar] (Elevation/Trajectory, sin/lin, D/M/Y), and clipped
 * chart viewport while delegating body-specific series rendering to [chartContent].
 */
@Composable
fun CelestialChartCard(
    charts: List<Charts>,
    selectedChart: Charts,
    onSelectedChartChange: (Charts) -> Unit,
    isApparentElevation: Boolean,
    onApparentElevationChange: (Boolean) -> Unit,
    selectedTimeframe: ChartTimeframe,
    onTimeframeChange: (ChartTimeframe) -> Unit,
    modifier: Modifier = Modifier,
    topCornerRadius: Dp = CardCornerRadius,
    bottomCornerRadius: Dp = 5.dp,
    expandedChartHeight: Dp? = null,
    onChipsHeightMeasured: ((Int) -> Unit)? = null,
    onChartCardHeightMeasured: ((Int) -> Unit)? = null,
    chartContent: @Composable (chartModifier: Modifier) -> Unit,
) {
    val cardShape = RoundedCornerShape(
        topStart = topCornerRadius,
        topEnd = topCornerRadius,
        bottomStart = bottomCornerRadius,
        bottomEnd = bottomCornerRadius,
    )
    val chartViewportModifier = (
        if (expandedChartHeight != null) {
            Modifier
                .fillMaxWidth()
                .height(expandedChartHeight)
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f)
        }
        ).clip(
            RoundedCornerShape(
                bottomStart = bottomCornerRadius,
                bottomEnd = bottomCornerRadius,
            ),
        )
    // Consistent 12.dp outer inset across all chart cards (concentric with CardCornerRadius 28.dp and 32.dp pill buttons)
    val controlOuterInset = (CardCornerRadius - 16.dp).coerceAtLeast(8.dp)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size ->
                if (size.height > 0) onChartCardHeightMeasured?.invoke(size.height)
            },
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column {
            ChartControlBar(
                charts = charts,
                selectedChart = selectedChart,
                onSelectedChartChange = onSelectedChartChange,
                isApparentElevation = isApparentElevation,
                onApparentElevationChange = onApparentElevationChange,
                selectedTimeframe = selectedTimeframe,
                onTimeframeChange = onTimeframeChange,
                horizontalPadding = controlOuterInset,
                topPadding = controlOuterInset,
                modifier = Modifier.onSizeChanged { size ->
                    if (size.height > 0) onChipsHeightMeasured?.invoke(size.height)
                },
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                chartContent(chartViewportModifier)
            }
        }
    }
}
