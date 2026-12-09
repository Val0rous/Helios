package com.ephemeris.helios.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.FreeBreakfast
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedToggleButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.data.WeatherApiClient
import com.ephemeris.helios.data.WeatherHourForecast
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.ui.composables.cards.SmallCardRow
import com.ephemeris.helios.ui.composables.cards.UvIntensity
import com.ephemeris.helios.ui.composables.charts.DecalobeShape
import com.ephemeris.helios.ui.composables.charts.uvTierDotColor
import com.ephemeris.helios.ui.composables.entries.HeaderEntry
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.data.SunbathingTimerRuntime
import com.ephemeris.helios.data.VitaminDSessionRuntime
import com.ephemeris.helios.ui.viewmodels.ExposureUiState
import com.ephemeris.helios.ui.viewmodels.ExposureViewModel
import com.ephemeris.helios.ui.viewmodels.SunbathingTimerConfig
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.ActivityAdvice
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.BurnTimeEstimate
import com.ephemeris.helios.utils.calc.ClothingCoverage
import com.ephemeris.helios.utils.calc.CoverageSummary
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.HorizontalSunAlignment
import com.ephemeris.helios.utils.calc.MedDoseTier
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.ProtectionAccessory
import com.ephemeris.helios.utils.calc.RotationTimerMode
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.calc.SunbathingPosition
import com.ephemeris.helios.utils.calc.SunbathingSchedule
import com.ephemeris.helios.utils.calc.TanningEstimate
import com.ephemeris.helios.utils.calc.TanningSuitability
import com.ephemeris.helios.utils.calc.TanningTier
import com.ephemeris.helios.utils.calc.VitaminDEstimate
import com.ephemeris.helios.utils.calc.VitaminDGoalPreset
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ExposureScreen(
    ui: ExposureUiState,
    timerRuntime: SunbathingTimerRuntime,
    vitaminDSession: VitaminDSessionRuntime,
    viewModel: ExposureViewModel,
    modifier: Modifier = Modifier,
    onOpenUvDetail: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
) {
    val locale = LocalLocale.current.platformLocale
    val resolvedUnits = remember(ui.unitSystem, ui.customUnits, locale) {
        ui.unitSystem.resolve(locale = locale, customUnits = ui.customUnits)
    }

    var vitaminDExpanded by rememberSaveable { mutableStateOf(true) }
    var weatherExpanded by rememberSaveable { mutableStateOf(true) }
    var activityExpanded by rememberSaveable { mutableStateOf(true) }
    var timerExpanded by rememberSaveable { mutableStateOf(true) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(
            top = 12.dp,
            bottom = 16.dp + LocalBottomDockHeight.current,
        ),
        modifier = modifier.fillMaxSize(),
    ) {
        // 1. Compact profile & gear recap at the top opening the Exposure Settings bottom sheet
        item(key = "exposure_profile_strip") {
            ActivityProfileStrip(
                skinType = ui.skinType,
                medMultiplier = ui.medMultiplier,
                spf = ui.spf,
                clothing = ui.clothing,
                accessories = ui.accessories,
                coverage = ui.coverage,
                reapplyMinutes = ui.burnEstimate.reapplyMinutes,
                onClick = onOpenProfile,
            )
        }

        // 2. Hero row: UV Index Decalobe tile + Time-to-Burn / MED tile
        item(key = "exposure_hero") {
            SmallCardRow(
                disableInnerHorizontalPadding = true,
                leftFullBleed = true,
                leftShape = DecalobeShape,
                rightFullBleed = true,
                forceSquare = true,
                leftCard = {
                    UvIntensity(
                        currentUvIntensity = ui.sun.metrics.uvIntensity,
                        peakUvIntensity = ui.sun.dailyPeakMetrics.uvIntensity,
                    )
                },
                rightCard = {
                    TimeToBurnTile(
                        burnEstimate = ui.burnEstimate,
                        skinType = ui.skinType,
                        spf = ui.spf,
                        isLiveWeatherApplied = ui.isLiveWeatherApplied,
                        isAutoUpdateEnabled = ui.isAutoUpdateEnabled,
                        effectiveConditions = ui.effectiveConditions,
                    )
                },
                onLeftClick = onOpenUvDetail,
                onRightClick = onOpenProfile,
            )
        }

        // 3. Vitamin D Synthesis & Live Exposure Session
        item(key = "exposure_vitamin_d") {
            VitaminDCard(
                estimate = ui.vitaminDEstimate,
                session = vitaminDSession,
                skinType = ui.skinType,
                spf = ui.spf,
                coverage = ui.coverage,
                showTimerYield = ui.activity == OutdoorActivity.SUNBATHING &&
                    ui.previewSchedule.segments.isNotEmpty(),
                timerSessionVitaminDIu = ui.timerSessionVitaminDIu,
                expanded = vitaminDExpanded,
                onToggleExpand = { vitaminDExpanded = !vitaminDExpanded },
            )
        }

        // 4. Next 6 Hours Weather (WeatherAPI)
        item(key = "exposure_weather_6h") {
            SixHourWeatherCard(
                weatherState = ui.weatherState,
                zoneId = ui.currentTime.zone,
                isLiveWeatherApplied = ui.isLiveWeatherApplied,
                isLiveWeatherPausedByTimeMachine = ui.isLiveWeatherPausedByTimeMachine,
                useLiveWeather = ui.useLiveWeather,
                resolvedUnits = resolvedUnits,
                expanded = weatherExpanded,
                onToggleExpand = { weatherExpanded = !weatherExpanded },
                onRefresh = { viewModel.ensureWeatherLoaded(force = true) },
            )
        }

        // 5. Outdoor Activity & Tailored Focus Advice
        item(key = "exposure_activity") {
            ActivityAdviceCard(
                selectedActivity = ui.activity,
                advice = ui.advice,
                expanded = activityExpanded,
                onToggleExpand = { activityExpanded = !activityExpanded },
                onSelectActivity = viewModel::setActivity,
            )
        }

        // 6. Sunbathing Rotation Timer & Tanning Window (shown when Sunbathing is selected)
        item(key = "exposure_sunbathing_timer") {
            AnimatedVisibility(
                visible = ui.activity == OutdoorActivity.SUNBATHING,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SunbathingTimerCard(
                    ui = ui,
                    config = ui.timerConfig,
                    previewSchedule = ui.previewSchedule,
                    runtime = timerRuntime,
                    expanded = timerExpanded,
                    onToggleExpand = { timerExpanded = !timerExpanded },
                    onModeChange = viewModel::setTimerMode,
                    onAlignmentChange = viewModel::setHorizontalAlignment,
                    onFixedMinutesChange = viewModel::setFixedMinutes,
                    onBreakMinutesChange = viewModel::setBreakMinutes,
                    onSoundAlertEnabledChange = viewModel::setSoundAlertEnabled,
                    onSoundAlertBeepsChange = viewModel::setSoundAlertBeeps,
                    onTogglePosition = viewModel::togglePosition,
                    onMoveUp = viewModel::movePositionUp,
                    onMoveDown = viewModel::movePositionDown,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExposureProfileBottomSheet(
    ui: ExposureUiState,
    viewModel: ExposureViewModel,
    showBottomSheet: Boolean,
    onShowBottomSheetChange: (Boolean) -> Unit,
) {
    if (!showBottomSheet) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = { onShowBottomSheetChange(false) },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        val navigationState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
        NavigationBackHandler(
            state = navigationState,
            isBackEnabled = true,
            onBackCompleted = {
                scope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) {
                        onShowBottomSheetChange(false)
                    }
                }
            },
        )

        val cardContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        val summarySubtitle = remember(ui.skinType, ui.spf, ui.clothing, ui.coverage, ui.vitaminDGoalIu) {
            "Type ${ui.skinType.roman} · ${ui.spf.label} · ${ui.clothing.shortLabel} (${ui.coverage.coveredPercent}%) · ${ExposureEngine.formatIu(ui.vitaminDGoalIu)}"
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_apparel),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exposure Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = summarySubtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SkinTypeCard(
                skinType = ui.skinType,
                medMultiplier = ui.medMultiplier,
                expanded = ui.skinTypeExpanded,
                onToggleExpand = { viewModel.setSkinTypeExpanded(!ui.skinTypeExpanded) },
                onSelectSkinType = viewModel::setSkinType,
                onMedMultiplierChange = viewModel::setMedMultiplier,
                horizontalPadding = 0.dp,
                containerColor = cardContainerColor,
            )

            VitaminDGoalCard(
                goalIu = ui.vitaminDGoalIu,
                expanded = ui.vitaminDGoalExpanded,
                onToggleExpand = { viewModel.setVitaminDGoalExpanded(!ui.vitaminDGoalExpanded) },
                onGoalChange = viewModel::setVitaminDGoalIu,
                horizontalPadding = 0.dp,
                containerColor = cardContainerColor,
            )

            SpfCard(
                spf = ui.spf,
                activity = ui.activity,
                expanded = ui.spfExpanded,
                onToggleExpand = { viewModel.setSpfExpanded(!ui.spfExpanded) },
                onSelectSpf = viewModel::setSpf,
                horizontalPadding = 0.dp,
                containerColor = cardContainerColor,
            )

            CoverageGearCard(
                clothing = ui.clothing,
                accessories = ui.accessories,
                coverage = ui.coverage,
                expanded = ui.coverageExpanded,
                onToggleExpand = { viewModel.setCoverageExpanded(!ui.coverageExpanded) },
                onSelectClothing = viewModel::setClothing,
                onToggleAccessory = viewModel::toggleAccessory,
                horizontalPadding = 0.dp,
                containerColor = cardContainerColor,
            )
        }
    }
}

@Composable
private fun ActivityProfileStrip(
    skinType: FitzpatrickSkinType,
    medMultiplier: Double,
    spf: SpfOption,
    clothing: ClothingCoverage,
    accessories: Set<ProtectionAccessory>,
    coverage: CoverageSummary,
    reapplyMinutes: Int?,
    onClick: () -> Unit,
) {
    val isStandardMed = abs(medMultiplier - 1.0) < 0.025
    val orderedGear = remember(accessories) {
        ProtectionAccessory.entries.filter { it in accessories }
    }
    val coverageGearText = remember(clothing, coverage.coveredPercent, orderedGear) {
        buildString {
            append("${clothing.label} · ${coverage.coveredPercent}%")
            if (orderedGear.isNotEmpty()) {
                append(" · ")
                append(orderedGear.joinToString(" ") { it.chipEmoji() })
            }
        }
    }

    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(skinType.swatchColorHex))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape,
                        ),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    val profileText = buildString {
                        append("Type ${skinType.roman}")
                        if (!isStandardMed) {
                            append(" · ${ExposureEngine.formatMedMultiplier(medMultiplier)} MED")
                        }
                        append(" · ${spf.label}")
                    }
                    Text(
                        text = profileText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = coverageGearText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
            ) {
                Text(
                    text = if (reapplyMinutes != null) "Reapply ${reapplyMinutes}m" else "Edit",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun VitaminDCard(
    estimate: VitaminDEstimate,
    session: VitaminDSessionRuntime,
    skinType: FitzpatrickSkinType,
    spf: SpfOption,
    coverage: CoverageSummary,
    showTimerYield: Boolean,
    timerSessionVitaminDIu: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val synthesizedRounded = session.synthesizedIu.roundToInt()
    val goalReached = session.hasStarted && synthesizedRounded >= estimate.goalIu
    val remainingIu = (estimate.goalIu - session.synthesizedIu).coerceAtLeast(0.0)
    val liveRemainingMinutes = if (remainingIu <= 0.0) {
        0
    } else if (estimate.currentRateIuPerMin >= 0.5) {
        (remainingIu / estimate.currentRateIuPerMin).roundToInt().coerceAtLeast(1)
    } else {
        null
    }

    val headerPillText = when {
        session.hasStarted -> "${ExposureEngine.formatIu(synthesizedRounded)} / ${estimate.goalIu}"
        estimate.minutesToGoal != null ->
            "${ExposureEngine.formatDurationCompact(estimate.minutesToGoal)} → ${ExposureEngine.formatIu(estimate.goalIu)}"
        else -> "Low UVB · ${ExposureEngine.formatIu(estimate.goalIu)}"
    }

    CollapsibleExposureCard(
        title = "Vitamin D",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        leading = {
            Icon(
                painter = painterResource(id = R.drawable.ic_clear_day),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        summary = {
            Surface(
                color = if (session.isRunning || goalReached) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (session.isRunning || goalReached) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                shape = CircleShape,
            ) {
                Text(
                    text = headerPillText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        },
    ) {
        // Live Synthesis & Time-to-Goal Highlight Surface
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (session.hasStarted) {
                            Text(
                                text = ExposureEngine.formatIu(synthesizedRounded),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (goalReached) {
                                    "Daily goal reached · ${ExposureEngine.formatTimerClock(session.elapsedSeconds)}"
                                } else {
                                    "of ${ExposureEngine.formatIu(estimate.goalIu)} · ${ExposureEngine.formatTimerClock(session.elapsedSeconds)}"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (goalReached) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        } else {
                            Text(
                                text = if (estimate.minutesToGoal != null) {
                                    ExposureEngine.formatDurationCompact(estimate.minutesToGoal)
                                } else {
                                    "Low UVB"
                                },
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (estimate.minutesToGoal != null) {
                                    "to reach ${ExposureEngine.formatIu(estimate.goalIu)} if started now"
                                } else {
                                    "Goal above remaining daylight UVB"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (estimate.isUvbSufficientNow) {
                                "~${estimate.currentRateIuPerMin.roundToInt()} IU/min"
                            } else {
                                "0 IU/min"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val rightSub = when {
                            goalReached -> "Target hit"
                            session.hasStarted && liveRemainingMinutes != null ->
                                "~${ExposureEngine.formatDurationCompact(liveRemainingMinutes)} left"
                            session.hasStarted -> "UVB too low"
                            else -> "Max today ${ExposureEngine.formatIu(estimate.maxRemainingTodayIu)}"
                        }
                        Text(
                            text = rightSub,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Goal progress bar (tracks live session if started, or achievable daylight share before start)
                val progressFraction = if (session.hasStarted) {
                    (session.synthesizedIu / estimate.goalIu.toDouble()).toFloat().coerceIn(0f, 1f)
                } else {
                    (estimate.iuIn15Min.toFloat() / estimate.goalIu.toFloat()).coerceIn(0f, 1f)
                }
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    strokeCap = StrokeCap.Round,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )

                // Quick projected yields ("if started now")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = CircleShape,
                    ) {
                        Text(
                            text = "15m: ~${ExposureEngine.formatIu(estimate.iuIn15Min)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = CircleShape,
                    ) {
                        Text(
                            text = "30m: ~${ExposureEngine.formatIu(estimate.iuIn30Min)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    if (showTimerYield) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Timer: ~${ExposureEngine.formatIu(timerSessionVitaminDIu)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Helpful burn-window comparison note
                if (estimate.minutesToGoal != null &&
                    !estimate.reachesGoalBeforeBurn &&
                    estimate.iuBeforeBurnLimit != null
                ) {
                    Text(
                        text = "Before your burn limit you'll synthesize ~${ExposureEngine.formatIu(estimate.iuBeforeBurnLimit)} — expose more skin or split across sessions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Text(
            text = "Calculated from UVB irradiance, Type ${skinType.roman} skin, ${spf.label}, and ${coverage.exposedPercent}% exposed body area.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VitaminDGoalCard(
    goalIu: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onGoalChange: (Int) -> Unit,
    horizontalPadding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    val nearestPreset = remember(goalIu) { VitaminDGoalPreset.nearestFor(goalIu) }
    val exactPreset = remember(goalIu) {
        VitaminDGoalPreset.entries.firstOrNull { it.iu == goalIu }
    }
    var showGoalDialog by remember { mutableStateOf(false) }

    CollapsibleExposureCard(
        title = "Vitamin D Goal",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        horizontalPadding = horizontalPadding,
        containerColor = containerColor,
        leading = {
            Icon(
                painter = painterResource(id = R.drawable.ic_clear_day),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        summary = {
            Text(
                text = ExposureEngine.formatIu(goalIu),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Daily Goal",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { onGoalChange(goalIu - ExposureEngine.VITAMIN_D_STEP_IU) },
                    enabled = goalIu > ExposureEngine.VITAMIN_D_MIN_GOAL_IU,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease Vitamin D goal",
                        modifier = Modifier.size(16.dp),
                    )
                }
                Surface(
                    onClick = { showGoalDialog = true },
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = CircleShape,
                ) {
                    Text(
                        text = ExposureEngine.formatIu(goalIu),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = { onGoalChange(goalIu + ExposureEngine.VITAMIN_D_STEP_IU) },
                    enabled = goalIu < ExposureEngine.VITAMIN_D_MAX_GOAL_IU,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase Vitamin D goal",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Text(
            text = if (exactPreset != null) {
                "${exactPreset.guideline} · ${exactPreset.summary}"
            } else {
                "Custom (${ExposureEngine.formatMcgFromIu(goalIu)}) · Near ${nearestPreset.guideline}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
    }

    if (showGoalDialog) {
        VitaminDGoalDialog(
            initialGoalIu = goalIu,
            onDismiss = { showGoalDialog = false },
            onConfirm = { newIu ->
                showGoalDialog = false
                onGoalChange(newIu)
            },
        )
    }
}

@Composable
private fun VitaminDGoalDialog(
    initialGoalIu: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember(initialGoalIu) { mutableStateOf(initialGoalIu.toString()) }
    val parsed = text.trim().toIntOrNull()
    val isValid = parsed != null &&
        parsed in ExposureEngine.VITAMIN_D_MIN_GOAL_IU..ExposureEngine.VITAMIN_D_MAX_GOAL_IU

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Daily Vitamin D Goal") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all { it.isDigit() }) {
                            text = input
                        }
                    },
                    singleLine = true,
                    label = {
                        Text(
                            text = if (isValid) {
                                "IU (${ExposureEngine.formatMcgFromIu(parsed)})"
                            } else {
                                "IU (${ExposureEngine.VITAMIN_D_MIN_GOAL_IU}–${ExposureEngine.VITAMIN_D_MAX_GOAL_IU})"
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = text.isNotEmpty() && !isValid,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    VitaminDGoalPreset.entries.forEach { preset ->
                        val isSelected = parsed == preset.iu
                        Surface(
                            onClick = { onConfirm(preset.iu) },
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = if (isSelected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "${preset.shortLabel} IU",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                        Text(
                                            text = preset.mcgLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                    Text(
                                        text = "${preset.guideline} · ${preset.summary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                if (isSelected) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = isValid,
            ) {
                Text("Set")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun CollapsibleExposureCard(
    title: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
    summary: (@Composable () -> Unit)? = null,
    horizontalPadding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "collapsibleChevron",
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (leading != null) {
                    leading()
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (summary != null) {
                    summary()
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun TimeToBurnTile(
    burnEstimate: BurnTimeEstimate,
    skinType: FitzpatrickSkinType,
    spf: SpfOption,
    isLiveWeatherApplied: Boolean,
    isAutoUpdateEnabled: Boolean,
    effectiveConditions: AtmosphericConditions,
) {
    val hasBurnTime = burnEstimate.protectedMinutes != null
    val isLowUvNow = burnEstimate.isLowUvNow
    val isProtectedAllDay = !isLowUvNow && !hasBurnTime && spf != SpfOption.NONE
    val isSafeBareToday = !isLowUvNow && !hasBurnTime && spf == SpfOption.NONE

    val primaryText = when {
        isLowUvNow -> if (burnEstimate.currentUvi < 0.05) "No UV" else "Low UV"
        hasBurnTime -> ExposureEngine.formatDurationCompact(burnEstimate.protectedMinutes)
        isProtectedAllDay -> "Protected"
        else -> "Safe today"
    }

    val subLine = when {
        isLowUvNow -> "No burn risk"
        hasBurnTime && spf != SpfOption.NONE -> {
            val bare = ExposureEngine.formatDurationCompact(
                burnEstimate.unprotectedMinutes ?: burnEstimate.instantaneousUnprotectedMinutes
            )
            "Bare $bare · ${spf.label}"
        }
        hasBurnTime -> "Type ${skinType.roman} · Bare skin"
        isProtectedAllDay && burnEstimate.unprotectedMinutes != null -> {
            val bare = ExposureEngine.formatDurationCompact(burnEstimate.unprotectedMinutes)
            "Bare $bare · ${spf.label}"
        }
        isProtectedAllDay -> "~${burnEstimate.remainingDayProtectedMedPercent}% dose · ${spf.label}"
        else -> "~${burnEstimate.remainingDayProtectedMedPercent}% burn dose left"
    }

    val tertiaryLine = when {
        hasBurnTime && burnEstimate.reapplyMinutes != null ->
            "Reapply ${burnEstimate.reapplyMinutes}m"
        isProtectedAllDay && burnEstimate.reapplyMinutes != null &&
            (burnEstimate.unprotectedMinutes != null || burnEstimate.currentUvi >= 1.5) ->
            "Reapply ${burnEstimate.reapplyMinutes}m"
        isSafeBareToday && burnEstimate.instantaneousProtectedMinutes != null ->
            "Now: ~${ExposureEngine.formatDurationCompact(burnEstimate.instantaneousProtectedMinutes)}"
        else -> null
    }

    val sourceLabel = when {
        isLiveWeatherApplied -> if (isAutoUpdateEnabled) "Live weather" else "Live · Today"
        !isAutoUpdateEnabled -> "TimeMachine"
        !effectiveConditions.isDefault -> effectiveConditions.skyConditionLabel
        else -> "Clear sky"
    }

    val protectedMin = burnEstimate.protectedMinutes
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val fills = LocalCustomColors.current.fills
    val rawDangerFill = when {
        protectedMin == null || protectedMin > 90 -> null
        protectedMin <= 20 -> fills.uvRed
        protectedMin <= 45 -> fills.uvOrange
        else -> fills.uvAmber
    }
    val hasDangerBg = rawDangerFill != null
    val tileBg = if (rawDangerFill != null) {
        rawDangerFill.copy(alpha = if (isDarkSurface) 0.42f else 0.65f).compositeOver(surfaceColor)
    } else {
        surfaceColor
    }
    val secondaryTextColor = if (hasDangerBg) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tileBg)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Box(modifier = Modifier.align(Alignment.TopCenter)) {
            HeaderEntry(
                text = "Time to Burn",
                textColor = MaterialTheme.colorScheme.onSurface,
                icon = R.drawable.ic_timer_filled,
                iconTint = MaterialTheme.colorScheme.onSurface,
                horizontalAlignment = Alignment.CenterHorizontally,
                iconSize = 18.dp,
                textSize = 14.5.sp,
                spacing = 5.dp,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Text(
                text = primaryText,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = if (hasBurnTime) 28.sp else 23.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = subLine,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = secondaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tertiaryLine != null) {
                Text(
                    text = tertiaryLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = when {
                        hasDangerBg -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                        isSafeBareToday -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.primary
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Surface(
            color = when {
                hasDangerBg -> surfaceColor.copy(alpha = 0.68f)
                isLiveWeatherApplied -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
            },
            contentColor = when {
                hasDangerBg -> MaterialTheme.colorScheme.onSurface
                isLiveWeatherApplied -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            shape = CircleShape,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun SixHourWeatherCard(
    weatherState: WeatherState,
    zoneId: ZoneId,
    isLiveWeatherApplied: Boolean,
    isLiveWeatherPausedByTimeMachine: Boolean,
    useLiveWeather: Boolean,
    resolvedUnits: ResolvedUnits,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
) {
    val is24Hour = LocalIs24HourFormat.current
    val snapshot = weatherState.snapshotOrNull
    val isLoading = weatherState is WeatherState.Loading

    val statusPill = when {
        weatherState is WeatherState.MissingApiKey -> "Key needed"
        isLiveWeatherApplied -> "Live sky active"
        isLiveWeatherPausedByTimeMachine -> "Paused · Other date"
        useLiveWeather -> "Connecting…"
        else -> "Manual sky"
    }

    CollapsibleExposureCard(
        title = "Next 6 Hours",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        leading = {
            Icon(
                painter = painterResource(id = R.drawable.ic_partly_cloudy_day),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        summary = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    color = if (isLiveWeatherApplied) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (isLiveWeatherApplied) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = CircleShape,
                ) {
                    Text(
                        text = statusPill,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }

                if (weatherState !is WeatherState.MissingApiKey) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(16.dp),
                        )
                    } else {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh 6-hour forecast",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        },
    ) {

            when {
                weatherState is WeatherState.MissingApiKey -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Weather service not configured",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Add CLOUDFLARE_WORKER_URL in secrets.properties to load the 6-hour forecast and optional live sky conditions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                snapshot != null -> {
                    val cur = snapshot.current
                    val tempNow = if (resolvedUnits.useFahrenheit) cur.tempF.roundToInt() else cur.tempC.roundToInt()
                    val windNow = if (resolvedUnits.useMiles) cur.windMph.roundToInt() else cur.windKph.roundToInt()
                    Text(
                        text = buildString {
                            if (snapshot.locationName.isNotBlank()) {
                                append(snapshot.locationName)
                                append(" · ")
                            }
                            append("$tempNow${resolvedUnits.tempShortLabel} ${cur.conditionText}")
                            append(" · Clouds ${cur.cloudCoverPercent}% · Wind $windNow ${resolvedUnits.windShortLabel}")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val hours = remember(snapshot) { snapshot.nextHours(count = 6) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        hours.forEach { slot ->
                            ForecastHourColumn(
                                slot = slot,
                                zoneId = zoneId,
                                is24Hour = is24Hour,
                                resolvedUnits = resolvedUnits,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (weatherState is WeatherState.Error) {
                        Text(
                            text = "Showing cached forecast · ${weatherState.message}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                weatherState is WeatherState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = weatherState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onRefresh),
                        ) {
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 6.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Loading 6-hour forecast from WeatherAPI…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

@Composable
private fun ForecastHourColumn(
    slot: WeatherHourForecast,
    zoneId: ZoneId,
    is24Hour: Boolean,
    resolvedUnits: ResolvedUnits,
    modifier: Modifier = Modifier,
) {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val timeLabel = remember(slot.timeEpochSec, zoneId, is24Hour) {
        val zdt = Instant.ofEpochSecond(slot.timeEpochSec).atZone(zoneId)
        if (is24Hour) {
            "%02d".format(zdt.hour)
        } else {
            val h12 = when (val h = zdt.hour % 12) {
                0 -> 12
                else -> h
            }
            val suffix = if (zdt.hour < 12) "a" else "p"
            "$h12$suffix"
        }
    }
    val tempVal = if (resolvedUnits.useFahrenheit) slot.tempF.roundToInt() else slot.tempC.roundToInt()
    val iconRes = WeatherApiClient.iconResForCondition(
        conditionCode = slot.conditionCode,
        isDay = slot.isDay,
        cloudCoverPercent = slot.cloudCoverPercent,
    )
    val uvDotColor = uvTierDotColor(slot.uv.toFloat(), isDarkSurface)
    val uvPillBgColor = uvDotColor ?: if (isDarkSurface) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    }
    val uvPillTextColor = when {
        uvDotColor == null -> MaterialTheme.colorScheme.onSurfaceVariant
        uvDotColor.luminance() > 0.20f -> Color(0xFF141218)
        else -> Color.White
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
        ) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = slot.conditionText,
                tint = Color.Unspecified,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = "$tempVal°",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (slot.precipChancePercent >= 20) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WaterDrop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(9.dp),
                    )
                    Text(
                        text = "${slot.precipChancePercent}%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else {
                Text(
                    text = "${slot.cloudCoverPercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Surface(
                color = uvPillBgColor,
                shape = CircleShape,
            ) {
                Text(
                    text = "UV ${slot.uv.roundToInt()}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontFamily = GoogleSansFlexRounded,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = uvPillTextColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun SkinTypeCard(
    skinType: FitzpatrickSkinType,
    medMultiplier: Double,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectSkinType: (FitzpatrickSkinType) -> Unit,
    onMedMultiplierChange: (Double) -> Unit,
    horizontalPadding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    val activeSwatchColor = Color(skinType.swatchColorHex)
    val isStandardMed = abs(medMultiplier - 1.0) < 0.025
    val medLabel = ExposureEngine.formatMedMultiplier(medMultiplier)
    val effectiveJoules = (skinType.medJoulesPerSqM * medMultiplier).roundToInt()
    val medTier = remember(medMultiplier) { MedDoseTier.forMultiplier(medMultiplier) }
    val tanningNote = remember(skinType, medMultiplier) {
        MedDoseTier.tanningCorrespondence(skinType, medMultiplier)
    }
    val customColors = LocalCustomColors.current

    CollapsibleExposureCard(
        title = "Skin Type & MED",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        horizontalPadding = horizontalPadding,
        containerColor = containerColor,
        leading = {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(activeSwatchColor)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
            )
        },
        summary = {
            Text(
                text = if (isStandardMed) {
                    "Type ${skinType.roman} · ${skinType.label}"
                } else {
                    "Type ${skinType.roman} · $medLabel MED"
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitzpatrickSkinType.entries.forEach { type ->
                val isSelected = type == skinType
                val swatchColor = Color(type.swatchColorHex)
                val textOnSwatch = if (swatchColor.luminance() > 0.45f) {
                    Color(0xFF2B1A10)
                } else {
                    Color.White
                }
                val ringColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Transparent
                    },
                    label = "skinRing",
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) ringColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            shape = CircleShape,
                        )
                        .clickable(role = Role.RadioButton) { onSelectSkinType(type) }
                        .padding(4.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(swatchColor),
                    ) {
                        Text(
                            text = type.roman,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Black else FontWeight.SemiBold,
                            color = textOnSwatch,
                        )
                    }
                }
            }
        }

        Text(
            text = "${skinType.reactionSummary} · 1 MED = ${skinType.medJoulesPerSqM.roundToInt()} J/m²",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        // MED Dose Threshold slider (0.25x to 4.0x in 0.05x steps)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "MED Dose Threshold",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    color = when (medTier) {
                        MedDoseTier.EXTREME -> MaterialTheme.colorScheme.errorContainer
                        MedDoseTier.MAXIMAL -> customColors.uvOrange.copy(alpha = 0.2f)
                        MedDoseTier.MINIMAL -> MaterialTheme.colorScheme.surfaceContainerHighest
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = when (medTier) {
                        MedDoseTier.EXTREME -> MaterialTheme.colorScheme.onErrorContainer
                        MedDoseTier.MAXIMAL -> MaterialTheme.colorScheme.onSurface
                        MedDoseTier.MINIMAL -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    shape = CircleShape,
                ) {
                    Text(
                        text = "$medLabel MED · $effectiveJoules J/m²",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            // Fine-grained slider from 0.25x to 4.0x MED in 0.05x steps
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Slider(
                    value = medMultiplier.toFloat().coerceIn(
                        ExposureEngine.MIN_MED_MULTIPLIER.toFloat(),
                        ExposureEngine.MAX_MED_MULTIPLIER.toFloat(),
                    ),
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw.toDouble() / ExposureEngine.MED_MULTIPLIER_STEP) *
                            ExposureEngine.MED_MULTIPLIER_STEP)
                            .coerceIn(ExposureEngine.MIN_MED_MULTIPLIER, ExposureEngine.MAX_MED_MULTIPLIER)
                        if (abs(snapped - medMultiplier) >= 0.001) {
                            onMedMultiplierChange(snapped)
                        }
                    },
                    valueRange = ExposureEngine.MIN_MED_MULTIPLIER.toFloat()..ExposureEngine.MAX_MED_MULTIPLIER.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "0.25×",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = when (medTier) {
                            MedDoseTier.SUB -> MaterialTheme.colorScheme.secondaryContainer
                            MedDoseTier.MINIMAL -> MaterialTheme.colorScheme.primaryContainer
                            MedDoseTier.MODERATE -> MaterialTheme.colorScheme.tertiaryContainer
                            MedDoseTier.MAXIMAL -> customColors.uvOrange.copy(alpha = 0.22f)
                            MedDoseTier.EXTREME -> MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = when (medTier) {
                            MedDoseTier.SUB -> MaterialTheme.colorScheme.onSecondaryContainer
                            MedDoseTier.MINIMAL -> MaterialTheme.colorScheme.onPrimaryContainer
                            MedDoseTier.MODERATE -> MaterialTheme.colorScheme.onTertiaryContainer
                            MedDoseTier.MAXIMAL -> MaterialTheme.colorScheme.onSurface
                            MedDoseTier.EXTREME -> MaterialTheme.colorScheme.onErrorContainer
                        },
                        shape = CircleShape,
                    ) {
                        Text(
                            text = medTier.pillLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = "4.0×",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = medTier.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val isOverTanningCapacity = remember(skinType, medMultiplier) {
                    MedDoseTier.isAboveTanningCapacity(skinType, medMultiplier)
                }
                Text(
                    text = tanningNote,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        isOverTanningCapacity -> MaterialTheme.colorScheme.error
                        medTier == MedDoseTier.MAXIMAL || medTier == MedDoseTier.EXTREME -> customColors.uvOrange
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

@Composable
private fun SpfCard(
    spf: SpfOption,
    activity: OutdoorActivity,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectSpf: (SpfOption) -> Unit,
    horizontalPadding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    val reapply = spf.reapplyIntervalMinutes(activity)

    CollapsibleExposureCard(
        title = "Sunscreen (SPF)",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        horizontalPadding = horizontalPadding,
        containerColor = containerColor,
        summary = {
            Surface(
                color = if (spf != SpfOption.NONE) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (spf != SpfOption.NONE) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                shape = CircleShape,
            ) {
                Text(
                    text = if (reapply != null) "${spf.label} · ${reapply}m" else "None",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        },
    ) {
        SegmentedButtonRow(
            items = SpfOption.presets,
            selectedItem = SpfOption.exactPresetFor(spf),
            onSelect = onSelectSpf,
        ) { option, selected ->
            Text(
                text = option.shortLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Custom SPF",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = when (spf) {
                        SpfOption.NONE -> "None (0)"
                        SpfOption.SPF_50_PLUS -> "SPF 50+ (70–100+)"
                        else -> spf.label
                    },
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            SpfCustomSlider(
                spfValue = spf.spfValue,
                onSelectSpfValue = { chosen ->
                    if (chosen != spf.spfValue) {
                        onSelectSpf(SpfOption.fromValue(chosen))
                    }
                },
            )
        }

        Text(
            text = when {
                spf == SpfOption.SPF_50_PLUS && reapply != null ->
                    "SPF 50+ covers SPF 70, 100, etc. — all block ~99% of UVB and behave the same in real-world use. Reapply every $reapply min for ${activity.shortLabel.lowercase()}."
                reapply != null ->
                    "Reapply every $reapply min for ${activity.shortLabel.lowercase()}. Higher labels (SPF 70, 100) behave the same as 50+ (~99% UVB blocked)."
                else ->
                    "No sunscreen applied — burn time reflects bare skin."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val SPF_SLIDER_LABELS = listOf(
    0 to "0",
    6 to "6",
    15 to "15",
    30 to "30",
    50 to "50",
    60 to "50+",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpfCustomSlider(
    spfValue: Int,
    onSelectSpfValue: (Int) -> Unit,
) {
    val activeTrackColor = MaterialTheme.colorScheme.primary
    val inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer
    val activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f)
    val inactiveTickColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)

    val clampedSpf = spfValue.coerceIn(SpfOption.MIN_SPF, SpfOption.MAX_SPF).toFloat()
    val sliderState = remember {
        SliderState(
            value = clampedSpf,
            steps = 0,
            trackRange = SpfOption.MIN_SPF.toFloat()..SpfOption.MAX_SPF.toFloat(),
        )
    }
    sliderState.value = clampedSpf

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                onSelectSpfValue(SpfOption.nearestSliderValue(raw))
            },
            track = { state ->
                SpfSplitSliderTrack(
                    sliderState = state,
                    activeTrackColor = activeTrackColor,
                    inactiveTrackColor = inactiveTrackColor,
                    activeTickColor = activeTickColor,
                    inactiveTickColor = inactiveTickColor,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        // Position each label directly in line with the exact thumb center for its SPF value
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                SPF_SLIDER_LABELS.forEach { (value, label) ->
                    val isCurrent = spfValue == value
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
            val totalWidth = constraints.maxWidth
            val height = placeables.maxOfOrNull { it.height } ?: 0
            // Material 3 1.5.0 Slider thumb core width is 4.dp -> track starts at 2.dp inset
            val thumbHalfPx = 2.dp.toPx()
            val trackSpan = (totalWidth - 2f * thumbHalfPx).coerceAtLeast(1f)
            val maxSpf = SpfOption.MAX_SPF.toFloat()

            layout(totalWidth, height) {
                placeables.forEachIndexed { index, placeable ->
                    val fraction = SPF_SLIDER_LABELS[index].first / maxSpf
                    val centerX = thumbHalfPx + trackSpan * fraction
                    val x = (centerX - placeable.width / 2f)
                        .roundToInt()
                        .coerceIn(0, (totalWidth - placeable.width).coerceAtLeast(0))
                    placeable.placeRelative(x, 0)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpfSplitSliderTrack(
    sliderState: SliderState,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    activeTickColor: Color,
    inactiveTickColor: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp),
    ) {
        val w = size.width
        val h = size.height
        val outerR = CornerRadius(h / 2f, h / 2f)
        val innerR = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val thumbGap = 8.dp.toPx() // 2.dp half thumb + 6.dp Material 3 thumb-track gap

        val frac = sliderState.coercedValueAsFraction
        val thumbX = w * frac
        val x50 = w * (50f / SpfOption.MAX_SPF.toFloat())
        val splitGap = ((w - x50) * 0.36f).coerceIn(10.dp.toPx(), 18.dp.toPx())
        val leftEnd = x50
        val rightStart = (x50 + splitGap).coerceAtMost(w - thumbGap - 8.dp.toPx())

        fun drawBar(startX: Float, endX: Float, color: Color, roundLeft: Boolean, roundRight: Boolean) {
            if (endX - startX <= 1f) return
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(left = startX, top = 0f, right = endX, bottom = h),
                        topLeft = if (roundLeft) outerR else innerR,
                        bottomLeft = if (roundLeft) outerR else innerR,
                        topRight = if (roundRight) outerR else innerR,
                        bottomRight = if (roundRight) outerR else innerR,
                    ),
                )
            }
            drawPath(path = path, color = color)
        }

        // Segment 1: SPF 0..50
        val leftActiveEnd = (thumbX - thumbGap).coerceAtMost(leftEnd)
        if (leftActiveEnd > 1f) {
            val touchesEnd = thumbX >= rightStart
            drawBar(
                startX = 0f,
                endX = leftActiveEnd,
                color = activeTrackColor,
                roundLeft = true,
                roundRight = touchesEnd,
            )
        }

        val leftInactiveStart = (thumbX + thumbGap).coerceAtLeast(0f)
        if (leftEnd - leftInactiveStart > 1f) {
            drawBar(
                startX = leftInactiveStart,
                endX = leftEnd,
                color = inactiveTrackColor,
                roundLeft = false,
                roundRight = true,
            )
        }

        // Visual gap between leftEnd (50) and rightStart (50+) is intentionally left open

        // Segment 2: SPF 50+ cap
        if (thumbX >= rightStart) {
            val capActiveEnd = (thumbX - thumbGap).coerceAtMost(w)
            if (capActiveEnd - rightStart > 1f) {
                drawBar(
                    startX = rightStart,
                    endX = capActiveEnd,
                    color = activeTrackColor,
                    roundLeft = true,
                    roundRight = false,
                )
            }
        } else {
            drawBar(
                startX = rightStart,
                endX = w,
                color = inactiveTrackColor,
                roundLeft = true,
                roundRight = true,
            )
        }

        // Subtle alignment dots at labeled values (0, 6, 15, 30, 50, 50+) when clear of the thumb
        val dotRadius = 2.dp.toPx()
        val cy = h / 2f
        for ((value, _) in SPF_SLIDER_LABELS) {
            val dotX = (w * (value / SpfOption.MAX_SPF.toFloat()))
                .coerceIn(h / 2f, w - h / 2f)
            if (abs(dotX - thumbX) < thumbGap + dotRadius) continue
            // Keep dots inside either left segment or right 50+ cap
            if (dotX > leftEnd - dotRadius && dotX < rightStart + dotRadius) continue
            val isActiveDot = dotX < thumbX
            drawCircle(
                color = if (isActiveDot) activeTickColor else inactiveTickColor,
                radius = dotRadius,
                center = Offset(dotX, cy),
            )
        }
    }
}

@Composable
private fun CoverageGearCard(
    clothing: ClothingCoverage,
    accessories: Set<ProtectionAccessory>,
    coverage: CoverageSummary,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectClothing: (ClothingCoverage) -> Unit,
    onToggleAccessory: (ProtectionAccessory) -> Unit,
    horizontalPadding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    CollapsibleExposureCard(
        title = "Coverage & Gear",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        horizontalPadding = horizontalPadding,
        containerColor = containerColor,
        summary = {
            Text(
                text = "${clothing.shortLabel} · ${coverage.coveredPercent}%",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        },
    ) {
        LinearProgressIndicator(
            progress = { (coverage.coveredPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            strokeCap = StrokeCap.Round,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )

        SegmentedButtonRow(
            items = ClothingCoverage.entries,
            selectedItem = clothing,
            onSelect = onSelectClothing,
        ) { item, selected ->
            Text(
                text = item.shortLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ProtectionAccessory.entries.forEach { accessory ->
                val isSelected = accessory in accessories
                FilterChip(
                    selected = isSelected,
                    onClick = { onToggleAccessory(accessory) },
                    label = {
                        Text(
                            text = accessory.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            } else {
                                Text(
                                    text = accessory.chipEmoji(),
                                    fontSize = 14.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    },
                )
            }
        }

        Text(
            text = if (coverage.stillExposedZones.isNotEmpty()) {
                "${coverage.coveredPercent}% covered · Uncovered: ${coverage.stillExposedZones.joinToString(", ")}"
            } else {
                "${coverage.coveredPercent}% covered · Minimal exposed skin"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActivityAdviceCard(
    selectedActivity: OutdoorActivity,
    advice: ActivityAdvice,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectActivity: (OutdoorActivity) -> Unit,
) {
    CollapsibleExposureCard(
        title = "Activity Focus",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        leading = {
            Icon(
                painter = painterResource(id = R.drawable.ic_beach_access_filled),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        summary = {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = CircleShape,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = selectedActivity.activityIcon(),
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = selectedActivity.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val activityRows = remember {
                listOf(
                    listOf(
                        OutdoorActivity.EVERYDAY,
                        OutdoorActivity.RUNNING,
                        OutdoorActivity.TREKKING,
                        OutdoorActivity.CYCLING,
                    ),
                    listOf(
                        OutdoorActivity.SUNBATHING,
                        OutdoorActivity.SWIMMING,
                        OutdoorActivity.SKIING,
                    ),
                )
            }
            activityRows.forEach { rowActivities ->
                SegmentedButtonRow(
                    items = rowActivities,
                    selectedItem = selectedActivity,
                    onSelect = onSelectActivity,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                ) { activity, selected ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = activity.activityIcon(),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = activity.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = advice.headline,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (advice.priorityBodyAreas.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = "Watch these spots",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            advice.priorityBodyAreas.forEach { zone ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = CircleShape,
                                ) {
                                    Text(
                                        text = zone,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                advice.tips.forEach { tip ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = tip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TanningWindowBanner(
    estimate: TanningEstimate,
    spf: SpfOption,
    positionsPerSide: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val expandedBadgeText = if (!estimate.isAdvisable) {
        "Not advisable"
    } else {
        "Per side · ${spf.label}"
    }
    val collapsedBadgeText = when {
        !estimate.isAdvisable -> "Not advisable"
        estimate.isUvTooLowNow -> "Low UV"
        estimate.plannedMedPercent != null && estimate.activeTier != null ->
            "${estimate.plannedMedPercent}% · ${estimate.activeTier.label}"
        else -> expandedBadgeText
    }
    val badgeText = if (expanded) expandedBadgeText else collapsedBadgeText
    val badgeContainer = when {
        !estimate.isAdvisable -> MaterialTheme.colorScheme.errorContainer
        !expanded && estimate.activeTier == TanningTier.OVER_MAX -> MaterialTheme.colorScheme.errorContainer
        !expanded && estimate.activeTier == TanningTier.MAX -> MaterialTheme.colorScheme.errorContainer
        estimate.suitability == TanningSuitability.NARROW_MARGIN -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeContent = when {
        !estimate.isAdvisable -> MaterialTheme.colorScheme.onErrorContainer
        !expanded && (estimate.activeTier == TanningTier.OVER_MAX || estimate.activeTier == TanningTier.MAX) ->
            MaterialTheme.colorScheme.onErrorContainer
        estimate.suitability == TanningSuitability.NARROW_MARGIN -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "tanningWindowChevron",
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Tanning Window · Type ${estimate.skinType.roman}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        color = badgeContainer,
                        contentColor = badgeContent,
                        shape = CircleShape,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse tanning window" else "Expand tanning window",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (estimate.isAdvisable && estimate.tiers.isNotEmpty()) {
                        val customColors = LocalCustomColors.current
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            estimate.tiers.forEachIndexed { index, tierWindow ->
                                val isActive = !estimate.isUvTooLowNow &&
                                    estimate.activeTier == tierWindow.tier
                                val tileShape = when (index) {
                                    0 -> RoundedCornerShape(
                                        topStart = 14.dp,
                                        bottomStart = 14.dp,
                                        topEnd = 6.dp,
                                        bottomEnd = 6.dp,
                                    )
                                    estimate.tiers.lastIndex -> RoundedCornerShape(
                                        topStart = 6.dp,
                                        bottomStart = 6.dp,
                                        topEnd = 14.dp,
                                        bottomEnd = 14.dp,
                                    )
                                    else -> RoundedCornerShape(6.dp)
                                }
                                val containerColor = when {
                                    !isActive -> MaterialTheme.colorScheme.surfaceContainer
                                    tierWindow.tier == TanningTier.MAX -> MaterialTheme.colorScheme.errorContainer
                                    tierWindow.tier == TanningTier.ELEVATED -> customColors.uvOrange.copy(alpha = 0.18f)
                                    else -> MaterialTheme.colorScheme.secondaryContainer
                                }
                                val borderColor = when {
                                    !isActive -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                    tierWindow.tier == TanningTier.MAX -> MaterialTheme.colorScheme.error
                                    tierWindow.tier == TanningTier.ELEVATED -> customColors.uvOrange
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val primaryTextColor = when {
                                    !isActive -> MaterialTheme.colorScheme.onSurface
                                    tierWindow.tier == TanningTier.MAX -> MaterialTheme.colorScheme.onErrorContainer
                                    tierWindow.tier == TanningTier.ELEVATED -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                                }
                                val secondaryTextColor = when {
                                    !isActive -> MaterialTheme.colorScheme.onSurfaceVariant
                                    tierWindow.tier == TanningTier.MAX -> MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                    tierWindow.tier == TanningTier.ELEVATED -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                                    else -> MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                }

                                Surface(
                                    color = containerColor,
                                    shape = tileShape,
                                    border = BorderStroke(1.dp, borderColor),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(1.dp),
                                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = tierWindow.tier.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                            color = secondaryTextColor,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        Text(
                                            text = ExposureEngine.formatDurationRangeCompact(
                                                tierWindow.startMinutes,
                                                tierWindow.endMinutes,
                                            ),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = primaryTextColor,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        Text(
                                            text = tierWindow.percentRangeLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = secondaryTextColor,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        // Effective % of MED (or Low UV now) for the user's chosen window
                        val plannedDurationText = estimate.plannedPerSideMinutes?.let { mins ->
                            val compact = ExposureEngine.formatDurationCompact(mins)
                            if (positionsPerSide > 1) "$compact/side · $positionsPerSide pos" else "$compact/side"
                        } ?: "Per side"
                        val statusText = when {
                            estimate.isUvTooLowNow -> "0% MED · Low UV now"
                            estimate.plannedMedPercent != null && estimate.activeTier != null ->
                                "${estimate.plannedMedPercent}% MED · ${estimate.activeTier.label}"
                            else -> "Low UV now"
                        }
                        val statusColor = when {
                            estimate.isUvTooLowNow -> MaterialTheme.colorScheme.onSurfaceVariant
                            estimate.activeTier == TanningTier.OVER_MAX || estimate.activeTier == TanningTier.MAX ->
                                MaterialTheme.colorScheme.error
                            estimate.activeTier == TanningTier.ELEVATED -> customColors.uvOrange
                            estimate.activeTier == TanningTier.OPTIMAL || estimate.activeTier == TanningTier.MIN ->
                                MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Effective dose ($plannedDurationText)",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = statusColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    Text(
                        text = estimate.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SunbathingTimerCard(
    ui: ExposureUiState,
    config: SunbathingTimerConfig,
    previewSchedule: SunbathingSchedule,
    runtime: SunbathingTimerRuntime,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onModeChange: (RotationTimerMode) -> Unit,
    onAlignmentChange: (HorizontalSunAlignment) -> Unit,
    onFixedMinutesChange: (Int) -> Unit,
    onBreakMinutesChange: (Int) -> Unit,
    onSoundAlertEnabledChange: (Boolean) -> Unit,
    onSoundAlertBeepsChange: (Int) -> Unit,
    onTogglePosition: (SunbathingPosition) -> Unit,
    onMoveUp: (SunbathingPosition) -> Unit,
    onMoveDown: (SunbathingPosition) -> Unit,
) {
    val activeSchedule = runtime.activeSchedule ?: previewSchedule
    val effectiveBreakMinutes = if (config.breakEnabled) config.breakMinutes else 0
    val segmentsByPosition = remember(activeSchedule) {
        activeSchedule.segments
            .filter { !it.isBreak && it.position != null }
            .associateBy { it.position!! }
    }
    val disabledPositions = remember(config.orderedEnabledPositions) {
        SunbathingPosition.entries.filter { it !in config.orderedEnabledPositions }
    }
    val positionsPerSide = remember(config.orderedEnabledPositions) {
        val frontCount = config.orderedEnabledPositions.count { it.isFront }
        val backCount = config.orderedEnabledPositions.count { !it.isFront }
        maxOf(frontCount, backCount).coerceAtLeast(1)
    }
    var showCustomIntervalDialog by remember { mutableStateOf(false) }
    var showCustomBreakDialog by remember { mutableStateOf(false) }
    var tanningWindowExpanded by rememberSaveable { mutableStateOf(false) }

    val totalMinutes = (activeSchedule.totalDurationSeconds / 60.0).roundToInt()

    val tanning = ui.tanningEstimate
    val summaryLabel = when {
        runtime.isRunning -> ExposureEngine.formatTimerClock(runtime.remainingSeconds)
        runtime.isCompleted -> "Complete"
        runtime.activeSchedule != null -> "Paused ${ExposureEngine.formatTimerClock(runtime.remainingSeconds)}"
        activeSchedule.segments.isEmpty() -> "Off"
        else -> "${ExposureEngine.formatDurationCompact(totalMinutes)} total"
    }

    CollapsibleExposureCard(
        title = "Sunbathing Timer",
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        leading = {
            Icon(
                painter = painterResource(id = R.drawable.ic_timer),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        summary = {
            Surface(
                color = if (runtime.isRunning) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (runtime.isRunning) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                shape = CircleShape,
            ) {
                Text(
                    text = summaryLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        },
    ) {
        // Interval / Minimum window duration controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (config.mode == RotationTimerMode.FIXED) {
                    "Interval per position"
                } else {
                    "Minimum window per position"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { onFixedMinutesChange(config.fixedMinutesPerSegment - 1) },
                    enabled = config.fixedMinutesPerSegment > 1,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease interval",
                        modifier = Modifier.size(16.dp),
                    )
                }
                Surface(
                    onClick = { showCustomIntervalDialog = true },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                ) {
                    Text(
                        text = "${config.fixedMinutesPerSegment} min",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = { onFixedMinutesChange(config.fixedMinutesPerSegment + 1) },
                    enabled = config.fixedMinutesPerSegment < 120,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase interval",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (showCustomIntervalDialog) {
            CustomDurationDialog(
                title = if (config.mode == RotationTimerMode.FIXED) {
                    "Interval Duration (minutes)"
                } else {
                    "Minimum Window (minutes)"
                },
                fieldLabel = "Minutes (1–120)",
                initialMinutes = config.fixedMinutesPerSegment,
                minMinutes = 1,
                maxMinutes = 120,
                onDismiss = { showCustomIntervalDialog = false },
                onConfirm = { mins ->
                    showCustomIntervalDialog = false
                    onFixedMinutesChange(mins)
                },
            )
        }

        // Mode toggle: Fixed vs Dynamic (UV)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Interval type",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SegmentedButtonRow(
                    items = RotationTimerMode.entries,
                    selectedItem = config.mode,
                    onSelect = onModeChange,
                    fillWidth = false,
                    minHeight = 32.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { mode, selected ->
                    StableToggleLabel(
                        text = if (mode == RotationTimerMode.FIXED) "Fixed" else "Dynamic (UV)",
                        selected = selected,
                    )
                }
            }
            Text(
                text = if (config.mode == RotationTimerMode.FIXED) {
                    "Equal interval for every selected orientation (e.g. 20–20–20–20)."
                } else {
                    "Starts from your minimum window and lengthens each side dynamically as UV Index drops."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

            // Collapsible skin-type tanning window guidance (range-based tiers evaluated against chosen window)
            TanningWindowBanner(
                estimate = tanning,
                spf = ui.spf,
                positionsPerSide = positionsPerSide,
                expanded = tanningWindowExpanded,
                onToggleExpand = { tanningWindowExpanded = !tanningWindowExpanded },
            )

            // Optional break after each rotation sequence item (0 = off)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Break after each position",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Shade, water & reapply pause between rotations",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = { onBreakMinutesChange(effectiveBreakMinutes - 1) },
                        enabled = effectiveBreakMinutes > 0,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Decrease break",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Surface(
                        onClick = { showCustomBreakDialog = true },
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                    ) {
                        Text(
                            text = if (effectiveBreakMinutes == 0) "Off" else "$effectiveBreakMinutes min",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (effectiveBreakMinutes == 0) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { onBreakMinutesChange(effectiveBreakMinutes + 1) },
                        enabled = effectiveBreakMinutes < 180,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increase break",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (showCustomBreakDialog) {
                CustomDurationDialog(
                    title = "Break Duration (minutes)",
                    fieldLabel = "Minutes (0–180, 0 = off)",
                    initialMinutes = effectiveBreakMinutes,
                    minMinutes = 0,
                    maxMinutes = 180,
                    onDismiss = { showCustomBreakDialog = false },
                    onConfirm = { mins ->
                        showCustomBreakDialog = false
                        onBreakMinutesChange(mins)
                    },
                )
            }

            // Sound alert toggle (bypasses silent mode) + 1/2/3 beep pattern selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sound alert",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Beeps on rotation & break changes · bypasses silent mode",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = config.soundAlertEnabled,
                        onCheckedChange = onSoundAlertEnabledChange,
                    )
                }

                AnimatedVisibility(
                    visible = config.soundAlertEnabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Alert sound",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        SegmentedButtonRow(
                            items = listOf(1, 2, 3),
                            selectedItem = config.soundAlertBeeps,
                            onSelect = onSoundAlertBeepsChange,
                            fillWidth = false,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { beeps, selected ->
                            StableToggleLabel(
                                text = if (beeps == 1) "1 beep" else "$beeps beeps",
                                selected = selected,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Horizontal orientation relative to Sun
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Horizontal sun direction",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    SegmentedButtonRow(
                        items = HorizontalSunAlignment.entries,
                        selectedItem = config.alignment,
                        onSelect = onAlignmentChange,
                        fillWidth = false,
                        minHeight = 32.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { alignment, selected ->
                        StableToggleLabel(
                            text = if (alignment == HorizontalSunAlignment.INLINE) "Inline" else "Sideways",
                            selected = selected,
                        )
                    }
                }
                Text(
                    text = config.alignment.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Customizable combinations & rotation order
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Rotation Sequence (${config.orderedEnabledPositions.size}/4)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Tap to toggle · arrows to reorder",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val runningSeg = if (runtime.activeSchedule != null && !runtime.isCompleted) {
                    runtime.activeSchedule.segments.getOrNull(runtime.activeSegmentIndex)
                } else {
                    null
                }

                config.orderedEnabledPositions.forEachIndexed { index, position ->
                    val seg = segmentsByPosition[position]
                    val isActiveSegment = runningSeg != null &&
                        !runningSeg.isBreak &&
                        runningSeg.position == position
                    val breakStepIndex = if (config.breakEnabled) index * 2 + 1 else -1
                    val isBreakAfterActive = config.breakEnabled &&
                        runningSeg?.isBreak == true &&
                        runtime.activeSegmentIndex == breakStepIndex

                    Surface(
                        color = if (isActiveSegment) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = if (isActiveSegment) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Checkbox) { onTogglePosition(position) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = CircleShape,
                                modifier = Modifier.size(22.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = position.labelFor(config.alignment),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (seg != null) {
                                    val mins = (seg.durationSeconds / 60.0).roundToInt()
                                    val detail = if (config.mode == RotationTimerMode.DYNAMIC_UV) {
                                        "${mins}m · UVI ${"%.1f".format(seg.avgUvi)} · ~${seg.estimatedMedPercent.roundToInt()}% burn dose"
                                    } else {
                                        "${mins}m · UVI ${"%.1f".format(seg.avgUvi)}"
                                    }
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onMoveUp(position) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Move up",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveDown(position) },
                                    enabled = index < config.orderedEnabledPositions.lastIndex,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Move down",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (config.breakEnabled && index < config.orderedEnabledPositions.lastIndex) {
                        Surface(
                            color = if (isBreakAfterActive) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = if (isBreakAfterActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FreeBreakfast,
                                    contentDescription = null,
                                    tint = if (isBreakAfterActive) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Shade Break · ${config.breakMinutes}m",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = if (isBreakAfterActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isBreakAfterActive) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }

                // Disabled positions can be tapped back on at any time
                disabledPositions.forEach { position ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(0.72f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Checkbox) { onTogglePosition(position) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = position.labelFor(config.alignment),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "+ Add",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            // Live In-App Countdown Panel (when at least 1 position is enabled)
            if (activeSchedule.segments.isNotEmpty()) {
                val activeIdx = runtime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)
                val activeSeg = activeSchedule.segments[activeIdx]
                val nextExposurePos = activeSchedule.segments
                    .drop(activeIdx + 1)
                    .firstOrNull { !it.isBreak && it.position != null }
                    ?.position
                val displaySeconds = if (runtime.activeSchedule == null) {
                    activeSeg.durationSeconds
                } else {
                    runtime.remainingSeconds
                }
                val progress = if (activeSeg.durationSeconds > 0) {
                    1f - (displaySeconds.toFloat() / activeSeg.durationSeconds.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val exposureMinutes = (activeSchedule.exposureDurationSeconds / 60.0).roundToInt()
                val breakTotalMinutes = ((activeSchedule.totalDurationSeconds - activeSchedule.exposureDurationSeconds) / 60.0).roundToInt()
                val positionCount = activeSchedule.segments.count { !it.isBreak }
                val remainingTotalSeconds = if (runtime.activeSchedule != null && !runtime.isCompleted) {
                    displaySeconds + activeSchedule.segments.drop(activeIdx + 1).sumOf { it.durationSeconds }
                } else {
                    activeSchedule.totalDurationSeconds
                }
                val remainingTotalMinutes = (remainingTotalSeconds / 60.0).roundToInt()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Prominent Total Sunbathe Time bar at the top of the timer panel
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "Total Sunbathe Time",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val detailText = when {
                                        runtime.activeSchedule != null && !runtime.isCompleted ->
                                            "${ExposureEngine.formatDurationCompact(remainingTotalMinutes)} left · $positionCount ${if (positionCount == 1) "position" else "positions"}"
                                        breakTotalMinutes > 0 ->
                                            "${ExposureEngine.formatDurationCompact(exposureMinutes)} sun + ${ExposureEngine.formatDurationCompact(breakTotalMinutes)} breaks"
                                        else ->
                                            "$positionCount ${if (positionCount == 1) "position" else "positions"}"
                                    }
                                    Text(
                                        text = detailText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = ExposureEngine.formatDurationCompact(totalMinutes),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.Black,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                            }
                        }

                        if (runtime.isCompleted) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "All $positionCount positions complete",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        } else {
                            val stepLabel = if (activeSeg.isBreak) {
                                "Step ${activeIdx + 1} of ${activeSchedule.segments.size} · Shade Break"
                            } else {
                                "Step ${activeIdx + 1} of ${activeSchedule.segments.size} · ${activeSeg.position!!.labelFor(config.alignment)}"
                            }
                            Text(
                                text = stepLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (activeSeg.isBreak) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                textAlign = TextAlign.Center,
                            )
                            if (activeSeg.isBreak && nextExposurePos != null) {
                                Text(
                                    text = "Next: ${nextExposurePos.labelFor(config.alignment)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Text(
                                text = ExposureEngine.formatTimerClock(displaySeconds),
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                strokeCap = StrokeCap.Round,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            )
                        }

                        Text(
                            text = if (config.soundAlertEnabled) {
                                val beepLabel = if (config.soundAlertBeeps == 1) "1 beep" else "${config.soundAlertBeeps} beeps"
                                "Runs in background with live notification · $beepLabel alert"
                            } else {
                                "Runs in background with live notification · silent"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
    }
}

private fun ProtectionAccessory.chipEmoji(): String = when (this) {
    ProtectionAccessory.HAT -> "🧢"
    ProtectionAccessory.SUNGLASSES -> "🕶️"
    ProtectionAccessory.GLOVES -> "🧤"
    ProtectionAccessory.NECK_GAITER -> "🧣"
    ProtectionAccessory.LIP_BALM -> "🧴"
}

private fun OutdoorActivity.activityIcon(): ImageVector = when (this) {
    OutdoorActivity.SUNBATHING -> Icons.Rounded.BeachAccess
    OutdoorActivity.TREKKING -> Icons.Rounded.Hiking
    OutdoorActivity.SWIMMING -> Icons.Rounded.Pool
    OutdoorActivity.RUNNING -> Icons.AutoMirrored.Rounded.DirectionsRun
    OutdoorActivity.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
    OutdoorActivity.SKIING -> Icons.Rounded.DownhillSkiing
    OutdoorActivity.EVERYDAY -> Icons.AutoMirrored.Rounded.DirectionsWalk
}

@Composable
private fun CustomDurationDialog(
    title: String,
    fieldLabel: String,
    initialMinutes: Int,
    minMinutes: Int,
    maxMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember(initialMinutes) { mutableStateOf(initialMinutes.toString()) }
    val parsed = text.trim().toIntOrNull()
    val isValid = parsed != null && parsed in minMinutes..maxMinutes

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.length <= 3 && input.all { it.isDigit() }) {
                        text = input
                    }
                },
                singleLine = true,
                label = { Text(fieldLabel) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = text.isNotEmpty() && !isValid,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = isValid,
            ) {
                Text("Set")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun StableToggleLabel(
    text: String,
    selected: Boolean,
    style: TextStyle = MaterialTheme.typography.labelMedium,
) {
    Box(contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = style,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .alpha(0f)
                .clearAndSetSemantics {},
        )
        Text(
            text = text,
            style = style,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun <T> SegmentedButtonRow(
    items: List<T>,
    selectedItem: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = true,
    minHeight: Dp = 36.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
    itemContent: @Composable (item: T, selected: Boolean) -> Unit,
) {
    val buttonColors = ToggleButtonDefaults.colors(
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    val buttonBorder = ButtonDefaults.outlinedButtonBorder()

    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (fillWidth) modifier.fillMaxWidth() else modifier,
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
            val buttonModifier = if (fillWidth) {
                Modifier
                    .weight(1f)
                    .heightIn(min = minHeight)
            } else {
                Modifier.heightIn(min = minHeight)
            }
            OutlinedToggleButton(
                checked = selected,
                onCheckedChange = { onSelect(item) },
                shapes = shapes,
                border = buttonBorder,
                colors = buttonColors,
                contentPadding = contentPadding,
                modifier = buttonModifier,
            ) {
                itemContent(item, selected)
            }
        }
    }
}
