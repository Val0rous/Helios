package com.ephemeris.helios.data

import androidx.annotation.DrawableRes
import com.ephemeris.helios.R
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CloudType
import com.ephemeris.helios.utils.calc.GroundSurface
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

data class WeatherCurrent(
    val lastUpdatedEpochSec: Long,
    val tempC: Double,
    val tempF: Double,
    val feelsLikeC: Double,
    val feelsLikeF: Double,
    val isDay: Boolean,
    val conditionText: String,
    val conditionCode: Int,
    val windKph: Double,
    val windMph: Double,
    val windDir: String,
    val pressureMb: Double,
    val precipMm: Double,
    val humidityPercent: Int,
    val cloudCoverPercent: Int,
    val visKm: Double,
    val uv: Double,
)

data class WeatherHourForecast(
    val timeEpochSec: Long,
    val tempC: Double,
    val tempF: Double,
    val isDay: Boolean,
    val conditionText: String,
    val conditionCode: Int,
    val windKph: Double,
    val windMph: Double,
    val humidityPercent: Int,
    val cloudCoverPercent: Int,
    val chanceOfRain: Int,
    val chanceOfSnow: Int,
    val precipMm: Double,
    val uv: Double,
    val visKm: Double = 10.0,
) {
    val precipChancePercent: Int get() = maxOf(chanceOfRain, chanceOfSnow).coerceIn(0, 100)
}

data class WeatherSnapshot(
    val locationName: String,
    val tzId: String,
    val fetchedAtEpochMs: Long,
    val latitude: Double,
    val longitude: Double,
    val current: WeatherCurrent,
    val hourlyForecast: List<WeatherHourForecast>,
) {
    /**
     * Returns the next [count] upcoming hourly slots strictly starting from the current hour forward.
     */
    fun nextHours(count: Int = 6, nowEpochSec: Long = System.currentTimeMillis() / 1000L): List<WeatherHourForecast> {
        val cutoff = nowEpochSec - 1800L // include current hour if we're in its first half
        val upcoming = hourlyForecast.filter { it.timeEpochSec >= cutoff }
        return if (upcoming.size >= count) {
            upcoming.take(count)
        } else {
            hourlyForecast.takeLast(count)
        }
    }

    /**
     * Returns the hourly forecast/history slot closest to [targetEpochSec] (within [maxDeltaSec]),
     * or `null` if no slot covers that timestamp.
     */
    fun nearestHourSlot(targetEpochSec: Long, maxDeltaSec: Long = 5400L): WeatherHourForecast? =
        hourlyForecast.minByOrNull { kotlin.math.abs(it.timeEpochSec - targetEpochSec) }
            ?.takeIf { kotlin.math.abs(it.timeEpochSec - targetEpochSec) <= maxDeltaSec }

    /**
     * Maps live WeatherAPI sky/cloud readings onto Helios's [AtmosphericConditions],
     * preserving the user's chosen [groundSurface] terrain albedo.
     */
    fun toAtmosphericConditions(groundSurface: GroundSurface): AtmosphericConditions {
        val cloudPct = current.cloudCoverPercent.coerceIn(0, 100)
        val cloudType = WeatherApiClient.inferCloudType(
            cloudCoverPercent = cloudPct,
            conditionCode = current.conditionCode,
            precipMm = current.precipMm,
            visKm = current.visKm,
            humidityPercent = current.humidityPercent,
        )
        return AtmosphericConditions(
            cloudCoverPercent = cloudPct,
            cloudType = cloudType,
            groundSurface = groundSurface,
        )
    }
}

object WeatherApiClient {

    private val STORM_CODES = setOf(
        1087, // Thundery outbreaks possible
        1195, // Heavy rain
        1201, // Moderate or heavy freezing rain
        1225, // Heavy snow
        1246, // Torrential rain shower
        1273, 1276, 1279, 1282, // Thunder with rain/snow
        1117, // Blizzard
    )

