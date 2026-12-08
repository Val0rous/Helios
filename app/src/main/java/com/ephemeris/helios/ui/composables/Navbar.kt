package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.theme.CardShape
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.MapType
import com.ephemeris.helios.utils.Routes
import com.ephemeris.helios.utils.location.Coordinates
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Total measured height of the floating [HeliosBottomDock] (including navigation bar insets and
 * vertical margin) so scrollable screens, detail panels, and map overlays can clear it cleanly.
 */
val LocalBottomDockHeight = compositionLocalOf { 0.dp }

/**
 * [NestedScrollConnection] that hides a bottom FAB when the user scrolls down through content
 * and brings it back when scrolling up, ignoring horizontal gestures and small jitter.
 */
@Composable
fun rememberFabScrollConnection(
    threshold: Dp = 12.dp,
    onVisibilityChange: (Boolean) -> Unit,
): NestedScrollConnection {
    val thresholdPx = with(LocalDensity.current) { threshold.toPx() }
    return remember(thresholdPx) {
        object : NestedScrollConnection {
            private var accumulatedDy = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val dy = consumed.y
                if (dy == 0f || abs(consumed.x) > abs(dy)) return Offset.Zero

                if ((dy < 0f && accumulatedDy > 0f) || (dy > 0f && accumulatedDy < 0f)) {
                    accumulatedDy = 0f
                }
                accumulatedDy += dy

                if (accumulatedDy <= -thresholdPx) {
                    onVisibilityChange(false)
                    accumulatedDy = 0f
                } else if (accumulatedDy >= thresholdPx) {
                    onVisibilityChange(true)
                    accumulatedDy = 0f
                }
                return Offset.Zero
            }
        }
    }
}

data class NavbarItem(
    val label: Int,
    val icon: Int,
    val filledIcon: Int,
    val route: String
)

object NavbarItems {
    val items = listOf(
        NavbarItem(
            label = R.string.home,
            icon = R.drawable.ic_home,
            filledIcon = R.drawable.ic_home_filled,
            route = Routes.Home.route,
        ),
        NavbarItem(
            label = R.string.sun,
            icon = R.drawable.ic_wb_sunny,
            filledIcon = R.drawable.ic_wb_sunny_filled,
            route = Routes.Sun.route,
        ),
        NavbarItem(
            label = R.string.moon,
            icon = R.drawable.ic_moon_stars,
            filledIcon = R.drawable.ic_moon_stars_filled,
            route = Routes.Moon.route,
        ),
        NavbarItem(
            label = R.string.space,
            icon = R.drawable.ic_planet,
            filledIcon = R.drawable.ic_planet_filled,
            route = Routes.Space.route,
        ),
        NavbarItem(
            label = R.string.photo,
            icon = R.drawable.ic_photo_camera,
            filledIcon = R.drawable.ic_photo_camera_filled,
            route = Routes.Photo.route,
        ),
    )
}

object ExposureNavbarItems {
    const val ROUTE_EXPOSURE = "exposure_overview"
    const val ROUTE_VITAMIN_D = "exposure_vitamin_d"
    const val ROUTE_ACTIVITY = "exposure_activity"

    val items = listOf(
        NavbarItem(
            label = R.string.exposure,
            icon = R.drawable.ic_beach_access,
            filledIcon = R.drawable.ic_beach_access_filled,
            route = ROUTE_EXPOSURE,
        ),
        NavbarItem(
            label = R.string.vitamin_d,
            icon = R.drawable.ic_clear_day,
            filledIcon = R.drawable.ic_clear_day_filled,
            route = ROUTE_VITAMIN_D,
        ),
        NavbarItem(
            label = R.string.activity,
            icon = R.drawable.ic_timer,
            filledIcon = R.drawable.ic_timer_filled,
            route = ROUTE_ACTIVITY,
        ),
    )
}

