package com.ephemeris.helios.utils.datastore

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.ClothingCoverage
import com.ephemeris.helios.utils.calc.CloudType
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.GroundSurface
import com.ephemeris.helios.utils.calc.HorizontalSunAlignment
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.ProtectionAccessory
import com.ephemeris.helios.utils.calc.RotationTimerMode
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.calc.SunbathingPosition
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class IrradianceMode(val label: String) {
    DIRECT("Direct"),
    GLOBAL("Ground"),
    DIFFUSE("Diffuse");

    fun next(): IrradianceMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): IrradianceMode =
            entries.firstOrNull { it.name == name } ?: DIRECT
    }
}

enum class IlluminanceMode(val label: String) {
    GLOBAL("Global"),
    DIRECT("Direct"),
    DIFFUSE("Ambient");

    fun next(): IlluminanceMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): IlluminanceMode =
            entries.firstOrNull { it.name == name } ?: GLOBAL
    }
}

enum class MoonIlluminanceMode(val label: String) {
    GLOBAL("Global"),
    DIRECT("Direct");

    fun next(): MoonIlluminanceMode = entries[(ordinal + 1) % entries.size]

    fun toIlluminanceMode(): IlluminanceMode = when (this) {
        GLOBAL -> IlluminanceMode.GLOBAL
        DIRECT -> IlluminanceMode.DIRECT
    }

    companion object {
        fun fromName(name: String?): MoonIlluminanceMode =
            entries.firstOrNull { it.name == name } ?: GLOBAL
    }
}

enum class ColorTempMode(val label: String) {
    DIRECT("Direct"),
    GLOBAL("Global"),
    DIFFUSE("Ambient");

    fun next(): ColorTempMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): ColorTempMode =
            entries.firstOrNull { it.name == name } ?: DIRECT
    }
}

enum class MoonColorTempMode(val label: String) {
    PURKINJE("Purkinje"),
    DIRECT("Direct");

    fun next(): MoonColorTempMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): MoonColorTempMode = when (name) {
            "PHYSICAL" -> DIRECT
            "PERCEIVED" -> PURKINJE
            else -> entries.firstOrNull { it.name == name } ?: PURKINJE
        }
    }
}

enum class DistanceUnit(val label: String) {
    KM("km"),
    AU("AU");

    fun next(): DistanceUnit = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): DistanceUnit =
            entries.firstOrNull { it.name == name } ?: KM
    }
}

enum class MoonDistanceUnit(val label: String) {
    KM("km"),
    LD("LD");

    fun next(): MoonDistanceUnit = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): MoonDistanceUnit =
            entries.firstOrNull { it.name == name } ?: KM
    }
}

enum class MoonDeclinationMode(val label: String) {
    GEOCENTRIC("Geo"),
    TOPOCENTRIC("Topo");

    fun next(): MoonDeclinationMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): MoonDeclinationMode =
            entries.firstOrNull { it.name == name } ?: GEOCENTRIC
    }
}

enum class CoordinateFormat(val label: String) {
    DECIMAL("Decimal"),
    DMS("DMS");

    fun next(): CoordinateFormat = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): CoordinateFormat =
            entries.firstOrNull { it.name == name } ?: DECIMAL
    }
}

enum class TimeFormatPreference(val label: String) {
    SYSTEM("System"),
    H12("12h"),
    H24("24h");

    fun is24Hour(context: Context): Boolean =
        is24Hour(android.text.format.DateFormat.is24HourFormat(context))

    fun is24Hour(systemIs24Hour: Boolean): Boolean = when (this) {
        SYSTEM -> systemIs24Hour
        H12 -> false
        H24 -> true
    }

