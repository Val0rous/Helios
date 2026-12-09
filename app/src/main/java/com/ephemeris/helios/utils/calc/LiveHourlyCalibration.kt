package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.data.WeatherApiClient
import com.ephemeris.helios.data.WeatherHourForecast
import com.ephemeris.helios.data.WeatherSnapshot
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.estimateHistoricalOzone
import com.ephemeris.helios.utils.location.estimateRegionalAod550
import com.ephemeris.helios.utils.location.reverseEngineerOzoneAtElevation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Hourly live-weather calibration profile for a single local calendar day ("today" when Live Weather
 * is enabled and TimeMachine is at Now).
 *
 * Derived from [WeatherSnapshot.hourlyForecast] and [WeatherSnapshot.current]:
 * 1. **Hourly cloud cover & cloud optical layer** (`00:00..24:00`) smoothly cosine-interpolated
 *    so today's Irradiance, Illuminance, UV, and Solar Panel curves reflect real intraday weather
 *    changes without staircase jumps.
 * 2. **Hourly reverse-engineered total column ozone (DU)** inferred from WeatherAPI's hourly UV
 *    values via KNMI TEMIS inversion (with overcast guardrails, climatological bounds, and gentle
 *    3-point temporal smoothing) so today's UV Index, UVA, and UVB curves track real conditions.
 */