object MapsNavbarItems {
    val items = listOf(
        NavbarItem(
            label = R.string.maps,
            icon = R.drawable.ic_map,
            filledIcon = R.drawable.ic_map_filled,
            route = MapType.AZIMUTH.name,
        ),
        NavbarItem(
            label = R.string.shademap,
            icon = R.drawable.ic_ev_shadow,
            filledIcon = R.drawable.ic_ev_shadow_filled,
            route = MapType.SHADEMAP.name,
        ),
        NavbarItem(
            label = R.string.compass_3d,
            icon = R.drawable.ic_explore,
            filledIcon = R.drawable.ic_explore_filled,
            route = MapType.COMPASS.name,
        ),
        NavbarItem(
            label = R.string.ar_mode,
            icon = R.drawable.ic_view_in_ar,
            filledIcon = R.drawable.ic_view_in_ar_filled,
            route = MapType.AR_VIEW.name,
        ),
        NavbarItem(
            label = R.string.street_view,
            icon = R.drawable.ic_streetview,
            filledIcon = R.drawable.ic_streetview_filled,
            route = MapType.STREET_VIEW.name,
        ),
    )
}

/**
 * Unified floating squircled bottom dock combining [TimeMachine] and the icon-only [Navbar].
 */
@Composable
fun HeliosBottomDock(
    time: ZonedDateTime,
    coordinates: Coordinates?,
    isAutoUpdate: Boolean,
    onTimeChange: (ZonedDateTime) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onResetToNow: () -> Unit,
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
    items: List<NavbarItem> = NavbarItems.items,
    badgeIndices: Set<Int> = emptySet(),
    lightPhasePreferences: LightPhasePreferences = LightPhasePreferences(),
    showScrim: Boolean = true,
    aboveTimeMachine: (@Composable () -> Unit)? = null,
    floatingActionButton: (@Composable () -> Unit)? = null,
    onDockHeightChange: (Dp) -> Unit = {},
) {
    val density = LocalDensity.current
    val scrimColor = MaterialTheme.colorScheme.surfaceContainer

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (floatingActionButton != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp, bottom = 10.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                floatingActionButton()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size ->
                    onDockHeightChange(with(density) { size.height.toDp() })
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (showScrim) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.55f to scrimColor.copy(alpha = 0.72f),
                                1f to scrimColor.copy(alpha = 0.96f),
                            )
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                aboveTimeMachine?.invoke()

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    ),
                    tonalElevation = 0.dp,
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TimeMachine(
                            time = time,
                            coordinates = coordinates,
                            isAutoUpdate = isAutoUpdate,
                            onTimeChange = onTimeChange,
                            onAutoUpdateChange = onAutoUpdateChange,
                            onResetToNow = onResetToNow,
                            lightPhasePreferences = lightPhasePreferences,
                        )

                        Navbar(
                            selectedIndex = selectedIndex,
                            onSelectTab = onSelectTab,
                            items = items,
                            badgeIndices = badgeIndices,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact icon-only Material 3 navigation row rendered inside [HeliosBottomDock], switching the
 * active capsule pill and filled icon immediately with no fade or scale animation.
 */
@Composable
fun Navbar(
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
    items: List<NavbarItem> = NavbarItems.items,
    badgeIndices: Set<Int> = emptySet(),
) {
    val activeTint = MaterialTheme.colorScheme.onSecondaryContainer
    val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant
    val pillColor = MaterialTheme.colorScheme.secondaryContainer

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = index == selectedIndex
            val label = stringResource(item.label)
            val showBadge = index in badgeIndices

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .semantics { this.selected = isSelected }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelectTab(index) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .widthIn(max = 88.dp)
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(pillColor),
                    )
                }

                val iconComposable: @Composable () -> Unit = {
                    Icon(
                        imageVector = if (isSelected) {
                            ImageVector.vectorResource(item.filledIcon)
                        } else {
                            ImageVector.vectorResource(item.icon)
                        },
                        contentDescription = label,
                        tint = if (isSelected) activeTint else inactiveTint,
                        modifier = Modifier.size(24.dp),
                    )
                }

                if (showBadge) {
                    BadgedBox(
                        badge = { Badge(containerColor = MaterialTheme.colorScheme.primary) },
                    ) {
                        iconComposable()
                    }
                } else {
                    iconComposable()
                }
            }
        }
    }
}
