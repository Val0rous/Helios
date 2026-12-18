package com.ephemeris.helios.ui.composables.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.ui.composables.HeliosSegmentedButtonRow
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.charts.EOT_FAST_COLOR
import com.ephemeris.helios.ui.composables.charts.EOT_SLOW_COLOR
import com.ephemeris.helios.ui.composables.charts.EllipticalOrbitChart
import com.ephemeris.helios.ui.composables.charts.GenericMetricLineChart
import com.ephemeris.helios.ui.composables.charts.LogAxisConfig
import com.ephemeris.helios.ui.composables.charts.LunarIlluminationChart
import com.ephemeris.helios.ui.composables.charts.MetricChartFillStyle
import com.ephemeris.helios.ui.composables.charts.MetricDetailType
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.MoonRiseSetChartMode
import com.ephemeris.helios.ui.composables.charts.SunRiseSetChartMode
import com.ephemeris.helios.ui.composables.charts.VelocityHistogramChart
import com.ephemeris.helios.ui.composables.charts.YearlyEquationOfTimeChart
import com.ephemeris.helios.ui.composables.charts.YearlyMoonRiseSetChart
import com.ephemeris.helios.ui.composables.charts.YearlySunRiseSetChart
import com.ephemeris.helios.ui.composables.charts.formatSmartNumber
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.theme.MaterialColors
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.IlluminationTimeframe
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.MetricSeries
import com.ephemeris.helios.utils.calc.MoonMetrics
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.calc.SolarPanelConfig
import com.ephemeris.helios.utils.calc.SolarPanelYieldResult
import com.ephemeris.helios.utils.calc.YearlyChartEngine
import com.ephemeris.helios.utils.calc.YearlyChartEngine.DistanceDetailUnit
import com.ephemeris.helios.utils.calc.YearlyChartEngine.IrradianceYearlyStat
import com.ephemeris.helios.utils.calc.YearlyChartEngine.MoonDeclinationMode
import com.ephemeris.helios.utils.calc.YearlyChartEngine.UvBand
import com.ephemeris.helios.utils.calc.YearlyChartEngine.UvDisplayUnit
import com.ephemeris.helios.utils.calc.YearlyEotData
import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.IrradianceMode
import com.ephemeris.helios.utils.datastore.MoonColorTempMode
import com.ephemeris.helios.utils.datastore.MoonIlluminanceMode
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.formatClockTime
import com.ephemeris.helios.utils.formatDecimalHours
import com.ephemeris.helios.utils.formatNumber
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

private enum class DetailTimeframe(val label: String) {
    DAILY("Day"),
    YEARLY("Year");

    fun next(): DetailTimeframe = when (this) {
        DAILY -> YEARLY
        YEARLY -> DAILY
    }
}

private enum class IrradianceTab(val label: String) {
    DIRECT("Direct"),
    GROUND("Ground"),
    DIFFUSE("Diffuse"),
    SOLAR_PANEL("Solar Panel"),
}

private enum class DistanceTab(val label: String) {
    CHART("Distance"),
    ORBIT("Orbit"),
}

private enum class VelocityTab(val label: String) {
    PER_MIN("°/min"),
    PER_HOUR("°/hour"),
    ACCEL("Δv/min"),
}

private val SHADOW_LOG_TICKS = listOf(0f, 0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 20f, 50f, 100f, 200f, 500f, 2000f)
private val AIR_MASS_LOG_TICKS = listOf(0f, 0.5f, 1f, 2f, 5f, 10f, 20f, 50f, 100f)
private val SUN_ILLUM_LUX_TICKS = listOf(0f, 1f, 10f, 100f, 1_000f, 10_000f, 100_000f)
private val SUN_ILLUM_FC_TICKS = listOf(0f, 0.1f, 1f, 10f, 100f, 1_000f, 10_000f)
private val COMBINED_ILLUM_LUX_TICKS = listOf(0f, 0.1f, 1f, 10f, 100f, 1_000f, 10_000f, 100_000f)
private val COMBINED_ILLUM_FC_TICKS = listOf(0f, 0.01f, 0.1f, 1f, 10f, 100f, 1_000f, 10_000f)
private val MOON_ILLUM_LUX_TICKS = listOf(0f, 0.001f, 0.003f, 0.01f, 0.03f, 0.1f, 0.3f, 1f)
private val MOON_ILLUM_FC_TICKS = listOf(0f, 0.0001f, 0.0003f, 0.001f, 0.003f, 0.01f, 0.03f, 0.1f)
private val SUN_DECLINATION_TICKS = listOf(-24f, -20f, -15f, -10f, -5f, 0f, 5f, 10f, 15f, 20f, 24f)
private val MOON_DECLINATION_TICKS = listOf(-30f, -20f, -10f, 0f, 10f, 20f, 30f)
private val SUN_DIST_KM_TICKS = listOf(147_000_000f, 148_000_000f, 149_000_000f, 150_000_000f, 151_000_000f, 152_000_000f)
private val SUN_DIST_MI_TICKS = listOf(91_500_000f, 92_000_000f, 92_500_000f, 93_000_000f, 93_500_000f, 94_000_000f, 94_500_000f)
private val SUN_DIST_AU_TICKS = listOf(0.985f, 0.990f, 0.995f, 1.000f, 1.005f, 1.010f, 1.015f)
private val MOON_DIST_KM_TICKS = listOf(360_000f, 370_000f, 380_000f, 390_000f, 400_000f, 410_000f)
private val MOON_DIST_MI_TICKS = listOf(220_000f, 225_000f, 230_000f, 235_000f, 240_000f, 245_000f, 250_000f)
private val MOON_DIST_LD_TICKS = listOf(0.94f, 0.96f, 0.98f, 1.00f, 1.02f, 1.04f, 1.06f)

private val COMPASS_16 = arrayOf(
    "N", "NNE", "NE", "ENE",
    "E", "ESE", "SE", "SSE",
    "S", "SSW", "SW", "WSW",
    "W", "WNW", "NW", "NNW",
)

private val QUICK_FACING_8 = listOf(
    "N" to 0f,
    "NE" to 45f,
    "E" to 90f,
    "SE" to 135f,
    "S" to 180f,
    "SW" to 225f,
    "W" to 270f,
    "NW" to 315f,
)

private val DATE_FMT_SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private data class LiveReadoutStat(
    val label: String,
    val value: String,
    val accent: Color? = null,
)

private data class BodyPositionReadout(
    val bodyName: String,
    val altitudeDeg: Double,
    val azimuthDeg: Double,
)

private data class TaggedValue<K, V>(
    val key: K,
    val value: V,
)

private data class TwilightBreakdownRow(
    val name: String,
    val color: Color,
    val dawnText: String,
    val duskText: String,
    val durationText: String,
)

/**
 * Full-height overlay panel spanning from the very top of the screen (including status bar & TopBar)
 * down to the top edge of TimeMachine — leaving TimeMachine and Navbar completely visible and
 * interactive so the user can scrub H/D/Y live while inspecting any metric chart.
 *
 * TimeMachine is the single source of truth (SSOT) for the active cursor and live readout below
 * every chart.
 */
