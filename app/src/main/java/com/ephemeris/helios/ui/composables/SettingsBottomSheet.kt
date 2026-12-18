package com.ephemeris.helios.ui.composables

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.HeliosTheme
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.CoordinateFormat
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.TimeFormatPreference
import com.ephemeris.helios.utils.datastore.TrajectoryCenterMode
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val GOLDEN_UPPER_RANGE = 6.0f..12.0f
private val PINK_LOWER_MAG_RANGE = 3.0f..4.5f
private val BLUE_LOWER_MAG_RANGE = 6.0f..8.0f
private val ALPENGLOW_RANGE = 2.0f..3.5f

private fun goldenHourUpperLabel(value: Double): String = when {
    value <= (7.0 + 1e-4) -> "Strict"
    value <= (9.0 + 1e-4) -> "Classic"
    value <= (10.0 + 1e-4) -> "Balanced"
    abs(value - LightPhasePreferences().goldenHourUpper) < 0.05 -> "Default"
    else -> "Generous"
}

private fun pinkHourLowerLabel(value: Double): String = when {
    value >= (-3.0 - 1e-4) -> "Strict"
    abs(value - LightPhasePreferences().pinkHourLower) < 0.05 -> "Default"
    value >= (-4.0 - 1e-4) -> "Generous"
    else -> "Wide"
}

private fun blueHourLowerLabel(value: Double): String = when {
    value >= (-6.0 - 1e-4) -> "Strict"
    abs(value - LightPhasePreferences().blueHourLower) < 0.05 -> "Default"
    value >= (-7.0 - 1e-4) -> "Generous"
    value >= (-7.5 - 1e-4) -> "Wide"
    else -> "Extended"
}

private fun alpenglowLabel(value: Double): String = when {
    value <= (2.0 + 1e-4) -> "Strict"
    abs(value - LightPhasePreferences().alpenglowUpper) < 0.05 -> "Default"
    value <= (3.0 + 1e-4) -> "Generous"
    else -> "Extended"
}

private val BlueHourBandColor = Color(0xFF2858B8)
private val PinkHourBandColor = Color(0xFFD65A92)
private val GoldenHourBandColor = Color(0xFFE09124)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    settings: AppSettings,
    onSetUnitSystem: (MeasurementUnitSystem) -> Unit,
    onSetCustomUnits: (ResolvedUnits) -> Unit,
    onSetUseHorizonDip: (Boolean) -> Unit,
    onSetUseInstantaneousSemidiameter: (Boolean) -> Unit,
    onSetCoordinateFormat: (CoordinateFormat) -> Unit,
    onSetTimeFormat: (TimeFormatPreference) -> Unit,
    onSetTrajectoryCenterMode: (TrajectoryCenterMode) -> Unit,
    onSetLightPhasePreferences: (LightPhasePreferences) -> Unit,
    showBottomSheet: Boolean,
    onShowBottomSheetChange: (Boolean) -> Unit,
) {
    if (showBottomSheet) {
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

            SettingsBottomSheetContent(
                settings = settings,
                onSetUnitSystem = onSetUnitSystem,
                onSetCustomUnits = onSetCustomUnits,
                onSetUseHorizonDip = onSetUseHorizonDip,
                onSetUseInstantaneousSemidiameter = onSetUseInstantaneousSemidiameter,
                onSetCoordinateFormat = onSetCoordinateFormat,
                onSetTimeFormat = onSetTimeFormat,
                onSetTrajectoryCenterMode = onSetTrajectoryCenterMode,
                onSetLightPhasePreferences = onSetLightPhasePreferences,
            )
        }
    }
}