    private val THICK_LOW_CODES = setOf(
        1009, // Overcast
        1030, // Mist
        1135, 1147, // Fog / Freezing fog
        1150, 1153, 1168, 1171, // Drizzle
        1180, 1183, 1186, 1189, 1192, 1198, // Rain
        1204, 1207, 1210, 1213, 1216, 1219, 1222, // Sleet / Snow
        1237, 1240, 1243, 1249, 1252, 1255, 1258, 1261, 1264, // Showers / Ice
    )

    /**
     * Infers Helios [CloudType] optical thickness from WeatherAPI condition codes & telemetry.
     */
    fun inferCloudType(
        cloudCoverPercent: Int,
        conditionCode: Int,
        precipMm: Double,
        visKm: Double,
        humidityPercent: Int,
    ): CloudType = when {
        conditionCode in STORM_CODES || precipMm >= 4.0 -> CloudType.STORM_HEAVY
        conditionCode in THICK_LOW_CODES || precipMm >= 0.3 || (cloudCoverPercent >= 85 && visKm < 8.0) ->
            CloudType.LOW_THICK
        cloudCoverPercent in 1..35 && precipMm <= 0.0 && humidityPercent < 65 ->
            CloudType.HIGH_THIN
        else -> CloudType.MID_MODERATE
    }

    /**
     * Maps all 48 WeatherAPI condition codes (day & night) to full-color Helios weather VectorDrawables.
     */
    @DrawableRes
    fun iconResForCondition(conditionCode: Int, isDay: Boolean, cloudCoverPercent: Int): Int = when (conditionCode) {
        1000 -> if (isDay) R.drawable.ic_weather_clear_day else R.drawable.ic_weather_clear_night
        1003 -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
        1006 -> if (isDay) R.drawable.ic_weather_overcast_day else R.drawable.ic_weather_overcast_night
        1009 -> R.drawable.ic_weather_overcast
        1030 -> R.drawable.ic_weather_mist
        1135, 1147 -> if (isDay) R.drawable.ic_weather_fog_day else R.drawable.ic_weather_fog_night
        1063, 1180, 1240 -> if (isDay) {
            R.drawable.ic_weather_partly_cloudy_day_rain
        } else {
            R.drawable.ic_weather_partly_cloudy_night_rain
        }
        1072, 1150, 1153, 1168, 1171 -> R.drawable.ic_weather_drizzle
        1183, 1186, 1189, 1198 -> R.drawable.ic_weather_rain
        1192, 1195, 1201, 1243, 1246 -> R.drawable.ic_weather_extreme_rain
        1066, 1210, 1216, 1255 -> if (isDay) {
            R.drawable.ic_weather_partly_cloudy_day_snow
        } else {
            R.drawable.ic_weather_partly_cloudy_night_snow
        }
        1213, 1219, 1222, 1258 -> R.drawable.ic_weather_snow
        1114, 1117, 1225 -> R.drawable.ic_weather_extreme_snow
        1069, 1204, 1207, 1249, 1252 -> R.drawable.ic_weather_sleet
        1237, 1261, 1264 -> R.drawable.ic_weather_hail
        1087 -> if (isDay) R.drawable.ic_weather_thunderstorms_day else R.drawable.ic_weather_thunderstorms_night
        1273 -> if (isDay) {
            R.drawable.ic_weather_thunderstorms_day_rain
        } else {
            R.drawable.ic_weather_thunderstorms_night_rain
        }
        1276 -> R.drawable.ic_weather_thunderstorms_extreme_rain
        1279 -> if (isDay) {
            R.drawable.ic_weather_thunderstorms_day_snow
        } else {
            R.drawable.ic_weather_thunderstorms_night_snow
        }
        1282 -> R.drawable.ic_weather_thunderstorms_extreme_snow
        else -> when {
            cloudCoverPercent >= 85 -> R.drawable.ic_weather_overcast
            cloudCoverPercent >= 60 -> if (isDay) R.drawable.ic_weather_overcast_day else R.drawable.ic_weather_overcast_night
            cloudCoverPercent >= 25 -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
            cloudCoverPercent > 0 -> if (isDay) R.drawable.ic_weather_mostly_clear_day else R.drawable.ic_weather_mostly_clear_night
            else -> if (isDay) R.drawable.ic_weather_clear_day else R.drawable.ic_weather_clear_night
        }
    }

