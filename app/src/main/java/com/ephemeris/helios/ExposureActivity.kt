package com.ephemeris.helios

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import com.ephemeris.helios.ui.composables.ExposureNavbarItems
import com.ephemeris.helios.ui.composables.ExposureTimerBar
import com.ephemeris.helios.ui.composables.HeliosBottomDock
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.SettingsBottomSheet
import com.ephemeris.helios.ui.composables.TopBar
import com.ephemeris.helios.ui.composables.rememberFabScrollConnection
import com.ephemeris.helios.ui.composables.cards.CelestialBodyTelemetry
import com.ephemeris.helios.ui.composables.cards.MetricDetailPanel
import com.ephemeris.helios.ui.composables.cards.PinnedCompactTelemetryHeader
import com.ephemeris.helios.ui.composables.charts.MetricDetailType
import com.ephemeris.helios.ui.screens.ExposureTab
import com.ephemeris.helios.ui.screens.ExposureTabPage
import com.ephemeris.helios.service.ExposureTimerNotification
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.ui.viewmodels.ExposureViewModel
import com.ephemeris.helios.ui.viewmodels.MainViewModel
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.LocationPermissionWrapper
import com.ephemeris.helios.utils.calc.YearlyChartEngine
import com.ephemeris.helios.utils.charts.LocalTrajectoryCenterMode
import com.ephemeris.helios.utils.datastore.MoonDeclinationMode as PrefMoonDeclinationMode
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import kotlin.math.abs

class ExposureActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModel()
    private val exposureVm: ExposureViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val pagerState = rememberPagerState(initialPage = 0) { ExposureNavbarItems.items.size }
            val coroutineScope = rememberCoroutineScope()

            val coordinates by vm.coordinates.collectAsStateWithLifecycle()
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

            val exposureUiState by exposureVm.uiState.collectAsStateWithLifecycle()
            val timerRuntime by exposureVm.timerRuntime.collectAsStateWithLifecycle()
            val vitaminDSession by exposureVm.vitaminDSession.collectAsStateWithLifecycle()
            val exposureBarState by exposureVm.barState.collectAsStateWithLifecycle()

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted) {
                    exposureVm.refreshNotification()
                }
            }

            LaunchedEffect(Unit) {
                exposureVm.ensureWeatherLoaded(force = false)
            }

            val coordinateFormat = appSettings.coordinateFormat
            val customTimezoneId = appSettings.customTimezoneId
            val atmosphericConditions = appSettings.atmosphericConditions
            val context = LocalContext.current
            val locale = LocalLocale.current.platformLocale
            val resolvedUnits = remember(appSettings.unitSystem, appSettings.customUnits, locale) {
                appSettings.resolvedUnits(locale)
            }
            val is24HourFormat = appSettings.timeFormat.is24Hour(context)

            var activeDetail by remember { mutableStateOf<MetricDetailType?>(null) }
            var showSettingsSheet by remember { mutableStateOf(false) }
            var isFabVisible by remember { mutableStateOf(true) }
            val fabScrollConnection = rememberFabScrollConnection { isFabVisible = it }

            LaunchedEffect(pagerState.currentPage) {
                isFabVisible = true
            }

            val isExposureRunning = exposureBarState.isRunning
            val hasActiveExposureSession = exposureBarState.isActive
            val onToggleExposureWithPermission: () -> Unit = {
                if (!isExposureRunning &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !ExposureTimerNotification.canPostNotifications(context)
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                exposureVm.toggleExposure()
            }

            val snackbarHostState = remember { SnackbarHostState() }

            val detailNavState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
            NavigationBackHandler(
                state = detailNavState,
                isBackEnabled = activeDetail != null,
                onBackCompleted = { activeDetail = null },
            )

            val tabNavState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
            NavigationBackHandler(
                state = tabNavState,
                isBackEnabled = activeDetail == null && pagerState.currentPage != 0,
                onBackCompleted = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(0)
                    }
                },
            )

            val activeTimerBadges = remember(vitaminDSession.isRunning, timerRuntime.isRunning) {
                buildSet {
                    if (vitaminDSession.isRunning) add(1)
                    if (timerRuntime.isRunning) add(2)
                }
            }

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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                        ) {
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
                                            atmosphericConditions = atmosphericConditions,
                                            effectiveAtmosphericConditions = effectiveAtmosphericConditions,
                                            onAtmosphericConditionsChange = vm::setAtmosphericConditions,
                                            useLiveWeather = appSettings.useLiveWeather,
                                            onUseLiveWeatherChange = vm::setUseLiveWeather,
                                            weatherState = weatherState,
                                            isLiveWeatherApplied = isLiveWeatherApplied,
                                            isLiveWeatherPausedByTimeMachine = isLiveWeatherPausedByTimeMachine,
                                            onRefreshWeather = vm::refreshWeather,
                                            resolvedUnits = resolvedUnits,
                                            onSettingsClick = { showSettingsSheet = true },
                                            onBackClick = { finish() },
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

                                    val ui = exposureUiState
                                    if (!isEphemerisReady || ui == null) {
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

                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(paddingValues),
                                    ) {
                                        // Always-collapsed compact Sun telemetry recap row directly below TopBar
                                        PinnedCompactTelemetryHeader(
                                            currentAltitude = ui.sun.altitude,
                                            currentAzimuth = ui.sun.azimuth,
                                            body = CelestialBodyTelemetry.SUN,
                                            phase = ui.sun.phase,
                                        )

                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                                .nestedScroll(fabScrollConnection),
                                        ) { page ->
                                            val childOwner = rememberNavigationEventDispatcherOwner(
                                                enabled = pagerState.currentPage == page && activeDetail == null,
                                            )
                                            val tab = when (ExposureNavbarItems.items[page].route) {
                                                ExposureNavbarItems.ROUTE_VITAMIN_D -> ExposureTab.VITAMIN_D
                                                ExposureNavbarItems.ROUTE_ACTIVITY -> ExposureTab.ACTIVITY
                                                else -> ExposureTab.EXPOSURE
                                            }
                                            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides childOwner) {
                                                ExposureTabPage(
                                                    tab = tab,
                                                    ui = ui,
                                                    timerRuntime = timerRuntime,
                                                    vitaminDSession = vitaminDSession,
                                                    viewModel = exposureVm,
                                                    onOpenUvDetail = { activeDetail = MetricDetailType.SUN_UV_INDEX },
                                                    onNavigateToExposureTab = {
                                                        coroutineScope.launch {
                                                            pagerState.animateScrollToPage(0)
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(
                                    visible = activeDetail != null && coordinates != null,
                                    enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 14 },
                                    exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 14 },
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    val detail = activeDetail
                                    val coords = coordinates
                                    if (detail != null && coords != null) {
                                        MetricDetailPanel(
                                            detailType = detail,
                                            currentTime = currentTime,
                                            coordinates = coords,
                                            conditions = effectiveAtmosphericConditions,
                                            onDismiss = { activeDetail = null },
                                            resolvedUnits = resolvedUnits,
                                            lightPhasePreferences = appSettings.lightPhasePreferences,
                                            initialIrradianceMode = appSettings.irradianceMode,
                                            initialIlluminanceMode = appSettings.illuminanceMode,
                                            initialMoonIlluminanceMode = appSettings.moonIlluminanceMode,
                                            initialColorTempMode = appSettings.colorTempMode,
                                            initialMoonColorTempMode = appSettings.moonColorTempMode,
                                            initialMoonDeclinationMode = when (appSettings.moonDeclinationMode) {
                                                PrefMoonDeclinationMode.GEOCENTRIC -> YearlyChartEngine.MoonDeclinationMode.GEOCENTRIC
                                                PrefMoonDeclinationMode.TOPOCENTRIC -> YearlyChartEngine.MoonDeclinationMode.TOPOCENTRIC
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }

                            // Persistent floating dock: collapsible TimeMachine + Exposure 3-tab icon Navbar
                            HeliosBottomDock(
                                time = currentTime,
                                coordinates = coordinates,
                                isAutoUpdate = isAutoUpdateEnabled,
                                onTimeChange = vm::setTime,
                                onAutoUpdateChange = vm::setAutoUpdateEnabled,
                                onResetToNow = vm::resetToNow,
                                selectedIndex = pagerState.currentPage,
                                onSelectTab = { index ->
                                    activeDetail = null
                                    coroutineScope.launch {
                                        if (abs(index - pagerState.currentPage) <= 1) {
                                            pagerState.animateScrollToPage(index)
                                        } else {
                                            pagerState.scrollToPage(index)
                                        }
                                    }
                                },
                                items = ExposureNavbarItems.items,
                                badgeIndices = activeTimerBadges,
                                lightPhasePreferences = appSettings.lightPhasePreferences,
                                aboveTimeMachine = {
                                    AnimatedVisibility(
                                        visible = hasActiveExposureSession,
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
                                            onTogglePlayPause = onToggleExposureWithPermission,
                                            onSkipNext = exposureVm::skipToNextSegment,
                                            onReset = exposureVm::resetExposure,
                                            modifier = Modifier.padding(bottom = 8.dp),
                                        )
                                    }
                                },
                                floatingActionButton = {
                                    AnimatedVisibility(
                                        visible = isFabVisible &&
                                            activeDetail == null &&
                                            isDataStoreLoaded &&
                                            coordinates != null &&
                                            isEphemerisReady &&
                                            exposureUiState != null,
                                        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f),
                                        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.8f),
                                    ) {
                                        FloatingActionButton(
                                            onClick = onToggleExposureWithPermission,
                                        ) {
                                            Icon(
                                                imageVector = if (isExposureRunning) {
                                                    Icons.Rounded.Pause
                                                } else {
                                                    Icons.Rounded.PlayArrow
                                                },
                                                contentDescription = when {
                                                    isExposureRunning -> "Pause exposure"
                                                    timerRuntime.isCompleted -> "Restart exposure"
                                                    hasActiveExposureSession -> "Resume exposure"
                                                    else -> "Start exposure"
                                                },
                                            )
                                        }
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
}
