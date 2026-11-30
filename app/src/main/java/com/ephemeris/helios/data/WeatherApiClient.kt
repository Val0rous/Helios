package com.ephemeris.helios.data

import androidx.annotation.DrawableRes
import com.ephemeris.helios.R
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.CloudType
import com.ephemeris.helios.utils.calc.GroundSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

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
    private const val BASE_URL = "https://api.weatherapi.com/v1/forecast.json"
    private const val TIMEOUT_MS = 10_000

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

    private val SNOW_CODES = setOf(
        1066, 1069, 1072, 1114, 1117, 1204, 1207, 1210, 1213, 1216, 1219,
        1222, 1225, 1237, 1249, 1252, 1255, 1258, 1261, 1264, 1279, 1282,
    )

    private val FOG_CODES = setOf(1030, 1135, 1147)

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
     * Maps WeatherAPI condition codes to crisp native Helios drawable icons.
     */
    @DrawableRes
    fun iconResForCondition(conditionCode: Int, isDay: Boolean, cloudCoverPercent: Int): Int = when {
        conditionCode in SNOW_CODES -> R.drawable.ic_snowflake
        conditionCode in FOG_CODES -> R.drawable.ic_foggy
        conditionCode in STORM_CODES -> R.drawable.ic_foggy_filled
        conditionCode == 1000 -> if (isDay) R.drawable.ic_clear_day else R.drawable.ic_bedtime
        conditionCode == 1003 -> if (isDay) R.drawable.ic_partly_cloudy_day else R.drawable.ic_partly_cloudy_night
        conditionCode == 1006 -> R.drawable.ic_filter_drama
        conditionCode == 1009 || cloudCoverPercent >= 80 -> R.drawable.ic_cloud
        cloudCoverPercent >= 25 -> if (isDay) R.drawable.ic_partly_cloudy_day else R.drawable.ic_partly_cloudy_night
        else -> if (isDay) R.drawable.ic_clear_day else R.drawable.ic_bedtime
    }

    suspend fun fetchForecast(
        apiKey: String,
        latitude: Double,
        longitude: Double,
    ): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
            val query = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
            val endpoint = "$BASE_URL?key=$encodedKey&q=$query&days=2&aqi=no&alerts=no"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.use { s ->
                    BufferedReader(InputStreamReader(s)).readText()
                }.orEmpty()

                if (code !in 200..299) {
                    val apiError = runCatching {
                        Json.parseToJsonElement(body).jsonObject
                            .obj("error")?.str("message")
                    }.getOrNull()
                    throw IllegalStateException(
                        apiError?.takeIf { it.isNotBlank() } ?: "WeatherAPI HTTP $code",
                    )
                }

                parseForecastJson(body, latitude, longitude, System.currentTimeMillis())
            } finally {
                conn.disconnect()
            }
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