    internal fun parseForecastJson(
        rawJson: String,
        latitude: Double,
        longitude: Double,
        fetchedAtEpochMs: Long,
    ): WeatherSnapshot {
        val root = Json.parseToJsonElement(rawJson).jsonObject
        val loc = requireNotNull(root.obj("location")) { "Missing 'location' in WeatherAPI response" }
        val cur = requireNotNull(root.obj("current")) { "Missing 'current' in WeatherAPI response" }
        val curCond = cur.obj("condition")

        val tempC = cur.dbl("temp_c", 0.0)
        val tempF = cur.dbl("temp_f", 32.0)

        val current = WeatherCurrent(
            lastUpdatedEpochSec = cur.lng("last_updated_epoch", fetchedAtEpochMs / 1000L),
            tempC = tempC,
            tempF = tempF,
            feelsLikeC = cur.dbl("feelslike_c", tempC),
            feelsLikeF = cur.dbl("feelslike_f", tempF),
            isDay = cur.intVal("is_day", 1) == 1,
            conditionText = curCond?.str("text") ?: "Unknown",
            conditionCode = curCond?.intVal("code", 1000) ?: 1000,
            windKph = cur.dbl("wind_kph", 0.0),
            windMph = cur.dbl("wind_mph", 0.0),
            windDir = cur.str("wind_dir") ?: "",
            pressureMb = cur.dbl("pressure_mb", 1013.25),
            precipMm = cur.dbl("precip_mm", 0.0),
            humidityPercent = cur.intVal("humidity", 50),
            cloudCoverPercent = cur.intVal("cloud", 0).coerceIn(0, 100),
            visKm = cur.dbl("vis_km", 10.0),
            uv = cur.dbl("uv", 0.0),
        )

        val hours = mutableListOf<WeatherHourForecast>()
        val forecastDays = root.obj("forecast")?.arr("forecastday")
        if (forecastDays != null) {
            for (dayEl in forecastDays) {
                val dayObj = dayEl as? JsonObject ?: continue
                val hourArr = dayObj.arr("hour") ?: continue
                for (hourEl in hourArr) {
                    val hObj = hourEl as? JsonObject ?: continue
                    val hCond = hObj.obj("condition")
                    hours.add(
                        WeatherHourForecast(
                            timeEpochSec = hObj.lng("time_epoch", 0L),
                            tempC = hObj.dbl("temp_c", 0.0),
                            tempF = hObj.dbl("temp_f", 32.0),
                            isDay = hObj.intVal("is_day", 1) == 1,
                            conditionText = hCond?.str("text") ?: "",
                            conditionCode = hCond?.intVal("code", 1000) ?: 1000,
                            windKph = hObj.dbl("wind_kph", 0.0),
                            windMph = hObj.dbl("wind_mph", 0.0),
                            humidityPercent = hObj.intVal("humidity", 50),
                            cloudCoverPercent = hObj.intVal("cloud", 0).coerceIn(0, 100),
                            chanceOfRain = hObj.intVal("chance_of_rain", 0),
                            chanceOfSnow = hObj.intVal("chance_of_snow", 0),
                            precipMm = hObj.dbl("precip_mm", 0.0),
                            uv = hObj.dbl("uv", 0.0),
                            visKm = hObj.dbl("vis_km", 10.0),
                        ),
                    )
                }
            }
        }

        return WeatherSnapshot(
            locationName = loc.str("name") ?: "",
            tzId = loc.str("tz_id") ?: "",
            fetchedAtEpochMs = fetchedAtEpochMs,
            latitude = latitude,
            longitude = longitude,
            current = current,
            hourlyForecast = hours.sortedBy { it.timeEpochSec },
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    private fun JsonObject.dbl(key: String, default: Double): Double = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull ?: default
    private fun JsonObject.intVal(key: String, default: Int): Int = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull ?: default
    private fun JsonObject.lng(key: String, default: Long): Long = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull ?: default
}