    companion object {
        fun fromName(name: String?): TimeFormatPreference =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class TrajectoryCenterMode(val label: String) {
    SOUTH_180("180° S"),
    NORTH_0("0° N"),
    AUTO("Auto");

    fun shouldShiftToNorth(autoShiftNorth: Boolean): Boolean = when (this) {
        SOUTH_180 -> false
        NORTH_0 -> true
        AUTO -> autoShiftNorth
    }

    companion object {
        fun fromName(name: String?): TrajectoryCenterMode =
            entries.firstOrNull { it.name == name } ?: SOUTH_180
    }
}

/**
 * Resolved concrete measurement units derived from [MeasurementUnitSystem] + device locale.
 */
data class ResolvedUnits(
    val useMiles: Boolean,
    val useFeet: Boolean,
    val useFootCandles: Boolean,
    val useSquareFeet: Boolean,
    val useFahrenheit: Boolean = false,
) {
    val distanceShortLabel: String get() = if (useMiles) "mi" else "km"
    val altitudeShortLabel: String get() = if (useFeet) "ft" else "m"
    val areaShortLabel: String get() = if (useSquareFeet) "ft²" else "m²"
    val illuminanceShortLabel: String get() = if (useFootCandles) "fc" else "lx"
    val lunarIlluminanceShortLabel: String get() = if (useFootCandles) "mfc" else "mlx"
    val tempShortLabel: String get() = if (useFahrenheit) "°F" else "°C"
    val windShortLabel: String get() = if (useMiles) "mph" else "km/h"

    fun kmToDisplay(km: Double): Double = if (useMiles) km * KM_TO_MILES else km
    fun metersToAltitude(meters: Double): Double = if (useFeet) meters * METERS_TO_FEET else meters
    fun altitudeToMeters(value: Double): Double = if (useFeet) value / METERS_TO_FEET else value
    fun luxToDisplay(lux: Double): Double = if (useFootCandles) lux * LUX_TO_FOOT_CANDLES else lux
    fun m2ToArea(m2: Double): Double = if (useSquareFeet) m2 * M2_TO_FT2 else m2
    fun areaToM2(area: Double): Double = if (useSquareFeet) area / M2_TO_FT2 else area

    fun summaryLabel(): String = "$distanceShortLabel · $altitudeShortLabel · $illuminanceShortLabel"

    companion object {
        const val KM_TO_MILES = 0.621371192237334
        const val METERS_TO_FEET = 3.280839895013123
        const val LUX_TO_FOOT_CANDLES = 0.09290304
        const val M2_TO_FT2 = 10.763910416709722

        val METRIC = ResolvedUnits(useMiles = false, useFeet = false, useFootCandles = false, useSquareFeet = false, useFahrenheit = false)
        val US = ResolvedUnits(useMiles = true, useFeet = true, useFootCandles = true, useSquareFeet = true, useFahrenheit = true)
        val UK = ResolvedUnits(useMiles = true, useFeet = true, useFootCandles = false, useSquareFeet = false, useFahrenheit = false)
        val CANADA = ResolvedUnits(useMiles = false, useFeet = true, useFootCandles = false, useSquareFeet = false, useFahrenheit = false)
    }
}

/**
 * User-selectable regional measurement unit system.
 */
enum class MeasurementUnitSystem(val label: String, val summary: String) {
    SYSTEM("System", "Follows device region"),
    METRIC("Metric", "km · m · lx · m²"),
    US("US", "mi · ft · fc · ft²"),
    UK("Imperial (UK)", "mi · ft · lx · m²"),
    CANADA("Canada", "km · ft · lx · m²"),
    CUSTOM("Custom", "Mix & match");

    fun resolve(
        locale: Locale = Locale.getDefault(),
        customUnits: ResolvedUnits = ResolvedUnits.METRIC,
    ): ResolvedUnits = when (this) {
        METRIC -> ResolvedUnits.METRIC
        US -> ResolvedUnits.US
        UK -> ResolvedUnits.UK
        CANADA -> ResolvedUnits.CANADA
        CUSTOM -> customUnits
        SYSTEM -> when (locale.country.uppercase(Locale.ROOT)) {
            "US", "LR", "MM" -> ResolvedUnits.US
            "GB" -> ResolvedUnits.UK
            "CA" -> ResolvedUnits.CANADA
            else -> ResolvedUnits.METRIC
        }
    }

    companion object {
        fun fromName(name: String?): MeasurementUnitSystem =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * Central container for user-configurable app settings.
 *
 * @property useHorizonDip When `true`, lowers the apparent sunrise/sunset/moonrise/moonset horizon
 *   by the geometric dip `0.032° * sqrt(altitude_m)` for elevated observers. Defaults to `false`
 *   (strict sea-level apparent horizon, `-0.833°` for the Sun).
 * @property useInstantaneousSemidiameter When `true`, computes Sun and Moon rise/set thresholds
 *   using each body's instantaneous distance-based angular semidiameter (`~0.262°..0.271°` Sun,
 *   `~0.245°..0.279°` Moon) instead of fixed mean values (`0.266°` Sun / `0.258°` Moon). Defaults to `false`.
 * @property irradianceMode Selected display mode for the Sun Irradiance card (defaults to [IrradianceMode.DIRECT]).
 * @property illuminanceMode Selected display mode for the Sun Illuminance card (defaults to [IlluminanceMode.GLOBAL]).
 * @property colorTempMode Selected display mode for the Sun Color Temp card (defaults to [ColorTempMode.DIRECT]).
 * @property moonIlluminanceMode Selected display mode for the Moon Illuminance card (defaults to [MoonIlluminanceMode.GLOBAL]).
 * @property moonColorTempMode Selected display mode for the Moon Color Temp card (defaults to [MoonColorTempMode.PURKINJE]).
 * @property moonDeclinationMode Selected display mode for the Moon Declination card (defaults to [MoonDeclinationMode.GEOCENTRIC]).
 * @property distanceUnit Selected display unit for the Sun Distance card (defaults to [DistanceUnit.KM]).
 * @property moonDistanceUnit Selected display unit for the Moon Distance card (defaults to [MoonDistanceUnit.KM]).
 * @property coordinateFormat Selected display/input format for geographic coordinates (defaults to [CoordinateFormat.DECIMAL]).
 * @property customTimezoneId Optional user-selected IANA zone ID or fixed UTC offset overriding the location's default timezone.
 * @property unitSystem Measurement unit system (`System`, `Metric`, `US`, `Imperial (UK)`, `Canada`).
 * @property lightPhasePreferences User-configurable altitude thresholds for Golden, Pink, Blue Hour, and Alpenglow.
 */
data class AppSettings(
    val useHorizonDip: Boolean = false,
    val useInstantaneousSemidiameter: Boolean = false,
    val irradianceMode: IrradianceMode = IrradianceMode.DIRECT,
    val illuminanceMode: IlluminanceMode = IlluminanceMode.GLOBAL,
    val colorTempMode: ColorTempMode = ColorTempMode.DIRECT,
    val moonIlluminanceMode: MoonIlluminanceMode = MoonIlluminanceMode.GLOBAL,
    val moonColorTempMode: MoonColorTempMode = MoonColorTempMode.PURKINJE,
    val combinedColorTempPurkinje: Boolean = true,
    val moonDeclinationMode: MoonDeclinationMode = MoonDeclinationMode.GEOCENTRIC,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val moonDistanceUnit: MoonDistanceUnit = MoonDistanceUnit.KM,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DECIMAL,
    val timeFormat: TimeFormatPreference = TimeFormatPreference.SYSTEM,
    val trajectoryCenterMode: TrajectoryCenterMode = TrajectoryCenterMode.SOUTH_180,
    val customTimezoneId: String? = null,
    val atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    val useLiveWeather: Boolean = false,
    val unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.SYSTEM,
    val customUnits: ResolvedUnits = ResolvedUnits.METRIC,
    val lightPhasePreferences: LightPhasePreferences = LightPhasePreferences(),
    val exposureSkinType: FitzpatrickSkinType = FitzpatrickSkinType.TYPE_III,
    val exposureMedMultiplier: Double = 1.0,
    val exposureSpf: SpfOption = SpfOption.SPF_30,
    val exposureClothing: ClothingCoverage = ClothingCoverage.SHORTS_AND_TEE,
    val exposureAccessories: Set<ProtectionAccessory> = setOf(ProtectionAccessory.SUNGLASSES),
    val exposureActivity: OutdoorActivity = OutdoorActivity.SUNBATHING,
    val exposureVitaminDGoalIu: Int = 1000,
    val exposureTimerMode: RotationTimerMode = RotationTimerMode.FIXED,
    val exposureSunAlignment: HorizontalSunAlignment = HorizontalSunAlignment.INLINE,
    val exposureTimerIntervalMinutes: Int = 20,
    val exposureTimerPositions: List<SunbathingPosition> = SunbathingPosition.entries.toList(),
    val exposureTanningTargetFraction: Double? = null,
    val exposureBreakEnabled: Boolean = false,
    val exposureBreakMinutes: Int = 4,
    val exposureSoundAlertEnabled: Boolean = false,
    val exposureSoundAlertBeeps: Int = 1,
    val exposureSkinTypeExpanded: Boolean = true,
    val exposureSpfExpanded: Boolean = true,
    val exposureCoverageExpanded: Boolean = true,
    val exposureVitaminDGoalExpanded: Boolean = true,
) {
    fun resolvedUnits(locale: Locale = Locale.getDefault()): ResolvedUnits =
        unitSystem.resolve(locale = locale, customUnits = customUnits)
}

/**
 * DataStore-backed persistence layer for [AppSettings], sharing the app's `"settings"` DataStore.
 */
class SettingsDataStore(private val context: Context) {

    private val useHorizonDipKey = booleanPreferencesKey("use_horizon_dip")
    private val useInstantaneousSemidiameterKey = booleanPreferencesKey("use_instantaneous_semidiameter")
    private val irradianceModeKey = stringPreferencesKey("irradiance_mode")
    private val illuminanceModeKey = stringPreferencesKey("illuminance_mode")
    private val colorTempModeKey = stringPreferencesKey("color_temp_mode")
    private val moonIlluminanceModeKey = stringPreferencesKey("moon_illuminance_mode")
    private val moonColorTempModeKey = stringPreferencesKey("moon_color_temp_mode")
    private val combinedColorTempPurkinjeKey = booleanPreferencesKey("combined_color_temp_purkinje")
    private val moonDeclinationModeKey = stringPreferencesKey("moon_declination_mode")
    private val distanceUnitKey = stringPreferencesKey("distance_unit")
    private val moonDistanceUnitKey = stringPreferencesKey("moon_distance_unit")
    private val coordinateFormatKey = stringPreferencesKey("coordinate_format")
    private val timeFormatKey = stringPreferencesKey("time_format")
    private val trajectoryCenterModeKey = stringPreferencesKey("trajectory_center_mode")
    private val customTimezoneIdKey = stringPreferencesKey("custom_timezone_id")
    private val cloudCoverPercentKey = intPreferencesKey("cloud_cover_percent")
    private val cloudTypeKey = stringPreferencesKey("cloud_type")
    private val groundSurfaceKey = stringPreferencesKey("ground_surface")
    private val manualHumidityPercentKey = intPreferencesKey("manual_humidity_percent")
    private val manualTemperatureCKey = doublePreferencesKey("manual_temperature_c")
    private val manualOzoneDuKey = doublePreferencesKey("manual_ozone_du")
    private val useLiveWeatherKey = booleanPreferencesKey("use_live_weather")
    private val unitSystemKey = stringPreferencesKey("unit_system")
    private val customUseMilesKey = booleanPreferencesKey("custom_use_miles")
    private val customUseFeetKey = booleanPreferencesKey("custom_use_feet")
    private val customUseFootCandlesKey = booleanPreferencesKey("custom_use_foot_candles")
    private val customUseSquareFeetKey = booleanPreferencesKey("custom_use_square_feet")
    private val goldenHourUpperKey = doublePreferencesKey("golden_hour_upper")
    private val pinkHourLowerKey = doublePreferencesKey("pink_hour_lower")
    private val blueHourLowerKey = doublePreferencesKey("blue_hour_lower")
    private val alpenglowHalfWidthKey = doublePreferencesKey("alpenglow_half_width")
    private val exposureSkinTypeKey = intPreferencesKey("exposure_skin_type")
    private val exposureMedMultiplierKey = doublePreferencesKey("exposure_med_multiplier")
    private val exposureSpfKey = intPreferencesKey("exposure_spf")
    private val exposureClothingKey = stringPreferencesKey("exposure_clothing")
    private val exposureAccessoriesKey = stringPreferencesKey("exposure_accessories")
    private val exposureActivityKey = stringPreferencesKey("exposure_activity")
    private val exposureVitaminDGoalIuKey = intPreferencesKey("exposure_vitamin_d_goal_iu")
    private val exposureTimerModeKey = stringPreferencesKey("exposure_timer_mode")
    private val exposureSunAlignmentKey = stringPreferencesKey("exposure_sun_alignment")
    private val exposureTimerIntervalMinutesKey = intPreferencesKey("exposure_timer_interval_minutes")
    private val exposureTimerPositionsKey = stringPreferencesKey("exposure_timer_positions")
    private val exposureTanningTargetFractionKey = doublePreferencesKey("exposure_tanning_target_fraction")
    private val exposureBreakEnabledKey = booleanPreferencesKey("exposure_break_enabled")
    private val exposureBreakMinutesKey = intPreferencesKey("exposure_break_minutes")
    private val exposureSoundAlertEnabledKey = booleanPreferencesKey("exposure_sound_alert_enabled")
    private val exposureSoundAlertBeepsKey = intPreferencesKey("exposure_sound_alert_beeps")
    private val exposureSkinTypeExpandedKey = booleanPreferencesKey("exposure_skin_type_expanded")
    private val exposureSpfExpandedKey = booleanPreferencesKey("exposure_spf_expanded")
    private val exposureCoverageExpandedKey = booleanPreferencesKey("exposure_coverage_expanded")
    private val exposureVitaminDGoalExpandedKey = booleanPreferencesKey("exposure_vitamin_d_goal_expanded")

    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .map { preferences ->
            val alpenglowHalf = (preferences[alpenglowHalfWidthKey] ?: 2.5).coerceIn(1.0, 4.0)
            AppSettings(
                useHorizonDip = preferences[useHorizonDipKey] ?: false,
                useInstantaneousSemidiameter = preferences[useInstantaneousSemidiameterKey] ?: false,
                irradianceMode = IrradianceMode.fromName(preferences[irradianceModeKey]),
                illuminanceMode = IlluminanceMode.fromName(preferences[illuminanceModeKey]),
                colorTempMode = ColorTempMode.fromName(preferences[colorTempModeKey]),
                moonIlluminanceMode = MoonIlluminanceMode.fromName(preferences[moonIlluminanceModeKey]),
                moonColorTempMode = MoonColorTempMode.fromName(preferences[moonColorTempModeKey]),
                combinedColorTempPurkinje = preferences[combinedColorTempPurkinjeKey] ?: true,
                moonDeclinationMode = MoonDeclinationMode.fromName(preferences[moonDeclinationModeKey]),
                distanceUnit = DistanceUnit.fromName(preferences[distanceUnitKey]),
                moonDistanceUnit = MoonDistanceUnit.fromName(preferences[moonDistanceUnitKey]),
                coordinateFormat = CoordinateFormat.fromName(preferences[coordinateFormatKey]),
                timeFormat = TimeFormatPreference.fromName(preferences[timeFormatKey]),
                trajectoryCenterMode = TrajectoryCenterMode.fromName(preferences[trajectoryCenterModeKey]),
                customTimezoneId = preferences[customTimezoneIdKey],
                atmosphericConditions = AtmosphericConditions(
                    cloudCoverPercent = (preferences[cloudCoverPercentKey] ?: 0).coerceIn(0, 100),
                    cloudType = CloudType.fromName(preferences[cloudTypeKey]),
                    groundSurface = GroundSurface.fromName(preferences[groundSurfaceKey]),
                    manualHumidityPercent = preferences[manualHumidityPercentKey]?.coerceIn(0, 100),
                    manualTemperatureC = preferences[manualTemperatureCKey]?.coerceIn(
                        AtmosphericConditions.MIN_TEMPERATURE_C,
                        AtmosphericConditions.MAX_TEMPERATURE_C,
                    ),
                    manualOzoneDu = preferences[manualOzoneDuKey]?.coerceIn(
                        AtmosphericConditions.MIN_OZONE_DU,
                        AtmosphericConditions.MAX_OZONE_DU,
                    ),
                ),
                useLiveWeather = preferences[useLiveWeatherKey] ?: false,
                unitSystem = MeasurementUnitSystem.fromName(preferences[unitSystemKey]),
                customUnits = ResolvedUnits(
                    useMiles = preferences[customUseMilesKey] ?: false,
                    useFeet = preferences[customUseFeetKey] ?: false,
                    useFootCandles = preferences[customUseFootCandlesKey] ?: false,
                    useSquareFeet = preferences[customUseSquareFeetKey] ?: false,
                ),
                lightPhasePreferences = LightPhasePreferences(
                    goldenHourUpper = (preferences[goldenHourUpperKey] ?: 10.5).coerceIn(4.0, 14.0),
                    pinkHourLower = (preferences[pinkHourLowerKey] ?: -3.5).coerceIn(-5.0, -2.0),
                    blueHourLower = (preferences[blueHourLowerKey] ?: -6.5).coerceIn(-10.0, -4.5),
                    alpenglowUpper = alpenglowHalf,
                    alpenglowLower = -alpenglowHalf,
                ),
                exposureSkinType = FitzpatrickSkinType.fromNumber(preferences[exposureSkinTypeKey] ?: 3),
                exposureMedMultiplier = (preferences[exposureMedMultiplierKey] ?: 1.0)
                    .coerceIn(ExposureEngine.MIN_MED_MULTIPLIER, ExposureEngine.MAX_MED_MULTIPLIER),
                exposureSpf = SpfOption.fromValue(preferences[exposureSpfKey] ?: 30),
                exposureClothing = ClothingCoverage.fromName(preferences[exposureClothingKey]),
                exposureAccessories = if (preferences.contains(exposureAccessoriesKey)) {
                    ProtectionAccessory.parseSet(preferences[exposureAccessoriesKey])
                } else {
                    setOf(ProtectionAccessory.SUNGLASSES)
                },
                exposureActivity = OutdoorActivity.fromName(preferences[exposureActivityKey]),
                exposureVitaminDGoalIu = (preferences[exposureVitaminDGoalIuKey] ?: 1000)
                    .coerceIn(400, 5000),
                exposureTimerMode = RotationTimerMode.fromName(preferences[exposureTimerModeKey]),
                exposureSunAlignment = HorizontalSunAlignment.fromName(preferences[exposureSunAlignmentKey]),
                exposureTimerIntervalMinutes = (preferences[exposureTimerIntervalMinutesKey] ?: 20)
                    .coerceIn(1, 120),
                exposureTimerPositions = if (preferences.contains(exposureTimerPositionsKey)) {
                    SunbathingPosition.parseList(preferences[exposureTimerPositionsKey])
                } else {
                    SunbathingPosition.entries.toList()
                },
                exposureTanningTargetFraction = preferences[exposureTanningTargetFractionKey]
                    ?.coerceIn(0.25, 1.0),
                exposureBreakEnabled = (preferences[exposureBreakEnabledKey] ?: false) &&
                    ((preferences[exposureBreakMinutesKey] ?: 4) > 0),
                exposureBreakMinutes = (preferences[exposureBreakMinutesKey] ?: 4)
                    .coerceIn(0, 180),
                exposureSoundAlertEnabled = preferences[exposureSoundAlertEnabledKey] ?: false,
                exposureSoundAlertBeeps = (preferences[exposureSoundAlertBeepsKey] ?: 1)
                    .coerceIn(1, 3),
                exposureSkinTypeExpanded = preferences[exposureSkinTypeExpandedKey] ?: true,
                exposureSpfExpanded = preferences[exposureSpfExpandedKey] ?: true,
                exposureCoverageExpanded = preferences[exposureCoverageExpandedKey] ?: true,
                exposureVitaminDGoalExpanded = preferences[exposureVitaminDGoalExpandedKey] ?: true,
            )
        }

    suspend fun setUseHorizonDip(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[useHorizonDipKey] = enabled
        }
    }

    suspend fun setUseInstantaneousSemidiameter(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[useInstantaneousSemidiameterKey] = enabled
        }
    }

    suspend fun setIrradianceMode(mode: IrradianceMode) {
        context.dataStore.edit { preferences ->
            preferences[irradianceModeKey] = mode.name
        }
    }

    suspend fun setIlluminanceMode(mode: IlluminanceMode) {
        context.dataStore.edit { preferences ->
            preferences[illuminanceModeKey] = mode.name
        }
    }

    suspend fun setColorTempMode(mode: ColorTempMode) {
        context.dataStore.edit { preferences ->
            preferences[colorTempModeKey] = mode.name
        }
    }

    suspend fun setMoonIlluminanceMode(mode: MoonIlluminanceMode) {
        context.dataStore.edit { preferences ->
            preferences[moonIlluminanceModeKey] = mode.name
        }
    }

    suspend fun setMoonColorTempMode(mode: MoonColorTempMode) {
        context.dataStore.edit { preferences ->
            preferences[moonColorTempModeKey] = mode.name
        }
    }

    suspend fun setCombinedColorTempPurkinje(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[combinedColorTempPurkinjeKey] = enabled
        }
    }

