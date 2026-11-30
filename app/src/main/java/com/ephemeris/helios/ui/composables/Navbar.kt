package com.ephemeris.helios.ui.composables

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import com.ephemeris.helios.R
import com.ephemeris.helios.utils.MapType
import com.ephemeris.helios.utils.Routes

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
    )
}

@Composable
fun Navbar(
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    items: List<NavbarItem> = NavbarItems.items,
    badgeIndices: Set<Int> = emptySet(),
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow  // was surfaceContainer
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            val label = stringResource(item.label)
            val showBadge = index in badgeIndices
            NavigationBarItem(
                selected = selected,
                label = {
                    Text(
                        text = label,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                icon = {
                    val iconComposable: @Composable () -> Unit = {
                        Icon(
                            imageVector = if (selected) {
                                ImageVector.vectorResource(item.filledIcon)
                            } else {
                                ImageVector.vectorResource(item.icon)
                            },
                            contentDescription = label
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
                },
                onClick = { onSelectTab(index) }
            )
        }
    }
}
