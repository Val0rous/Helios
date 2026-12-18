package com.ephemeris.helios

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.ui.composables.EditCoordinatesDialog
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.drawMoonPhaseIcon
import com.ephemeris.helios.ui.composables.charts.drawSunIcon
import com.ephemeris.helios.ui.composables.charts.rememberLunarSurfaceBitmap
import com.ephemeris.helios.ui.theme.CardCornerRadius
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.viewmodels.PlaceSearchPolicy
import com.ephemeris.helios.ui.viewmodels.SavedLocationsViewModel
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.LocationPermissionWrapper
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.Phases
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.MoonMetrics
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatClockTime
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.PlaceSearchResult
import com.ephemeris.helios.utils.location.SavedLocation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class SavedLocationsActivity : ComponentActivity() {
    private val vm: SavedLocationsViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val activeCoordinates by vm.activeCoordinates.collectAsStateWithLifecycle()
            val savedLocations by vm.savedLocations.collectAsStateWithLifecycle()
            val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
            val currentTime by vm.currentTime.collectAsStateWithLifecycle()
            val appSettings by vm.appSettings.collectAsStateWithLifecycle()
            val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
            val searchedQuery by vm.searchedQuery.collectAsStateWithLifecycle()
            val searchResults by vm.searchResults.collectAsStateWithLifecycle()
            val isSearching by vm.isSearching.collectAsStateWithLifecycle()

            val context = LocalContext.current
            val locale = LocalLocale.current.platformLocale
            val resolvedUnits = remember(appSettings.unitSystem, appSettings.customUnits, locale) {
                appSettings.resolvedUnits(locale)
            }
            val is24Hour = appSettings.timeFormat.is24Hour(context)
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            var showAddCoordinatesDialog by remember { mutableStateOf(false) }
            var renameTarget by remember { mutableStateOf<SavedLocation?>(null) }

            HeliosTheme {
                CompositionLocalProvider(LocalIs24HourFormat provides is24Hour) {
                    LocationPermissionWrapper(
                        snackbarHostState = snackbarHostState,
                        onLocationRequestFailed = vm::onLocationRequestFailed,
                    ) { requestOneOffLocation, _, _ ->
                        SavedLocationsScreen(
                            referenceInstant = currentTime.toInstant(),
                            activeCoordinates = activeCoordinates,
                            savedLocations = savedLocations,
                            locationStatus = locationStatus,
                            searchQuery = searchQuery,
                            searchedQuery = searchedQuery,
                            searchResults = searchResults,
                            isSearching = isSearching,
                            lightPhasePreferences = appSettings.lightPhasePreferences,
                            snackbarHostState = snackbarHostState,
                            onBack = { finish() },
                            onSearchQueryChange = vm::onSearchQueryChange,
                            onSearchSubmit = vm::submitSearch,
                            onClearSearch = vm::clearSearch,
                            onGetCurrentLocation = {
                                vm.onLocationRequestStarted()
                                requestOneOffLocation()
                            },
                            onSaveActiveLocation = {
                                vm.saveCurrentLocationToList()
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = "Saved ${activeCoordinates?.locationName ?: "location"}",
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            },
                            onSelectActiveLocation = { finish() },
                            onSelectSavedLocation = { loc ->
                                vm.selectSavedLocation(loc)
                                finish()
                            },
                            onAddPlaceResult = { place, selectNow ->
                                vm.addSearchedPlace(place, selectImmediately = selectNow)
                                if (selectNow) {
                                    finish()
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            message = "Added ${place.displayName}",
                                            duration = SnackbarDuration.Short,
                                        )
                                    }
                                }
                            },
                            onRemoveSavedLocation = { loc, index ->
                                vm.removeSavedLocation(loc.id)
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Removed ${loc.name}",
                                        actionLabel = "Undo",
                                        duration = SnackbarDuration.Short,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        vm.restoreSavedLocation(loc, index)
                                    }
                                }
                            },
                            onRequestRename = { renameTarget = it },
                            onOpenAddByCoordinates = { showAddCoordinatesDialog = true },
                        )

                        if (showAddCoordinatesDialog) {
                            EditCoordinatesDialog(
                                coordinates = activeCoordinates ?: Coordinates(0.0, 0.0, 0.0),
                                coordinateFormat = appSettings.coordinateFormat,
                                onToggleCoordinateFormat = vm::toggleCoordinateFormat,
                                onDismiss = { showAddCoordinatesDialog = false },
                                onSave = { newCoords, autoElevation ->
                                    vm.saveManualLocationToList(
                                        coordinates = newCoords.copy(locationName = null, timezoneId = null),
                                        customName = null,
                                        autoElevation = autoElevation,
                                    )
                                    showAddCoordinatesDialog = false
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            message = "Added location to list",
                                            duration = SnackbarDuration.Short,
                                        )
                                    }
                                },
                                resolvedUnits = resolvedUnits,
                                title = "Add Coordinates",
                                confirmLabel = "Add",
                            )
                        }

                        renameTarget?.let { target ->
                            RenameSavedLocationDialog(
                                currentName = target.name,
                                onDismiss = { renameTarget = null },
                                onConfirm = { newName ->
                                    vm.renameSavedLocation(target.id, newName)
                                    renameTarget = null
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class LocationCardEphemeris(
    val localClock: String,
    val sunAltitudeDeg: Double,
    val phaseLabel: String,
    val isSunUp: Boolean,
    val moonAltitudeDeg: Double,
    val isMoonUp: Boolean,
    val moonPhase: MoonPhaseAppearance,
    val moonIlluminationPct: Int,
    val sunriseText: String?,
    val sunsetText: String?,
    val polarLabel: String?,
    val skyGradient: List<Color>,
    val isNightSky: Boolean,
)

private fun formatAltitudeDegrees(altitudeDeg: Double): String {
    val rounded = altitudeDeg.roundToInt()
    return if (rounded == 0 && abs(altitudeDeg) > 0.05) "0°" else "$rounded°"
}

private fun resolveZoneId(timezoneId: String?, longitude: Double): ZoneId {
    if (!timezoneId.isNullOrBlank()) {
        runCatching { ZoneId.of(timezoneId) }.getOrNull()?.let { return it }
    }
    val offsetHours = (longitude / 15.0).roundToInt().coerceIn(-12, 14)
    return ZoneOffset.ofHours(offsetHours)
}

private fun decimalHourToClock(decimalHour: Double?, is24Hour: Boolean, locale: Locale): String? {
    if (decimalHour == null || !decimalHour.isFinite()) return null
    val totalMinutes = ((decimalHour.mod(24.0)) * 60.0).roundToInt().mod(24 * 60)
    val localTime = LocalTime.of(totalMinutes / 60, totalMinutes % 60)
    return formatClockTime(localTime, is24Hour, locale)
}

private fun computeCardEphemeris(
    instant: Instant,
    coordinates: Coordinates,
    is24Hour: Boolean,
    locale: Locale,
    lightPhasePreferences: LightPhasePreferences,
): LocationCardEphemeris {
    val zoneId = resolveZoneId(coordinates.timezoneId, coordinates.longitude)
    val localZdt = instant.atZone(zoneId)
    val sunPos = SolarEphemeris.calculatePosition(localZdt, coordinates)
    val dailyEvents = SolarEphemeris.calculateDailyEvents(localZdt, coordinates, lightPhasePreferences)
    val moonMetrics = MoonMetrics.calculateMetrics(localZdt, coordinates)
    val moonAppearance = MoonPhaseAppearance.from(moonMetrics, coordinates)

    val alt = sunPos.altitude
    val horizon = coordinates.sunApparentHorizonAlt
    val isSunUp = alt >= horizon
    val sunPhase = getSunPhase(alt, horizon)

    val localPrefs = lightPhasePreferences.copy(apparentHorizonAlt = horizon)
    val phaseLabel = when {
        alt in localPrefs.goldenHourRange -> "Golden Hour"
        alt in localPrefs.pinkHourRange -> "Pink Hour"
        alt in localPrefs.blueHourRange -> "Blue Hour"
        else -> when (sunPhase) {
            Phases.Sun.Daylight -> "Daylight"
            Phases.Sun.Twilight.Civil -> "Civil Twilight"
            Phases.Sun.Twilight.Nautical -> "Nautical Twilight"
            Phases.Sun.Twilight.Astronomical -> "Astro Twilight"
            else -> "Night"
        }
    }

    val skyGradient = when {
        alt > 16.0 -> listOf(Color(0xFF103C72), Color(0xFF1A5491), Color(0xFF2869A6))
        alt > lightPhasePreferences.goldenHourUpper -> listOf(Color(0xFF153E72), Color(0xFF215B94), Color(0xFF336DA0))
        alt >= horizon -> listOf(Color(0xFF243D69), Color(0xFF7B4930), Color(0xFFA3622B))
        alt >= -6.0 -> listOf(Color(0xFF19274C), Color(0xFF42365E), Color(0xFF78424A))
        alt >= -12.0 -> listOf(Color(0xFF101C3A), Color(0xFF1B2E54), Color(0xFF28416A))
        else -> listOf(Color(0xFF0A1020), Color(0xFF121C34), Color(0xFF1B2846))
    }

    val polarLabel = when {
        dailyEvents.sunrise == null && dailyEvents.sunset == null -> {
            if (isSunUp) "Midnight Sun" else "Polar Night"
        }
        else -> null
    }

    val moonPos = LunarEphemeris.calculatePosition(localZdt, coordinates)
    val moonAlt = moonPos.altitude
    val isMoonUp = moonAlt >= coordinates.moonApparentHorizonAlt

    return LocationCardEphemeris(
        localClock = formatClockTime(localZdt.toLocalTime(), is24Hour, locale),
        sunAltitudeDeg = alt,
        phaseLabel = phaseLabel,
        isSunUp = isSunUp,
        moonAltitudeDeg = moonAlt,
        isMoonUp = isMoonUp,
        moonPhase = moonAppearance,
        moonIlluminationPct = moonMetrics.illuminationPercent.roundToInt().coerceIn(0, 100),
        sunriseText = decimalHourToClock(dailyEvents.sunrise, is24Hour, locale),
        sunsetText = decimalHourToClock(dailyEvents.sunset, is24Hour, locale),
        polarLabel = polarLabel,
        skyGradient = skyGradient,
        isNightSky = alt < -6.0,
    )
}

@Composable
internal fun SavedLocationsScreen(
    referenceInstant: Instant,
    activeCoordinates: Coordinates?,
    savedLocations: List<SavedLocation>,
    locationStatus: LocationStatus,
    searchQuery: String,
    searchResults: List<PlaceSearchResult>,
    isSearching: Boolean,
    lightPhasePreferences: LightPhasePreferences,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onClearSearch: () -> Unit,
    onGetCurrentLocation: () -> Unit,
    onSaveActiveLocation: () -> Unit,
    onSelectActiveLocation: () -> Unit,
    onSelectSavedLocation: (SavedLocation) -> Unit,
    onAddPlaceResult: (PlaceSearchResult, Boolean) -> Unit,
    onRemoveSavedLocation: (SavedLocation, Int) -> Unit,
    onRequestRename: (SavedLocation) -> Unit,
    onOpenAddByCoordinates: () -> Unit,
    searchedQuery: String = searchQuery,
    initialSearchBarValue: SearchBarValue = SearchBarValue.Collapsed,
) {
    val scope = rememberCoroutineScope()
    val searchBarState = rememberSearchBarState(initialValue = initialSearchBarValue)
    val textFieldState = rememberTextFieldState(initialText = searchQuery)
    val latestOnSearchQueryChange by rememberUpdatedState(onSearchQueryChange)

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .distinctUntilChanged()
            .collect { text ->
                latestOnSearchQueryChange(text)
            }
    }

    var wasExpanded by remember { mutableStateOf(initialSearchBarValue == SearchBarValue.Expanded) }
    LaunchedEffect(searchBarState.currentValue) {
        if (searchBarState.currentValue == SearchBarValue.Expanded) {
            wasExpanded = true
        } else if (wasExpanded) {
            wasExpanded = false
            textFieldState.clearText()
            onClearSearch()
        }
    }

    val exitSearchMode: () -> Unit = {
        textFieldState.clearText()
        onClearSearch()
        scope.launch { searchBarState.animateToCollapsed() }
    }

    val trimmedQuery = searchQuery.trim()
    val isActiveAlreadySaved = remember(activeCoordinates, savedLocations) {
        activeCoordinates != null && savedLocations.any { it.matchesCoordinates(activeCoordinates) }
    }
    val matchingSavedLocations = remember(trimmedQuery, savedLocations) {
        if (trimmedQuery.isEmpty()) savedLocations else savedLocations.filter { it.matchesQuery(trimmedQuery) }
    }
    val matchingUnsavedActive = remember(trimmedQuery, activeCoordinates, isActiveAlreadySaved) {
        if (trimmedQuery.isEmpty() || activeCoordinates == null || isActiveAlreadySaved) {
            null
        } else {
            val probe = SavedLocation(
                id = "__active__",
                name = activeCoordinates.locationName ?: "Current Location",
                latitude = activeCoordinates.latitude,
                longitude = activeCoordinates.longitude,
                altitude = activeCoordinates.altitude,
                timezoneId = activeCoordinates.timezoneId,
            )
            if (probe.matchesQuery(trimmedQuery)) activeCoordinates else null
        }
    }

    val isExpanded = searchBarState.targetValue == SearchBarValue.Expanded
    val isLocatingGps = locationStatus == LocationStatus.SEARCHING

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { onSearchSubmit() },
            placeholder = {
                Text(
                    text = "Search saved or find places",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                IconButton(
                    onClick = {
                        if (isExpanded) {
                            exitSearchMode()
                        } else {
                            onBack()
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = if (isExpanded) "Exit search" else "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            trailingIcon = {
                when {
                    isSearching -> {
                        Box(
                            modifier = Modifier.size(44.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    textFieldState.text.isNotEmpty() -> {
                        IconButton(
                            onClick = {
                                textFieldState.clearText()
                                onClearSearch()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    !isExpanded -> {
                        IconButton(onClick = onGetCurrentLocation) {
                            if (isLocatingGps) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_my_location),
                                    contentDescription = "Get current location",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            SearchBar(
                state = searchBarState,
                inputField = inputField,
                colors = SearchBarDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )

            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (activeCoordinates != null) {
                    item(key = "active_header") {
                        Text(
                            text = if (locationStatus == LocationStatus.CURRENT) {
                                "Current location"
                            } else {
                                "Active location"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                        )
                    }

                    item(key = "active_card") {
                        AtmosphericLocationCard(
                            name = activeCoordinates.locationName ?: "Current Location",
                            coordinates = activeCoordinates,
                            referenceInstant = referenceInstant,
                            lightPhasePreferences = lightPhasePreferences,
                            isCurrentGps = locationStatus == LocationStatus.CURRENT,
                            isActiveSelection = true,
                            isSavedBadge = isActiveAlreadySaved,
                            onSaveBadgeClick = if (!isActiveAlreadySaved) onSaveActiveLocation else null,
                            onClick = onSelectActiveLocation,
                        )
                    }
                }

                item(key = "saved_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 2.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Saved locations",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )
                            if (savedLocations.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(
                                        text = savedLocations.size.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onOpenAddByCoordinates),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Coordinates",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                if (savedLocations.isEmpty()) {
                    item(key = "empty_state") {
                        SavedLocationsEmptyCard(
                            hasActiveLocation = activeCoordinates != null,
                            onSaveActiveLocation = onSaveActiveLocation,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = savedLocations,
                        key = { _, loc -> loc.id },
                    ) { index, location ->
                        val isActive = activeCoordinates != null && location.matchesCoordinates(activeCoordinates)
                        SwipeableSavedLocationCard(
                            location = location,
                            referenceInstant = referenceInstant,
                            lightPhasePreferences = lightPhasePreferences,
                            isActiveSelection = isActive,
                            onClick = { onSelectSavedLocation(location) },
                            onDelete = { onRemoveSavedLocation(location, index) },
                            onRename = { onRequestRename(location) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    ExpandedFullScreenSearchBar(
        state = searchBarState,
        inputField = inputField,
        colors = SearchBarDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        LocationSearchOverlayContent(
            trimmedQuery = trimmedQuery,
            searchedQuery = searchedQuery,
            referenceInstant = referenceInstant,
            activeCoordinates = activeCoordinates,
            savedLocations = savedLocations,
            matchingSavedLocations = matchingSavedLocations,
            matchingUnsavedActive = matchingUnsavedActive,
            locationStatus = locationStatus,
            searchResults = searchResults,
            isSearching = isSearching,
            lightPhasePreferences = lightPhasePreferences,
            onSaveActiveLocation = onSaveActiveLocation,
            onSelectActiveLocation = {
                exitSearchMode()
                onSelectActiveLocation()
            },
            onSelectSavedLocation = { loc ->
                exitSearchMode()
                onSelectSavedLocation(loc)
            },
            onAddPlaceResult = { place, selectNow ->
                if (selectNow) {
                    exitSearchMode()
                }
                onAddPlaceResult(place, selectNow)
            },
            onRemoveSavedLocation = onRemoveSavedLocation,
            onRequestRename = { loc ->
                exitSearchMode()
                onRequestRename(loc)
            },
            onOpenAddByCoordinates = {
                exitSearchMode()
                onOpenAddByCoordinates()
            },
        )
    }
}

@Composable
private fun LocationSearchOverlayContent(
    trimmedQuery: String,
    searchedQuery: String,
    referenceInstant: Instant,
    activeCoordinates: Coordinates?,
    savedLocations: List<SavedLocation>,
    matchingSavedLocations: List<SavedLocation>,
    matchingUnsavedActive: Coordinates?,
    locationStatus: LocationStatus,
    searchResults: List<PlaceSearchResult>,
    isSearching: Boolean,
    lightPhasePreferences: LightPhasePreferences,
    onSaveActiveLocation: () -> Unit,
    onSelectActiveLocation: () -> Unit,
    onSelectSavedLocation: (SavedLocation) -> Unit,
    onAddPlaceResult: (PlaceSearchResult, Boolean) -> Unit,
    onRemoveSavedLocation: (SavedLocation, Int) -> Unit,
    onRequestRename: (SavedLocation) -> Unit,
    onOpenAddByCoordinates: () -> Unit,
) {
    if (trimmedQuery.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(36.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Search cities, landmarks, or addresses",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Results include your saved locations and top 5 matching places",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))
            FilledTonalButton(
                onClick = onOpenAddByCoordinates,
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add by coordinates")
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // ── 1) Matching saved / active locations ──────────────────────────
        if (matchingSavedLocations.isNotEmpty() || matchingUnsavedActive != null) {
            item(key = "search_saved_header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                ) {
                    Text(
                        text = "In your locations",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                    val matchCount = matchingSavedLocations.size + (if (matchingUnsavedActive != null) 1 else 0)
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = matchCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (matchingUnsavedActive != null) {
                item(key = "search_active_match") {
                    AtmosphericLocationCard(
                        name = matchingUnsavedActive.locationName ?: "Current Location",
                        coordinates = matchingUnsavedActive,
                        referenceInstant = referenceInstant,
                        lightPhasePreferences = lightPhasePreferences,
                        isCurrentGps = locationStatus == LocationStatus.CURRENT,
                        isActiveSelection = true,
                        isSavedBadge = false,
                        onSaveBadgeClick = onSaveActiveLocation,
                        onClick = onSelectActiveLocation,
                    )
                }
            }

            itemsIndexed(
                items = matchingSavedLocations,
                key = { _, loc -> "search_${loc.id}" },
            ) { _, location ->
                val isActive = activeCoordinates != null && location.matchesCoordinates(activeCoordinates)
                AtmosphericLocationCard(
                    name = location.name,
                    coordinates = location.toCoordinates(),
                    referenceInstant = referenceInstant,
                    lightPhasePreferences = lightPhasePreferences,
                    isCurrentGps = false,
                    isActiveSelection = isActive,
                    onClick = { onSelectSavedLocation(location) },
                    onRename = { onRequestRename(location) },
                    onDelete = {
                        val originalIndex = savedLocations.indexOfFirst { it.id == location.id }
                            .coerceAtLeast(0)
                        onRemoveSavedLocation(location, originalIndex)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        // ── 2) Top 5 geocoded places & street addresses ──────────────────
        item(key = "search_places_header") {
            Text(
                text = "Places & addresses",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp),
            )
        }

        item(key = "search_places_card") {
            PlaceSearchResultsCard(
                query = trimmedQuery,
                searchedQuery = searchedQuery,
                results = searchResults.take(5),
                savedLocations = savedLocations,
                isSearching = isSearching,
                onSelectSaved = onSelectSavedLocation,
                onSelectAndAdd = { place -> onAddPlaceResult(place, true) },
                onAddOnly = { place -> onAddPlaceResult(place, false) },
                onOpenAddByCoordinates = onOpenAddByCoordinates,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PlaceSearchResultsCard(
    query: String,
    searchedQuery: String,
    results: List<PlaceSearchResult>,
    savedLocations: List<SavedLocation>,
    isSearching: Boolean,
    onSelectSaved: (SavedLocation) -> Unit,
    onSelectAndAdd: (PlaceSearchResult) -> Unit,
    onAddOnly: (PlaceSearchResult) -> Unit,
    onOpenAddByCoordinates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val normalizedQuery = PlaceSearchPolicy.normalizeKey(query)
    val normalizedSearched = PlaceSearchPolicy.normalizeKey(searchedQuery)
    val isQueryResolved = normalizedQuery.isNotEmpty() && normalizedQuery == normalizedSearched
    val isAwaitingIncrementalSearch =
        query.length >= PlaceSearchPolicy.MIN_INCREMENTAL_QUERY_LENGTH && !isQueryResolved

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 2.dp,
        modifier = modifier,
    ) {
        when {
            query.length < PlaceSearchPolicy.MIN_INCREMENTAL_QUERY_LENGTH &&
                !isSearching &&
                !(isQueryResolved && results.isNotEmpty()) -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = if (query.length >= PlaceSearchPolicy.MIN_SUBMIT_QUERY_LENGTH) {
                            "Keep typing for live search, or tap Search"
                        } else {
                            "Type at least ${PlaceSearchPolicy.MIN_INCREMENTAL_QUERY_LENGTH} characters to search places & addresses"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            (isSearching || isAwaitingIncrementalSearch) && results.isEmpty() -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Searching places & addresses…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            results.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No matching places or addresses found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenAddByCoordinates,
                        shape = CircleShape,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add by coordinates")
                    }
                }
            }

            else -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    results.forEachIndexed { idx, place ->
                        val existingSaved = savedLocations.firstOrNull { place.matchesSavedLocation(it) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (existingSaved != null) {
                                        onSelectSaved(existingSaved)
                                    } else {
                                        onSelectAndAdd(place)
                                    }
                                }
                                .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (existingSaved != null) {
                                    Icons.Rounded.BookmarkAdded
                                } else {
                                    Icons.Rounded.PinDrop
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                place.secondaryText?.let { sub ->
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (existingSaved != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(end = 8.dp),
                                ) {
                                    Text(
                                        text = "Saved",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            } else {
                                IconButton(onClick = { onAddOnly(place) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Add ${place.displayName} to list",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        if (idx < results.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableSavedLocationCard(
    location: SavedLocation,
    referenceInstant: Instant,
    lightPhasePreferences: LightPhasePreferences,
    isActiveSelection: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        modifier = modifier,
        backgroundContent = {
            val bgColor by animateColorAsState(
                targetValue = if (dismissState.targetValue == SwipeToDismissBoxValue.EndToStart) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                label = "dismissBg",
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(CardCornerRadius))
                    .background(bgColor)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete ${location.name}",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
    ) {
        AtmosphericLocationCard(
            name = location.name,
            coordinates = location.toCoordinates(),
            referenceInstant = referenceInstant,
            lightPhasePreferences = lightPhasePreferences,
            isCurrentGps = false,
            isActiveSelection = isActiveSelection,
            onClick = onClick,
            onRename = onRename,
            onDelete = onDelete,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AtmosphericLocationCard(
    name: String,
    coordinates: Coordinates,
    referenceInstant: Instant,
    lightPhasePreferences: LightPhasePreferences,
    isCurrentGps: Boolean,
    isActiveSelection: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSavedBadge: Boolean = false,
    onSaveBadgeClick: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val is24Hour = LocalIs24HourFormat.current
    val locale = LocalLocale.current.platformLocale
    val customColors = LocalCustomColors.current
    val moonBitmap = rememberLunarSurfaceBitmap(highRes = false)
    var showOverflowMenu by remember { mutableStateOf(false) }

    val ephemeris = remember(referenceInstant, coordinates, is24Hour, locale, lightPhasePreferences) {
        computeCardEphemeris(
            instant = referenceInstant,
            coordinates = coordinates,
            is24Hour = is24Hour,
            locale = locale,
            lightPhasePreferences = lightPhasePreferences,
        )
    }

    val shape = RoundedCornerShape(CardCornerRadius)
    val borderStroke = if (isActiveSelection) {
        BorderStroke(1.5.dp, Color.White.copy(alpha = 0.52f))
    } else {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    }

    Surface(
        shape = shape,
        border = borderStroke,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onRename,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors = ephemeris.skyGradient)),
        ) {
            // Subtle celestial atmosphere backdrop (solar glow or faint stars at night)
            Canvas(modifier = Modifier.matchParentSize()) {
                if (ephemeris.isNightSky) {
                    val starPositions = listOf(
                        Offset(size.width * 0.18f, size.height * 0.24f) to 1.4f,
                        Offset(size.width * 0.34f, size.height * 0.18f) to 1.0f,
                        Offset(size.width * 0.56f, size.height * 0.28f) to 1.5f,
                        Offset(size.width * 0.68f, size.height * 0.16f) to 1.1f,
                        Offset(size.width * 0.44f, size.height * 0.46f) to 1.0f,
                        Offset(size.width * 0.77f, size.height * 0.62f) to 1.2f,
                        Offset(size.width * 0.26f, size.height * 0.68f) to 0.9f,
                    )
                    for ((pos, rDp) in starPositions) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.28f),
                            radius = rDp.dp.toPx(),
                            center = pos,
                        )
                    }
                } else {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFF3C4).copy(alpha = if (ephemeris.isSunUp) 0.24f else 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.25f),
                            radius = size.width * 0.45f,
                        ),
                        radius = size.width * 0.45f,
                        center = Offset(size.width * 0.85f, size.height * 0.25f),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (isCurrentGps) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.90f),
                                    modifier = Modifier.size(14.dp),
                                )
                            } else if (isActiveSelection) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.90f),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Text(
                                text = buildString {
                                    append(ephemeris.localClock)
                                    if (isActiveSelection && !isCurrentGps) {
                                        append(" · Active")
                                    }
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = Color.White.copy(alpha = 0.84f),
                                maxLines = 1,
                            )
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val altStyle = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            )
                            // Sun row
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Canvas(modifier = Modifier.size(19.dp)) {
                                    drawSunIcon(
                                        iconSize = size.minDimension,
                                        color = customColors.sun,
                                        isDimmed = !ephemeris.isSunUp,
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = formatAltitudeDegrees(ephemeris.sunAltitudeDeg),
                                    style = altStyle,
                                    color = Color.White.copy(alpha = if (ephemeris.isSunUp) 1f else 0.62f),
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.widthIn(min = 38.dp),
                                )
                            }
                            // Moon row
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Canvas(modifier = Modifier.size(19.dp)) {
                                    drawMoonPhaseIcon(
                                        iconSize = size.minDimension,
                                        phase = ephemeris.moonPhase,
                                        fillColor = customColors.moon,
                                        borderColor = Color.Transparent,
                                        backgroundColor = Color(0xFF1D2434),
                                        isDimmed = !ephemeris.isMoonUp,
                                        surfaceBitmap = moonBitmap,
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = formatAltitudeDegrees(ephemeris.moonAltitudeDeg),
                                    style = altStyle,
                                    color = Color.White.copy(alpha = if (ephemeris.isMoonUp) 1f else 0.62f),
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.widthIn(min = 38.dp),
                                )
                            }
                        }

                        if (onRename != null || onDelete != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box {
                                IconButton(
                                    onClick = { showOverflowMenu = true },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "More options for $name",
                                        tint = Color.White.copy(alpha = 0.88f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                ) {
                                    if (onRename != null) {
                                        DropdownMenuItem(
                                            text = { Text("Rename") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Edit,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                onRename()
                                            },
                                        )
                                    }
                                    if (onDelete != null) {
                                        DropdownMenuItem(
                                            text = { Text("Remove") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                onDelete()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val leftSummary = if (ephemeris.isNightSky) {
                        "${ephemeris.phaseLabel} · Moon ${ephemeris.moonIlluminationPct}%"
                    } else {
                        ephemeris.phaseLabel
                    }
                    Text(
                        text = leftSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.90f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    val rightSummary = ephemeris.polarLabel ?: buildString {
                        ephemeris.sunriseText?.let { append("↑ $it") }
                        if (ephemeris.sunriseText != null && ephemeris.sunsetText != null) {
                            append("  ")
                        }
                        ephemeris.sunsetText?.let { append("↓ $it") }
                    }
                    if (rightSummary.isNotEmpty()) {
                        Text(
                            text = rightSummary,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                        )
                    }
                }

                if (onSaveBadgeClick != null || isSavedBadge) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = if (isSavedBadge) 0.24f else 0.30f),
                            contentColor = Color.White,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.26f)),
                            modifier = Modifier
                                .clip(CircleShape)
                                .then(
                                    if (onSaveBadgeClick != null) {
                                        Modifier.clickable(role = Role.Button, onClick = onSaveBadgeClick)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Icon(
                                    imageVector = if (isSavedBadge) {
                                        Icons.Rounded.BookmarkAdded
                                    } else {
                                        Icons.Rounded.BookmarkAdd
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isSavedBadge) "Saved" else "Save to list",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedLocationsEmptyCard(
    hasActiveLocation: Boolean,
    onSaveActiveLocation: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(CardCornerRadius),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkBorder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No saved locations yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Search above or save your active location to compare sunlight and moon phases across places.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasActiveLocation) {
                Spacer(modifier = Modifier.height(16.dp))
                FilledTonalButton(onClick = onSaveActiveLocation) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Active Location")
                }
            }
        }
    }
}

@Composable
private fun RenameSavedLocationDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember(currentName) { mutableStateOf(currentName) }
    val canSave = draft.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename location") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Location name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft.trim()) },
                enabled = canSave,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun SavedLocationsScreenPreview() {
    val refInstant = ZonedDateTime.of(2026, 6, 21, 18, 45, 0, 0, ZoneId.of("Europe/Rome")).toInstant()
    val rome = Coordinates(41.9028, 12.4964, 37.0, "Rome, Italy", "Europe/Rome")
    val saved = listOf(
        SavedLocation("1", "New York, USA", 40.7128, -74.0060, 10.0, "America/New_York"),
        SavedLocation("2", "Tokyo, Japan", 35.6762, 139.6503, 40.0, "Asia/Tokyo"),
        SavedLocation("3", "Reykjavik, Iceland", 64.1466, -21.9426, 14.0, "Atlantic/Reykjavik"),
    )
    HeliosTheme(darkTheme = true, dynamicColor = false) {
        SavedLocationsScreen(
            referenceInstant = refInstant,
            activeCoordinates = rome,
            savedLocations = saved,
            locationStatus = LocationStatus.CURRENT,
            searchQuery = "",
            searchResults = emptyList(),
            isSearching = false,
            lightPhasePreferences = LightPhasePreferences(),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSearchQueryChange = {},
            onSearchSubmit = {},
            onClearSearch = {},
            onGetCurrentLocation = {},
            onSaveActiveLocation = {},
            onSelectActiveLocation = {},
            onSelectSavedLocation = {},
            onAddPlaceResult = { _, _ -> },
            onRemoveSavedLocation = { _, _ -> },
            onRequestRename = {},
            onOpenAddByCoordinates = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun SavedLocationsDualSearchPreview() {
    val refInstant = ZonedDateTime.of(2026, 6, 21, 18, 45, 0, 0, ZoneId.of("Europe/Rome")).toInstant()
    val rome = Coordinates(41.9028, 12.4964, 37.0, "Rome, Italy", "Europe/Rome")
    val saved = listOf(
        SavedLocation("1", "New York, USA", 40.7128, -74.0060, 10.0, "America/New_York"),
        SavedLocation("2", "Tokyo, Japan", 35.6762, 139.6503, 40.0, "Asia/Tokyo"),
        SavedLocation("3", "Reykjavik, Iceland", 64.1466, -21.9426, 14.0, "Atlantic/Reykjavik"),
    )
    val geocoded = listOf(
        PlaceSearchResult("Via del Corso 10", "Rome, Lazio, Italy", 41.9065, 12.4775, "Via del Corso 10, Rome"),
        PlaceSearchResult("Rome", "Lazio, Italy", 41.9028, 12.4964, "Rome, Lazio"),
        PlaceSearchResult("Rochester", "New York, United States", 43.1566, -77.6088, "Rochester, New York"),
        PlaceSearchResult("Rotterdam", "South Holland, Netherlands", 51.9244, 4.4777, "Rotterdam"),
        PlaceSearchResult("Rostock", "Mecklenburg-Vorpommern, Germany", 54.0924, 12.0991, "Rostock"),
    )
    HeliosTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
            LocationSearchOverlayContent(
                trimmedQuery = "Rom",
                searchedQuery = "Rom",
                referenceInstant = refInstant,
                activeCoordinates = rome,
                savedLocations = saved,
                matchingSavedLocations = emptyList(),
                matchingUnsavedActive = rome,
                locationStatus = LocationStatus.CURRENT,
                searchResults = geocoded,
                isSearching = false,
                lightPhasePreferences = LightPhasePreferences(),
                onSaveActiveLocation = {},
                onSelectActiveLocation = {},
                onSelectSavedLocation = {},
                onAddPlaceResult = { _, _ -> },
                onRemoveSavedLocation = { _, _ -> },
                onRequestRename = {},
                onOpenAddByCoordinates = {},
            )
        }
    }
}
