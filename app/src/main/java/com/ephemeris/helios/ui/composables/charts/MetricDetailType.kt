package com.ephemeris.helios.ui.composables.charts

import androidx.annotation.DrawableRes
import com.ephemeris.helios.R

/**
 * Identifies every clickable Sun & Moon metric tile that opens the interactive detail overlay.
 * Icons intentionally mirror the exact icons used on each metric tile.
 */
enum class MetricDetailType(
    val title: String,
    val isLunar: Boolean,
    @param:DrawableRes val iconRes: Int,
) {
    SUN_RISE_SET("Sunrise & Sunset", false, R.drawable.ic_wb_sunny_filled),
    SUN_IRRADIANCE("Solar Irradiance", false, R.drawable.ic_bolt_filled),
    SUN_UV_INDEX("UV Radiation", false, R.drawable.ic_sunny_filled),
    SUN_ILLUMINANCE("Solar Illuminance", false, R.drawable.ic_lightbulb_filled),
    SUN_SHADOWS("Solar Shadows", false, R.drawable.ic_shadow),
    SUN_COLOR_TEMP("Color Temperature", false, R.drawable.ic_thermometer_filled),
    SUN_AIR_MASS("Air Mass", false, R.drawable.ic_mist),
    SUN_DISTANCE("Sun Distance", false, R.drawable.ic_straighten_filled),
    SUN_VELOCITY("Solar Velocity", false, R.drawable.ic_speed_filled),
    SUN_DECLINATION("Solar Declination", false, R.drawable.ic_orbit_filled),
    SUN_EOT("Equation of Time", false, R.drawable.ic_timer_filled),

    MOON_RISE_SET("Moonrise & Moonset", true, R.drawable.ic_moon_stars_filled),
    MOON_ILLUMINATION("Lunar Illumination", true, R.drawable.ic_tonality_filled),
    MOON_DISTANCE("Moon Distance", true, R.drawable.ic_straighten_filled),
    MOON_ILLUMINANCE("Lunar Illuminance", true, R.drawable.ic_lightbulb_filled),
    MOON_SHADOWS("Lunar Shadows", true, R.drawable.ic_shadow),
    MOON_COLOR_TEMP("Lunar Color Temp", true, R.drawable.ic_thermometer_filled),
    MOON_AIR_MASS("Lunar Air Mass", true, R.drawable.ic_mist),
    MOON_DECLINATION("Lunar Declination", true, R.drawable.ic_orbit_filled),
    MOON_VELOCITY("Lunar Velocity", true, R.drawable.ic_speed_filled),

    COMBINED_ILLUMINANCE("Illuminance", false, R.drawable.ic_lightbulb_filled),
    COMBINED_COLOR_TEMP("Color Temperature", false, R.drawable.ic_thermometer_filled),
}