    suspend fun setMoonDeclinationMode(mode: MoonDeclinationMode) {
        context.dataStore.edit { preferences ->
            preferences[moonDeclinationModeKey] = mode.name
        }
    }

    suspend fun setDistanceUnit(unit: DistanceUnit) {
        context.dataStore.edit { preferences ->
            preferences[distanceUnitKey] = unit.name
        }
    }

    suspend fun setMoonDistanceUnit(unit: MoonDistanceUnit) {
        context.dataStore.edit { preferences ->
            preferences[moonDistanceUnitKey] = unit.name
        }
    }

    suspend fun setCoordinateFormat(format: CoordinateFormat) {
        context.dataStore.edit { preferences ->
            preferences[coordinateFormatKey] = format.name
        }
    }

    suspend fun toggleCoordinateFormat() {
        context.dataStore.edit { preferences ->
            val current = CoordinateFormat.fromName(preferences[coordinateFormatKey])
            preferences[coordinateFormatKey] = current.next().name
        }
    }

    suspend fun setTimeFormat(format: TimeFormatPreference) {
        context.dataStore.edit { preferences ->
            preferences[timeFormatKey] = format.name
        }
    }

    suspend fun setTrajectoryCenterMode(mode: TrajectoryCenterMode) {
        context.dataStore.edit { preferences ->
            preferences[trajectoryCenterModeKey] = mode.name
        }
    }