@Composable
fun MetricDetailPanel(
    detailType: MetricDetailType,
    currentTime: ZonedDateTime,
    coordinates: Coordinates,
    conditions: AtmosphericConditions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    resolvedUnits: ResolvedUnits = ResolvedUnits.METRIC,
    lightPhasePreferences: LightPhasePreferences = LightPhasePreferences(),
    initialIrradianceMode: IrradianceMode = IrradianceMode.DIRECT,
    initialIlluminanceMode: IlluminanceMode = IlluminanceMode.GLOBAL,
    initialMoonIlluminanceMode: MoonIlluminanceMode = MoonIlluminanceMode.GLOBAL,
    initialColorTempMode: ColorTempMode = ColorTempMode.GLOBAL,
    initialMoonColorTempMode: MoonColorTempMode = MoonColorTempMode.PURKINJE,
    initialCombinedColorTempPurkinje: Boolean = true,
    onCombinedColorTempPurkinjeChange: (Boolean) -> Unit = {},
    initialMoonDeclinationMode: MoonDeclinationMode = MoonDeclinationMode.GEOCENTRIC,
    liveCalibration: LiveHourlyCalibration? = null,
) {
    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme

    // Per-panel interactive state
    var timeframe by remember(detailType) { mutableStateOf(DetailTimeframe.DAILY) }
    var sunRiseSetMode by remember(detailType) { mutableStateOf(SunRiseSetChartMode.RISE_SET) }
    var moonRiseSetMode by remember(detailType) { mutableStateOf(MoonRiseSetChartMode.RISE_SET) }
    var irrTab by remember(detailType) {
        mutableStateOf(
            when (initialIrradianceMode) {
                IrradianceMode.DIRECT -> IrradianceTab.DIRECT
                IrradianceMode.GLOBAL -> IrradianceTab.GROUND
                IrradianceMode.DIFFUSE -> IrradianceTab.DIFFUSE
            },
        )
    }
    var irrYearlyStat by remember(detailType) { mutableStateOf(IrradianceYearlyStat.DAILY_MAX) }
    var panelConfig by remember(detailType, coordinates.latitude) {
        mutableStateOf(
            SolarPanelConfig(
                tiltDeg = (abs(coordinates.latitude) * 0.87).coerceIn(5.0, 65.0).roundToInt().toFloat(),
                azimuthDeg = if (coordinates.latitude >= 0.0) 180f else 0f,
            ),
        )
    }
    var uvBand by remember(detailType) { mutableStateOf(UvBand.UVI) }
    var uvUnit by remember(detailType) { mutableStateOf(UvDisplayUnit.UVI) }
    var sunIllumMode by remember(detailType) { mutableStateOf(initialIlluminanceMode) }
    var moonIllumMode by remember(detailType) { mutableStateOf(initialMoonIlluminanceMode) }
    var sunCtMode by remember(detailType) { mutableStateOf(initialColorTempMode) }
    var moonCtMode by remember(detailType) { mutableStateOf(initialMoonColorTempMode) }
    var combinedPurkinje by remember(detailType) { mutableStateOf(initialCombinedColorTempPurkinje) }
    var distanceTab by remember(detailType) { mutableStateOf(DistanceTab.CHART) }
    var distanceUseBodyUnit by remember(detailType) { mutableStateOf(false) }
    var velocityTab by remember(detailType) { mutableStateOf(VelocityTab.PER_MIN) }
    var moonDeclinationMode by remember(detailType) { mutableStateOf(initialMoonDeclinationMode) }
    var illumTimeframe by remember(detailType) { mutableStateOf(IlluminationTimeframe.MONTHLY) }

    val is24Hour = LocalIs24HourFormat.current
    val dayStamp = remember(currentTime) { currentTime.format(DATE_FMT_SHORT) }
    val timeStamp = remember(currentTime, is24Hour) { formatClockTime(currentTime, is24Hour) }
    val dateTimeStamp = remember(dayStamp, timeStamp) { "$dayStamp · $timeStamp" }
    val liveBodyPosition = remember(detailType, currentTime, coordinates) {
        when (detailType) {
            MetricDetailType.SUN_IRRADIANCE,
            MetricDetailType.SUN_UV_INDEX,
            MetricDetailType.SUN_ILLUMINANCE,
            MetricDetailType.SUN_SHADOWS,
            MetricDetailType.SUN_COLOR_TEMP,
            MetricDetailType.SUN_AIR_MASS,
            MetricDetailType.SUN_VELOCITY -> {
                val p = SolarEphemeris.calculatePosition(currentTime, coordinates)
                BodyPositionReadout("Sun", p.altitude, p.azimuth)
            }

            MetricDetailType.MOON_ILLUMINANCE,
            MetricDetailType.MOON_SHADOWS,
            MetricDetailType.MOON_COLOR_TEMP,
            MetricDetailType.MOON_AIR_MASS,
            MetricDetailType.MOON_VELOCITY -> {
                val p = LunarEphemeris.calculatePosition(currentTime, coordinates)
                BodyPositionReadout("Moon", p.altitude, p.azimuth)
            }

            else -> null
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Fixed Top Header — subtitle always stays the original metric description
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(id = detailType.iconRes),
                            contentDescription = null,
                            tint = colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        val activeLiveCalibration = remember(liveCalibration, currentTime) {
                            liveCalibration?.takeIf {
                                it.appliesTo(currentTime.toLocalDate(), currentTime.zone)
                            }
                        }
                        val supportsLiveCalibration = detailType == MetricDetailType.SUN_UV_INDEX ||
                            detailType == MetricDetailType.SUN_IRRADIANCE ||
                            detailType == MetricDetailType.SUN_ILLUMINANCE ||
                            detailType == MetricDetailType.COMBINED_ILLUMINANCE
                        val isUsingLiveDataForView = activeLiveCalibration != null &&
                            (timeframe == DetailTimeframe.DAILY ||
                                (detailType == MetricDetailType.SUN_IRRADIANCE && irrTab == IrradianceTab.SOLAR_PANEL))
                        val headerTitle = if (supportsLiveCalibration && !isUsingLiveDataForView) {
                            "${detailType.title} (Estimated)"
                        } else {
                            detailType.title
                        }
                        Text(
                            text = headerTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val effectiveUvUnitForHeader = if (uvBand == UvBand.UVI) uvUnit else UvDisplayUnit.MW_M2
                        val subtitle = subtitleFor(
                            detailType = detailType,
                            timeframe = timeframe,
                            irrTab = irrTab,
                            irrYearlyStat = irrYearlyStat,
                            uvBand = uvBand,
                            uvUnit = effectiveUvUnitForHeader,
                            velocityTab = velocityTab,
                            distanceTab = distanceTab,
                            distanceUseBodyUnit = distanceUseBodyUnit,
                            moonDeclinationMode = moonDeclinationMode,
                            sunRiseSetMode = sunRiseSetMode,
                            moonRiseSetMode = moonRiseSetMode,
                            illumTimeframe = illumTimeframe,
                            resolvedUnits = resolvedUnits,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = onDismiss,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = colorScheme.surfaceContainerHigh,
                    ),
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Scrollable Detail Content (clears floating bottom dock)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp + LocalBottomDockHeight.current),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DetailControlsRow(
                    detailType = detailType,
                    timeframe = timeframe,
                    onTimeframeChange = { timeframe = it },
                    sunRiseSetMode = sunRiseSetMode,
                    onSunRiseSetModeChange = { sunRiseSetMode = it },
                    moonRiseSetMode = moonRiseSetMode,
                    onMoonRiseSetModeChange = { moonRiseSetMode = it },
                    irrTab = irrTab,
                    onIrrTabChange = { irrTab = it },
                    irrYearlyStat = irrYearlyStat,
                    onIrrYearlyStatChange = { irrYearlyStat = it },
                    uvBand = uvBand,
                    onUvBandChange = { uvBand = it },
                    sunIllumMode = sunIllumMode,
                    onSunIllumModeChange = { sunIllumMode = it },
                    moonIllumMode = moonIllumMode,
                    onMoonIllumModeChange = { moonIllumMode = it },
                    sunCtMode = sunCtMode,
                    onSunCtModeChange = { sunCtMode = it },
                    moonCtMode = moonCtMode,
                    onMoonCtModeChange = { moonCtMode = it },
                    combinedPurkinje = combinedPurkinje,
                    onCombinedPurkinjeChange = { enabled ->
                        combinedPurkinje = enabled
                        onCombinedColorTempPurkinjeChange(enabled)
                    },
                    distanceTab = distanceTab,
                    onDistanceTabChange = { distanceTab = it },
                    velocityTab = velocityTab,
                    onVelocityTabChange = { velocityTab = it },
                    moonDeclinationMode = moonDeclinationMode,
                    onMoonDeclinationModeChange = { moonDeclinationMode = it },
                    illumTimeframe = illumTimeframe,
                    onIllumTimeframeChange = { illumTimeframe = it },
                )

                val chartModifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.75f)

                when (detailType) {
                    MetricDetailType.SUN_RISE_SET -> {
                        val yearlyKey = Triple(currentTime.year, currentTime.zone, coordinates)
                        val data = rememberCachedAsync(yearlyKey) {
                            YearlyChartEngine.computeYearlySunRiseSet(currentTime, coordinates)
                        }?.value
                        val dailyEvents = rememberCachedAsync(
                            Triple(currentTime.toLocalDate(), currentTime.zone, coordinates),
                        ) {
                            SolarEphemeris.calculateDailyEvents(currentTime, coordinates)
                        }?.value
                        val liveData = remember(data, currentTime.dayOfYear) {
                            data?.copy(currentDayIndex = (currentTime.dayOfYear - 1).coerceIn(0, data.dayCount - 1))
                        }
                        ChartCardSurface {
                            YearlySunRiseSetChart(
                                data = liveData,
                                mode = sunRiseSetMode,
                                lightPhasePreferences = lightPhasePreferences,
                                modifier = chartModifier,
                            )
                            when (sunRiseSetMode) {
                                SunRiseSetChartMode.RISE_SET,
                                SunRiseSetChartMode.DAY_LENGTH -> DayLengthLegendRow()
                                SunRiseSetChartMode.PHOTO_LIGHT -> PhotoLightLegendRow()
                            }
                        }
                        liveData?.let { d ->
                            val idx = d.currentDayIndex
                            val sr = d.sunriseHours[idx]
                            val ss = d.sunsetHours[idx]
                            val dayH = d.daylightHours[idx]
                            val nightH = d.nightHours[idx]
                            val sunriseStr = dailyEvents?.sunrise?.formatDecimalHours(is24Hour)
                                ?: if (sr.isFinite()) formatHourLabel(sr, is24Hour) else "—"
                            val sunsetStr = dailyEvents?.sunset?.formatDecimalHours(is24Hour)
                                ?: if (ss.isFinite()) formatHourLabel(ss, is24Hour) else "—"
                            val badge = when {
                                d.isPolarDay[idx] -> "Polar Day"
                                !sr.isFinite() && !ss.isFinite() -> "Polar Night"
                                else -> "Daylight"
                            }
                            fun fmtEvent(h: Double?): String =
                                if (h != null && h.isFinite()) h.formatDecimalHours(is24Hour) else "—"
                            val twilights = listOf(
                                TwilightBreakdownRow(
                                    name = "Civil",
                                    color = colors.civilTwilight,
                                    dawnText = fmtEvent(dailyEvents?.dawnCivil),
                                    duskText = fmtEvent(dailyEvents?.duskCivil),
                                    durationText = formatDurationHours(d.civilHours[idx]),
                                ),
                                TwilightBreakdownRow(
                                    name = "Nautical",
                                    color = colors.nauticalTwilight,
                                    dawnText = fmtEvent(dailyEvents?.dawnNautical),
                                    duskText = fmtEvent(dailyEvents?.duskNautical),
                                    durationText = formatDurationHours(d.nauticalHours[idx]),
                                ),
                                TwilightBreakdownRow(
                                    name = "Astronomical",
                                    color = colors.astronomicalTwilight,
                                    dawnText = fmtEvent(dailyEvents?.dawnAstronomical),
                                    duskText = fmtEvent(dailyEvents?.duskAstronomical),
                                    durationText = formatDurationHours(d.astroHours[idx]),
                                ),
                            )
                            MetricLiveReadoutCard(
                                contextLabel = "$dayStamp · Daylight",
                                primaryValue = formatDurationHours(dayH),
                                badgeText = badge,
                                stats = listOf(
                                    LiveReadoutStat("Sunrise", sunriseStr),
                                    LiveReadoutStat("Sunset", sunsetStr),
                                    LiveReadoutStat("Night", formatDurationHours(nightH)),
                                ),
                                twilights = twilights,
                            )
                        }
                    }

                    MetricDetailType.MOON_RISE_SET -> {
                        val data = rememberCachedAsync(
                            Triple(currentTime.year, currentTime.zone, coordinates),
                        ) {
                            YearlyChartEngine.computeYearlyMoonRiseSet(currentTime, coordinates)
                        }?.value
                        val liveData = remember(data, currentTime.dayOfYear) {
                            data?.copy(currentDayIndex = (currentTime.dayOfYear - 1).coerceIn(0, data.dayCount - 1))
                        }
                        ChartCardSurface {
                            YearlyMoonRiseSetChart(data = liveData, mode = moonRiseSetMode, modifier = chartModifier)
                        }
                        liveData?.let { d ->
                            val idx = d.currentDayIndex
                            val mr = d.moonriseHours[idx]
                            val ms = d.moonsetHours[idx]
                            val up = d.uptimeHours[idx]
                            val badge = when {
                                d.isUpAllDay[idx] -> "Up all day"
                                up <= 0.01f -> "Below horizon"
                                else -> "Above horizon"
                            }
                            MetricLiveReadoutCard(
                                contextLabel = "$dayStamp · Lunar Uptime",
                                primaryValue = formatDurationHours(up),
                                badgeText = badge,
                                stats = listOf(
                                    LiveReadoutStat("Moonrise", if (mr.isFinite()) formatHourLabel(mr, is24Hour) else "—"),
                                    LiveReadoutStat("Moonset", if (ms.isFinite()) formatHourLabel(ms, is24Hour) else "—"),
                                    LiveReadoutStat("Year Peak", formatDurationHours(d.uptimeHours.maxOrNull() ?: up)),
                                ),
                            )
                        }
                    }

                    MetricDetailType.SUN_IRRADIANCE -> {
                        val activeLiveCal = remember(liveCalibration, currentTime) {
                            liveCalibration?.takeIf {
                                it.appliesTo(currentTime.toLocalDate(), currentTime.zone)
                            }
                        }
                        val irrMode = when (irrTab) {
                            IrradianceTab.DIRECT -> IrradianceMode.DIRECT
                            IrradianceTab.GROUND -> IrradianceMode.GLOBAL
                            IrradianceTab.DIFFUSE -> IrradianceMode.DIFFUSE
                            IrradianceTab.SOLAR_PANEL -> IrradianceMode.DIRECT
                        }
                        val stdKey = listOf(
                            timeframe,
                            irrTab,
                            irrMode,
                            irrYearlyStat,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                            if (timeframe == DetailTimeframe.DAILY) activeLiveCal else null,
                        )
                        val stdTagged = rememberCachedAsync(
                            key = stdKey,
                            enabled = irrTab != IrradianceTab.SOLAR_PANEL,
                        ) {
                            if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailySunIrradiance(
                                    currentTime = currentTime,
                                    coordinates = coordinates,
                                    mode = irrMode,
                                    conditions = conditions,
                                    liveCalibration = activeLiveCal,
                                )
                            } else {
                                YearlyChartEngine.computeYearlySunIrradiance(currentTime, coordinates, irrMode, irrYearlyStat, conditions)
                            }
                        }
                        val panelKey = listOf(currentTime, coordinates, panelConfig, conditions, activeLiveCal)
                        val yieldResult = rememberCachedAsync(
                            key = panelKey,
                            enabled = irrTab == IrradianceTab.SOLAR_PANEL,
                        ) {
                            YearlyChartEngine.computeSolarPanelYield(
                                currentTime = currentTime,
                                coordinates = coordinates,
                                config = panelConfig,
                                conditions = conditions,
                                liveCalibration = activeLiveCal,
                            )
                        }?.value

                        if (irrTab == IrradianceTab.SOLAR_PANEL) {
                            val panelSeries = remember(yieldResult, currentTime) {
                                yieldResult?.let { res ->
                                    val curH = currentTime.hour + currentTime.minute / 60f
                                    MetricSeries(
                                        xValues = res.dailyHours,
                                        yValues = res.dailyOutputW,
                                        minX = 0f,
                                        maxX = 24f,
                                        currentX = curH,
                                        currentY = res.liveOutputW.toFloat(),
                                        xTicks = listOf(0f to "00", 6f to "06", 12f to "12", 18f to "18", 24f to "24"),
                                        unit = "W",
                                    )
                                }
                            }
                            val nominalPanelPeak = (panelSeries?.maxValue ?: 1000f).coerceAtLeast(100f)
                            ChartCardSurface {
                                GenericMetricLineChart(
                                    series = panelSeries,
                                    strokeColor = colors.irrHigh,
                                    fillColor = colors.irrMid,
                                    fillStyle = MetricChartFillStyle.IrradianceGradient(nominalMax = nominalPanelPeak),
                                    modifier = chartModifier,
                                    formatY = { "${formatSmartNumber(it)}W" },
                                )
                            }
                            yieldResult?.let { res ->
                                MetricLiveReadoutCard(
                                    contextLabel = "$timeStamp · Array Output",
                                    primaryValue = "${formatNumber(res.liveOutputW.roundToInt().toDouble())} W",
                                    badgeText = "POA ${res.livePoaWm2.roundToInt()} W/m²",
                                    bodyPosition = liveBodyPosition,
                                    stats = listOf(
                                        LiveReadoutStat("Today", "${"%.2f".format(res.todayYieldKwh)} kWh"),
                                        LiveReadoutStat("Peak Today", "${formatNumber((res.dailyOutputW.maxOrNull() ?: 0f).roundToInt().toDouble())} W"),
                                        LiveReadoutStat("Est. Year", "${formatSmartNumber(res.estimatedAnnualKwh.toFloat())} kWh"),
                                    ),
                                )
                                SolarPanelCalculatorTile(
                                    config = panelConfig,
                                    result = res,
                                    latitude = coordinates.latitude,
                                    resolvedUnits = resolvedUnits,
                                    onConfigChange = { panelConfig = it },
                                )
                            }
                        } else {
                            val activeTf = (stdTagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                            val activeTab = (stdTagged?.key?.get(1) as? IrradianceTab) ?: irrTab
                            val activeStat = (stdTagged?.key?.get(3) as? IrradianceYearlyStat) ?: irrYearlyStat
                            val series = rememberLiveSeries(stdTagged?.value, currentTime, activeTf)
                            val isEnergy = activeTf == DetailTimeframe.YEARLY && activeStat == IrradianceYearlyStat.DAILY_ENERGY
                            ChartCardSurface {
                                GenericMetricLineChart(
                                    series = series,
                                    strokeColor = colors.irrHigh,
                                    fillColor = colors.irrMid,
                                    yAxisUnit = series?.unit ?: if (isEnergy) "kWh/m²" else "W/m²",
                                    fillStyle = MetricChartFillStyle.IrradianceGradient(
                                        nominalMax = if (isEnergy) 8.5f else 950f,
                                    ),
                                    modifier = chartModifier,
                                )
                            }
                            series?.let { s ->
                                val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                                val modeLabel = if (isEnergy) "Daily Energy" else "${activeTab.label} Irradiance"
                                MetricSeriesLiveReadoutCard(
                                    series = s,
                                    contextLabel = "$stamp · $modeLabel",
                                    isYearly = activeTf == DetailTimeframe.YEARLY,
                                    year = currentTime.year,
                                    bodyPosition = liveBodyPosition,
                                    formatValue = { v ->
                                        if (isEnergy) "${"%.2f".format(v)} ${s.unit}"
                                        else "${v.roundToInt()} ${s.unit}"
                                    },
                                )
                            }
                        }
                    }

                    MetricDetailType.SUN_UV_INDEX -> {
                        val activeLiveCal = remember(liveCalibration, currentTime) {
                            liveCalibration?.takeIf {
                                it.appliesTo(currentTime.toLocalDate(), currentTime.zone)
                            }
                        }
                        val uvKey = listOf(
                            timeframe,
                            uvBand,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                            if (timeframe == DetailTimeframe.DAILY) activeLiveCal else null,
                        )
                        val uvTagged = rememberCachedAsync(uvKey) {
                            if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailyUvPair(
                                    currentTime = currentTime,
                                    coordinates = coordinates,
                                    band = uvBand,
                                    conditions = conditions,
                                    liveCalibration = activeLiveCal,
                                )
                            } else {
                                YearlyChartEngine.computeYearlyUvMaxPair(currentTime, coordinates, uvBand, conditions)
                            }
                        }
                        val activeTf = (uvTagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                        val activeBand = (uvTagged?.key?.get(1) as? UvBand) ?: uvBand
                        // UVI is erythemal total-UV only; UVA and UVB always display in mW/m²
                        val activeUvUnit = if (activeBand == UvBand.UVI) uvUnit else UvDisplayUnit.MW_M2
                        val unitSeries = uvTagged?.value?.let { dual ->
                            if (activeUvUnit == UvDisplayUnit.UVI) dual.uviSeries else dual.mwSeries
                        }
                        val series = rememberLiveSeries(unitSeries, currentTime, activeTf)
                        val accent = when (activeBand) {
                            UvBand.UVI -> colors.uvOrange
                            UvBand.UVA -> colors.uvPurple
                            UvBand.UVB -> colors.uvRed
                        }
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = accent,
                                fillColor = accent,
                                yAxisUnit = activeUvUnit.label,
                                fillStyle = MetricChartFillStyle.UvBands(
                                    isMwPerM2 = activeUvUnit == UvDisplayUnit.MW_M2,
                                    isTotalErythemal = activeBand == UvBand.UVI,
                                    nominalMaxMw = when (activeBand) {
                                        UvBand.UVA -> 55_000f
                                        UvBand.UVB -> 3_500f
                                        UvBand.UVI -> 275f
                                    },
                                ),
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            val riskBadge = if (activeBand == UvBand.UVI && activeUvUnit == UvDisplayUnit.UVI && s.currentY.isFinite()) {
                                uvRiskLabel(s.currentY)
                            } else {
                                activeBand.label
                            }
                            val canToggleUvUnit = activeBand == UvBand.UVI
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · ${activeBand.label}",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                badgeText = riskBadge,
                                badgeColor = accent,
                                bodyPosition = liveBodyPosition,
                                formatValue = { v ->
                                    if (activeUvUnit == UvDisplayUnit.UVI) "${"%.1f".format(v)} UVI"
                                    else "${formatSmartNumber(v)} mW/m²"
                                },
                                primaryUnitLabel = if (canToggleUvUnit) activeUvUnit.label else null,
                                onPrimaryUnitClick = if (canToggleUvUnit) {
                                    {
                                        uvUnit = if (uvUnit == UvDisplayUnit.UVI) {
                                            UvDisplayUnit.MW_M2
                                        } else {
                                            UvDisplayUnit.UVI
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    MetricDetailType.SUN_ILLUMINANCE,
                    MetricDetailType.COMBINED_ILLUMINANCE -> {
                        val isCombined = detailType == MetricDetailType.COMBINED_ILLUMINANCE
                        val activeLiveCal = remember(liveCalibration, currentTime) {
                            liveCalibration?.takeIf {
                                it.appliesTo(currentTime.toLocalDate(), currentTime.zone)
                            }
                        }
                        val illumKey = listOf(
                            detailType,
                            timeframe,
                            sunIllumMode,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                            if (timeframe == DetailTimeframe.DAILY) activeLiveCal else null,
                        )
                        val tagged = rememberCachedAsync(illumKey) {
                            if (isCombined) {
                                if (timeframe == DetailTimeframe.DAILY) {
                                    YearlyChartEngine.computeDailyCombinedIlluminance(
                                        currentTime = currentTime,
                                        coordinates = coordinates,
                                        mode = sunIllumMode,
                                        conditions = conditions,
                                        liveCalibration = activeLiveCal,
                                    )
                                } else {
                                    YearlyChartEngine.computeYearlyCombinedIlluminanceMax(
                                        currentTime = currentTime,
                                        coordinates = coordinates,
                                        mode = sunIllumMode,
                                        conditions = conditions,
                                    )
                                }
                            } else if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailySunIlluminance(
                                    currentTime = currentTime,
                                    coordinates = coordinates,
                                    mode = sunIllumMode,
                                    conditions = conditions,
                                    liveCalibration = activeLiveCal,
                                )
                            } else {
                                YearlyChartEngine.computeYearlySunIlluminanceMax(currentTime, coordinates, sunIllumMode, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(1) as? DetailTimeframe) ?: timeframe
                        val activeMode = (tagged?.key?.get(2) as? IlluminanceMode) ?: sunIllumMode
                        val rawSeries = tagged?.value
                        val converted = remember(rawSeries, resolvedUnits) {
                            rawSeries?.let { s ->
                                if (resolvedUnits.useFootCandles) {
                                    val factor = ResolvedUnits.LUX_TO_FOOT_CANDLES.toFloat()
                                    val ys = FloatArray(s.yValues.size) { i -> s.yValues[i] * factor }
                                    s.copy(
                                        yValues = ys,
                                        currentY = s.currentY * factor,
                                        unit = resolvedUnits.illuminanceShortLabel,
                                        minValue = ys.filter { it.isFinite() }.minOrNull() ?: 0f,
                                        maxValue = ys.filter { it.isFinite() }.maxOrNull() ?: 1f,
                                    )
                                } else {
                                    s
                                }
                            }
                        }
                        val series = rememberLiveSeries(converted, currentTime, activeTf)
                        val logCfg = if (resolvedUnits.useFootCandles) {
                            if (isCombined) {
                                LogAxisConfig(scale = 100f, ticks = COMBINED_ILLUM_FC_TICKS, floorMaxY = 10_000f)
                            } else {
                                LogAxisConfig(scale = 10f, ticks = SUN_ILLUM_FC_TICKS, floorMaxY = 10_000f)
                            }
                        } else {
                            if (isCombined) {
                                LogAxisConfig(scale = 10f, ticks = COMBINED_ILLUM_LUX_TICKS, floorMaxY = 100_000f)
                            } else {
                                LogAxisConfig(scale = 1f, ticks = SUN_ILLUM_LUX_TICKS, floorMaxY = 100_000f)
                            }
                        }
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.luxBright,
                                fillColor = colors.luxBright,
                                yAxisUnit = resolvedUnits.illuminanceShortLabel,
                                logAxis = logCfg,
                                fillStyle = MetricChartFillStyle.IlluminanceGradient(nominalMax = logCfg.floorMaxY),
                                formatY = { v -> formatLogTickCompact(v) },
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · ${activeMode.label} Illuminance",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                bodyPosition = liveBodyPosition,
                                formatValue = { v -> "${formatIlluminancePrimary(v)} ${resolvedUnits.illuminanceShortLabel}" },
                            )
                        }
                    }

                    MetricDetailType.MOON_ILLUMINANCE -> {
                        val moonIllumKey = listOf(
                            timeframe,
                            moonIllumMode,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                        )
                        val tagged = rememberCachedAsync(moonIllumKey) {
                            if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailyMoonIlluminance(currentTime, coordinates, moonIllumMode, conditions)
                            } else {
                                YearlyChartEngine.computeYearlyMoonIlluminanceMax(currentTime, coordinates, moonIllumMode, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                        val activeMode = (tagged?.key?.get(1) as? MoonIlluminanceMode) ?: moonIllumMode
                        val rawSeries = tagged?.value
                        val converted = remember(rawSeries, resolvedUnits) {
                            rawSeries?.let { s ->
                                if (resolvedUnits.useFootCandles) {
                                    val factor = ResolvedUnits.LUX_TO_FOOT_CANDLES.toFloat()
                                    val ys = FloatArray(s.yValues.size) { i -> s.yValues[i] * factor }
                                    s.copy(
                                        yValues = ys,
                                        currentY = s.currentY * factor,
                                        unit = resolvedUnits.illuminanceShortLabel,
                                        minValue = ys.filter { it.isFinite() }.minOrNull() ?: 0f,
                                        maxValue = ys.filter { it.isFinite() }.maxOrNull() ?: 1f,
                                    )
                                } else {
                                    s
                                }
                            }
                        }
                        val series = rememberLiveSeries(converted, currentTime, activeTf)
                        val logCfg = if (resolvedUnits.useFootCandles) {
                            LogAxisConfig(scale = 10_000f, ticks = MOON_ILLUM_FC_TICKS, floorMaxY = 0.03f)
                        } else {
                            LogAxisConfig(scale = 1_000f, ticks = MOON_ILLUM_LUX_TICKS, floorMaxY = 0.3f)
                        }
                        val milliUnit = resolvedUnits.lunarIlluminanceShortLabel
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.moonPath,
                                fillColor = colors.moonPath,
                                yAxisUnit = milliUnit,
                                logAxis = logCfg,
                                fillStyle = MetricChartFillStyle.IlluminanceGradient(nominalMax = logCfg.floorMaxY),
                                formatY = { v -> formatLogTickCompact(v * 1000f) },
                                modifier = chartModifier,
                            )
                        }
                        val liveMoonMetrics = remember(currentTime, coordinates, conditions) {
                            MoonMetrics.calculateMetrics(currentTime, coordinates, conditions)
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            val phaseBadge = "${liveMoonMetrics.phase.displayName} · ${"%.1f".format(liveMoonMetrics.illuminationPercent)}%"
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · ${activeMode.label} Moonlight",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                badgeText = phaseBadge,
                                badgeColor = colors.moonPath,
                                bodyPosition = liveBodyPosition,
                                formatValue = { v ->
                                    val m = v * 1000f
                                    if (m < 1f && m > 0f) "${"%.1f".format(m)} $milliUnit"
                                    else "${m.roundToInt()} $milliUnit"
                                },
                            )
                        }
                    }

                    MetricDetailType.SUN_SHADOWS, MetricDetailType.MOON_SHADOWS -> {
                        val isLunar = detailType.isLunar
                        val shadowKey = listOf(
                            timeframe,
                            isLunar,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                        )
                        val tagged = rememberCachedAsync(shadowKey) {
                            when {
                                !isLunar && timeframe == DetailTimeframe.DAILY ->
                                    YearlyChartEngine.computeDailySunShadows(currentTime, coordinates, conditions)
                                !isLunar ->
                                    YearlyChartEngine.computeYearlySunShadowsMin(currentTime, coordinates, conditions)
                                timeframe == DetailTimeframe.DAILY ->
                                    YearlyChartEngine.computeDailyMoonShadows(currentTime, coordinates, conditions)
                                else ->
                                    YearlyChartEngine.computeYearlyMoonShadowsMin(currentTime, coordinates, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                        val series = rememberLiveSeries(tagged?.value, currentTime, activeTf)
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.shadowDial,
                                fillColor = colors.shadowLong,
                                logAxis = LogAxisConfig(
                                    scale = 10f,
                                    ticks = SHADOW_LOG_TICKS,
                                    floorMaxY = if (activeTf == DetailTimeframe.DAILY) 50f else 10f,
                                ),
                                fillStyle = MetricChartFillStyle.ShadowGradient,
                                formatY = { "${formatSmartNumber(it)}×" },
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            val badge = when {
                                !s.currentY.isFinite() -> "Below horizon"
                                s.currentY < 1f -> "Short shadow"
                                s.currentY < 3f -> "Medium shadow"
                                else -> "Long shadow"
                            }
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · Shadow Length Ratio",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                minStatLabel = "Shortest",
                                maxStatLabel = "Longest",
                                badgeText = badge,
                                emptyCurrentLabel = "None",
                                bodyPosition = liveBodyPosition,
                                formatValue = { v -> "${formatSmartNumber(v)}×" },
                            )
                        }
                    }

                    MetricDetailType.SUN_COLOR_TEMP,
                    MetricDetailType.COMBINED_COLOR_TEMP -> {
                        val isCombined = detailType == MetricDetailType.COMBINED_COLOR_TEMP
                        val ctKey = listOf(
                            detailType,
                            timeframe,
                            sunCtMode,
                            if (isCombined) combinedPurkinje else false,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                        )
                        val tagged = rememberCachedAsync(ctKey) {
                            if (isCombined) {
                                if (timeframe == DetailTimeframe.DAILY) {
                                    YearlyChartEngine.computeDailyCombinedColorTemp(
                                        currentTime = currentTime,
                                        coordinates = coordinates,
                                        mode = sunCtMode,
                                        conditions = conditions,
                                        lunarPurkinje = combinedPurkinje,
                                    )
                                } else {
                                    YearlyChartEngine.computeYearlyCombinedColorTempMax(
                                        currentTime = currentTime,
                                        coordinates = coordinates,
                                        mode = sunCtMode,
                                        conditions = conditions,
                                        lunarPurkinje = combinedPurkinje,
                                    )
                                }
                            } else if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailySunColorTemp(currentTime, coordinates, sunCtMode, conditions)
                            } else {
                                YearlyChartEngine.computeYearlySunColorTempMax(currentTime, coordinates, sunCtMode, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(1) as? DetailTimeframe) ?: timeframe
                        val activeMode = (tagged?.key?.get(2) as? ColorTempMode) ?: sunCtMode
                        val activePurkinje = (tagged?.key?.get(3) as? Boolean) ?: (isCombined && combinedPurkinje)
                        val series = rememberLiveSeries(tagged?.value, currentTime, activeTf)
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.ct4000,
                                fillColor = colors.ct5500,
                                fixedMinY = 1800f,
                                fillStyle = MetricChartFillStyle.ColorTempGradient(isMoon = false),
                                formatY = { "${formatNumber(it.roundToInt().toDouble())}K" },
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            val purkinjeSuffix = if (isCombined && activePurkinje) " · Purkinje" else ""
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · ${activeMode.label} Color Temp$purkinjeSuffix",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                badgeText = colorTempFeelLabel(s.currentY),
                                emptyCurrentLabel = "None",
                                bodyPosition = liveBodyPosition,
                                formatValue = { v -> "${formatNumber(v.roundToInt().toDouble())} K" },
                            )
                        }
                    }

                    MetricDetailType.MOON_COLOR_TEMP -> {
                        val moonCtKey = listOf(
                            timeframe,
                            moonCtMode,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                        )
                        val tagged = rememberCachedAsync(moonCtKey) {
                            if (timeframe == DetailTimeframe.DAILY) {
                                YearlyChartEngine.computeDailyMoonColorTemp(currentTime, coordinates, moonCtMode, conditions)
                            } else {
                                YearlyChartEngine.computeYearlyMoonColorTempMax(currentTime, coordinates, moonCtMode, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                        val activeMode = (tagged?.key?.get(1) as? MoonColorTempMode) ?: moonCtMode
                        val series = rememberLiveSeries(tagged?.value, currentTime, activeTf)
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.moonPath,
                                fillColor = colors.ct5500,
                                fixedMinY = 1800f,
                                fillStyle = MetricChartFillStyle.ColorTempGradient(isMoon = true),
                                formatY = { "${formatNumber(it.roundToInt().toDouble())}K" },
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · ${activeMode.label} Color Temp",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                badgeText = colorTempFeelLabel(s.currentY),
                                emptyCurrentLabel = "None",
                                bodyPosition = liveBodyPosition,
                                formatValue = { v -> "${formatNumber(v.roundToInt().toDouble())} K" },
                            )
                        }
                    }

                    MetricDetailType.SUN_AIR_MASS, MetricDetailType.MOON_AIR_MASS -> {
                        val isLunar = detailType.isLunar
                        val amKey = listOf(
                            timeframe,
                            isLunar,
                            if (timeframe == DetailTimeframe.DAILY) currentTime.toLocalDate() else currentTime.year,
                            currentTime.zone,
                            coordinates,
                            conditions,
                        )
                        val tagged = rememberCachedAsync(amKey) {
                            when {
                                !isLunar && timeframe == DetailTimeframe.DAILY ->
                                    YearlyChartEngine.computeDailySunAirMass(currentTime, coordinates, conditions)
                                !isLunar ->
                                    YearlyChartEngine.computeYearlySunAirMassMin(currentTime, coordinates, conditions)
                                timeframe == DetailTimeframe.DAILY ->
                                    YearlyChartEngine.computeDailyMoonAirMass(currentTime, coordinates, conditions)
                                else ->
                                    YearlyChartEngine.computeYearlyMoonAirMassMin(currentTime, coordinates, conditions)
                            }
                        }
                        val activeTf = (tagged?.key?.get(0) as? DetailTimeframe) ?: timeframe
                        val series = rememberLiveSeries(tagged?.value, currentTime, activeTf)
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = colors.amZenith,
                                fillColor = colors.amHorizon,
                                yAxisUnit = "AM",
                                logAxis = LogAxisConfig(
                                    scale = 4f,
                                    ticks = AIR_MASS_LOG_TICKS,
                                    floorMaxY = if (activeTf == DetailTimeframe.DAILY) 50f else 10f,
                                ),
                                fillStyle = MetricChartFillStyle.AirMassGradient,
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val stamp = if (activeTf == DetailTimeframe.DAILY) timeStamp else dayStamp
                            val badge = when {
                                !s.currentY.isFinite() -> "Below horizon"
                                s.currentY <= 1.5f -> "Crystal clear path"
                                s.currentY <= 3f -> "Moderate path"
                                else -> "Thick horizon path"
                            }
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$stamp · Optical Air Mass",
                                isYearly = activeTf == DetailTimeframe.YEARLY,
                                year = currentTime.year,
                                minStatLabel = "Lowest AM",
                                maxStatLabel = "Peak AM",
                                badgeText = badge,
                                emptyCurrentLabel = "None",
                                bodyPosition = liveBodyPosition,
                                formatValue = { v -> "${formatSmartNumber(v)} AM" },
                            )
                        }
                    }

                    MetricDetailType.SUN_DISTANCE, MetricDetailType.MOON_DISTANCE -> {
                        val isLunar = detailType.isLunar
                        val activeUnit = if (distanceUseBodyUnit) {
                            if (isLunar) DistanceDetailUnit.LD else DistanceDetailUnit.AU
                        } else {
                            if (resolvedUnits.useMiles) DistanceDetailUnit.MI else DistanceDetailUnit.KM
                        }
                        val onToggleDistanceUnit: () -> Unit = { distanceUseBodyUnit = !distanceUseBodyUnit }
                        // Hoist yearly KM series above the Orbit branch so toggling Distance <-> Orbit never resets or flashes
                        val rawKmTagged = rememberCachedAsync(
                            key = listOf(isLunar, currentTime.year, currentTime.zone),
                            enabled = distanceTab != DistanceTab.ORBIT,
                        ) {
                            YearlyChartEngine.computeYearlyDistance(currentTime, isLunar, DistanceDetailUnit.KM)
                        }
                        val rawKmSeries = rawKmTagged?.value
                        val activeKmYear = (rawKmTagged?.key?.get(1) as? Int) ?: currentTime.year

                        if (distanceTab == DistanceTab.ORBIT) {
                            val orbit = remember(currentTime, isLunar) {
                                YearlyChartEngine.computeOrbitSnapshot(currentTime, isLunar)
                            }
                            val moonPhase = remember(currentTime, coordinates, conditions, isLunar) {
                                if (isLunar) {
                                    MoonPhaseAppearance.from(
                                        MoonMetrics.calculateMetrics(currentTime, coordinates, conditions),
                                        coordinates,
                                    )
                                } else {
                                    null
                                }
                            }
                            ChartCardSurface {
                                EllipticalOrbitChart(
                                    orbit = orbit,
                                    currentTime = currentTime,
                                    modifier = chartModifier,
                                    moonPhase = moonPhase,
                                )
                            }
                            val distDisplay = resolvedUnits.kmToDisplay(orbit.currentDistanceKm)
                            val nearVal = resolvedUnits.kmToDisplay(orbit.minDistanceKm)
                            val farVal = resolvedUnits.kmToDisplay(orbit.maxDistanceKm)
                            val unitLabel = resolvedUnits.distanceShortLabel
                            val bodyDivisor = if (isLunar) YearlyChartEngine.KM_PER_LD else YearlyChartEngine.KM_PER_AU
                            val bodyRatioStr = if (isLunar) {
                                "${"%.3f".format(orbit.currentDistanceKm / bodyDivisor)} LD"
                            } else {
                                "${"%.4f".format(orbit.currentDistanceKm / bodyDivisor)} AU"
                            }
                            val primaryDisplay = if (distanceUseBodyUnit) {
                                bodyRatioStr
                            } else {
                                "${"%,.0f".format(Locale.US, distDisplay)} $unitLabel"
                            }
                            val badgeDisplay = if (distanceUseBodyUnit) {
                                if (isLunar) {
                                    "${"%,.0f".format(Locale.US, distDisplay)} $unitLabel"
                                } else {
                                    "${formatSmartNumber(distDisplay.toFloat())} $unitLabel"
                                }
                            } else {
                                bodyRatioStr
                            }
                            val nearDisplay = if (distanceUseBodyUnit) {
                                formatDistanceValue((orbit.minDistanceKm / bodyDivisor).toFloat(), activeUnit)
                            } else {
                                "${formatSmartNumber(nearVal.toFloat())} $unitLabel"
                            }
                            val farDisplay = if (distanceUseBodyUnit) {
                                formatDistanceValue((orbit.maxDistanceKm / bodyDivisor).toFloat(), activeUnit)
                            } else {
                                "${formatSmartNumber(farVal.toFloat())} $unitLabel"
                            }
                            MetricLiveReadoutCard(
                                contextLabel = "$dateTimeStamp · Orbital Distance",
                                primaryValue = primaryDisplay,
                                primaryUnitLabel = activeUnit.label,
                                onPrimaryUnitClick = onToggleDistanceUnit,
                                badgeText = badgeDisplay,
                                stats = listOf(
                                    LiveReadoutStat(
                                        "${orbit.nearLabel} (${orbit.nearDateLabel})",
                                        nearDisplay,
                                    ),
                                    LiveReadoutStat(
                                        "${orbit.farLabel} (${orbit.farDateLabel})",
                                        farDisplay,
                                    ),
                                ),
                            )
                        } else {
                            val liveKmSeries = remember(rawKmSeries, activeKmYear, currentTime, isLunar) {
                                rawKmSeries?.let { s ->
                                    val liveX = YearlyChartEngine.computeYearlyDistanceX(currentTime, activeKmYear)
                                    val liveKm = YearlyChartEngine.computeInstantDistanceKm(currentTime, isLunar).toFloat()
                                    s.copy(currentX = liveX, currentY = liveKm)
                                }
                            }
                            val displaySeries = remember(liveKmSeries, activeUnit) {
                                liveKmSeries?.let { s -> convertDistanceSeries(s, activeUnit) }
                            }
                            val distTicks = when {
                                !isLunar && activeUnit == DistanceDetailUnit.KM -> SUN_DIST_KM_TICKS
                                !isLunar && activeUnit == DistanceDetailUnit.MI -> SUN_DIST_MI_TICKS
                                !isLunar && activeUnit == DistanceDetailUnit.AU -> SUN_DIST_AU_TICKS
                                isLunar && activeUnit == DistanceDetailUnit.KM -> MOON_DIST_KM_TICKS
                                isLunar && activeUnit == DistanceDetailUnit.MI -> MOON_DIST_MI_TICKS
                                else -> MOON_DIST_LD_TICKS
                            }
                            val distAxisUnit = when {
                                !isLunar && activeUnit == DistanceDetailUnit.KM -> "M km"
                                !isLunar && activeUnit == DistanceDetailUnit.MI -> "M mi"
                                isLunar && activeUnit == DistanceDetailUnit.KM -> "k km"
                                isLunar && activeUnit == DistanceDetailUnit.MI -> "k mi"
                                else -> activeUnit.label
                            }
                            ChartCardSurface {
                                GenericMetricLineChart(
                                    series = displaySeries,
                                    strokeColor = if (isLunar) colors.moonPath else colors.sunPath,
                                    fillColor = if (isLunar) colors.moonPath else colors.sunPath,
                                    explicitYTicks = distTicks,
                                    yAxisUnit = distAxisUnit,
                                    fillStyle = MetricChartFillStyle.DistanceRedBlueGradient,
                                    modifier = chartModifier,
                                    formatY = { v ->
                                        when {
                                            !isLunar && activeUnit == DistanceDetailUnit.KM -> "${(v / 1_000_000f).roundToInt()}"
                                            !isLunar && activeUnit == DistanceDetailUnit.MI -> "%.1f".format(v / 1_000_000f)
                                            activeUnit == DistanceDetailUnit.AU -> "%.3f".format(v)
                                            isLunar && (activeUnit == DistanceDetailUnit.KM || activeUnit == DistanceDetailUnit.MI) -> "${(v / 1_000f).roundToInt()}"
                                            else -> "%.2f".format(v)
                                        }
                                    },
                                )
                            }
                            if (displaySeries != null && liveKmSeries != null) {
                                val kmNow = liveKmSeries.currentY.toDouble()
                                val secondaryBadge = when (activeUnit) {
                                    DistanceDetailUnit.AU -> "${formatSmartNumber(resolvedUnits.kmToDisplay(kmNow).toFloat())} ${resolvedUnits.distanceShortLabel}"
                                    DistanceDetailUnit.LD -> "${"%,.0f".format(Locale.US, resolvedUnits.kmToDisplay(kmNow))} ${resolvedUnits.distanceShortLabel}"
                                    DistanceDetailUnit.KM, DistanceDetailUnit.MI -> if (isLunar) {
                                        "${"%.3f".format(kmNow / YearlyChartEngine.KM_PER_LD)} LD"
                                    } else {
                                        "${"%.4f".format(kmNow / YearlyChartEngine.KM_PER_AU)} AU"
                                    }
                                }
                                MetricSeriesLiveReadoutCard(
                                    series = displaySeries,
                                    contextLabel = "$dateTimeStamp · ${if (isLunar) "Earth–Moon" else "Earth–Sun"} Distance",
                                    isYearly = true,
                                    year = activeKmYear,
                                    minStatLabel = if (isLunar) "Perigee" else "Perihelion",
                                    maxStatLabel = if (isLunar) "Apogee" else "Aphelion",
                                    badgeText = secondaryBadge,
                                    primaryUnitLabel = activeUnit.label,
                                    onPrimaryUnitClick = onToggleDistanceUnit,
                                    formatValue = { v -> formatDistanceValue(v, activeUnit) },
                                )
                            }
                        }
                    }

                    MetricDetailType.SUN_VELOCITY, MetricDetailType.MOON_VELOCITY -> {
                        val isLunar = detailType.isLunar
                        val rawData = rememberCachedAsync(
                            listOf(isLunar, currentTime.toLocalDate(), currentTime.zone, coordinates),
                        ) {
                            YearlyChartEngine.computeDailyVelocity(currentTime, coordinates, isLunar)
                        }?.value
                        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
                        val data = remember(rawData, curH) {
                            rawData?.let { d ->
                                d.copy(
                                    currentHour = curH,
                                    currentDegPerMin = interpolateSeries(d.hours, d.degPerMin, curH),
                                    currentAccelDegPerMin2 = interpolateSeries(d.hours, d.accelDegPerMin2, curH),
                                )
                            }
                        }
                        ChartCardSurface {
                            when (velocityTab) {
                                VelocityTab.PER_HOUR -> {
                                    VelocityHistogramChart(data = data, isLunar = isLunar, modifier = chartModifier)
                                }

                                VelocityTab.PER_MIN -> {
                                    val series = remember(data) {
                                        data?.let {
                                            MetricSeries(
                                                xValues = it.hours,
                                                yValues = it.degPerMin,
                                                minX = 0f,
                                                maxX = 24f,
                                                currentX = it.currentHour,
                                                currentY = it.currentDegPerMin,
                                                xTicks = listOf(0f to "00", 6f to "06", 12f to "12", 18f to "18", 24f to "24"),
                                                unit = "°/min",
                                            )
                                        }
                                    }
                                    GenericMetricLineChart(
                                        series = series,
                                        strokeColor = if (isLunar) colors.moonPath else colors.warmWave,
                                        fillColor = if (isLunar) colors.moonPath else colors.warmWave,
                                        isSigned = true,
                                        yAxisUnit = "°/min",
                                        fillStyle = MetricChartFillStyle.DeclinationSignedGradient,
                                        modifier = chartModifier,
                                    )
                                }

                                VelocityTab.ACCEL -> {
                                    val series = remember(data) {
                                        data?.let {
                                            MetricSeries(
                                                xValues = it.hours,
                                                yValues = it.accelDegPerMin2,
                                                minX = 0f,
                                                maxX = 24f,
                                                currentX = it.currentHour,
                                                currentY = it.currentAccelDegPerMin2,
                                                xTicks = listOf(0f to "00", 6f to "06", 12f to "12", 18f to "18", 24f to "24"),
                                                unit = "°/min²",
                                            )
                                        }
                                    }
                                    GenericMetricLineChart(
                                        series = series,
                                        strokeColor = colors.coolWave,
                                        fillColor = colors.coolWave,
                                        isSigned = true,
                                        yAxisUnit = "°/min²",
                                        fillStyle = MetricChartFillStyle.DeclinationSignedGradient,
                                        formatY = { "%.4f".format(it) },
                                        modifier = chartModifier,
                                    )
                                }
                            }
                        }
                        data?.let { d ->
                            val hourIdx = currentTime.hour.coerceIn(0, d.hourlyDeltaBars.lastIndex)
                            val hourDelta = d.hourlyDeltaBars[hourIdx]
                            val directionBadge = when {
                                abs(d.currentDegPerMin) < 0.005f -> "Near apex"
                                d.currentDegPerMin > 0f -> "Rising"
                                else -> "Setting"
                            }
                            val directionColor = if (d.currentDegPerMin >= 0f) colors.warmWave else colors.coolWave
                            val hourRangeLabel = if (is24Hour) {
                                "%02d:00–%02d:00".format(hourIdx, (hourIdx + 1) % 24)
                            } else {
                                "${formatClockTime(LocalTime.of(hourIdx, 0), false)}–${formatClockTime(LocalTime.of((hourIdx + 1) % 24, 0), false)}"
                            }
                            val (ctx, hero) = when (velocityTab) {
                                VelocityTab.PER_MIN -> "$timeStamp · Elevation Rate" to "${formatSigned(d.currentDegPerMin, 3)} °/min"
                                VelocityTab.PER_HOUR -> "$hourRangeLabel · Hourly Change" to "${formatSigned(hourDelta, 1)} °/h"
                                VelocityTab.ACCEL -> "$timeStamp · Vertical Acceleration" to "${formatSigned(d.currentAccelDegPerMin2, 4)} °/min²"
                            }
                            MetricLiveReadoutCard(
                                contextLabel = ctx,
                                primaryValue = hero,
                                badgeText = directionBadge,
                                badgeColor = directionColor,
                                bodyPosition = liveBodyPosition,
                                stats = listOf(
                                    LiveReadoutStat("Rate", "${formatSigned(d.currentDegPerMin, 3)} °/m"),
                                    LiveReadoutStat("This Hour", "${formatSigned(hourDelta, 1)} °/h"),
                                    LiveReadoutStat("Peak Climb", "+${"%.2f".format(d.degPerMin.maxOrNull() ?: 0f)} °/m"),
                                ),
                            )
                        }
                    }

                    MetricDetailType.SUN_DECLINATION, MetricDetailType.MOON_DECLINATION -> {
                        val isLunar = detailType.isLunar
                        val decKey = listOf(
                            isLunar,
                            if (isLunar && moonDeclinationMode == MoonDeclinationMode.TOPOCENTRIC) currentTime.toLocalTime().hour else 0,
                            currentTime.year,
                            currentTime.zone,
                            coordinates,
                            moonDeclinationMode,
                        )
                        val tagged = rememberCachedAsync(decKey) {
                            YearlyChartEngine.computeYearlyDeclination(
                                currentTime = currentTime,
                                isLunar = isLunar,
                                coordinates = coordinates,
                                moonMode = if (isLunar) moonDeclinationMode else MoonDeclinationMode.GEOCENTRIC,
                            )
                        }
                        val activeMoonMode = (tagged?.key?.get(5) as? MoonDeclinationMode) ?: moonDeclinationMode
                        val series = rememberLiveSeries(tagged?.value, currentTime, DetailTimeframe.YEARLY)
                        ChartCardSurface {
                            GenericMetricLineChart(
                                series = series,
                                strokeColor = if (isLunar) colors.moonPath else colors.warmWave,
                                fillColor = if (isLunar) colors.moonPath else colors.warmWave,
                                isSigned = true,
                                fixedMinY = if (isLunar) -30f else -25.5f,
                                fixedMaxY = if (isLunar) 30f else 25.5f,
                                explicitYTicks = if (isLunar) MOON_DECLINATION_TICKS else SUN_DECLINATION_TICKS,
                                fillStyle = MetricChartFillStyle.DeclinationSignedGradient,
                                formatY = { "${if (it > 0) "+" else if (it < 0) "\u2212" else ""}${abs(it).roundToInt()}°" },
                                modifier = chartModifier,
                            )
                        }
                        series?.let { s ->
                            val hemiBadge = when {
                                !s.currentY.isFinite() -> null
                                abs(s.currentY) < 0.25f -> "Equatorial (0°)"
                                s.currentY > 0f -> "North of Equator"
                                else -> "South of Equator"
                            }
                            val hemiColor = if (s.currentY >= 0f) colors.warmWave else colors.coolWave
                            val modePrefix = if (isLunar) "${activeMoonMode.label} " else ""
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$dayStamp · ${modePrefix}Declination",
                                isYearly = true,
                                year = currentTime.year,
                                minStatLabel = "South Extreme",
                                maxStatLabel = "North Extreme",
                                badgeText = hemiBadge,
                                badgeColor = hemiColor,
                                formatValue = { v -> "${formatSigned(v, 2)}°" },
                            )
                        }
                    }

                    MetricDetailType.SUN_EOT -> {
                        val rawEot = rememberCachedAsync(
                            Pair(currentTime.year, currentTime.zone),
                        ) {
                            YearlyChartEngine.computeYearlyEquationOfTime(currentTime)
                        }?.value
                        val eotData = remember(rawEot, currentTime.dayOfYear) {
                            rawEot?.let { d ->
                                val idx = (currentTime.dayOfYear - 1).coerceIn(0, d.dayCount - 1)
                                d.copy(currentDayIndex = idx, currentEotMinutes = d.eotMinutes[idx])
                            }
                        }
                        ChartCardSurface {
                            YearlyEquationOfTimeChart(data = eotData, modifier = chartModifier)
                            eotData?.let { d ->
                                EoTLegendSection(data = d)
                            }
                        }
                        eotData?.let { d ->
                            val isFast = d.currentEotMinutes >= 0f
                            val statusText = when {
                                abs(d.currentEotMinutes) < 0.08f -> "Aligned with clock"
                                isFast -> "Sundial Fast (ahead)"
                                else -> "Sundial Slow (behind)"
                            }
                            val statusColor = if (isFast) EOT_FAST_COLOR else EOT_SLOW_COLOR
                            MetricLiveReadoutCard(
                                contextLabel = "$dayStamp · Equation of Time",
                                primaryValue = formatMinutesSeconds(d.currentEotMinutes),
                                badgeText = statusText,
                                badgeColor = statusColor,
                                stats = listOf(
                                    LiveReadoutStat("Max Fast", formatMinutesSeconds(d.maxFastMinutes), EOT_FAST_COLOR),
                                    LiveReadoutStat("Max Slow", formatMinutesSeconds(d.maxSlowMinutes), EOT_SLOW_COLOR),
                                    LiveReadoutStat("Zero Crossings", "${d.zeroCrossingDays.size} / yr"),
                                ),
                            )
                        }
                    }

                    MetricDetailType.MOON_ILLUMINATION -> {
                        val windowStart = remember(illumTimeframe, currentTime.toLocalDate()) {
                            YearlyChartEngine.lunarIlluminationWindowStart(currentTime, illumTimeframe)
                        }
                        val illumTagged = rememberCachedAsync(
                            Triple(illumTimeframe, windowStart, currentTime.zone),
                        ) {
                            YearlyChartEngine.computeLunarIllumination(currentTime, illumTimeframe)
                        }
                        val activeIllumTf = illumTagged?.key?.first ?: illumTimeframe
                        val activeWindowStart = illumTagged?.key?.second ?: windowStart
                        val rawIllumData = illumTagged?.value
                        val illumData = remember(rawIllumData, activeIllumTf, activeWindowStart, currentTime) {
                            rawIllumData?.let { d ->
                                val liveX = YearlyChartEngine.computeLunarIlluminationX(
                                    currentTime = currentTime,
                                    timeframe = activeIllumTf,
                                    windowStart = activeWindowStart,
                                )
                                val liveY = YearlyChartEngine.computeInstantLunarIlluminationPct(currentTime)
                                d.copy(series = d.series.copy(currentX = liveX, currentY = liveY))
                            }
                        }
                        ChartCardSurface {
                            LunarIlluminationChart(data = illumData, modifier = chartModifier)
                        }
                        illumData?.let { d ->
                            val s = d.series
                            val trendBadge = remember(s) { lunarTrendLabel(s) }
                            MetricSeriesLiveReadoutCard(
                                series = s,
                                contextLabel = "$dateTimeStamp · Lunar Illumination",
                                isYearly = activeIllumTf == IlluminationTimeframe.YEARLY,
                                year = activeWindowStart.year,
                                badgeText = trendBadge,
                                badgeColor = colors.moonPath,
                                formatValue = { v -> "${"%.1f".format(v.coerceIn(0f, 100f))}%" },
                            )
                        }
                    }
                }

                // Brief Educational Explanation Card
                EducationalExplanationCard(
                    text = educationalTextFor(
                        detailType = detailType,
                        sunRiseSetMode = sunRiseSetMode,
                        moonRiseSetMode = moonRiseSetMode,
                        irrTab = irrTab,
                        uvBand = uvBand,
                        uvUnit = if (uvBand == UvBand.UVI) uvUnit else UvDisplayUnit.MW_M2,
                        distanceTab = distanceTab,
                        velocityTab = velocityTab,
                        moonDeclinationMode = moonDeclinationMode,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ChartCardSurface(
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)) {
            content()
        }
    }
}

/**
 * Prominent live value card driven strictly by TimeMachine (SSOT), placed below every detail chart.
 * Fixed slot heights prevent any vertical wobble when values transition between numeric readings
 * and "None" / "Below horizon" states.
 */
@Composable
private fun MetricLiveReadoutCard(
    contextLabel: String,
    primaryValue: String,
    primaryUnitLabel: String? = null,
    onPrimaryUnitClick: (() -> Unit)? = null,
    badgeText: String? = null,
    badgeColor: Color? = null,
    bodyPosition: BodyPositionReadout? = null,
    stats: List<LiveReadoutStat> = emptyList(),
    twilights: List<TwilightBreakdownRow> = emptyList(),
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = contextLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                if (!badgeText.isNullOrBlank()) {
                    val pillBg = badgeColor?.copy(alpha = 0.16f) ?: colorScheme.secondaryContainer
                    val pillFg = badgeColor ?: colorScheme.onSecondaryContainer
                    Surface(
                        shape = CircleShape,
                        color = pillBg,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = pillFg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = primaryValue,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (primaryUnitLabel != null && onPrimaryUnitClick != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onPrimaryUnitClick,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colorScheme.secondaryContainer,
                            contentColor = colorScheme.onSecondaryContainer,
                        ),
                        border = ButtonDefaults.outlinedButtonBorder(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(28.dp)
                            .widthIn(min = 52.dp),
                    ) {
                        Text(
                            text = primaryUnitLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlexRounded,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (bodyPosition != null) {
                val altStr = formatSigned(bodyPosition.altitudeDeg.toFloat(), 1) + "°"
                val normAz = (((bodyPosition.azimuthDeg % 360.0) + 360.0) % 360.0).toFloat()
                val azDir = azimuthTo16Compass(normAz)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "${bodyPosition.bodyName} Alt",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = altStr,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "Az",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = "${"%.1f".format(normAz)}° $azDir",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (stats.isNotEmpty()) {
                HorizontalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    stats.forEach { stat ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Text(
                                text = stat.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stat.value,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = stat.accent ?: colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (twilights.isNotEmpty()) {
                HorizontalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Twilights",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1.1f),
                        )
                        Text(
                            text = "Dawn · Dusk",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1.4f),
                        )
                        Text(
                            text = "Total",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.75f),
                        )
                    }
                    twilights.forEach { tw ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1.1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(tw.color),
                                )
                                Text(
                                    text = tw.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${tw.dawnText} · ${tw.duskText}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1.4f),
                            )
                            Text(
                                text = tw.durationText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.weight(0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricSeriesLiveReadoutCard(
    series: MetricSeries,
    contextLabel: String,
    isYearly: Boolean,
    year: Int,
    formatValue: (Float) -> String,
    primaryUnitLabel: String? = null,
    onPrimaryUnitClick: (() -> Unit)? = null,
    minStatLabel: String = if (isYearly) "Year Min" else "Day Min",
    maxStatLabel: String = if (isYearly) "Year Max" else "Day Max",
    badgeText: String? = null,
    badgeColor: Color? = null,
    emptyCurrentLabel: String = "—",
    bodyPosition: BodyPositionReadout? = null,
) {
    val (minPair, maxPair) = remember(series.yValues, isYearly, year) {
        var minVal = Float.POSITIVE_INFINITY
        var minIdx = -1
        var maxVal = Float.NEGATIVE_INFINITY
        var maxIdx = -1
        var zeroCount = 0
        for (i in series.yValues.indices) {
            val v = series.yValues[i]
            if (!v.isFinite()) continue
            if (v == 0f) zeroCount++
            if (v < minVal) {
                minVal = v
                minIdx = i
            }
            if (v > maxVal) {
                maxVal = v
                maxIdx = i
            }
        }
        val yearLen = LocalDate.of(year, 1, 1).lengthOfYear()
        fun dayDateOrNull(idx: Int, isZeroTied: Boolean): String? {
            if (!isYearly || idx < 0 || idx >= series.xValues.size || series.maxX !in 364f..367f || isZeroTied) return null
            val dayOfYear = (series.xValues[idx].toInt() + 1).coerceIn(1, yearLen)
            return LocalDate.ofYearDay(year, dayOfYear).format(DATE_FMT_SHORT)
        }
        val minRes = if (minIdx >= 0) minVal to dayDateOrNull(minIdx, minVal == 0f && zeroCount > 5) else null
        val maxRes = if (maxIdx >= 0) maxVal to dayDateOrNull(maxIdx, maxVal == 0f && zeroCount > 5) else null
        minRes to maxRes
    }
    val primary = if (series.currentY.isFinite()) formatValue(series.currentY) else emptyCurrentLabel
    val minStat = if (minPair != null) {
        val (v, dateStr) = minPair
        val lbl = if (dateStr != null) "$minStatLabel · $dateStr" else minStatLabel
        LiveReadoutStat(lbl, formatValue(v))
    } else {
        LiveReadoutStat(minStatLabel, "—")
    }
    val maxStat = if (maxPair != null) {
        val (v, dateStr) = maxPair
        val lbl = if (dateStr != null) "$maxStatLabel · $dateStr" else maxStatLabel
        LiveReadoutStat(lbl, formatValue(v))
    } else {
        LiveReadoutStat(maxStatLabel, "—")
    }
    MetricLiveReadoutCard(
        contextLabel = contextLabel,
        primaryValue = primary,
        primaryUnitLabel = primaryUnitLabel,
        onPrimaryUnitClick = onPrimaryUnitClick,
        badgeText = badgeText,
        badgeColor = badgeColor,
        bodyPosition = bodyPosition,
        stats = listOf(minStat, maxStat),
    )
}

@Composable
private fun EoTLegendSection(data: YearlyEotData) {
    val colorScheme = MaterialTheme.colorScheme
    val zeroDateLabels = remember(data.year, data.zeroCrossingDays) {
        data.zeroCrossingDays.map { dayFloat ->
            val dayOfYear = (dayFloat.roundToInt() + 1).coerceIn(1, data.dayCount)
            LocalDate.ofYearDay(data.year, dayOfYear).format(DATE_FMT_SHORT)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendChip("Fast · sundial ahead (+)", EOT_FAST_COLOR)
            LegendChip("Slow · sundial behind (\u2212)", EOT_SLOW_COLOR)
        }
        if (zeroDateLabels.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.7f)),
                )
                Text(
                    text = "0m crossings: ${zeroDateLabels.joinToString(" · ")}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlexRounded,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun convertDistanceSeries(kmSeries: MetricSeries, unit: DistanceDetailUnit): MetricSeries {
    val factor = when (unit) {
        DistanceDetailUnit.KM -> return kmSeries
        DistanceDetailUnit.MI -> ResolvedUnits.KM_TO_MILES
        DistanceDetailUnit.AU -> 1.0 / YearlyChartEngine.KM_PER_AU
        DistanceDetailUnit.LD -> 1.0 / YearlyChartEngine.KM_PER_LD
    }
    val converted = FloatArray(kmSeries.yValues.size) { i ->
        val y = kmSeries.yValues[i]
        if (y.isFinite()) (y.toDouble() * factor).toFloat() else Float.NaN
    }
    val finite = converted.filter { it.isFinite() }
    return kmSeries.copy(
        yValues = converted,
        currentY = if (kmSeries.currentY.isFinite()) (kmSeries.currentY.toDouble() * factor).toFloat() else Float.NaN,
        unit = unit.label,
        minValue = finite.minOrNull() ?: 0f,
        maxValue = finite.maxOrNull() ?: 1f,
    )
}

private fun formatDistanceValue(v: Float, unit: DistanceDetailUnit): String {
    if (!v.isFinite()) return "—"
    return when (unit) {
        DistanceDetailUnit.AU -> "${"%.4f".format(v)} AU"
        DistanceDetailUnit.LD -> "${"%.3f".format(v)} LD"
        DistanceDetailUnit.KM -> "${"%,.0f".format(Locale.US, v.toDouble())} km"
        DistanceDetailUnit.MI -> "${"%,.0f".format(Locale.US, v.toDouble())} mi"
    }
}

private fun formatIlluminancePrimary(v: Float): String {
    if (!v.isFinite()) return "—"
    return when {
        v >= 1000f -> "%,d".format(Locale.US, v.roundToInt())
        v >= 10f -> "%.1f".format(v)
        v >= 0.1f -> "%.2f".format(v)
        v == 0f -> "0"
        else -> "%.3f".format(v)
    }
}

private fun formatSigned(v: Float, decimals: Int): String {
    if (!v.isFinite()) return "—"
    val fmt = "%.${decimals}f".format(abs(v))
    return when {
        v > 0f -> "+$fmt"
        v < 0f -> "\u2212$fmt"
        else -> fmt
    }
}

private fun formatMinutesSeconds(minutes: Float): String {
    if (!minutes.isFinite()) return "—"
    val totalSec = (abs(minutes) * 60f).roundToInt()
    val m = totalSec / 60
    val s = totalSec % 60
    val sign = when {
        minutes > 0.008f -> "+"
        minutes < -0.008f -> "\u2212"
        else -> ""
    }
    return "${sign}${m}m %02ds".format(s)
}

private fun formatDurationHours(hours: Float): String {
    if (!hours.isFinite()) return "—"
    val totalMin = (hours.coerceIn(0f, 24f) * 60f).roundToInt()
    val h = totalMin / 60
    val m = totalMin % 60
    return "${h}h %02dm".format(m)
}

private fun uvRiskLabel(uvi: Float): String = when {
    uvi < 0.5f -> "Minimal"
    uvi < 3f -> "Low"
    uvi < 6f -> "Moderate"
    uvi < 8f -> "High"
    uvi < 11f -> "Very High"
    else -> "Extreme"
}

private fun colorTempFeelLabel(kelvin: Float): String {
    if (!kelvin.isFinite()) return "Below horizon"
    return when {
        kelvin < 3000f -> "Warm amber"
        kelvin < 4500f -> "Golden neutral"
        kelvin < 6000f -> "Daylight white"
        kelvin < 8000f -> "Cool silver-blue"
        else -> "Deep sky blue"
    }
}

private fun lunarTrendLabel(series: MetricSeries): String {
    val cur = series.currentY
    if (!cur.isFinite() || series.xValues.size < 2) return "Lunar phase"
    val frac = ((series.currentX - series.minX) / (series.maxX - series.minX).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
    val idx = (frac * (series.yValues.size - 1)).roundToInt().coerceIn(0, series.yValues.lastIndex)
    val prev = series.yValues[(idx - 1).coerceAtLeast(0)]
    val next = series.yValues[(idx + 1).coerceAtMost(series.yValues.lastIndex)]
    val waxing = next >= prev
    return when {
        cur >= 98.5f -> "Full Moon"
        cur <= 1.5f -> "New Moon"
        abs(cur - 50f) <= 3f -> if (waxing) "First Quarter" else "Last Quarter"
        cur > 50f -> if (waxing) "Waxing Gibbous" else "Waning Gibbous"
        else -> if (waxing) "Waxing Crescent" else "Waning Crescent"
    }
}

private fun azimuthTo16Compass(azimuthDeg: Float): String {
    val norm = ((azimuthDeg % 360f) + 360f) % 360f
    val idx = ((norm + 11.25f) / 22.5f).toInt() % 16
    return COMPASS_16[idx]
}

/**
 * Computes [compute] off the main thread for [key] and caches recent results in memory.
 *
 * Returns a [TaggedValue] pairing each value with the exact [key] that produced it so switching
 * timeframes or modes never applies new-mode formatting/cursor math to stale data, and cached
 * switches return synchronously on frame 0 with zero flicker.
 */
@Composable
private fun <K : Any, V : Any> rememberCachedAsync(
    key: K,
    enabled: Boolean = true,
    compute: () -> V,
): TaggedValue<K, V>? {
    val cache = remember { LinkedHashMap<K, V>(24, 0.75f, true) }
    var displayed by remember { mutableStateOf<TaggedValue<K, V>?>(null) }
    val latestKey by rememberUpdatedState(key)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestCompute by rememberUpdatedState(compute)
    val cachedNow = if (enabled) cache[key] else null

    LaunchedEffect(Unit) {
        snapshotFlow { if (latestEnabled) Pair(latestKey, latestCompute) else null }
            .conflate()
            .collect { pair ->
                if (pair == null) return@collect
                val (targetKey, computeFn) = pair
                val existing = cache[targetKey]
                if (existing != null) {
                    displayed = TaggedValue(targetKey, existing)
                } else {
                    val computed = withContext(Dispatchers.Default) { computeFn() }
                    if (cache.size >= 24) {
                        val eldest = cache.keys.firstOrNull()
                        if (eldest != null) cache.remove(eldest)
                    }
                    cache[targetKey] = computed
                    displayed = TaggedValue(targetKey, computed)
                }
            }
    }

    return if (cachedNow != null) TaggedValue(key, cachedNow) else displayed
}

/** Compact tick formatter for logarithmic illuminance axes (0, 0.1, 0.3, 1, 3, 10, 100, 1k, 10k, 100k). */
private fun formatLogTickCompact(v: Float): String {
    if (!v.isFinite()) return "—"
    val a = abs(v)
    return when {
        a < 1e-4f -> "0"
        a >= 1_000_000f -> "${"%.0f".format(v / 1_000_000f)}M"
        a >= 1_000f -> {
            val k = v / 1_000f
            if (abs(k - k.roundToInt()) < 0.05f) "${k.roundToInt()}k" else "${"%.1f".format(k)}k"
        }
        a >= 1f -> {
            if (abs(v - v.roundToInt()) < 0.05f) "${v.roundToInt()}" else "%.1f".format(v)
        }
        else -> "%.1f".format(v)
    }
}

@Composable
private fun rememberLiveSeries(
    raw: MetricSeries?,
    currentTime: ZonedDateTime,
    timeframe: DetailTimeframe,
): MetricSeries? {
    val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
    val dayIdx = currentTime.dayOfYear - 1
    return remember(raw, curH, dayIdx, timeframe) {
        if (raw == null || raw.xValues.isEmpty()) return@remember raw
        if (timeframe == DetailTimeframe.DAILY) {
            raw.copy(
                currentX = curH,
                currentY = interpolateSeries(raw.xValues, raw.yValues, curH),
            )
        } else {
            val continuousDay = (dayIdx + curH / 24f).coerceIn(raw.minX, raw.maxX)
            raw.copy(
                currentX = continuousDay,
                currentY = interpolateSeries(raw.xValues, raw.yValues, continuousDay),
            )
        }
    }
}

private fun interpolateSeries(xs: FloatArray, ys: FloatArray, targetX: Float): Float {
    if (xs.isEmpty() || ys.isEmpty()) return Float.NaN
    if (targetX <= xs.first()) return ys.first()
    if (targetX >= xs.last()) return ys.last()
    val frac = ((targetX - xs.first()) / (xs.last() - xs.first()).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    val fIdx = frac * (xs.size - 1)
    val i0 = fIdx.toInt().coerceIn(0, xs.lastIndex)
    val i1 = (i0 + 1).coerceAtMost(xs.lastIndex)
    val y0 = ys[i0]
    val y1 = ys[i1]
    val t = fIdx - i0
    return when {
        y0.isFinite() && y1.isFinite() -> y0 + (y1 - y0) * t
        y0.isFinite() -> y0
        y1.isFinite() -> y1
        else -> Float.NaN
    }
}

@Composable
private fun DetailControlsRow(
    detailType: MetricDetailType,
    timeframe: DetailTimeframe,
    onTimeframeChange: (DetailTimeframe) -> Unit,
    sunRiseSetMode: SunRiseSetChartMode,
    onSunRiseSetModeChange: (SunRiseSetChartMode) -> Unit,
    moonRiseSetMode: MoonRiseSetChartMode,
    onMoonRiseSetModeChange: (MoonRiseSetChartMode) -> Unit,
    irrTab: IrradianceTab,
    onIrrTabChange: (IrradianceTab) -> Unit,
    irrYearlyStat: IrradianceYearlyStat,
    onIrrYearlyStatChange: (IrradianceYearlyStat) -> Unit,
    uvBand: UvBand,
    onUvBandChange: (UvBand) -> Unit,
    sunIllumMode: IlluminanceMode,
    onSunIllumModeChange: (IlluminanceMode) -> Unit,
    moonIllumMode: MoonIlluminanceMode,
    onMoonIllumModeChange: (MoonIlluminanceMode) -> Unit,
    sunCtMode: ColorTempMode,
    onSunCtModeChange: (ColorTempMode) -> Unit,
    moonCtMode: MoonColorTempMode,
    onMoonCtModeChange: (MoonColorTempMode) -> Unit,
    combinedPurkinje: Boolean,
    onCombinedPurkinjeChange: (Boolean) -> Unit,
    distanceTab: DistanceTab,
    onDistanceTabChange: (DistanceTab) -> Unit,
    velocityTab: VelocityTab,
    onVelocityTabChange: (VelocityTab) -> Unit,
    moonDeclinationMode: MoonDeclinationMode,
    onMoonDeclinationModeChange: (MoonDeclinationMode) -> Unit,
    illumTimeframe: IlluminationTimeframe,
    onIllumTimeframeChange: (IlluminationTimeframe) -> Unit,
) {
    val showDY = when (detailType) {
        MetricDetailType.SUN_IRRADIANCE -> irrTab != IrradianceTab.SOLAR_PANEL
        MetricDetailType.SUN_UV_INDEX,
        MetricDetailType.SUN_ILLUMINANCE,
        MetricDetailType.MOON_ILLUMINANCE,
        MetricDetailType.COMBINED_ILLUMINANCE,
        MetricDetailType.SUN_SHADOWS,
        MetricDetailType.MOON_SHADOWS,
        MetricDetailType.SUN_COLOR_TEMP,
        MetricDetailType.MOON_COLOR_TEMP,
        MetricDetailType.COMBINED_COLOR_TEMP,
        MetricDetailType.SUN_AIR_MASS,
        MetricDetailType.MOON_AIR_MASS -> true

        else -> false
    }

    val pillItems: List<Pair<String, Boolean>> = when (detailType) {
        MetricDetailType.SUN_RISE_SET -> SunRiseSetChartMode.entries.map { it.label to (it == sunRiseSetMode) }
        MetricDetailType.MOON_RISE_SET -> MoonRiseSetChartMode.entries.map { it.label to (it == moonRiseSetMode) }
        MetricDetailType.SUN_IRRADIANCE -> IrradianceTab.entries.map { it.label to (it == irrTab) }
        MetricDetailType.SUN_UV_INDEX -> UvBand.entries.map { it.label to (it == uvBand) }
        MetricDetailType.SUN_ILLUMINANCE,
        MetricDetailType.COMBINED_ILLUMINANCE -> IlluminanceMode.entries.map { it.label to (it == sunIllumMode) }
        MetricDetailType.MOON_ILLUMINANCE -> MoonIlluminanceMode.entries.map { it.label to (it == moonIllumMode) }
        MetricDetailType.SUN_COLOR_TEMP,
        MetricDetailType.COMBINED_COLOR_TEMP -> listOf(
            ColorTempMode.GLOBAL,
            ColorTempMode.DIFFUSE,
            ColorTempMode.DIRECT,
        ).map { it.label to (it == sunCtMode) }
        MetricDetailType.MOON_COLOR_TEMP -> MoonColorTempMode.entries.map { it.label to (it == moonCtMode) }
        MetricDetailType.SUN_DISTANCE, MetricDetailType.MOON_DISTANCE -> DistanceTab.entries.map { it.label to (it == distanceTab) }
        MetricDetailType.SUN_VELOCITY, MetricDetailType.MOON_VELOCITY -> VelocityTab.entries.map { it.label to (it == velocityTab) }
        MetricDetailType.MOON_DECLINATION -> MoonDeclinationMode.entries.map { it.label to (it == moonDeclinationMode) }
        else -> emptyList()
    }

    fun onPillClick(index: Int) {
        when (detailType) {
            MetricDetailType.SUN_RISE_SET -> onSunRiseSetModeChange(SunRiseSetChartMode.entries[index])
            MetricDetailType.MOON_RISE_SET -> onMoonRiseSetModeChange(MoonRiseSetChartMode.entries[index])
            MetricDetailType.SUN_IRRADIANCE -> onIrrTabChange(IrradianceTab.entries[index])
            MetricDetailType.SUN_UV_INDEX -> onUvBandChange(UvBand.entries[index])
            MetricDetailType.SUN_ILLUMINANCE,
            MetricDetailType.COMBINED_ILLUMINANCE -> onSunIllumModeChange(IlluminanceMode.entries[index])
            MetricDetailType.MOON_ILLUMINANCE -> onMoonIllumModeChange(MoonIlluminanceMode.entries[index])
            MetricDetailType.SUN_COLOR_TEMP,
            MetricDetailType.COMBINED_COLOR_TEMP -> onSunCtModeChange(
                listOf(ColorTempMode.GLOBAL, ColorTempMode.DIFFUSE, ColorTempMode.DIRECT)[index],
            )
            MetricDetailType.MOON_COLOR_TEMP -> onMoonCtModeChange(MoonColorTempMode.entries[index])
            MetricDetailType.SUN_DISTANCE, MetricDetailType.MOON_DISTANCE -> onDistanceTabChange(DistanceTab.entries[index])
            MetricDetailType.SUN_VELOCITY, MetricDetailType.MOON_VELOCITY -> onVelocityTabChange(VelocityTab.entries[index])
            MetricDetailType.MOON_DECLINATION -> onMoonDeclinationModeChange(MoonDeclinationMode.entries[index])
            else -> Unit
        }
    }

    if (pillItems.isNotEmpty() || showDY || detailType == MetricDetailType.MOON_ILLUMINATION) {
        val controlLabelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (pillItems.isNotEmpty()) {
                val selectedIdx = pillItems.indexOfFirst { it.second }.takeIf { it >= 0 }
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    HeliosSegmentedButtonRow(
                        items = pillItems.indices.toList(),
                        selectedItem = selectedIdx,
                        onSelect = { onPillClick(it) },
                        equalWidth = false,
                        minHeight = 32.dp,
                        minSegmentWidth = 36.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) { idx, _ ->
                        Text(
                            text = pillItems[idx].first,
                            style = controlLabelStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            if (showDY) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = { onTimeframeChange(timeframe.next()) },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    border = ButtonDefaults.outlinedButtonBorder(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .widthIn(min = 58.dp),
                ) {
                    Text(
                        text = timeframe.label,
                        style = controlLabelStyle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else if (detailType == MetricDetailType.MOON_ILLUMINATION) {
                FilledTonalButton(
                    onClick = { onIllumTimeframeChange(illumTimeframe.next()) },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    border = ButtonDefaults.outlinedButtonBorder(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .widthIn(min = 68.dp),
                ) {
                    Text(
                        text = illumTimeframe.label,
                        style = controlLabelStyle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }

    // Secondary segmented row for Irradiance (Daily Max W/m² vs Daily Combined Energy kWh/m²).
    // Always reserve the exact 32.dp slot for non-Solar-Panel tabs so switching D <-> Y never wobbles the chart.
    if (detailType == MetricDetailType.SUN_IRRADIANCE && irrTab != IrradianceTab.SOLAR_PANEL) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (timeframe == DetailTimeframe.YEARLY) {
                val secondaryLabelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                HeliosSegmentedButtonRow(
                    items = IrradianceYearlyStat.entries,
                    selectedItem = irrYearlyStat,
                    onSelect = onIrrYearlyStatChange,
                    equalWidth = false,
                    minHeight = 32.dp,
                    minSegmentWidth = 36.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) { stat, _ ->
                    Text(
                        text = stat.label,
                        style = secondaryLabelStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }

    // Secondary lunar Purkinje toggle row for Combined Color Temp (affects only the Moon's share).
    if (detailType == MetricDetailType.COMBINED_COLOR_TEMP) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Moon:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val secondaryLabelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                HeliosSegmentedButtonRow(
                    items = listOf(true),
                    selectedItem = if (combinedPurkinje) true else null,
                    onSelect = { onCombinedPurkinjeChange(!combinedPurkinje) },
                    equalWidth = false,
                    minHeight = 32.dp,
                    minSegmentWidth = 36.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) { _, _ ->
                    Text(
                        text = "Purkinje",
                        style = secondaryLabelStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Non-wobbling pill toggle (constant FontWeight.Medium so width never shifts on selection). */
@Composable
private fun StaticPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        border = BorderStroke(1.dp, content.copy(alpha = 0.35f)),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = content,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SolarPanelCalculatorTile(
    config: SolarPanelConfig,
    result: SolarPanelYieldResult,
    latitude: Double,
    resolvedUnits: ResolvedUnits,
    onConfigChange: (SolarPanelConfig) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val optimalAzimuth = if (latitude >= 0.0) 180f else 0f
    val optimalAzLabel = if (latitude >= 0.0) "Optimal S (180°)" else "Optimal N (0°)"
    val normAz = ((config.azimuthDeg % 360f) + 360f) % 360f
    val compass16 = azimuthTo16Compass(normAz)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Panel Tilt: ${config.tiltDeg.roundToInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                    )
                    StaticPill(
                        label = "Optimal ${result.optimalTiltDeg.roundToInt()}°",
                        selected = abs(config.tiltDeg - result.optimalTiltDeg) < 1.5,
                        onClick = {
                            onConfigChange(config.copy(tiltDeg = result.optimalTiltDeg.roundToInt().toFloat()))
                        },
                    )
                }
                Slider(
                    value = config.tiltDeg,
                    onValueChange = { onConfigChange(config.copy(tiltDeg = it.roundToInt().toFloat())) },
                    valueRange = 0f..90f,
                )
            }

            // Full 360° customizable facing direction + 16-point compass readout + 8 quick presets
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Facing: ${normAz.roundToInt()}° ($compass16)",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                    )
                    StaticPill(
                        label = optimalAzLabel,
                        selected = abs(normAz - optimalAzimuth) < 2f || (optimalAzimuth == 0f && normAz > 358f),
                        onClick = { onConfigChange(config.copy(azimuthDeg = optimalAzimuth)) },
                    )
                }
                Slider(
                    value = normAz,
                    onValueChange = { raw ->
                        val snapped = raw.roundToInt() % 360
                        onConfigChange(config.copy(azimuthDeg = snapped.toFloat()))
                    },
                    valueRange = 0f..359f,
                )
                val selectedFacing = QUICK_FACING_8.firstOrNull { (_, az) ->
                    val diff = abs(normAz - az).let { d -> minOf(d, 360f - d) }
                    diff < 2f
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    HeliosSegmentedButtonRow(
                        items = QUICK_FACING_8,
                        selectedItem = selectedFacing,
                        onSelect = { (_, az) -> onConfigChange(config.copy(azimuthDeg = az)) },
                        equalWidth = false,
                        minHeight = 30.dp,
                        minSegmentWidth = 34.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { (dir, _), _ ->
                        Text(
                            text = dir,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Array Sizing",
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                HeliosSegmentedButtonRow(
                    items = listOf(false, true),
                    selectedItem = config.useAreaMode,
                    onSelect = { useArea ->
                        if (useArea != config.useAreaMode) {
                            onConfigChange(
                                config.copy(
                                    useAreaMode = useArea,
                                    efficiencyPercent = if (useArea) 20f else 85f,
                                ),
                            )
                        }
                    },
                    equalWidth = false,
                    minHeight = 32.dp,
                    minSegmentWidth = 36.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) { useArea, _ ->
                    Text(
                        text = if (useArea) "Area (${resolvedUnits.areaShortLabel})" else "Panels",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (!config.useAreaMode) {
                LabeledSlider(
                    label = "Panels: ${config.panelCount} × ${config.panelPowerW.roundToInt()} W (${"%.2f".format(config.panelCount * config.panelPowerW / 1000f)} kWp)",
                    value = config.panelCount.toFloat(),
                    range = 1f..30f,
                    onValueChange = { onConfigChange(config.copy(panelCount = it.roundToInt().coerceAtLeast(1))) },
                )
                LabeledSlider(
                    label = "Rated Power / Panel: ${config.panelPowerW.roundToInt()} W",
                    value = config.panelPowerW,
                    range = 100f..700f,
                    onValueChange = { onConfigChange(config.copy(panelPowerW = ((it / 25f).roundToInt() * 25f))) },
                )
                LabeledSlider(
                    label = "System Efficiency: ${config.efficiencyPercent.roundToInt()}%",
                    value = config.efficiencyPercent,
                    range = 50f..100f,
                    onValueChange = { onConfigChange(config.copy(efficiencyPercent = it.roundToInt().toFloat())) },
                )
            } else {
                val displayArea = resolvedUnits.m2ToArea(config.totalAreaM2.toDouble()).toFloat()
                val maxDisplayArea = if (resolvedUnits.useSquareFeet) 1000f else 100f
                val minDisplayArea = if (resolvedUnits.useSquareFeet) 10f else 1f
                LabeledSlider(
                    label = "Total Area: ${displayArea.roundToInt()} ${resolvedUnits.areaShortLabel}",
                    value = displayArea,
                    range = minDisplayArea..maxDisplayArea,
                    onValueChange = {
                        val m2 = resolvedUnits.areaToM2(it.toDouble()).toFloat().coerceIn(1f, 100f)
                        onConfigChange(config.copy(totalAreaM2 = m2))
                    },
                )
                LabeledSlider(
                    label = "Overall Efficiency: ${config.efficiencyPercent.roundToInt()}%",
                    value = config.efficiencyPercent,
                    range = 8f..35f,
                    onValueChange = { onConfigChange(config.copy(efficiencyPercent = it.roundToInt().toFloat())) },
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}

@Composable
private fun DayLengthLegendRow() {
    val colors = LocalCustomColors.current
    EqualSlotLegendRow(
        items = listOf(
            "Day" to colors.dayBackground,
            "Civil" to colors.civilTwilight,
            "Naut." to colors.nauticalTwilight,
            "Astro." to colors.astronomicalTwilight,
            "Night" to colors.nightBackground,
        ),
    )
}

@Composable
private fun PhotoLightLegendRow() {
    EqualSlotLegendRow(
        items = listOf(
            "Day" to MaterialColors.Yellow700,
            "Golden" to MaterialColors.Amber700,
            "Pink" to MaterialColors.Pink500,
            "Blue" to MaterialColors.Blue700,
            "Night" to MaterialColors.Gray900,
        ),
    )
}

/**
 * Equal-width weighted slots ensure Rise & Set, Photo Light, and Day Length legends
 * stay horizontally locked with zero wobble when toggling between modes.
 */
@Composable
private fun EqualSlotLegendRow(items: List<Pair<String, Color>>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (label, color) ->
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                LegendChip(label, color)
            }
        }
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun EducationalExplanationCard(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
            modifier = Modifier.padding(12.dp),
        )
    }
}

private fun formatHourLabel(hour: Float, is24Hour: Boolean): String {
    val totalMin = (hour.coerceIn(0f, 24f) * 60f).roundToInt()
    val h = (totalMin / 60) % 24
    val m = totalMin % 60
    return formatClockTime(LocalTime.of(h, m), is24Hour)
}

private fun subtitleFor(
    detailType: MetricDetailType,
    timeframe: DetailTimeframe,
    irrTab: IrradianceTab,
    irrYearlyStat: IrradianceYearlyStat,
    uvBand: UvBand,
    uvUnit: UvDisplayUnit,
    velocityTab: VelocityTab,
    distanceTab: DistanceTab,
    distanceUseBodyUnit: Boolean,
    moonDeclinationMode: MoonDeclinationMode,
    sunRiseSetMode: SunRiseSetChartMode,
    moonRiseSetMode: MoonRiseSetChartMode,
    illumTimeframe: IlluminationTimeframe,
    resolvedUnits: ResolvedUnits,
): String = when (detailType) {
    MetricDetailType.SUN_RISE_SET -> when (sunRiseSetMode) {
        SunRiseSetChartMode.RISE_SET -> "Yearly sunrise, sunset & twilights"
        SunRiseSetChartMode.PHOTO_LIGHT -> "Yearly photography light bands"
        SunRiseSetChartMode.DAY_LENGTH -> "Yearly daylight, twilights & night"
    }
    MetricDetailType.MOON_RISE_SET -> when (moonRiseSetMode) {
        MoonRiseSetChartMode.RISE_SET -> "Yearly moonrise & moonset times"
        MoonRiseSetChartMode.UPTIME -> "Yearly hours above horizon"
    }
    MetricDetailType.SUN_IRRADIANCE -> when {
        irrTab == IrradianceTab.SOLAR_PANEL -> "Tilted array output & yield calculator"
        timeframe == DetailTimeframe.DAILY -> "Daily ${irrTab.label.lowercase()} irradiance (W/m²)"
        irrYearlyStat == IrradianceYearlyStat.DAILY_MAX -> "Yearly daily peak ${irrTab.label.lowercase()} irradiance"
        else -> "Yearly daily combined energy (kWh/m²)"
    }
    MetricDetailType.SUN_UV_INDEX -> if (timeframe == DetailTimeframe.DAILY) {
        "Daily ${uvBand.label} (${uvUnit.label})"
    } else {
        "Yearly daily peak ${uvBand.label} (${uvUnit.label})"
    }
    MetricDetailType.SUN_ILLUMINANCE ->
        if (timeframe == DetailTimeframe.DAILY) {
            "Daily illuminance (${resolvedUnits.illuminanceShortLabel}, log scale)"
        } else {
            "Yearly daily peak illuminance (${resolvedUnits.illuminanceShortLabel})"
        }
    MetricDetailType.COMBINED_ILLUMINANCE ->
        if (timeframe == DetailTimeframe.DAILY) {
            "Combined Sun & Moon illuminance (${resolvedUnits.illuminanceShortLabel}, log scale)"
        } else {
            "Yearly daily peak Sun & Moon illuminance (${resolvedUnits.illuminanceShortLabel})"
        }
    MetricDetailType.MOON_ILLUMINANCE ->
        if (timeframe == DetailTimeframe.DAILY) {
            "Daily moonlight (${resolvedUnits.lunarIlluminanceShortLabel}, log scale)"
        } else {
            "Yearly daily peak moonlight (${resolvedUnits.lunarIlluminanceShortLabel})"
        }
    MetricDetailType.SUN_SHADOWS, MetricDetailType.MOON_SHADOWS ->
        if (timeframe == DetailTimeframe.DAILY) "Daily shadow ratio (log scale)" else "Yearly shortest daily shadow (log scale)"
    MetricDetailType.SUN_COLOR_TEMP, MetricDetailType.MOON_COLOR_TEMP ->
        if (timeframe == DetailTimeframe.DAILY) "Daily color temperature (K)" else "Yearly daily peak color temp"
    MetricDetailType.COMBINED_COLOR_TEMP ->
        if (timeframe == DetailTimeframe.DAILY) "Combined Sun & Moon color temperature (K)" else "Yearly daily peak combined color temp"
    MetricDetailType.SUN_AIR_MASS, MetricDetailType.MOON_AIR_MASS ->
        if (timeframe == DetailTimeframe.DAILY) "Daily optical air mass (log scale)" else "Yearly minimum daily air mass"
    MetricDetailType.SUN_DISTANCE -> when (distanceTab) {
        DistanceTab.ORBIT -> "Keplerian elliptical orbit"
        DistanceTab.CHART -> "Yearly Earth–Sun distance (${if (distanceUseBodyUnit) "AU" else resolvedUnits.distanceShortLabel})"
    }
    MetricDetailType.MOON_DISTANCE -> when (distanceTab) {
        DistanceTab.ORBIT -> "Keplerian elliptical orbit"
        DistanceTab.CHART -> "Yearly Earth–Moon distance (${if (distanceUseBodyUnit) "LD" else resolvedUnits.distanceShortLabel})"
    }
    MetricDetailType.SUN_VELOCITY, MetricDetailType.MOON_VELOCITY -> when (velocityTab) {
        VelocityTab.PER_MIN -> "Instantaneous elevation rate (°/min)"
        VelocityTab.PER_HOUR -> "Hourly elevation change (°/h)"
        VelocityTab.ACCEL -> "Vertical acceleration Δv/min (°/min²)"
    }
    MetricDetailType.SUN_DECLINATION -> "Yearly solar declination (°)"
    MetricDetailType.MOON_DECLINATION -> "Yearly ${moonDeclinationMode.label.lowercase()} declination (°)"
    MetricDetailType.SUN_EOT -> "Yearly sundial vs. clock offset (4 segments)"
    MetricDetailType.MOON_ILLUMINATION -> when (illumTimeframe) {
        IlluminationTimeframe.DAILY -> "24-hour lunar illumination"
        IlluminationTimeframe.WEEKLY -> "7-day lunar illumination"
        IlluminationTimeframe.MONTHLY -> "Monthly lunar phase cycle"
        IlluminationTimeframe.YEARLY -> "Yearly lunar phase cycles"
    }
}

private fun educationalTextFor(
    detailType: MetricDetailType,
    sunRiseSetMode: SunRiseSetChartMode,
    moonRiseSetMode: MoonRiseSetChartMode,
    irrTab: IrradianceTab,
    uvBand: UvBand,
    uvUnit: UvDisplayUnit,
    distanceTab: DistanceTab,
    velocityTab: VelocityTab,
    moonDeclinationMode: MoonDeclinationMode,
): String = when (detailType) {
    MetricDetailType.SUN_RISE_SET -> when (sunRiseSetMode) {
        SunRiseSetChartMode.RISE_SET ->
            "Sunrise, sunset, and the three twilight bands — Civil (−6°), Nautical (−12°), and Astronomical (−18°) — shift through the year due to Earth's 23.4° axial tilt. The asymmetry around the winter solstice comes from the Equation of Time."
        SunRiseSetChartMode.PHOTO_LIGHT ->
            "Each band maps the Sun's altitude to your configured photography light phases — from deep night through Blue Hour, Pink Hour, and Golden Hour. Higher latitudes enjoy dramatically longer twilight transitions in summer."
        SunRiseSetChartMode.DAY_LENGTH ->
            "Daylight (top) expands toward the summer solstice while true astronomical night (bottom) shrinks. Above ~48.5° latitude, the Sun stays above −18° around the summer solstice, leaving continuous twilight with zero true night."
    }
    MetricDetailType.MOON_RISE_SET -> when (moonRiseSetMode) {
        MoonRiseSetChartMode.RISE_SET ->
            "Because the Moon orbits Earth eastward by ~13° each day, moonrise and moonset slip roughly 50 minutes later every day — creating diagonal bands across the year that also wobble with the Moon's 27.3-day declination cycle."
        MoonRiseSetChartMode.UPTIME ->
            "Lunar uptime varies from under 6 hours to over 18 hours (and up to 24 hours near the poles) as the Moon swings between its Northern and Southern lunistices every 27.2 days."
    }
    MetricDetailType.SUN_IRRADIANCE -> when (irrTab) {
        IrradianceTab.SOLAR_PANEL ->
            "Tilting a solar panel toward the equator aligns its face perpendicular to incoming sunlight, maximizing Plane-of-Array irradiance (direct beam + diffuse skylight + ground reflection). A tilt near 0.87 × |latitude| typically maximizes annual energy yield."
        IrradianceTab.DIRECT ->
            "Direct Normal Irradiance (DNI) measures solar power hitting a surface aimed straight at the Sun. Outside Earth's atmosphere it averages 1,361 W/m², tapering as sunlight traverses thicker atmosphere at low altitudes."
        IrradianceTab.GROUND ->
            "Global Horizontal Irradiance (GHI) is the total solar power falling on flat ground — combining the cosine-projected direct beam plus scattered diffuse skylight. It peaks sharply when the Sun climbs high overhead."
        IrradianceTab.DIFFUSE ->
            "Diffuse Horizontal Irradiance (DHI) is sunlight scattered across the entire sky dome by air molecules, aerosols, and clouds. Even on overcast days or in open shade, diffuse sky radiation still delivers useful energy."
    }
    MetricDetailType.SUN_UV_INDEX -> when (uvBand) {
        UvBand.UVI -> if (uvUnit == UvDisplayUnit.MW_M2) {
            "Erythemal UV irradiance weights solar ultraviolet energy by human skin sunburn sensitivity (1 UVI = 25 mW/m²). It climbs ~6–7% per kilometer of elevation and intensifies over reflective sand or snow."
        } else {
            "The UV Index weights solar ultraviolet intensity by how strongly each wavelength causes skin erythema (1 UVI = 25 mW/m²). It rises rapidly with Sun elevation, climbs ~6–7% per km of altitude, and intensifies over reflective surfaces."
        }
        UvBand.UVA -> if (uvUnit == UvDisplayUnit.UVI) {
            "UVA (315–400 nm) delivers ~95% of ground-level UV energy, but contributes ~15–25% of the erythemal UV Index because its longer wavelengths burn skin less efficiently than UVB — though it drives deep skin aging and penetrates glass."
        } else {
            "UVA (315–400 nm) makes up ~95% of solar UV irradiance reaching the ground (up to ~50,000–65,000 mW/m² at zenith) and passes easily through stratospheric ozone and window glass."
        }
        UvBand.UVB -> if (uvUnit == UvDisplayUnit.UVI) {
            "UVB (280–315 nm) is only ~5% of ground UV energy yet generates ~75–85% of the erythemal UV Index (sunburn & vitamin D). Stratospheric ozone absorbs it intensely at low Sun angles."
        } else {
            "UVB (280–315 nm) irradiance reaches ~1,500–4,000 mW/m² under a high clear Sun, dropping steeply near sunrise/sunset and in winter as slant-path ozone absorption rises."
        }
    }
    MetricDetailType.SUN_ILLUMINANCE ->
        "Illuminance measures visible light falling on a surface (lux or foot-candles), plotted on a logarithmic axis to span twilight (~3 lx) to bright midday sun (>100,000 lx) without compressing dim hours."
    MetricDetailType.COMBINED_ILLUMINANCE ->
        "Total outdoor illuminance sums solar and lunar light linearly (lux or foot-candles) across the full 24-hour cycle — capturing bright midday sun (>100,000 lx), twilight transitions, and moonlit nights (~0.25 lx at Full Moon) on a single logarithmic scale."
    MetricDetailType.MOON_ILLUMINANCE ->
        "Moonlight peaks near 250–320 mlx (0.25–0.32 lx) at a high Full Moon — ~400,000× dimmer than midday sun. Because of the lunar opposition surge, a Full Moon is ~10× brighter than a Quarter Moon despite having only twice the lit area."
    MetricDetailType.SUN_SHADOWS ->
        "Shadow ratio equals shadow length divided by an object's height (cotangent of apparent altitude). Shown on a logarithmic axis so both crisp midday ratios (0.2–2×) and dramatic golden-hour shadows (20–50+×) remain readable without clipping."
    MetricDetailType.MOON_SHADOWS ->
        "Just like the Sun, a bright gibbous or Full Moon casts crisp shadows following cot(altitude). Shown unclipped on a logarithmic scale; shadows become visible to dark-adapted eyes once moonlight exceeds ~25 mlx."
    MetricDetailType.SUN_COLOR_TEMP ->
        "Color temperature (Kelvin) describes light's hue. At low Sun angles, Rayleigh scattering strips blue wavelengths from the direct beam, warming it toward 2,000 K while making scattered ambient skylight glow 10,000–13,000 K blue."
    MetricDetailType.COMBINED_COLOR_TEMP ->
        "Overall outdoor color temperature blends sunlight and moonlight using illuminance-weighted mired averaging (10⁶ / T). Sunlight dominates during daytime, blue-hour skylight mixes smoothly with rising moonlight at twilight, and lunar light takes over after dark."
    MetricDetailType.MOON_COLOR_TEMP ->
        "Physically, lunar regolith reflects sunlight at a warm ~4,100 K (Direct). Yet in dim moonlight, human vision shifts from cones to blue-sensitive rods (the Purkinje effect), making overhead moonlight appear cool silvery-blue (~7,000–8,000 K)."
    MetricDetailType.SUN_AIR_MASS ->
        "Air Mass (AM) measures atmospheric path thickness on a logarithmic axis: AM 1.0 overhead, AM 2.0 at 30°, and ~38 at the horizon. Lower air mass brings clearer skies, stronger UV/irradiance, and sharper astrophotography."
    MetricDetailType.MOON_AIR_MASS ->
        "Lunar Air Mass tracks the atmospheric path length of moonlight without clipping horizon extremes. Observing or photographing lunar craters is sharpest near culmination when Air Mass and atmospheric turbulence are lowest."
    MetricDetailType.SUN_DISTANCE -> when (distanceTab) {
        DistanceTab.ORBIT ->
            "By Kepler's First Law, Earth orbits the Sun in an ellipse with the Sun at one focus. Earth is closest at Perihelion (red, early January) and farthest at Aphelion (blue, early July) — seasons come from axial tilt, not distance."
        else ->
            "Earth's distance from the Sun varies by ±1.67% (~5M km / 3.1M mi) across the year. At Perihelion (red) in January, Earth receives ~6.9% more top-of-atmosphere solar energy than at Aphelion (blue) in July."
    }
    MetricDetailType.MOON_DISTANCE -> when (distanceTab) {
        DistanceTab.ORBIT ->
            "The Moon's orbit has an eccentricity of 0.0549, swinging between Perigee (red, ~363,000 km) and Apogee (blue, ~405,500 km) every 27.55 days. When Full Moon coincides with Perigee, we get a larger, brighter Supermoon."
        else ->
            "Lunar distance oscillates by over 42,000 km (~26,000 mi) each anomalistic month (27.55 days), changing the Moon's apparent diameter by ~14% and its brightness by nearly 30% between apogee (blue) and perigee (red)."
    }
    MetricDetailType.SUN_VELOCITY -> when (velocityTab) {
        VelocityTab.PER_MIN ->
            "Vertical angular velocity (°/min) measures how quickly the Sun climbs or drops in altitude. It peaks near sunrise and sunset (up to 0.25°/min at the equator) and crosses zero at solar noon and midnight."
        VelocityTab.PER_HOUR ->
            "Each bar shows the net altitude gain or loss during that hour. Steep sunrise/sunset bars mean fast-changing golden-hour light; shallow high-latitude bars stretch twilight over hours."
        VelocityTab.ACCEL ->
            "Angular acceleration (Δv/min) is the second derivative of altitude. It peaks at solar noon (where upward climb reverses into downward descent) and vanishes near the steepest rising and setting points."
    }
    MetricDetailType.MOON_VELOCITY -> when (velocityTab) {
        VelocityTab.PER_MIN ->
            "The Moon's vertical speed in the sky is slightly slower than the Sun's (~0.24°/min max) because the Moon's eastward orbital motion partially offsets Earth's daily rotation."
        VelocityTab.PER_HOUR ->
            "Hourly bars show how many degrees of altitude the Moon gains or loses in each hour — useful for timing Moonrise alignments behind landmarks."
        VelocityTab.ACCEL ->
            "Vertical acceleration (Δv/min) tracks where the Moon's altitude curve bends most sharply, peaking at upper culmination and lower nadir."
    }
    MetricDetailType.SUN_DECLINATION ->
        "Solar declination is the latitude on Earth where the Sun sits directly overhead. It cycles smoothly between +23.44° (North, June solstice) and −23.44° (South, December solstice), crossing 0° at both equinoxes."
    MetricDetailType.MOON_DECLINATION -> when (moonDeclinationMode) {
        MoonDeclinationMode.GEOCENTRIC ->
            "Geocentric declination is the Moon's angle north (+) or south (−) of Earth's celestial equator as measured from Earth's center. Tilted 5.14° to the ecliptic, it swings rapidly every 27.2 days between lunistices (±18.3° to ±28.6°)."
        MoonDeclinationMode.TOPOCENTRIC ->
            "Topocentric declination adjusts for your exact position on Earth's surface. Because the Moon is only ~60 Earth radii away, diurnal parallax shifts its apparent declination southward in the Northern Hemisphere (and northward in the Southern Hemisphere) by up to ~1° — two full Moon diameters!"
    }
    MetricDetailType.SUN_EOT ->
        "The Equation of Time is the gap between true sundial time and steady clock time, caused by Earth's elliptical orbit and 23.4° axial tilt. Its two harmonics combine into four alternating Fast and Slow segments crossing zero around Apr 15, Jun 13, Sep 1, and Dec 25."
    MetricDetailType.MOON_ILLUMINATION ->
        "Lunar illumination tracks the percentage of the Moon's Earth-facing disc lit by the Sun over the 29.53-day synodic cycle — rising smoothly from New Moon (0%) through First Quarter (50%) to Full Moon (100%), then waning back to New."
}