class LiveHourlyCalibration private constructor(
    val date: LocalDate,
    val zoneId: ZoneId,
    val coordinates: Coordinates,
    val groundSurface: GroundSurface,
    val currentConditions: AtmosphericConditions,
    val aod550: Double,
    val baselineOzoneDU: Double,
    val snapshotFetchedAtEpochMs: Long,
    val currentLastUpdatedEpochSec: Long,
    val hasCalibratedOzone: Boolean,
    val hasHourlyCloudProfile: Boolean,
    private val hourlyOzoneDU: DoubleArray,
    private val hourlyConditions: Array<AtmosphericConditions>,
    private val hourlyBeamTransmittance: DoubleArray,
    private val hourlyGlobalSwTransmittance: DoubleArray,
    private val hourlyUvCloudFactor: DoubleArray,
    private val hourlyDiffuseEfficacy: DoubleArray,
    private val hourlyPwvCm: DoubleArray,
    private val hourlyTempC: DoubleArray,
    private val hourlyHumidityPercent: DoubleArray,
) {
    fun appliesTo(targetDate: LocalDate, targetZoneId: ZoneId): Boolean =
        date == targetDate && zoneId == targetZoneId

    val calibratedNoonOzoneDU: Double get() = hourlyOzoneDU[12]

    private fun clampHour(wallClockHour: Double): Double = wallClockHour.coerceIn(0.0, 24.0)

    private inline fun <T> samplePair(
        wallClockHour: Double,
        block: (idx0: Int, idx1: Int, smoothWeight: Double) -> T,
    ): T {
        val h = clampHour(wallClockHour)
        val idx0 = floor(h).toInt().coerceIn(0, 23)
        val idx1 = idx0 + 1
        val frac = (h - idx0).coerceIn(0.0, 1.0)
        // C1-smooth cosine easing across every hourly knot
        val w = 0.5 * (1.0 - cos(PI * frac))
        return block(idx0, idx1, w)
    }

    fun ozoneAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyOzoneDU[i0] + (hourlyOzoneDU[i1] - hourlyOzoneDU[i0]) * w
    }

    fun beamTransmittanceAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyBeamTransmittance[i0] + (hourlyBeamTransmittance[i1] - hourlyBeamTransmittance[i0]) * w
    }

    fun globalSwTransmittanceAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyGlobalSwTransmittance[i0] + (hourlyGlobalSwTransmittance[i1] - hourlyGlobalSwTransmittance[i0]) * w
    }

    fun uvCloudFactorAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyUvCloudFactor[i0] + (hourlyUvCloudFactor[i1] - hourlyUvCloudFactor[i0]) * w
    }

    fun diffuseLuminousEfficacyAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyDiffuseEfficacy[i0] + (hourlyDiffuseEfficacy[i1] - hourlyDiffuseEfficacy[i0]) * w
    }

    /**
     * Smoothly interpolated hourly total column precipitable water vapor (cm), derived from
     * WeatherAPI's hourly surface temperature and relative humidity.
     */
    fun precipitableWaterCmAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyPwvCm[i0] + (hourlyPwvCm[i1] - hourlyPwvCm[i0]) * w
    }

    fun tempCAt(wallClockHour: Double): Double = samplePair(wallClockHour) { i0, i1, w ->
        hourlyTempC[i0] + (hourlyTempC[i1] - hourlyTempC[i0]) * w
    }

    fun humidityPercentAt(wallClockHour: Double): Int = samplePair(wallClockHour) { i0, i1, w ->
        (hourlyHumidityPercent[i0] + (hourlyHumidityPercent[i1] - hourlyHumidityPercent[i0]) * w)
            .roundToInt()
            .coerceIn(0, 100)
    }

    fun uvSurfaceMultiplierAt(wallClockHour: Double, smoothSinElev: Double): Double {
        if (groundSurface == GroundSurface.DEFAULT) return 1.0
        return samplePair(wallClockHour) { i0, i1, w ->
            val v0 = hourlyConditions[i0].uvSurfaceMultiplier(smoothSinElev)
            val v1 = hourlyConditions[i1].uvSurfaceMultiplier(smoothSinElev)
            v0 + (v1 - v0) * w
        }
    }

    fun groundSwExtraDiffuseAt(
        wallClockHour: Double,
        downwellingBeforeGround: Double,
        smoothSinElev: Double,
    ): Double {
        if (groundSurface == GroundSurface.DEFAULT || downwellingBeforeGround <= 0.0) return 0.0
        return samplePair(wallClockHour) { i0, i1, w ->
            val v0 = hourlyConditions[i0].groundSwExtraDiffuse(downwellingBeforeGround, smoothSinElev)
            val v1 = hourlyConditions[i1].groundSwExtraDiffuse(downwellingBeforeGround, smoothSinElev)
            v0 + (v1 - v0) * w
        }
    }

    fun adjustDiffuseColorTempAt(wallClockHour: Double, clearSkyDiffuseKelvin: Double): Double {
        if (clearSkyDiffuseKelvin.isNaN()) return Double.NaN
        return samplePair(wallClockHour) { i0, i1, w ->
            val v0 = hourlyConditions[i0].adjustDiffuseColorTemp(clearSkyDiffuseKelvin)
            val v1 = hourlyConditions[i1].adjustDiffuseColorTemp(clearSkyDiffuseKelvin)
            when {
                v0.isNaN() -> v1
                v1.isNaN() -> v0
                else -> v0 + (v1 - v0) * w
            }
        }
    }

    fun adjustDirectColorTempAt(wallClockHour: Double, clearDirectKelvin: Double): Double {
        if (clearDirectKelvin.isNaN()) return Double.NaN
        val beamT = beamTransmittanceAt(wallClockHour)
        if (beamT < 0.005) return Double.NaN
        return samplePair(wallClockHour) { i0, i1, w ->
            val v0 = hourlyConditions[i0].adjustDirectColorTemp(clearDirectKelvin)
            val v1 = hourlyConditions[i1].adjustDirectColorTemp(clearDirectKelvin)
            when {
                v0.isNaN() && v1.isNaN() -> Double.NaN
                v0.isNaN() -> v1
                v1.isNaN() -> v0
                else -> v0 + (v1 - v0) * w
            }
        }
    }

    fun conditionsAt(wallClockHour: Double): AtmosphericConditions = samplePair(wallClockHour) { i0, i1, w ->
        val c0 = hourlyConditions[i0]
        val c1 = hourlyConditions[i1]
        val cloudPct = (c0.clampedCloudCover + (c1.clampedCloudCover - c0.clampedCloudCover) * w)
            .roundToInt()
            .coerceIn(0, 100)
        AtmosphericConditions(
            cloudCoverPercent = cloudPct,
            cloudType = if (w < 0.5) c0.cloudType else c1.cloudType,
            groundSurface = groundSurface,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LiveHourlyCalibration) return false
        return date == other.date &&
            zoneId == other.zoneId &&
            coordinates == other.coordinates &&
            groundSurface == other.groundSurface &&
            aod550 == other.aod550 &&
            snapshotFetchedAtEpochMs == other.snapshotFetchedAtEpochMs &&
            currentLastUpdatedEpochSec == other.currentLastUpdatedEpochSec
    }

    override fun hashCode(): Int {
        var result = date.hashCode()
        result = 31 * result + zoneId.hashCode()
        result = 31 * result + coordinates.hashCode()
        result = 31 * result + groundSurface.hashCode()
        result = 31 * result + aod550.hashCode()
        result = 31 * result + snapshotFetchedAtEpochMs.hashCode()
        result = 31 * result + currentLastUpdatedEpochSec.hashCode()
        return result
    }

    companion object {
        private const val MIN_INVERSION_ELEVATION_DEG = 10.0
        private const val MIN_INVERSION_UVI = 0.5
        private const val MIN_INVERSION_CMF = 0.35
        private const val FULL_CONFIDENCE_CMF = 0.70
        private const val GLOBAL_MIN_OZONE_DU = 120.0
        private const val GLOBAL_MAX_OZONE_DU = 520.0

        private fun smoothstep(t: Double): Double {
            val x = t.coerceIn(0.0, 1.0)
            return x * x * (3.0 - 2.0 * x)
        }

        /**
         * Estimates total column precipitable water vapor (cm) from surface temperature (°C) and
         * relative humidity (%) using Magnus saturation vapor pressure + Prata (1996) QJRMS scaling.
         * Standard mid-latitude reference (~15°C, 55% RH) yields ~1.5 cm ([SunMetrics.BASELINE_PWV_CM]).
         */
        internal fun estimatePrecipitableWaterCm(tempC: Double, humidityPercent: Int): Double =
            SunMetrics.estimatePrecipitableWaterCm(tempC, humidityPercent)

        private fun hourConditions(
            slot: WeatherHourForecast,
            groundSurface: GroundSurface,
        ): AtmosphericConditions {
            val cloudPct = slot.cloudCoverPercent.coerceIn(0, 100)
            val cloudType = WeatherApiClient.inferCloudType(
                cloudCoverPercent = cloudPct,
                conditionCode = slot.conditionCode,
                precipMm = slot.precipMm,
                visKm = slot.visKm,
                humidityPercent = slot.humidityPercent,
            )
            return AtmosphericConditions(
                cloudCoverPercent = cloudPct,
                cloudType = cloudType,
                groundSurface = groundSurface,
            )
        }

        /**
         * Builds a smooth 25-knot (`00:00..24:00`) [LiveHourlyCalibration] from [snapshot] for
         * [date] in [zoneId].
         */
        fun fromSnapshot(
            snapshot: WeatherSnapshot,
            date: LocalDate,
            zoneId: ZoneId,
            coordinates: Coordinates,
            groundSurface: GroundSurface,
            baselineOzoneDU: Double = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = date,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            ),
            aod550: Double = estimateRegionalAod550(
                latitude = coordinates.latitude,
                longitude = coordinates.longitude,
                date = date,
            ),
        ): LiveHourlyCalibration {
            val currentCond = snapshot.toAtmosphericConditions(groundSurface)
            val timeline = LocalDayTimeline(date, zoneId)
            val anchorOffset = timeline.startUtcAnchorOffsetHours

            // 1. Index WeatherAPI hourly forecast entries by wall-clock hour relative to `date 00:00`
            val indexedSlots = snapshot.hourlyForecast.map { slot ->
                val zdt = Instant.ofEpochSecond(slot.timeEpochSec).atZone(zoneId)
                val dayDiff = ChronoUnit.DAYS.between(date, zdt.toLocalDate())
                val wallHour = dayDiff * 24.0 + zdt.hour + zdt.minute / 60.0 + zdt.second / 3600.0
                wallHour to slot
            }

            // Locate `snapshot.current` wall-clock hour if it falls on `date`
            val currentWallHour: Double? = if (snapshot.current.lastUpdatedEpochSec > 0L) {
                val curZdt = Instant.ofEpochSecond(snapshot.current.lastUpdatedEpochSec).atZone(zoneId)
                val dayDiff = ChronoUnit.DAYS.between(date, curZdt.toLocalDate())
                val h = dayDiff * 24.0 + curZdt.hour + curZdt.minute / 60.0 + curZdt.second / 3600.0
                h.takeIf { it in -0.5..24.5 }
            } else {
                null
            }
            val currentNearestKnot = currentWallHour?.roundToInt()?.coerceIn(0, 24)

            val currentTempC = snapshot.current.tempC
                .takeIf { it.isFinite() }
                ?: AtmosphericConditions.DEFAULT_TEMPERATURE_C
            val currentHumidity = snapshot.current.humidityPercent.coerceIn(0, 100).toDouble()
            val currentPwvCm = estimatePrecipitableWaterCm(
                tempC = currentTempC,
                humidityPercent = currentHumidity.roundToInt(),
            )
            val hourlyConditions = Array(25) { currentCond }
            val hourlyPwvCm = DoubleArray(25) { currentPwvCm }
            val hourlyTempC = DoubleArray(25) { currentTempC }
            val hourlyHumidityPercent = DoubleArray(25) { currentHumidity }
            val matchedSlots = arrayOfNulls<WeatherHourForecast>(25)
            var matchedSlotCount = 0

            for (h in 0..24) {
                val nearest = indexedSlots.minByOrNull { abs(it.first - h.toDouble()) }
                if (nearest != null && abs(nearest.first - h.toDouble()) <= 1.5) {
                    matchedSlots[h] = nearest.second
                    hourlyConditions[h] = hourConditions(nearest.second, groundSurface)
                    val slotTempC = nearest.second.tempC.takeIf { it.isFinite() } ?: currentTempC
                    val slotHum = nearest.second.humidityPercent.coerceIn(0, 100)
                    hourlyTempC[h] = slotTempC
                    hourlyHumidityPercent[h] = slotHum.toDouble()
                    hourlyPwvCm[h] = estimatePrecipitableWaterCm(
                        tempC = slotTempC,
                        humidityPercent = slotHum,
                    )
                    matchedSlotCount++
                } else if (nearest != null) {
                    // Edge hour beyond forecast window: hold nearest known forecast hour smoothly
                    hourlyConditions[h] = hourConditions(nearest.second, groundSurface)
                    val slotTempC = nearest.second.tempC.takeIf { it.isFinite() } ?: currentTempC
                    val slotHum = nearest.second.humidityPercent.coerceIn(0, 100)
                    hourlyTempC[h] = slotTempC
                    hourlyHumidityPercent[h] = slotHum.toDouble()
                    hourlyPwvCm[h] = estimatePrecipitableWaterCm(
                        tempC = slotTempC,
                        humidityPercent = slotHum,
                    )
                }
            }

            // Anchor live `snapshot.current` sky & moisture conditions at the nearest hour knot
            if (currentNearestKnot != null &&
                abs(currentWallHour - currentNearestKnot) <= 0.55
            ) {
                hourlyConditions[currentNearestKnot] = currentCond
                hourlyTempC[currentNearestKnot] = currentTempC
                hourlyHumidityPercent[currentNearestKnot] = currentHumidity
                hourlyPwvCm[currentNearestKnot] = currentPwvCm
            }

            // 2. Hourly reverse-engineered ozone (DU) from WeatherAPI UV values
            val minAllowedDu = (baselineOzoneDU * 0.55).coerceAtLeast(GLOBAL_MIN_OZONE_DU)
            val maxAllowedDu = (baselineOzoneDU * 1.55).coerceAtMost(GLOBAL_MAX_OZONE_DU)

            val rawInvertedDu = DoubleArray(25) { Double.NaN }
            val confidenceWeights = DoubleArray(25) { 0.0 }

            fun invertSlot(
                observedUv: Double,
                evalWallHour: Double,
                slotConditions: AtmosphericConditions,
            ): Pair<Double, Double>? {
                if (!observedUv.isFinite() || observedUv < MIN_INVERSION_UVI) return null
                val cmf = slotConditions.uvCloudModificationFactor()
                if (cmf < MIN_INVERSION_CMF) return null

                val elapsed = timeline.wallClockHourToElapsedHour(evalWallHour)
                val pos = SolarEphemeris.getPositionAtHour(
                    date = date,
                    decimalHour = elapsed,
                    latitude = coordinates.latitude,
                    longitude = coordinates.longitude,
                    tzOffsetHours = anchorOffset,
                )
                if (pos.altitude < MIN_INVERSION_ELEVATION_DEG) return null

                val impliedClearUvi = observedUv / cmf
                val inverted = reverseEngineerOzoneAtElevation(
                    observedClearSkyUvi = impliedClearUvi,
                    sunElevationDeg = pos.altitude,
                    elevationMeters = coordinates.altitude,
                    distanceAu = pos.distanceAu,
                    aod550 = aod550,
                    minDu = minAllowedDu,
                    maxDu = maxAllowedDu,
                ) ?: return null

                val weight = smoothstep((cmf - MIN_INVERSION_CMF) / (FULL_CONFIDENCE_CMF - MIN_INVERSION_CMF))
                return inverted.coerceIn(minAllowedDu, maxAllowedDu) to weight
            }

            for (h in 0..24) {
                val slot = matchedSlots[h] ?: continue
                val res = invertSlot(
                    observedUv = slot.uv,
                    evalWallHour = h.toDouble(),
                    slotConditions = hourlyConditions[h],
                )
                if (res != null && res.second > 0.0) {
                    rawInvertedDu[h] = res.first
                    confidenceWeights[h] = res.second
                }
            }

            // Also anchor live `snapshot.current.uv` at its exact solar elevation if available
            if (currentNearestKnot != null &&
                abs(currentWallHour - currentNearestKnot) <= 0.55
            ) {
                val curRes = invertSlot(
                    observedUv = snapshot.current.uv,
                    evalWallHour = currentWallHour.coerceIn(0.0, 24.0),
                    slotConditions = currentCond,
                )
                if (curRes != null && curRes.second > 0.0) {
                    rawInvertedDu[currentNearestKnot] = curRes.first
                    confidenceWeights[currentNearestKnot] = curRes.second
                }
            }

            // Compute weighted daytime anchor so partially cloudy hours blend smoothly toward today's
            // clearer-hour ozone (or baseline climatology if no high-confidence clear hours exist).
            var weightSum = 0.0
            var weightedDuSum = 0.0
            for (h in 0..24) {
                val w = confidenceWeights[h]
                if (w > 0.0 && rawInvertedDu[h].isFinite()) {
                    weightSum += w
                    weightedDuSum += w * rawInvertedDu[h]
                }
            }
            val hasCalibratedOzone = weightSum > 0.0
            val dayAnchorDu = if (hasCalibratedOzone) {
                val rawMean = weightedDuSum / weightSum
                val trust = (weightSum / 1.5).coerceIn(0.0, 1.0)
                baselineOzoneDU + (rawMean - baselineOzoneDU) * trust
            } else {
                baselineOzoneDU
            }

            // Blend each valid hour with dayAnchorDu according to its cloud confidence weight
            val validIndices = mutableListOf<Int>()
            val anchoredDu = DoubleArray(25) { Double.NaN }
            for (h in 0..24) {
                val w = confidenceWeights[h]
                if (w > 0.0 && rawInvertedDu[h].isFinite()) {
                    anchoredDu[h] = dayAnchorDu + (rawInvertedDu[h] - dayAnchorDu) * w
                    validIndices.add(h)
                }
            }

            // Fill all 25 hours: carry forward to night/twilight and linearly bridge cloudy daytime gaps
            val filledOzone = DoubleArray(25) { baselineOzoneDU }
            if (validIndices.isNotEmpty()) {
                val firstValid = validIndices.first()
                val lastValid = validIndices.last()
                for (h in 0..firstValid) {
                    filledOzone[h] = anchoredDu[firstValid]
                }
                for (h in lastValid..24) {
                    filledOzone[h] = anchoredDu[lastValid]
                }
                for (k in 0 until validIndices.lastIndex) {
                    val h0 = validIndices[k]
                    val h1 = validIndices[k + 1]
                    val o0 = anchoredDu[h0]
                    val o1 = anchoredDu[h1]
                    for (h in h0..h1) {
                        val frac = (h - h0).toDouble() / (h1 - h0).toDouble()
                        filledOzone[h] = o0 + (o1 - o0) * frac
                    }
                }

                // Gentle 3-point [0.25, 0.50, 0.25] temporal smoothing to eliminate WeatherAPI
                // decimal/integer UV rounding jitter while preserving true intraday ozone drift.
                val smoothed = DoubleArray(25)
                smoothed[0] = filledOzone[0]
                smoothed[24] = filledOzone[24]
                for (h in 1..23) {
                    smoothed[h] = 0.25 * filledOzone[h - 1] +
                        0.50 * filledOzone[h] +
                        0.25 * filledOzone[h + 1]
                }
                smoothed.copyInto(filledOzone)
            }

            val beamT = DoubleArray(25) { hourlyConditions[it].directBeamTransmittance() }
            val globalSwT = DoubleArray(25) { hourlyConditions[it].globalSwTransmittance() }
            val uvCmf = DoubleArray(25) { hourlyConditions[it].uvCloudModificationFactor() }
            val diffEff = DoubleArray(25) { hourlyConditions[it].diffuseLuminousEfficacy() }

            return LiveHourlyCalibration(
                date = date,
                zoneId = zoneId,
                coordinates = coordinates,
                groundSurface = groundSurface,
                currentConditions = currentCond,
                aod550 = aod550,
                baselineOzoneDU = baselineOzoneDU,
                snapshotFetchedAtEpochMs = snapshot.fetchedAtEpochMs,
                currentLastUpdatedEpochSec = snapshot.current.lastUpdatedEpochSec,
                hasCalibratedOzone = hasCalibratedOzone,
                hasHourlyCloudProfile = matchedSlotCount > 0,
                hourlyOzoneDU = filledOzone,
                hourlyConditions = hourlyConditions,
                hourlyBeamTransmittance = beamT,
                hourlyGlobalSwTransmittance = globalSwT,
                hourlyUvCloudFactor = uvCmf,
                hourlyDiffuseEfficacy = diffEff,
                hourlyPwvCm = hourlyPwvCm,
                hourlyTempC = hourlyTempC,
                hourlyHumidityPercent = hourlyHumidityPercent,
            )
        }
    }
}