@Composable
internal fun SettingsBottomSheetContent(
    settings: AppSettings,
    onSetUnitSystem: (MeasurementUnitSystem) -> Unit,
    onSetCustomUnits: (ResolvedUnits) -> Unit,
    onSetUseHorizonDip: (Boolean) -> Unit,
    onSetUseInstantaneousSemidiameter: (Boolean) -> Unit,
    onSetCoordinateFormat: (CoordinateFormat) -> Unit,
    onSetTimeFormat: (TimeFormatPreference) -> Unit = {},
    onSetTrajectoryCenterMode: (TrajectoryCenterMode) -> Unit = {},
    onSetLightPhasePreferences: (LightPhasePreferences) -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val resolvedUnits = settings.resolvedUnits(locale)
    val defaultLightPrefs = LightPhasePreferences()
    val hasCustomSettings = settings.unitSystem != MeasurementUnitSystem.SYSTEM ||
        settings.customUnits != ResolvedUnits.METRIC ||
        settings.useHorizonDip ||
        settings.useInstantaneousSemidiameter ||
        settings.coordinateFormat != CoordinateFormat.DECIMAL ||
        settings.timeFormat != TimeFormatPreference.SYSTEM ||
        settings.trajectoryCenterMode != TrajectoryCenterMode.SOUTH_180 ||
        settings.lightPhasePreferences != defaultLightPrefs

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_page_info),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Units, ephemeris & photography phases",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (hasCustomSettings) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                onSetUnitSystem(MeasurementUnitSystem.SYSTEM)
                                onSetCustomUnits(ResolvedUnits.METRIC)
                                onSetUseHorizonDip(false)
                                onSetUseInstantaneousSemidiameter(false)
                                onSetCoordinateFormat(CoordinateFormat.DECIMAL)
                                onSetTimeFormat(TimeFormatPreference.SYSTEM)
                                onSetTrajectoryCenterMode(TrajectoryCenterMode.SOUTH_180)
                                onSetLightPhasePreferences(defaultLightPrefs)
                            },
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset settings to defaults",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Section 1: Measurement Units
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsSectionHeader(
                title = "Measurement Units",
                trailing = resolvedUnits.summaryLabel(),
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val unitSystemRows = remember { MeasurementUnitSystem.entries.chunked(3) }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        unitSystemRows.forEach { rowSystems ->
                            HeliosSegmentedButtonRow(
                                items = rowSystems,
                                selectedItem = settings.unitSystem,
                                onSelect = onSetUnitSystem,
                                minHeight = 36.dp,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) { system, selected ->
                                Text(
                                    text = system.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                    ),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = settings.unitSystem == MeasurementUnitSystem.CUSTOM,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        val custom = settings.customUnits
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        ) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )
                            CustomUnitToggleRow(
                                label = "Distance",
                                firstOption = "km",
                                secondOption = "mi",
                                secondSelected = custom.useMiles,
                                onSelectSecond = { useMiles ->
                                    onSetCustomUnits(custom.copy(useMiles = useMiles))
                                },
                            )
                            CustomUnitToggleRow(
                                label = "Altitude",
                                firstOption = "m",
                                secondOption = "ft",
                                secondSelected = custom.useFeet,
                                onSelectSecond = { useFeet ->
                                    onSetCustomUnits(custom.copy(useFeet = useFeet))
                                },
                            )
                            CustomUnitToggleRow(
                                label = "Illuminance",
                                firstOption = "lx / mlx",
                                secondOption = "fc / mfc",
                                secondSelected = custom.useFootCandles,
                                onSelectSecond = { useFc ->
                                    onSetCustomUnits(custom.copy(useFootCandles = useFc))
                                },
                            )
                            CustomUnitToggleRow(
                                label = "Solar Panel Area",
                                firstOption = "m²",
                                secondOption = "ft²",
                                secondSelected = custom.useSquareFeet,
                                onSelectSecond = { useSqFt ->
                                    onSetCustomUnits(custom.copy(useSquareFeet = useSqFt))
                                },
                            )
                        }
                    }

                    Text(
                        text = buildString {
                            append("Distance: ${resolvedUnits.distanceShortLabel}")
                            append(" · Altitude: ${resolvedUnits.altitudeShortLabel}")
                            append(" · Illuminance: ${resolvedUnits.illuminanceShortLabel}/${resolvedUnits.lunarIlluminanceShortLabel}")
                            append(" · Solar area: ${resolvedUnits.areaShortLabel}")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlexRounded,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Section 2: Ephemeris & Formats
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsSectionHeader(title = "Ephemeris & Formats")

            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // Tile 1: Horizon Dip Correction
                SettingsSwitchTile(
                    title = "Horizon Dip Correction",
                    subtitle = "Lowers apparent rise/set horizon by 0.032°·√altitude for elevated observers.",
                    checked = settings.useHorizonDip,
                    onCheckedChange = onSetUseHorizonDip,
                    shape = RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = 5.dp,
                        bottomEnd = 5.dp,
                    ),
                )

                // Tile 2: Instantaneous Semidiameter
                SettingsSwitchTile(
                    title = "Instantaneous Semidiameter",
                    subtitle = "Uses live orbital distance for Sun & Moon angular radius instead of mean values.",
                    checked = settings.useInstantaneousSemidiameter,
                    onCheckedChange = onSetUseInstantaneousSemidiameter,
                    shape = RoundedCornerShape(5.dp),
                )

                // Tile 3: Time Format (System / 12h / 24h)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    text = "Time Format",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Clock format for timelines, rise/set & charts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HeliosSegmentedButtonRow(
                                items = TimeFormatPreference.entries,
                                selectedItem = settings.timeFormat,
                                onSelect = onSetTimeFormat,
                                equalWidth = false,
                                minHeight = 32.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            ) { format, selected ->
                                Text(
                                    text = format.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Tile 4: Coordinate Format
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = "Coordinate Format",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Display & edit coordinates in Decimal or DMS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HeliosSegmentedButtonRow(
                            items = CoordinateFormat.entries,
                            selectedItem = settings.coordinateFormat,
                            onSelect = onSetCoordinateFormat,
                            equalWidth = false,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) { format, selected ->
                            Text(
                                text = format.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                ),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Tile 5: Trajectory Center (180° S / 0° N / Auto)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(
                        topStart = 5.dp,
                        topEnd = 5.dp,
                        bottomStart = 18.dp,
                        bottomEnd = 18.dp,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = "Trajectory Center",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Azimuth axis center on trajectory charts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HeliosSegmentedButtonRow(
                            items = TrajectoryCenterMode.entries,
                            selectedItem = settings.trajectoryCenterMode,
                            onSelect = onSetTrajectoryCenterMode,
                            equalWidth = false,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) { mode, selected ->
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        // Section 3: Photography Light Phases
        var draftLightPrefs by remember(settings.lightPhasePreferences) {
            mutableStateOf(settings.lightPhasePreferences)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsSectionHeader(
                title = "Photography Light Thresholds",
                trailing = if (draftLightPrefs != defaultLightPrefs) "Custom" else "Default",
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Visual live band bar + Pink/Blue interaction indicator
                    LightPhaseBandPreview(prefs = draftLightPrefs)

                    ThresholdSliderRow(
                        title = "Golden Hour Upper",
                        subtitle = "Warm directional sunlight ceiling (0° to ceiling)",
                        value = draftLightPrefs.goldenHourUpper,
                        defaultValue = defaultLightPrefs.goldenHourUpper,
                        sliderRange = GOLDEN_UPPER_RANGE,
                        labelForValue = ::goldenHourUpperLabel,
                        formatDegree = { "+${formatDeg(it)}°" },
                        onValueChange = { v ->
                            draftLightPrefs = draftLightPrefs.copy(goldenHourUpper = v)
                        },
                        onValueChangeFinished = {
                            onSetLightPhasePreferences(draftLightPrefs)
                        },
                    )

                    ThresholdSliderRow(
                        title = "Pink Hour Lower",
                        subtitle = "Belt of Venus band (0° down to lower bound — Blue Hour begins right below)",
                        value = draftLightPrefs.pinkHourLower,
                        defaultValue = defaultLightPrefs.pinkHourLower,
                        sliderRange = PINK_LOWER_MAG_RANGE,
                        inverted = true,
                        labelForValue = ::pinkHourLowerLabel,
                        formatDegree = { "${formatDeg(it)}°" },
                        onValueChange = { v ->
                            draftLightPrefs = draftLightPrefs.copy(pinkHourLower = v)
                        },
                        onValueChangeFinished = {
                            onSetLightPhasePreferences(draftLightPrefs)
                        },
                    )

                    ThresholdSliderRow(
                        title = "Blue Hour Lower",
                        subtitle = "Deep twilight floor (Pink lower down to this bound)",
                        value = draftLightPrefs.blueHourLower,
                        defaultValue = defaultLightPrefs.blueHourLower,
                        sliderRange = BLUE_LOWER_MAG_RANGE,
                        inverted = true,
                        labelForValue = ::blueHourLowerLabel,
                        formatDegree = { "${formatDeg(it)}°" },
                        onValueChange = { v ->
                            draftLightPrefs = draftLightPrefs.copy(blueHourLower = v)
                        },
                        onValueChangeFinished = {
                            onSetLightPhasePreferences(draftLightPrefs)
                        },
                    )

                    ThresholdSliderRow(
                        title = "Alpenglow Window",
                        subtitle = "Symmetric altitude band around geometric horizon",
                        value = draftLightPrefs.alpenglowUpper,
                        defaultValue = defaultLightPrefs.alpenglowUpper,
                        sliderRange = ALPENGLOW_RANGE,
                        labelForValue = ::alpenglowLabel,
                        formatDegree = { "±${formatDeg(it)}°" },
                        onValueChange = { v ->
                            draftLightPrefs = draftLightPrefs.copy(alpenglowUpper = v, alpenglowLower = -v)
                        },
                        onValueChangeFinished = {
                            onSetLightPhasePreferences(draftLightPrefs)
                        },
                    )

                    Text(
                        text = "Applies live to Light Phase cards, TimeMachine ribbon & Yearly Photo Light chart.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomUnitToggleRow(
    label: String,
    firstOption: String,
    secondOption: String,
    secondSelected: Boolean,
    onSelectSecond: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val options = remember(firstOption, secondOption) { listOf(firstOption, secondOption) }
        HeliosSegmentedButtonRow(
            items = options,
            selectedItem = if (secondSelected) secondOption else firstOption,
            onSelect = { onSelectSecond(it == secondOption) },
            equalWidth = false,
            minHeight = 32.dp,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        ) { option, selected ->
            Text(
                text = option,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                ),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun LightPhaseBandPreview(prefs: LightPhasePreferences) {
    val pinkSpan = abs(prefs.pinkHourLower).coerceAtLeast(0.1)
    val blueSpan = (prefs.pinkHourLower - prefs.blueHourLower).coerceAtLeast(0.0)
    val goldenSpan = prefs.goldenHourUpper.coerceAtLeast(0.5)
    val isSeverelySqueezed = blueSpan <= 1.55
    val isNarrowBlue = !isSeverelySqueezed && blueSpan < 2.25

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Proportional visual bar: Blue Hour | Pink Hour | 0° | Golden Hour
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            if (blueSpan > 0.05) {
                Box(
                    modifier = Modifier
                        .weight(blueSpan.toFloat())
                        .fillMaxHeight()
                        .background(BlueHourBandColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Blue ${formatDeg(blueSpan)}°",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(pinkSpan.toFloat())
                    .fillMaxHeight()
                    .background(PinkHourBandColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Pink ${formatDeg(pinkSpan)}°",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
            // Horizon divider (0°)
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface),
            )
            Box(
                modifier = Modifier
                    .weight(goldenSpan.toFloat())
                    .fillMaxHeight()
                    .background(GoldenHourBandColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Golden ${formatDeg(goldenSpan)}°",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }

        // Endpoint scale labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${formatDeg(prefs.blueHourLower)}°",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Pink/Blue split: ${formatDeg(prefs.pinkHourLower)}° · Horizon: 0°",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "+${formatDeg(prefs.goldenHourUpper)}°",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isSeverelySqueezed || isNarrowBlue) {
            val containerColor = if (isSeverelySqueezed) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            }
            val contentColor = if (isSeverelySqueezed) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            }
            Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (isSeverelySqueezed) {
                            "Pink Hour (${formatDeg(pinkSpan)}°) is eating into Blue Hour — only ${formatDeg(blueSpan)}° left. Extend Blue Hour lower or tighten Pink Hour."
                        } else {
                            "Tight Blue Hour (${formatDeg(blueSpan)}°): Pink Hour (${formatDeg(pinkSpan)}°) uses most of civil twilight."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    trailing: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitchTile(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: RoundedCornerShape,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun ThresholdSliderRow(
    title: String,
    subtitle: String,
    value: Double,
    defaultValue: Double,
    sliderRange: ClosedFloatingPointRange<Float>,
    labelForValue: (Double) -> String,
    formatDegree: (Double) -> String,
    onValueChange: (Double) -> Unit,
    onValueChangeFinished: () -> Unit,
    inverted: Boolean = false,
) {
    val sliderPos = (if (inverted) -value else value).toFloat()
        .coerceIn(sliderRange.start, sliderRange.endInclusive)
    val defaultPos = (if (inverted) -defaultValue else defaultValue).toFloat()
        .coerceIn(sliderRange.start, sliderRange.endInclusive)
    val steps = (((sliderRange.endInclusive - sliderRange.start) / 0.5f).roundToInt() - 1)
        .coerceAtLeast(0)
    val startActual = if (inverted) -sliderRange.start.toDouble() else sliderRange.start.toDouble()
    val endActual = if (inverted) -sliderRange.endInclusive.toDouble() else sliderRange.endInclusive.toDouble()
    val activeLabel = labelForValue(value)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$activeLabel (${formatDegree(value)})",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MarkerSlider(
            value = sliderPos,
            onValueChange = { raw ->
                val snappedPos = ((raw * 2f).roundToInt() / 2.0)
                    .coerceIn(sliderRange.start.toDouble(), sliderRange.endInclusive.toDouble())
                val mapped = if (inverted) -snappedPos else snappedPos
                if (abs(mapped - value) > 1e-4) {
                    onValueChange(mapped)
                }
            },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = sliderRange,
            markerValue = defaultPos,
            steps = steps,
            markerAlpha = 0.85f,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${labelForValue(startActual)} (${formatDegree(startActual)})",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${labelForValue(endActual)} (${formatDegree(endActual)})",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFamily = GoogleSansFlexRounded,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatDeg(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        "%.1f".format(value)
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsBottomSheetPreview() {
    HeliosTheme {
        SettingsBottomSheetContent(
            settings = AppSettings(
                useHorizonDip = true,
                unitSystem = MeasurementUnitSystem.CUSTOM,
                customUnits = ResolvedUnits(
                    useMiles = false,
                    useFeet = false,
                    useFootCandles = true,
                    useSquareFeet = false,
                ),
                lightPhasePreferences = LightPhasePreferences(
                    pinkHourLower = -4.5,
                    blueHourLower = -6.0,
                ),
            ),
            onSetUnitSystem = {},
            onSetCustomUnits = {},
            onSetUseHorizonDip = {},
            onSetUseInstantaneousSemidiameter = {},
            onSetCoordinateFormat = {},
            onSetLightPhasePreferences = {},
        )
    }
}