    suspend fun setCustomTimezoneId(timezoneId: String?) {
        context.dataStore.edit { preferences ->
            if (timezoneId.isNullOrBlank()) {
                preferences.remove(customTimezoneIdKey)
            } else {
                preferences[customTimezoneIdKey] = timezoneId
            }
        }
    }

    suspend fun setAtmosphericConditions(conditions: AtmosphericConditions) {
        context.dataStore.edit { preferences ->
            preferences[cloudCoverPercentKey] = conditions.clampedCloudCover
            preferences[cloudTypeKey] = conditions.cloudType.name
            preferences[groundSurfaceKey] = conditions.groundSurface.name
            val humidity = conditions.manualHumidityPercent
            if (humidity != null) {
                preferences[manualHumidityPercentKey] = humidity.coerceIn(0, 100)
            } else {
                preferences.remove(manualHumidityPercentKey)
            }
            val tempC = conditions.manualTemperatureC
            if (tempC != null && tempC.isFinite()) {
                preferences[manualTemperatureCKey] = tempC.coerceIn(
                    AtmosphericConditions.MIN_TEMPERATURE_C,
                    AtmosphericConditions.MAX_TEMPERATURE_C,
                )
            } else {
                preferences.remove(manualTemperatureCKey)
            }
            val ozoneDu = conditions.manualOzoneDu
            if (ozoneDu != null && ozoneDu.isFinite()) {
                preferences[manualOzoneDuKey] = ozoneDu.coerceIn(
                    AtmosphericConditions.MIN_OZONE_DU,
                    AtmosphericConditions.MAX_OZONE_DU,
                )
            } else {
                preferences.remove(manualOzoneDuKey)
            }
        }
    }

