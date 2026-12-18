package com.ephemeris.helios

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.ephemeris.helios.data.MapboxTokenRepository
import com.ephemeris.helios.ui.composables.ExposureTimerBar
import com.ephemeris.helios.ui.composables.HeliosBottomDock
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.MapsNavbarItems
import com.ephemeris.helios.ui.composables.SettingsBottomSheet
import com.ephemeris.helios.ui.composables.TopBar
import com.ephemeris.helios.ui.screens.Maps
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.ui.viewmodels.MainViewModel
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.LocationPermissionWrapper
import com.ephemeris.helios.utils.MapType
import com.ephemeris.helios.utils.charts.LocalTrajectoryCenterMode
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class MapsActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModel()
    private val mapboxTokenRepository: MapboxTokenRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Pre-warm the 1-hour Mapbox temporary token as soon as Maps opens so ShadeMap loads instantly
        lifecycleScope.launch {
            mapboxTokenRepository.ensureValidToken()
        }

        val initialMapTypeName = intent.getStringExtra(EXTRA_INITIAL_MAP_TYPE)
            ?: MapType.AZIMUTH.name
        val initialTabIndex = MapsNavbarItems.items
            .indexOfFirst { it.route == initialMapTypeName }
            .coerceAtLeast(0)

        setContent {
            var selectedTabIndex by rememberSaveable { mutableIntStateOf(initialTabIndex) }
            val selectedMapType = remember(selectedTabIndex) {
                val route = MapsNavbarItems.items.getOrNull(selectedTabIndex)?.route
                MapType.entries.firstOrNull { it.name == route } ?: MapType.AZIMUTH
            }

            val coordinates by vm.coordinates.collectAsStateWithLifecycle()
            val savedLocations by vm.savedLocations.collectAsStateWithLifecycle()
            val matchedSavedLocation = remember(coordinates, savedLocations) {
                coordinates?.let { c -> savedLocations.firstOrNull { it.matchesCoordinates(c) } }
            }
            val isDataStoreLoaded by vm.isDataStoreLoaded.collectAsStateWithLifecycle()
            val locationStatus by vm.locationStatus.collectAsStateWithLifecycle()
            val isTracking by vm.isContinuousGPSTrackingEnabled.collectAsStateWithLifecycle()
            val currentTime by vm.currentTime.collectAsStateWithLifecycle()
            val isAutoUpdateEnabled by vm.isAutoUpdateEnabled.collectAsStateWithLifecycle()
            val isEphemerisReady by vm.isEphemerisReady.collectAsStateWithLifecycle()
            val appSettings by vm.appSettings.collectAsStateWithLifecycle()
            val effectiveAtmosphericConditions by vm.effectiveAtmosphericConditions.collectAsStateWithLifecycle()
            val weatherState by vm.weatherState.collectAsStateWithLifecycle()
            val isLiveWeatherApplied by vm.isLiveWeatherApplied.collectAsStateWithLifecycle()
            val isLiveWeatherPausedByTimeMachine by vm.isLiveWeatherPausedByTimeMachine.collectAsStateWithLifecycle()
            val liveHourlyCalibration by vm.liveHourlyCalibration.collectAsStateWithLifecycle()
            val exposureBarState by vm.exposureBarState.collectAsStateWithLifecycle()
            val coordinateFormat = appSettings.coordinateFormat
            val customTimezoneId = appSettings.customTimezoneId
            val atmosphericConditions = appSettings.atmosphericConditions
            val context = LocalContext.current
            val locale = LocalLocale.current.platformLocale
            val resolvedUnits = remember(appSettings.unitSystem, appSettings.customUnits, locale) {
                appSettings.resolvedUnits(locale)
            }
            val is24HourFormat = appSettings.timeFormat.is24Hour(context)
            var showSettingsSheet by remember { mutableStateOf(false) }

            val snackbarHostState = remember { SnackbarHostState() }

            HeliosTheme {
                var bottomDockHeight by remember { mutableStateOf(0.dp) }
                CompositionLocalProvider(
                    LocalIs24HourFormat provides is24HourFormat,
                    LocalTrajectoryCenterMode provides appSettings.trajectoryCenterMode,
                    LocalBottomDockHeight provides bottomDockHeight,
                ) {
                LocationPermissionWrapper(
                    snackbarHostState = snackbarHostState,
                    onLocationRequestFailed = vm::onLocationRequestFailed,
                ) { requestOneOffLocation, startContinuousTracking, stopTracking ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Scaffold(
                            topBar = {
                                TopBar(
                                    currentTime = currentTime,
                                    coordinates = coordinates,
                                    locationStatus = locationStatus,
                                    coordinateFormat = coordinateFormat,
                                    onToggleCoordinateFormat = vm::toggleCoordinateFormat,
                                    customTimezoneId = customTimezoneId,
                                    onSelectCustomTimezone = vm::setCustomTimezoneId,
                                    onSaveCoordinates = vm::saveCoordinates,
                                    onLocationClick = {
                                        vm.onLocationRequestStarted()
                                        requestOneOffLocation()
                                    },
                                    isTracking = isTracking,
                                    onToggleTracking = { enableTracking ->
                                        vm.setContinuousTracking(enableTracking)
                                        if (enableTracking) {
                                            startContinuousTracking(10000L)
                                        } else {
                                            stopTracking()
                                        }
                                    },
                                    isCurrentLocationSaved = matchedSavedLocation != null,
                                    onToggleSaveCurrentLocation = {
                                        if (matchedSavedLocation != null) {
                                            vm.removeSavedLocation(matchedSavedLocation.id)
                                        } else {
                                            vm.saveCurrentLocationToList()
                                        }
                                    },
                                    atmosphericConditions = atmosphericConditions,
                                    effectiveAtmosphericConditions = effectiveAtmosphericConditions,
                                    onAtmosphericConditionsChange = vm::setAtmosphericConditions,
                                    useLiveWeather = appSettings.useLiveWeather,
                                    onUseLiveWeatherChange = vm::setUseLiveWeather,
                                    weatherState = weatherState,
                                    isLiveWeatherApplied = isLiveWeatherApplied,
                                    isLiveWeatherPausedByTimeMachine = isLiveWeatherPausedByTimeMachine,
                                    liveHourlyCalibration = liveHourlyCalibration,
                                    isAutoUpdateEnabled = isAutoUpdateEnabled,
                                    onRefreshWeather = vm::refreshWeather,
                                    resolvedUnits = resolvedUnits,
                                    onSettingsClick = { showSettingsSheet = true },
                                    onBackClick = { finish() },
                                    showLocationButton = false,
                                )
                            },
                            contentWindowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ) { paddingValues ->
                        if (!isDataStoreLoaded) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text("Reading saved data...")
                                }
                            }
                            return@Scaffold
                        }

                        if (coordinates == null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text("Waiting for GPS location...")
                                }
                            }
                            LaunchedEffect(Unit) {
                                requestOneOffLocation()
                            }
                            return@Scaffold
                        }

                        if (!isEphemerisReady) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text("Calculating Ephemeris...")
                                }
                            }
                            return@Scaffold
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(paddingValues),
                        ) {
                            Maps(
                                selectedMapType = selectedMapType,
                                locationStatus = locationStatus,
                                isTracking = isTracking,
                                onLocationClick = {
                                    vm.onLocationRequestStarted()
                                    requestOneOffLocation()
                                },
                                onToggleTracking = { enableTracking ->
                                    vm.setContinuousTracking(enableTracking)
                                    if (enableTracking) {
                                        startContinuousTracking(10000L)
                                    } else {
                                        stopTracking()
                                    }
                                },
                            )
                        }
                        }

                        HeliosBottomDock(
                            time = currentTime,
                            coordinates = coordinates,
                            isAutoUpdate = isAutoUpdateEnabled,
                            onTimeChange = vm::setTime,
                            onAutoUpdateChange = vm::setAutoUpdateEnabled,
                            onResetToNow = vm::resetToNow,
                            selectedIndex = selectedTabIndex,
                            onSelectTab = { index -> selectedTabIndex = index },
                            items = MapsNavbarItems.items,
                            lightPhasePreferences = appSettings.lightPhasePreferences,
                            showScrim = false,
                            aboveTimeMachine = {
                                AnimatedVisibility(
                                    visible = exposureBarState.isActive,
                                    enter = fadeIn(tween(180)) + expandVertically(
                                        animationSpec = tween(200),
                                        expandFrom = Alignment.Bottom,
                                    ),
                                    exit = fadeOut(tween(150)) + shrinkVertically(
                                        animationSpec = tween(180),
                                        shrinkTowards = Alignment.Bottom,
                                    ),
                                ) {
                                    ExposureTimerBar(
                                        state = exposureBarState,
                                        onTogglePlayPause = vm::toggleExposure,
                                        onSkipNext = vm::skipExposureSegment,
                                        onReset = vm::resetExposure,
                                        onClick = {
                                            startActivity(Intent(this@MapsActivity, ExposureActivity::class.java))
                                        },
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                }
                            },
                            onDockHeightChange = { bottomDockHeight = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    SettingsBottomSheet(
                        settings = appSettings,
                        onSetUnitSystem = vm::setUnitSystem,
                        onSetCustomUnits = vm::setCustomUnits,
                        onSetUseHorizonDip = vm::setUseHorizonDip,
                        onSetUseInstantaneousSemidiameter = vm::setUseInstantaneousSemidiameter,
                        onSetCoordinateFormat = vm::setCoordinateFormat,
                        onSetTimeFormat = vm::setTimeFormat,
                        onSetTrajectoryCenterMode = vm::setTrajectoryCenterMode,
                        onSetLightPhasePreferences = vm::setLightPhasePreferences,
                        showBottomSheet = showSettingsSheet,
                        onShowBottomSheetChange = { showSettingsSheet = it },
                    )
                }
                }
            }
        }
    }

    companion object {
        const val EXTRA_INITIAL_MAP_TYPE = "initial_map_type"
    }
}
