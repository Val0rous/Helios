package com.ephemeris.helios.ui.composables.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CameraExposureCalculator
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.APERTURE_STOPS
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.FOCAL_LENGTHS_MM
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.ISO_STOPS
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.NdFilter
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.Preset
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.SHUTTER_STOPS_SEC
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.SensorFormat
import com.ephemeris.helios.utils.calc.CameraExposureCalculator.SolveTarget
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraSettingsCalculatorCard(
    sun: SunUiData,
    moon: MoonUiData,
    coordinates: Coordinates,
    atmosphericConditions: AtmosphericConditions,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f

    var selectedPreset by rememberSaveable { mutableStateOf(Preset.SCENE) }
    var solveTarget by rememberSaveable { mutableStateOf(SolveTarget.SHUTTER) }
    var apertureIndex by rememberSaveable { mutableIntStateOf(APERTURE_STOPS.indexOf(8.0).coerceAtLeast(0)) }
    var shutterIndex by rememberSaveable { mutableIntStateOf(SHUTTER_STOPS_SEC.indexOfFirst { abs(it - 1.0 / 125.0) < 1e-4 }.coerceAtLeast(0)) }
    var isoIndex by rememberSaveable { mutableIntStateOf(ISO_STOPS.indexOf(100).coerceAtLeast(0)) }
    var ndFilter by rememberSaveable { mutableStateOf(NdFilter.NONE) }
    var exposureCompEv by rememberSaveable { mutableDoubleStateOf(0.0) }

    // Astro / Star Pinpoint (NPF & 500-Rule) settings
    var showAstroHelper by rememberSaveable { mutableStateOf(false) }
    var sensorFormat by rememberSaveable { mutableStateOf(SensorFormat.FULL_FRAME) }
    var focalLengthMm by rememberSaveable { mutableIntStateOf(20) }

    val combinedLux = (sun.metrics.globalIlluminance.takeIf { it.isFinite() && it > 0.0 } ?: 0.0) +
        (moon.metrics.globalIlluminanceLux.takeIf { it.isFinite() && it > 0.0 } ?: 0.0)
    val liveSceneEv = CameraExposureCalculator.sceneEv100FromLux(combinedLux)

    val activeBaseEv = when (selectedPreset) {
        Preset.MOON_SURFACE -> CameraExposureCalculator.moonSurfaceEv100(
            illuminationPercent = moon.metrics.illuminationPercent,
            moonAltitudeDeg = moon.position.altitude,
            airMass = moon.metrics.airMass,
            cloudCoverPercent = atmosphericConditions.cloudCoverPercent,
        )
        Preset.MILKY_WAY -> CameraExposureCalculator.milkyWayEv100(
            moonAltitudeDeg = moon.position.altitude,
            moonIlluminationPercent = moon.metrics.illuminationPercent,
        )
        else -> liveSceneEv
    }

    val liveWbKelvin = when {
        selectedPreset == Preset.MOON_SURFACE -> {
            if (moon.position.altitude >= coordinates.moonApparentHorizonAlt && moon.metrics.colorTempKelvin.isFinite()) {
                moon.metrics.colorTempKelvin
            } else {
                4100.0
            }
        }
        selectedPreset == Preset.MILKY_WAY -> 3900.0
        sun.metrics.globalColorTemp.isFinite() && sun.metrics.globalColorTemp > 0.0 -> sun.metrics.globalColorTemp
        sun.metrics.diffuseColorTemp.isFinite() && sun.metrics.diffuseColorTemp > 0.0 -> sun.metrics.diffuseColorTemp
        moon.position.altitude >= coordinates.moonApparentHorizonAlt && moon.metrics.colorTempKelvin.isFinite() -> moon.metrics.colorTempKelvin
        else -> 4000.0
    }
    val roundedWb = ((liveWbKelvin / 50.0).roundToInt() * 50)

    val solution = CameraExposureCalculator.solve(
        sceneEv100 = activeBaseEv,
        solveTarget = solveTarget,
        aperture = APERTURE_STOPS[apertureIndex],
        shutterSeconds = SHUTTER_STOPS_SEC[shutterIndex],
        iso = ISO_STOPS[isoIndex],
        ndFilter = ndFilter,
        exposureCompEv = exposureCompEv,
    )

    val pinpoint = CameraExposureCalculator.calculateStarPinpointLimit(
        focalLengthMm = focalLengthMm.toDouble(),
        aperture = solution.aperture,
        sensorFormat = sensorFormat,
        currentShutterSeconds = solution.shutterSeconds,
        targetDeclinationDeg = if (selectedPreset == Preset.MILKY_WAY) {
            MilkyWayEphemeris.GALACTIC_CENTER_DEC_J2000_DEG
        } else {
            0.0
        },
    )

    fun applyPreset(preset: Preset) {
        selectedPreset = preset
        when (preset) {
            Preset.SCENE -> {
                ndFilter = NdFilter.NONE
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
            }
            Preset.LANDSCAPE -> {
                apertureIndex = APERTURE_STOPS.indexOf(8.0).coerceAtLeast(0)
                isoIndex = ISO_STOPS.indexOf(100).coerceAtLeast(0)
                ndFilter = NdFilter.NONE
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
            }
            Preset.PORTRAIT -> {
                apertureIndex = APERTURE_STOPS.indexOf(2.0).coerceAtLeast(0)
                isoIndex = ISO_STOPS.indexOf(100).coerceAtLeast(0)
                ndFilter = NdFilter.NONE
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
            }
            Preset.LONG_EXPOSURE -> {
                apertureIndex = APERTURE_STOPS.indexOf(11.0).coerceAtLeast(0)
                isoIndex = ISO_STOPS.indexOf(100).coerceAtLeast(0)
                ndFilter = NdFilter.ND1000
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
            }
            Preset.MOON_SURFACE -> {
                apertureIndex = APERTURE_STOPS.indexOf(8.0).coerceAtLeast(0)
                isoIndex = ISO_STOPS.indexOf(100).coerceAtLeast(0)
                ndFilter = NdFilter.NONE
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
            }
            Preset.MILKY_WAY -> {
                apertureIndex = APERTURE_STOPS.indexOf(2.8).coerceAtLeast(0)
                isoIndex = ISO_STOPS.indexOf(3200).coerceAtLeast(0)
                ndFilter = NdFilter.NONE
                exposureCompEv = 0.0
                solveTarget = SolveTarget.SHUTTER
                showAstroHelper = true
            }
        }
    }

    fun selectSolveTarget(newTarget: SolveTarget) {
        if (newTarget == solveTarget) return
        // Preserve the current solved parameter's snapped index before switching solve target
        when (solveTarget) {
            SolveTarget.SHUTTER -> {
                val nearest = CameraExposureCalculator.nearestShutterStop(solution.shutterSeconds)
                shutterIndex = SHUTTER_STOPS_SEC.indexOf(nearest).coerceAtLeast(0)
            }
            SolveTarget.APERTURE -> {
                val nearest = CameraExposureCalculator.nearestApertureStop(solution.aperture)
                apertureIndex = APERTURE_STOPS.indexOf(nearest).coerceAtLeast(0)
            }
            SolveTarget.ISO -> {
                val nearest = CameraExposureCalculator.nearestIsoStop(solution.iso.toDouble())
                isoIndex = ISO_STOPS.indexOf(nearest).coerceAtLeast(0)
            }
        }
        solveTarget = newTarget
    }

    val evSourceLabel = when (selectedPreset) {
        Preset.MOON_SURFACE -> "Moon EV ${CameraExposureCalculator.formatEv(activeBaseEv, locale)}"
        Preset.MILKY_WAY -> "Astro EV ${CameraExposureCalculator.formatEv(activeBaseEv, locale)}"
        else -> "EV ${CameraExposureCalculator.formatEv(activeBaseEv, locale)}"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            // Card header + live EV & WB readout (compact single-line Row)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_tune),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.camera_settings),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = evSourceLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            text = String.format(locale, "%,d K", roundedWb),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick Mode Presets
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Preset.entries.forEach { preset ->
                    val isSelected = selectedPreset == preset
                    Surface(
                        shape = CircleShape,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { applyPreset(preset) },
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Exposure Triangle: Aperture · Shutter · ISO (tap any tile to solve for it)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ExposureDialTile(
                    label = "Aperture",
                    value = CameraExposureCalculator.formatAperture(solution.aperture, locale),
                    isSolved = solveTarget == SolveTarget.APERTURE,
                    isWarning = solveTarget == SolveTarget.APERTURE && solution.isOutOfRange,
                    canDecrement = apertureIndex > 0,
                    canIncrement = apertureIndex < APERTURE_STOPS.lastIndex,
                    onSelectSolve = { selectSolveTarget(SolveTarget.APERTURE) },
                    onDecrement = { if (apertureIndex > 0) apertureIndex-- },
                    onIncrement = { if (apertureIndex < APERTURE_STOPS.lastIndex) apertureIndex++ },
                    modifier = Modifier.weight(1f),
                )
                ExposureDialTile(
                    label = "Shutter",
                    value = CameraExposureCalculator.formatShutter(solution.shutterSeconds, locale),
                    isSolved = solveTarget == SolveTarget.SHUTTER,
                    isWarning = solveTarget == SolveTarget.SHUTTER && (solution.isOutOfRange || solution.isBulbShutter),
                    subTag = if (solution.isBulbShutter && solveTarget == SolveTarget.SHUTTER) "BULB" else null,
                    canDecrement = shutterIndex > 0,
                    canIncrement = shutterIndex < SHUTTER_STOPS_SEC.lastIndex,
                    onSelectSolve = { selectSolveTarget(SolveTarget.SHUTTER) },
                    onDecrement = { if (shutterIndex > 0) shutterIndex-- },
                    onIncrement = { if (shutterIndex < SHUTTER_STOPS_SEC.lastIndex) shutterIndex++ },
                    modifier = Modifier.weight(1f),
                )
                ExposureDialTile(
                    label = "ISO",
                    value = solution.iso.toString(),
                    isSolved = solveTarget == SolveTarget.ISO,
                    isWarning = solveTarget == SolveTarget.ISO && solution.isOutOfRange,
                    canDecrement = isoIndex > 0,
                    canIncrement = isoIndex < ISO_STOPS.lastIndex,
                    onSelectSolve = { selectSolveTarget(SolveTarget.ISO) },
                    onDecrement = { if (isoIndex > 0) isoIndex-- },
                    onIncrement = { if (isoIndex < ISO_STOPS.lastIndex) isoIndex++ },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Exposure Compensation + ND Filter row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    // Exposure Compensation (-3.0 to +3.0 EV in 0.5 EV steps)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Exposure Comp.",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MiniStepButton(
                                symbol = "\u2212",
                                enabled = exposureCompEv > -3.0 + 1e-6,
                                onClick = { exposureCompEv = (exposureCompEv - 0.5).coerceAtLeast(-3.0) },
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (abs(exposureCompEv) > 0.05) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { exposureCompEv = 0.0 },
                            ) {
                                Text(
                                    text = "${CameraExposureCalculator.formatEv(exposureCompEv, locale, showPlusSign = true)} EV",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                        color = if (abs(exposureCompEv) > 0.05) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            MiniStepButton(
                                symbol = "+",
                                enabled = exposureCompEv < 3.0 - 1e-6,
                                onClick = { exposureCompEv = (exposureCompEv + 0.5).coerceAtMost(3.0) },
                            )
                        }
                    }

                    // ND Filter selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = "ND",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.padding(end = 2.dp),
                        )
                        NdFilter.entries.forEach { nd ->
                            val selected = ndFilter == nd
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { ndFilter = nd },
                            ) {
                                Text(
                                    text = nd.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Contextual advisory (Looney-11 Moon details, Bulb tripod tip, or out-of-range warning)
            val contextHint = when {
                solution.advisory != null -> solution.advisory
                selectedPreset == Preset.MOON_SURFACE -> {
                    val moonAlt = moon.position.altitude.roundToInt()
                    val illum = moon.metrics.illuminationPercent.roundToInt()
                    if (moon.position.altitude < coordinates.moonApparentHorizonAlt) {
                        "Moon is below horizon — Looney-11 estimate for $illum% phase at horizon"
                    } else {
                        "Looney-11 lunar surface exposure · $illum% phase at $moonAlt° alt"
                    }
                }
                else -> "Tap Aperture, Shutter, or ISO to switch which value is calculated"
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = contextHint,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    color = if (solution.isOutOfRange) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Collapsible Star Pinpoint (NPF / 500-Rule) astro shutter limit tool
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showAstroHelper = !showAstroHelper }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_stars_2_filled),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Star Pinpoint · NPF / 500-Rule",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                        }
                        Text(
                            text = if (showAstroHelper) "Hide" else "${CameraExposureCalculator.formatShutter(pinpoint.npfMaxSeconds, locale)} max",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                                color = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }

                    AnimatedVisibility(visible = showAstroHelper) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        ) {
                            // Sensor format pills
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Sensor",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.width(46.dp),
                                )
                                SensorFormat.entries.forEach { fmt ->
                                    val selected = sensorFormat == fmt
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { sensorFormat = fmt },
                                    ) {
                                        Text(
                                            text = fmt.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Medium,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            ),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }

                            // Focal length pills
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                Text(
                                    text = "Lens",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.width(46.dp),
                                )
                                FOCAL_LENGTHS_MM.forEach { mm ->
                                    val selected = focalLengthMm == mm
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { focalLengthMm = mm },
                                    ) {
                                        Text(
                                            text = "${mm}mm",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlexRounded,
                                                fontWeight = FontWeight.Medium,
                                                fontFeatureSettings = "tnum",
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            ),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }

                            // Results row: NPF max · 500-Rule · Status + Apply button
                            val statusColor = when {
                                pinpoint.isWithinNpf -> if (isDarkSurface) Color(0xFF81C784) else Color(0xFF2E7D32)
                                pinpoint.isWithinRule500 -> if (isDarkSurface) Color(0xFFFFD54F) else Color(0xFFB45309)
                                else -> if (isDarkSurface) Color(0xFFEF9A9A) else Color(0xFFC62828)
                            }
                            val statusLabel = when {
                                pinpoint.isWithinNpf -> "Pinpoint stars"
                                pinpoint.isWithinRule500 -> "Slight trailing"
                                else -> "Star trails"
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    Text(
                                        text = "NPF ${CameraExposureCalculator.formatShutter(pinpoint.npfMaxSeconds, locale)} · 500-Rule ${CameraExposureCalculator.formatShutter(pinpoint.rule500MaxSeconds, locale)}",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = GoogleSansFlexRounded,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                            color = MaterialTheme.colorScheme.onSurface,
                                        ),
                                    )
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            color = statusColor,
                                        ),
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            // Clamp shutter to highest standard stop <= NPF limit & solve ISO
                                            val safeIdx = SHUTTER_STOPS_SEC.indexOfLast { it <= pinpoint.npfMaxSeconds }
                                                .coerceAtLeast(0)
                                            shutterIndex = safeIdx
                                            solveTarget = SolveTarget.ISO
                                        },
                                ) {
                                    Text(
                                        text = "Use NPF",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExposureDialTile(
    label: String,
    value: String,
    isSolved: Boolean,
    isWarning: Boolean,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onSelectSolve: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    subTag: String? = null,
) {
    val containerColor = when {
        isSolved && isWarning -> MaterialTheme.colorScheme.errorContainer
        isSolved -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val valueColor = when {
        isSolved && isWarning -> MaterialTheme.colorScheme.onErrorContainer
        isSolved -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = if (isSolved) {
        BorderStroke(
            width = 1.dp,
            color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
        )
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = border,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelectSolve),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 9.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    color = if (isSolved) valueColor.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = valueColor,
                ),
                maxLines = 1,
                softWrap = false,
            )
            Spacer(modifier = Modifier.height(7.dp))
            if (isSolved) {
                Surface(
                    shape = CircleShape,
                    color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = subTag ?: "AUTO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isWarning) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniStepButton(
                        symbol = "\u2212",
                        enabled = canDecrement,
                        onClick = onDecrement,
                    )
                    MiniStepButton(
                        symbol = "+",
                        enabled = canIncrement,
                        onClick = onIncrement,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStepButton(
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlexRounded,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                    },
                ),
            )
        }
    }
}