    suspend fun setUnitSystem(unitSystem: MeasurementUnitSystem) {
        context.dataStore.edit { preferences ->
            preferences[unitSystemKey] = unitSystem.name
        }
    }

    suspend fun setCustomUnits(units: ResolvedUnits) {
        context.dataStore.edit { preferences ->
            preferences[customUseMilesKey] = units.useMiles
            preferences[customUseFeetKey] = units.useFeet
            preferences[customUseFootCandlesKey] = units.useFootCandles
            preferences[customUseSquareFeetKey] = units.useSquareFeet
        }
    }

    suspend fun setLightPhasePreferences(prefs: LightPhasePreferences) {
        context.dataStore.edit { preferences ->
            preferences[goldenHourUpperKey] = prefs.goldenHourUpper.coerceIn(4.0, 14.0)
            preferences[pinkHourLowerKey] = prefs.pinkHourLower.coerceIn(-5.0, -2.0)
            preferences[blueHourLowerKey] = prefs.blueHourLower.coerceIn(-10.0, -4.5)
            preferences[alpenglowHalfWidthKey] = prefs.alpenglowUpper.coerceIn(1.0, 4.0)
        }
    }

    suspend fun setUseLiveWeather(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[useLiveWeatherKey] = enabled
        }
    }

    suspend fun setExposureSkinType(skinType: FitzpatrickSkinType) {
        context.dataStore.edit { preferences ->
            preferences[exposureSkinTypeKey] = skinType.typeNumber
        }
    }

    suspend fun setExposureMedMultiplier(multiplier: Double) {
        context.dataStore.edit { preferences ->
            preferences[exposureMedMultiplierKey] = multiplier
                .coerceIn(ExposureEngine.MIN_MED_MULTIPLIER, ExposureEngine.MAX_MED_MULTIPLIER)
        }
    }

    suspend fun setExposureSpf(spf: SpfOption) {
        context.dataStore.edit { preferences ->
            preferences[exposureSpfKey] = spf.spfValue.coerceIn(SpfOption.MIN_SPF, SpfOption.MAX_SPF)
        }
    }

    suspend fun setExposureClothing(clothing: ClothingCoverage) {
        context.dataStore.edit { preferences ->
            preferences[exposureClothingKey] = clothing.name
        }
    }

    suspend fun setExposureAccessories(accessories: Set<ProtectionAccessory>) {
        context.dataStore.edit { preferences ->
            preferences[exposureAccessoriesKey] = ProtectionAccessory.serializeSet(accessories)
        }
    }

    suspend fun setExposureActivity(activity: OutdoorActivity) {
        context.dataStore.edit { preferences ->
            preferences[exposureActivityKey] = activity.name
        }
    }

    suspend fun setExposureVitaminDGoalIu(goalIu: Int) {
        context.dataStore.edit { preferences ->
            preferences[exposureVitaminDGoalIuKey] = goalIu.coerceIn(400, 5000)
        }
    }

    suspend fun setExposureTimerMode(mode: RotationTimerMode) {
        context.dataStore.edit { preferences ->
            preferences[exposureTimerModeKey] = mode.name
        }
    }

    suspend fun setExposureSunAlignment(alignment: HorizontalSunAlignment) {
        context.dataStore.edit { preferences ->
            preferences[exposureSunAlignmentKey] = alignment.name
        }
    }

    suspend fun setExposureTimerIntervalMinutes(minutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[exposureTimerIntervalMinutesKey] = minutes.coerceIn(1, 120)
        }
    }

    suspend fun setExposureTimerPositions(positions: List<SunbathingPosition>) {
        context.dataStore.edit { preferences ->
            preferences[exposureTimerPositionsKey] = SunbathingPosition.serializeList(positions)
        }
    }

    suspend fun setExposureTanningTargetFraction(fraction: Double?) {
        context.dataStore.edit { preferences ->
            if (fraction == null) {
                preferences.remove(exposureTanningTargetFractionKey)
            } else {
                preferences[exposureTanningTargetFractionKey] = fraction.coerceIn(0.25, 1.0)
            }
        }
    }

    suspend fun setExposureBreakMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 180)
        context.dataStore.edit { preferences ->
            preferences[exposureBreakMinutesKey] = clamped
            preferences[exposureBreakEnabledKey] = clamped > 0
        }
    }

    suspend fun setExposureSoundAlertEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[exposureSoundAlertEnabledKey] = enabled
        }
    }

    suspend fun setExposureSoundAlertBeeps(beeps: Int) {
        context.dataStore.edit { preferences ->
            preferences[exposureSoundAlertBeepsKey] = beeps.coerceIn(1, 3)
        }
    }

    suspend fun setExposureSkinTypeExpanded(expanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[exposureSkinTypeExpandedKey] = expanded
        }
    }

    suspend fun setExposureSpfExpanded(expanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[exposureSpfExpandedKey] = expanded
        }
    }

    suspend fun setExposureCoverageExpanded(expanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[exposureCoverageExpandedKey] = expanded
        }
    }

    suspend fun setExposureVitaminDGoalExpanded(expanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[exposureVitaminDGoalExpandedKey] = expanded
        }
    }
}
