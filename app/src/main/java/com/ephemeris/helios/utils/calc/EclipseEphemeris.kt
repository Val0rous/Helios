package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.location.Coordinates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Full-precision local & global Solar and Lunar Eclipse ephemeris engine.
 *
 * Built directly on Helios's VSOP87D solar coordinates ([SolarEphemeris]), Meeus Ch. 47 / ELP-2000
 * lunar series ([LunarEphemeris]), IAU 1980 Nutation + Laskar True Obliquity (`SharedEphemeris.kt`),
 * and WGS-84 oblate Earth geometry.
 *
 * - **Solar Eclipses**: Exact instantaneous Besselian fundamental-plane geometry using the IAU 1982
 *   / NASA Five Millennium Canon lunar limb constants (`k1 = 0.2725076` penumbra, `k2 = 0.272281`
 *   umbra) and solar radius `696,000 km`, yielding NASA-grade global circumstances, local contact
 *   times (`C1`, `C2`, `Max`, `C3`, `C4`), two-branch NASA eclipse magnitude, exact disc
 *   obscuration area fraction, and Moon-over-Sun position/zenith angles.
 * - **Lunar Eclipses**: Exact geocentric anti-solar shadow geometry using Danjon's atmospheric
 *   enlargement rule (`CdT`, `0.998340 * 86/85`), yielding NASA-grade `P1`, `U1`, `U2`, `Greatest`,
 *   `U3`, `U4`, `P4` contacts, umbral/penumbral magnitudes, gamma, shadow radii, and local
 *   horizon visibility / Blood Moon state.
 * - **Performance**: Syzygy node pre-screening rejects >98% of non-eclipse dates in `< 1 µs`,
 *   while multi-year scans enumerate only lunation integers `k` near lunar nodes (`< 5 ms` per decade).
 */
object EclipseEphemeris {

    // --- Fundamental physical & astronomical constants (IAU / WGS-84 / NASA Espenak & Meeus) ---
    private const val EARTH_EQUATORIAL_RADIUS_KM = 6_378.137
    private const val WGS84_FLATTENING = 1.0 / 298.257223563
    private const val WGS84_B_OVER_A = 1.0 - WGS84_FLATTENING // 0.9966471893352525
    private const val WGS84_E2 = WGS84_FLATTENING * (2.0 - WGS84_FLATTENING) // 0.006694379990141316
    private const val AU_KM = 149_597_870.7
    private const val AU_IN_EARTH_RADII = AU_KM / EARTH_EQUATORIAL_RADIUS_KM
    private const val SPEED_OF_LIGHT_KM_PER_DAY = 299_792.458 * 86_400.0

    // Solar & lunar radius ratios matching NASA Five Millennium Canon (Espenak & Meeus)
    private const val SOLAR_RADIUS_KM = 696_000.0
    private const val SOLAR_RADIUS_ER = SOLAR_RADIUS_KM / EARTH_EQUATORIAL_RADIUS_KM
    private const val K1_MOON_PENUMBRA_ER = 0.2725076 // Mean lunar radius for penumbral contacts (C1/C4)
    private const val K2_MOON_UMBRA_ER = 0.272281     // Watts limb-valley radius for umbral contacts (C2/C3)

    // Danjon's Rule (Connaissance des Temps / NASA Five Millennium Canon of Lunar Eclipses):
    // Mean oblate Earth radius factor (0.998340) × atmospheric shadow enlargement (1 + 1/85).
    private const val DANJON_EARTH_SHADOW_FACTOR = 0.998340 * (86.0 / 85.0)
    private const val LUNAR_MEAN_RADIUS_RATIO = 0.272481

    // Mean synodic month & J2000.0 reference New Moon (Meeus Ch. 49)
    private const val JD_NEW_MOON_J2000 = 2_451_550.09766
    private const val SYNODIC_MONTH_DAYS = 29.530588861
    private const val NODE_SCREEN_SIN_F_LIMIT = 0.36
    private const val JD_UNIX_EPOCH = 2_440_587.5
    private const val SECONDS_PER_DAY = 86_400.0
    private const val MILLIS_PER_DAY = 86_400_000.0
    private const val INV_PHI = 0.6180339887498949

    // --- Bounded thread-safe LRU caches so multi-day / midnight-crossing queries reuse computed eclipses ---

    private data class CachedResult<T>(val value: T?)

    private data class LocalCacheKey(
        val kHalfTimes2: Int,
        val latitude: Double,
        val longitude: Double,
        val altitude: Double,
        val useHorizonDip: Boolean,
        val useInstantaneousSemidiameter: Boolean,
    )

    private class BoundedLruCache<K, V>(private val maxEntries: Int) {
        private val lock = Any()
        private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                size > maxEntries
        }

        fun get(key: K): V? = synchronized(lock) { map[key] }

        fun put(key: K, value: V): V = synchronized(lock) {
            map[key] = value
            value
        }
    }

    private val globalSolarCache = BoundedLruCache<Int, CachedResult<GlobalSolarEclipse>>(maxEntries = 128)
    private val globalLunarCache = BoundedLruCache<Int, CachedResult<GlobalLunarEclipse>>(maxEntries = 128)
    private val localSolarCache = BoundedLruCache<LocalCacheKey, LocalSolarEclipse>(maxEntries = 48)
    private val localLunarCache = BoundedLruCache<LocalCacheKey, LocalLunarEclipse>(maxEntries = 48)

    private fun localCacheKey(kHalfTimes2: Int, coordinates: Coordinates): LocalCacheKey = LocalCacheKey(
        kHalfTimes2 = kHalfTimes2,
        latitude = coordinates.latitude,
        longitude = coordinates.longitude,
        altitude = coordinates.altitude,
        useHorizonDip = coordinates.useHorizonDip,
        useInstantaneousSemidiameter = coordinates.useInstantaneousSemidiameter,
    )

    private fun getOrComputeGlobalSolarEclipse(kInt: Int): GlobalSolarEclipse? {
        globalSolarCache.get(kInt)?.let { return it.value }
        val computed = computeGlobalSolarEclipse(kInt)
        globalSolarCache.put(kInt, CachedResult(computed))
        return computed
    }

    private fun getOrComputeGlobalLunarEclipse(kHalfTimes2: Int): GlobalLunarEclipse? {
        globalLunarCache.get(kHalfTimes2)?.let { return it.value }
        val computed = computeGlobalLunarEclipse(kHalfTimes2 * 0.5)
        globalLunarCache.put(kHalfTimes2, CachedResult(computed))
        return computed
    }

    private fun getOrComputeLocalSolarEclipse(
        kInt: Int,
        global: GlobalSolarEclipse,
        coordinates: Coordinates,
    ): LocalSolarEclipse {
        val key = localCacheKey(kInt * 2, coordinates)
        localSolarCache.get(key)?.let { return it }
        return localSolarCache.put(key, computeLocalSolarEclipse(global, coordinates))
    }

    private fun getOrComputeLocalLunarEclipse(
        kHalfTimes2: Int,
        global: GlobalLunarEclipse,
        coordinates: Coordinates,
    ): LocalLunarEclipse {
        val key = localCacheKey(kHalfTimes2, coordinates)
        localLunarCache.get(key)?.let { return it }
        return localLunarCache.put(key, computeLocalLunarEclipse(global, coordinates))
    }

    // --- Public domain models ---

    enum class EclipseKind { SOLAR, LUNAR }

    enum class SolarEclipseType(val displayName: String) {
        NONE("None"),
        PARTIAL("Partial Solar Eclipse"),
        ANNULAR("Annular Solar Eclipse"),
        TOTAL("Total Solar Eclipse"),
        HYBRID("Hybrid Solar Eclipse"),
    }

    enum class LunarEclipseType(val displayName: String) {
        NONE("None"),
        PENUMBRAL("Penumbral Lunar Eclipse"),
        PARTIAL("Partial Lunar Eclipse"),
        TOTAL("Total Lunar Eclipse"),
    }

    enum class SolarEclipsePhase { NONE, PARTIAL, ANNULAR, TOTAL }

    enum class LunarEclipsePhase { NONE, PENUMBRAL, PARTIAL, TOTAL }

    enum class LocalVisibility {
        /** Eclipse is not visible from the observer's coordinates. */
        NONE,
        /** At least one phase occurs above the observer's horizon, but part of the eclipse is below horizon. */
        PARTIAL_VISIBILITY,
        /** All phases from first contact to last contact occur above the observer's horizon. */
        FULL_VISIBILITY,
    }

    enum class EclipseFilter {
        ALL_GLOBAL,
        VISIBLE_LOCALLY,
        SOLAR_ONLY,
        LUNAR_ONLY,
        SOLAR_VISIBLE_LOCALLY,
        LUNAR_VISIBLE_LOCALLY,
    }

    data class EclipseContact(
        val instantUtc: Instant,
        val altitudeDeg: Double,
        val azimuthDeg: Double,
        val isAboveHorizon: Boolean,
    )

    data class GlobalSolarEclipse(
        val type: SolarEclipseType,
        val greatestEclipseUtc: Instant,
        val greatestEclipseJdTt: Double,
        val deltaTSeconds: Double,
        val lunationNumber: Int,
        val gamma: Double,
        val magnitude: Double,
        val obscuration: Double,
        val centralDurationSeconds: Double,
        val pathWidthKm: Double,
        val greatestEclipseLatDeg: Double,
        val greatestEclipseLngDeg: Double,
        val p1Utc: Instant?,
        val u1Utc: Instant?,
        val u4Utc: Instant?,
        val p4Utc: Instant?,
    )

    data class LocalSolarEclipse(
        val global: GlobalSolarEclipse,
        val localType: SolarEclipseType,
        val visibility: LocalVisibility,
        val c1: EclipseContact?,
        val c2: EclipseContact?,
        val maxEclipse: EclipseContact?,
        val c3: EclipseContact?,
        val c4: EclipseContact?,
        /** Geometric maximum magnitude at observer's location (even if below horizon). */
        val maxMagnitude: Double,
        /** Geometric maximum solar area obscuration `[0, 1]` at observer's location. */
        val maxObscuration: Double,
        /** Duration of local totality or annularity (`C3 - C2`) in seconds, `0.0` for partial. */
        val centralDurationSeconds: Double,
        /** Highest magnitude observable while the Sun is above the observer's apparent horizon. */
        val visibleMaxMagnitude: Double,
        /** Highest solar area obscuration `[0, 1]` observable while the Sun is above horizon. */
        val visibleMaxObscuration: Double,
    )

    data class GlobalLunarEclipse(
        val type: LunarEclipseType,
        val greatestEclipseUtc: Instant,
        val greatestEclipseJdTt: Double,
        val deltaTSeconds: Double,
        val lunationNumber: Int,
        val gamma: Double,
        val penumbralMagnitude: Double,
        val umbralMagnitude: Double,
        val penumbralRadiusDeg: Double,
        val umbralRadiusDeg: Double,
        val axisSeparationDeg: Double,
        val penumbralDurationSeconds: Double,
        val umbralDurationSeconds: Double,
        val totalDurationSeconds: Double,
        val p1Utc: Instant,
        val u1Utc: Instant?,
        val u2Utc: Instant?,
        val u3Utc: Instant?,
        val u4Utc: Instant?,
        val p4Utc: Instant,
    )

    data class LocalLunarEclipse(
        val global: GlobalLunarEclipse,
        val visibility: LocalVisibility,
        val p1: EclipseContact,
        val u1: EclipseContact?,
        val u2: EclipseContact?,
        val maxEclipse: EclipseContact,
        val u3: EclipseContact?,
        val u4: EclipseContact?,
        val p4: EclipseContact,
        /** Deepest lunar eclipse phase occurring while the Moon is above the observer's horizon. */
        val visibleType: LunarEclipseType,
        val visibleMaxUmbralMagnitude: Double,
        val visibleMaxPenumbralMagnitude: Double,
    )

    sealed interface LocalEclipseEvent {
        val kind: EclipseKind
        val greatestEclipseUtc: Instant
        val visibility: LocalVisibility

        data class Solar(val details: LocalSolarEclipse) : LocalEclipseEvent {
            override val kind: EclipseKind = EclipseKind.SOLAR
            override val greatestEclipseUtc: Instant = details.maxEclipse?.instantUtc ?: details.global.greatestEclipseUtc
            override val visibility: LocalVisibility = details.visibility
        }

        data class Lunar(val details: LocalLunarEclipse) : LocalEclipseEvent {
            override val kind: EclipseKind = EclipseKind.LUNAR
            override val greatestEclipseUtc: Instant = details.global.greatestEclipseUtc
            override val visibility: LocalVisibility = details.visibility
        }
    }

    /**
     * Real-time eclipse snapshot at an exact scrubbed timestamp & observer location, ready for
     * live UI cards, Ground View / AR celestial discs, and ShadeMap lighting modulation.
     */
    sealed interface InstantEclipseState {
        val kind: EclipseKind
        val isAboveHorizon: Boolean

        data class Solar(
            val phase: SolarEclipsePhase,
            val magnitude: Double,
            val obscuration: Double,
            /** Apparent ratio `R_moon / R_sun` at observer's location (>1 total-capable, <1 annular). */
            val moonToSunRadiusRatio: Double,
            /** Center-to-center angular separation in units of the Sun's apparent angular radius. */
            val separationInSolarRadii: Double,
            /** Position angle of Moon center relative to Sun center, degrees East of North (`0°=N, 90°=E`). */
            val positionAngleDeg: Double,
            /** Vertex angle of Moon center relative to Sun center, degrees CCW from local Zenith (`0°=up`). */
            val zenithAngleDeg: Double,
            /** Recommended smooth sky/daylight dimming factor (`0.0` normal sun .. `1.0` deep totality). */
            val skyDimmingFactor: Double,
            override val isAboveHorizon: Boolean,
        ) : InstantEclipseState {
            override val kind: EclipseKind = EclipseKind.SOLAR
        }

        data class Lunar(
            val phase: LunarEclipsePhase,
            val penumbralMagnitude: Double,
            val umbralMagnitude: Double,
            /** Fraction of lunar disc area covered by Earth's umbra (`0.0..1.0`). */
            val umbralObscuration: Double,
            /** Center-to-center distance from Earth's shadow center to Moon center in lunar radii. */
            val shadowDistanceInLunarRadii: Double,
            /** Umbral shadow radius in units of the Moon's apparent angular radius (~2.5–2.7). */
            val umbraRadiusInLunarRadii: Double,
            /** Penumbral shadow radius in units of the Moon's apparent angular radius (~4.6–4.9). */
            val penumbraRadiusInLunarRadii: Double,
            /** Position angle of Earth's shadow center relative to Moon center, degrees East of North. */
            val shadowPositionAngleDeg: Double,
            /** Vertex angle of Earth's shadow center relative to Moon center, degrees CCW from local Zenith. */
            val shadowZenithAngleDeg: Double,
            /** Coppery-red Blood Moon intensity (`0.0` normal moon .. `1.0` deep totality). */
            val bloodMoonIntensity: Double,
            override val isAboveHorizon: Boolean,
        ) : InstantEclipseState {
            override val kind: EclipseKind = EclipseKind.LUNAR
        }
    }

    // --- Internal geometric snapshots ---

    private data class BesselianInstant(
        val jdTt: Double,
        val jdUt: Double,
        val deltaT: Double,
        val x: Double,
        val y: Double,
        val z: Double,
        val dRad: Double,
        val aRad: Double,
        val muRad: Double,
        val l1: Double,
        val l2: Double,
        val tanF1: Double,
        val tanF2: Double,
        val sunDistanceAu: Double,
        val moonDistanceKm: Double,
        val sunRaRad: Double,
        val sunDecRad: Double,
        val moonRaRad: Double,
        val moonDecRad: Double,
    )

    private data class ObserverSolarSnapshot(
        val bessel: BesselianInstant,
        val xi: Double,
        val eta: Double,
        val zeta: Double,
        val u: Double,
        val v: Double,
        val m: Double,
        val l1Local: Double,
        val l2Local: Double,
        val sunRadiusEr: Double,
        val moonRadiusEr: Double,
        val magnitude: Double,
        val obscuration: Double,
        val phase: SolarEclipsePhase,
        val sunAltitudeDeg: Double,
        val sunAzimuthDeg: Double,
        val positionAngleDeg: Double,
        val zenithAngleDeg: Double,
    )

    private data class LunarShadowInstant(
        val jdTt: Double,
        val jdUt: Double,
        val deltaT: Double,
        val separationDeg: Double,
        val signedGamma: Double,
        val penumbralRadiusDeg: Double,
        val umbralRadiusDeg: Double,
        val moonSemiDiameterDeg: Double,
        val moonHorizontalParallaxDeg: Double,
        val penumbralMagnitude: Double,
        val umbralMagnitude: Double,
        val moonDistanceKm: Double,
        val moonRaRad: Double,
        val moonDecRad: Double,
        val shadowRaRad: Double,
        val shadowDecRad: Double,
        val eqOfEquinoxesDeg: Double,
    )

    // --- Public Entry Points ---

    /**
     * Ultra-fast real-time check returning the active solar or lunar eclipse state at [time]
     * for [coordinates], or `null` when no eclipse is occurring.
     *
     * On >98% of dates, returns `null` in `< 1 µs` after a single syzygy node check.
     */
    fun evaluateInstant(
        time: ZonedDateTime,
        coordinates: Coordinates,
    ): InstantEclipseState? {
        val instant = time.toInstant()
        val jdUt = instantToJdUt(instant)
        val deltaT = deltaTForJdUt(jdUt)
        val jdTt = jdUt + deltaT / SECONDS_PER_DAY

        val kFloat = (jdTt - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS
        val kHalf = round(kFloat * 2.0) / 2.0
        val jdSyzygyApprox = approxSyzygyJdTt(kHalf)

        // All solar & lunar eclipses occur within ±0.45 days of true syzygy; ±0.85 days of mean syzygy
        if (abs(jdTt - jdSyzygyApprox) > 0.85) return null
        if (!isNearEclipseNode(kHalf)) return null

        val isSolar = abs(kHalf - round(kHalf)) < 0.25
        return if (isSolar) {
            val snap = evaluateObserverSolar(jdTt, coordinates)
            if (snap.phase == SolarEclipsePhase.NONE) return null
            val ratio = if (snap.sunRadiusEr > 1e-9) snap.moonRadiusEr / snap.sunRadiusEr else 1.0
            val sepInSunRadii = if (snap.sunRadiusEr > 1e-9) snap.m / snap.sunRadiusEr else 99.0
            val sunHorizon = coordinates.sunApparentHorizonAlt(snap.bessel.sunDistanceAu)
            InstantEclipseState.Solar(
                phase = snap.phase,
                magnitude = snap.magnitude,
                obscuration = snap.obscuration,
                moonToSunRadiusRatio = ratio,
                separationInSolarRadii = sepInSunRadii,
                positionAngleDeg = snap.positionAngleDeg,
                zenithAngleDeg = snap.zenithAngleDeg,
                skyDimmingFactor = computeSolarSkyDimming(snap.obscuration, snap.phase),
                isAboveHorizon = snap.sunAltitudeDeg >= sunHorizon,
            )
        } else {
            val snap = evaluateLunarShadow(jdTt)
            val phase = classifyLunarPhase(snap.penumbralMagnitude, snap.umbralMagnitude)
            if (phase == LunarEclipsePhase.NONE) return null

            val (moonAlt, _, parallacticAngleDeg) = topocentricMoonHorizontalAndParallactic(snap, coordinates)
            val moonHorizon = coordinates.moonApparentHorizonAlt(snap.moonDistanceKm)
            val paShadow = positionAngleDeg(
                fromRaRad = snap.moonRaRad,
                fromDecRad = snap.moonDecRad,
                toRaRad = snap.shadowRaRad,
                toDecRad = snap.shadowDecRad,
            )
            val zenithAngle = normalizeSigned180(paShadow - parallacticAngleDeg)
            val sd = snap.moonSemiDiameterDeg.coerceAtLeast(1e-6)
            val umbralObs = circleOverlapFraction(
                targetRadius = sd,
                occulterRadius = snap.umbralRadiusDeg,
                separation = snap.separationDeg,
            )
            InstantEclipseState.Lunar(
                phase = phase,
                penumbralMagnitude = snap.penumbralMagnitude,
                umbralMagnitude = snap.umbralMagnitude,
                umbralObscuration = umbralObs,
                shadowDistanceInLunarRadii = snap.separationDeg / sd,
                umbraRadiusInLunarRadii = snap.umbralRadiusDeg / sd,
                penumbraRadiusInLunarRadii = snap.penumbralRadiusDeg / sd,
                shadowPositionAngleDeg = paShadow,
                shadowZenithAngleDeg = zenithAngle,
                bloodMoonIntensity = computeBloodMoonIntensity(snap.umbralMagnitude, umbralObs),
                isAboveHorizon = moonAlt >= moonHorizon,
            )
        }
    }

    /**
     * Returns any solar or lunar eclipse occurring on [date] (in [zoneId]) with full local
     * circumstances for [coordinates], or `null` on normal non-eclipse dates.
     */
    fun findEclipseOnDate(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        includeNotLocallyVisible: Boolean = false,
    ): LocalEclipseEvent? {
        val dayStart = date.atStartOfDay(zoneId).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zoneId).toInstant()
        // Pad search by ±1 day in UTC to catch eclipses spanning local midnight
        val events = findEclipsesInRange(
            startDate = date.minusDays(1),
            endDate = date.plusDays(1),
            zoneId = zoneId,
            coordinates = coordinates,
            filter = if (includeNotLocallyVisible) EclipseFilter.ALL_GLOBAL else EclipseFilter.VISIBLE_LOCALLY,
        )
        return events.firstOrNull { event ->
            val (evStart, evEnd) = eventWindowUtc(event)
            evEnd.isAfter(dayStart) && evStart.isBefore(dayEnd)
        }
    }

    /**
     * Enumerates all solar and/or lunar eclipses whose greatest eclipse falls within
     * `[startDate, endDate]` (inclusive, in [zoneId]), computing both global and local
     * circumstances for [coordinates].
     */
    fun findEclipsesInRange(
        startDate: LocalDate,
        endDate: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        filter: EclipseFilter = EclipseFilter.ALL_GLOBAL,
    ): List<LocalEclipseEvent> {
        if (endDate.isBefore(startDate)) return emptyList()
        val startInstant = startDate.atStartOfDay(zoneId).toInstant()
        val endInstant = endDate.plusDays(1).atStartOfDay(zoneId).toInstant()

        val jdStart = instantToJdUt(startInstant) - 1.5
        val jdEnd = instantToJdUt(endInstant) + 1.5
        val kHalfStart = floor(((jdStart - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS) * 2.0).toInt() - 1
        val kHalfEnd = floor(((jdEnd - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS) * 2.0).toInt() + 2

        val wantSolar = filter != EclipseFilter.LUNAR_ONLY && filter != EclipseFilter.LUNAR_VISIBLE_LOCALLY
        val wantLunar = filter != EclipseFilter.SOLAR_ONLY && filter != EclipseFilter.SOLAR_VISIBLE_LOCALLY
        val onlyLocal = filter == EclipseFilter.VISIBLE_LOCALLY ||
            filter == EclipseFilter.SOLAR_VISIBLE_LOCALLY ||
            filter == EclipseFilter.LUNAR_VISIBLE_LOCALLY

        val results = mutableListOf<LocalEclipseEvent>()
        for (kh in kHalfStart..kHalfEnd) {
            val isSolar = (kh and 1) == 0
            if (isSolar && !wantSolar) continue
            if (!isSolar && !wantLunar) continue

            val k = kh * 0.5
            if (!isNearEclipseNode(k)) continue

            if (isSolar) {
                val kInt = kh / 2
                val global = getOrComputeGlobalSolarEclipse(kInt) ?: continue
                if (global.greatestEclipseUtc.isBefore(startInstant) || !global.greatestEclipseUtc.isBefore(endInstant)) {
                    continue
                }
                val local = getOrComputeLocalSolarEclipse(kInt, global, coordinates)
                if (onlyLocal && local.visibility == LocalVisibility.NONE) continue
                results.add(LocalEclipseEvent.Solar(local))
            } else {
                val global = getOrComputeGlobalLunarEclipse(kh) ?: continue
                if (global.greatestEclipseUtc.isBefore(startInstant) || !global.greatestEclipseUtc.isBefore(endInstant)) {
                    continue
                }
                val local = getOrComputeLocalLunarEclipse(kh, global, coordinates)
                if (onlyLocal && local.visibility == LocalVisibility.NONE) continue
                results.add(LocalEclipseEvent.Lunar(local))
            }
        }
        return results.sortedBy { it.greatestEclipseUtc }
    }

    /**
     * Convenience helper returning the next [count] eclipses starting from [fromTime].
     *
     * Scans syzygies chronologically and stops as soon as [count] matching eclipses are found,
     * avoiding wasted multi-year calculations once the requested horizon is satisfied.
     */
    fun findUpcomingEclipses(
        fromTime: ZonedDateTime,
        coordinates: Coordinates,
        count: Int = 6,
        maxYearsAhead: Long = 10,
        filter: EclipseFilter = EclipseFilter.VISIBLE_LOCALLY,
    ): List<LocalEclipseEvent> {
        if (count <= 0) return emptyList()
        val fromInstant = fromTime.toInstant()
        val endInstant = fromTime.toLocalDate()
            .plusYears(maxYearsAhead.coerceAtLeast(1))
            .plusDays(1)
            .atStartOfDay(fromTime.zone)
            .toInstant()

        val jdStart = instantToJdUt(fromInstant) - 1.5
        val jdEnd = instantToJdUt(endInstant) + 1.5
        val kHalfStart = floor(((jdStart - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS) * 2.0).toInt() - 1
        val kHalfEnd = floor(((jdEnd - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS) * 2.0).toInt() + 2

        val wantSolar = filter != EclipseFilter.LUNAR_ONLY && filter != EclipseFilter.LUNAR_VISIBLE_LOCALLY
        val wantLunar = filter != EclipseFilter.SOLAR_ONLY && filter != EclipseFilter.SOLAR_VISIBLE_LOCALLY
        val onlyLocal = filter == EclipseFilter.VISIBLE_LOCALLY ||
            filter == EclipseFilter.SOLAR_VISIBLE_LOCALLY ||
            filter == EclipseFilter.LUNAR_VISIBLE_LOCALLY

        val results = mutableListOf<LocalEclipseEvent>()
        for (kh in kHalfStart..kHalfEnd) {
            if (results.size >= count) break
            val isSolar = (kh and 1) == 0
            if (isSolar && !wantSolar) continue
            if (!isSolar && !wantLunar) continue

            val k = kh * 0.5
            if (!isNearEclipseNode(k)) continue

            val event = if (isSolar) {
                val kInt = kh / 2
                val global = getOrComputeGlobalSolarEclipse(kInt) ?: continue
                if (!global.greatestEclipseUtc.isBefore(endInstant)) break
                val local = getOrComputeLocalSolarEclipse(kInt, global, coordinates)
                if (onlyLocal && local.visibility == LocalVisibility.NONE) continue
                LocalEclipseEvent.Solar(local)
            } else {
                val global = getOrComputeGlobalLunarEclipse(kh) ?: continue
                if (!global.greatestEclipseUtc.isBefore(endInstant)) break
                val local = getOrComputeLocalLunarEclipse(kh, global, coordinates)
                if (onlyLocal && local.visibility == LocalVisibility.NONE) continue
                LocalEclipseEvent.Lunar(local)
            }

            val (_, evEnd) = eventWindowUtc(event)
            if (evEnd.isAfter(fromInstant)) {
                results.add(event)
            }
        }
        return results
    }

    /**
     * Computes exact global circumstances for a Solar Eclipse near [approximateDateUtc] (for
     * direct catalog lookups or verification), or `null` if no solar eclipse occurs near that date.
     */
    fun computeGlobalSolarEclipseNear(approximateDateUtc: LocalDate): GlobalSolarEclipse? {
        val jd = instantToJdUt(approximateDateUtc.atStartOfDay(ZoneOffset.UTC).toInstant()) + 0.5
        val k = round((jd - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS).toInt()
        return getOrComputeGlobalSolarEclipse(k)
    }

    /**
     * Computes exact global circumstances for a Lunar Eclipse near [approximateDateUtc],
     * or `null` if no lunar eclipse occurs near that date.
     */
    fun computeGlobalLunarEclipseNear(approximateDateUtc: LocalDate): GlobalLunarEclipse? {
        val jd = instantToJdUt(approximateDateUtc.atStartOfDay(ZoneOffset.UTC).toInstant()) + 0.5
        val kHalf = round(((jd - JD_NEW_MOON_J2000) / SYNODIC_MONTH_DAYS) - 0.5) + 0.5
        return getOrComputeGlobalLunarEclipse(round(kHalf * 2.0).toInt())
    }

    // --- Syzygy Screening (Meeus Ch. 49 & 54) ---

    private fun approxSyzygyJdTt(k: Double): Double {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        return 2_451_550.09766 +
            29.530588861 * k +
            0.00015437 * t2 -
            0.000000150 * t3 +
            0.00000000073 * t4
    }

    private fun isNearEclipseNode(k: Double): Boolean {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val fDeg = 160.7108 +
            390.67050284 * k -
            0.0016118 * t2 -
            0.00000227 * t3 +
            0.000000011 * t3 * t
        return abs(sin(Math.toRadians(fDeg))) <= NODE_SCREEN_SIN_F_LIMIT
    }

    // --- Core Solar Eclipse Solver (Besselian Fundamental Plane) ---

    private fun evaluateBesselian(jdTt: Double): BesselianInstant {
        val t = (jdTt - 2_451_545.0) / 36_525.0
        val sun = SolarEphemeris.calculateVsop87dSolarState(t)

        // First pass lunar distance to apply exact lunar light-time (~1.28 s)
        val moonRaw = LunarEphemeris.calculateApparentGeocentric(t)
        val lightTimeDays = moonRaw.distanceKm / SPEED_OF_LIGHT_KM_PER_DAY
        val moon = LunarEphemeris.calculateApparentGeocentric(t - lightTimeDays / 36_525.0)

        val sunRaRad = Math.toRadians(sun.rightAscensionDeg)
        val sunDecRad = sun.declinationRad
        val moonRaRad = moon.raRad
        val moonDecRad = moon.decRad

        val rSun = sun.distanceAu * AU_IN_EARTH_RADII
        val rMoon = moon.distanceKm / EARTH_EQUATORIAL_RADIUS_KM

        val sx = rSun * cos(sunDecRad) * cos(sunRaRad)
        val sy = rSun * cos(sunDecRad) * sin(sunRaRad)
        val sz = rSun * sin(sunDecRad)

        val mx = rMoon * cos(moonDecRad) * cos(moonRaRad)
        val my = rMoon * cos(moonDecRad) * sin(moonRaRad)
        val mz = rMoon * sin(moonDecRad)

        // Shadow axis unit vector g = (r_sun - r_moon) / |r_sun - r_moon|
        val gx = sx - mx
        val gy = sy - my
        val gz = sz - mz
        val gDist = sqrt(gx * gx + gy * gy + gz * gz)
        val ux = gx / gDist
        val uy = gy / gDist
        val uz = gz / gDist

        val dRad = asin(uz.coerceIn(-1.0, 1.0))
        val aRad = atan2(uy, ux)

        val sinA = sin(aRad)
        val cosA = cos(aRad)
        val sinD = sin(dRad)
        val cosD = cos(dRad)

        // Moon coordinates in fundamental plane (Earth equatorial radii)
        val x = -mx * sinA + my * cosA
        val y = -mx * sinD * cosA - my * sinD * sinA + mz * cosD
        val z = mx * cosD * cosA + my * cosD * sinA + mz * sinD

        // Penumbral (f1) and Umbral (f2) shadow cone half-angles
        val sinF1 = ((SOLAR_RADIUS_ER + K1_MOON_PENUMBRA_ER) / gDist).coerceIn(-0.999999, 0.999999)
        val cosF1 = sqrt(1.0 - sinF1 * sinF1)
        val tanF1 = sinF1 / cosF1

        val sinF2 = ((SOLAR_RADIUS_ER - K2_MOON_UMBRA_ER) / gDist).coerceIn(-0.999999, 0.999999)
        val cosF2 = sqrt(1.0 - sinF2 * sinF2)
        val tanF2 = sinF2 / cosF2

        val l1 = z * tanF1 + K1_MOON_PENUMBRA_ER / cosF1
        val l2 = z * tanF2 - K2_MOON_UMBRA_ER / cosF2

        val deltaT = deltaTForJdUt(jdTt)
        val jdUt = jdTt - deltaT / SECONDS_PER_DAY
        val gastRad = apparentGreenwichSiderealRad(jdUt, moon.equationOfEquinoxesDeg)
        val muRad = normalizeRad2Pi(gastRad - aRad)

        return BesselianInstant(
            jdTt = jdTt,
            jdUt = jdUt,
            deltaT = deltaT,
            x = x,
            y = y,
            z = z,
            dRad = dRad,
            aRad = aRad,
            muRad = muRad,
            l1 = l1,
            l2 = l2,
            tanF1 = tanF1,
            tanF2 = tanF2,
            sunDistanceAu = sun.distanceAu,
            moonDistanceKm = moon.distanceKm,
            sunRaRad = sunRaRad,
            sunDecRad = sunDecRad,
            moonRaRad = moonRaRad,
            moonDecRad = moonDecRad,
        )
    }

    private fun computeGlobalSolarEclipse(kInt: Int): GlobalSolarEclipse? {
        val jdCenter = approxSyzygyJdTt(kInt.toDouble())

        // 1. Find Greatest Eclipse = minimum of sqrt(x^2 + y^2) over [jdCenter - 0.55, jdCenter + 0.55]
        val jdGe = minimize1D(jdCenter - 0.55, jdCenter + 0.55, coarseSteps = 22) { jd ->
            val b = evaluateBesselian(jd)
            b.x * b.x + b.y * b.y
        }
        val bGe = evaluateBesselian(jdGe)
        val rMin = hypot(bGe.x, bGe.y)
        val gamma = if (bGe.y >= 0.0) rMin else -rMin

        // Oblate Earth silhouette radius in the fundamental plane along the (x, y) axis
        val rho1 = sqrt(1.0 - WGS84_E2 * cos(bGe.dRad) * cos(bGe.dRad))
        val y1 = bGe.y / rho1
        val ellipseNorm = hypot(bGe.x, y1)

        // Closest point on Earth's limb to shadow axis has radius rLimb along (x, y)
        val rLimb = if (ellipseNorm > 1e-12) rMin / ellipseNorm else 1.0
        if (rMin >= rLimb + bGe.l1) return null

        val isCentral = ellipseNorm < 1.0
        var greatestLatDeg: Double
        var greatestLngDeg: Double
        var globalType: SolarEclipseType
        var globalMagnitude: Double
        var globalObscuration: Double
        var centralDurationSec = 0.0
        var pathWidthKm = 0.0

        if (isCentral) {
            val subPoint = shadowAxisSurfacePoint(bGe)!!
            greatestLatDeg = subPoint.latitude
            greatestLngDeg = subPoint.longitude

            val obsGe = evaluateObserverSolar(jdGe, subPoint)
            val l2AtGe = obsGe.l2Local

            // Check central-line endpoints to distinguish Hybrid (annular ends + total middle)
            val centralBounds = findCentralLineInterval(jdGe)
            var minL2 = l2AtGe
            var maxL2 = l2AtGe
            if (centralBounds != null) {
                val (cStart, cEnd) = centralBounds
                val samples = 16
                for (i in 0..samples) {
                    val jd = cStart + (cEnd - cStart) * (i.toDouble() / samples)
                    val b = evaluateBesselian(jd)
                    val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
                    val yy1 = b.y / rho
                    val z1Sq = (1.0 - b.x * b.x - yy1 * yy1).coerceAtLeast(0.0)
                    val zetaApprox = sqrt(z1Sq) * sqrt(1.0 - WGS84_E2 * sin(b.dRad) * sin(b.dRad))
                    val l2Here = b.l2 - zetaApprox * b.tanF2
                    if (l2Here < minL2) minL2 = l2Here
                    if (l2Here > maxL2) maxL2 = l2Here
                }
            }

            globalType = when {
                minL2 < 0.0 && maxL2 > 0.0 -> SolarEclipseType.HYBRID
                l2AtGe < 0.0 -> SolarEclipseType.TOTAL
                else -> SolarEclipseType.ANNULAR
            }

            globalMagnitude = (obsGe.l1Local - obsGe.l2Local) / (obsGe.l1Local + obsGe.l2Local)
            globalObscuration = obsGe.obscuration

            // Exact central duration & path width at Greatest Eclipse sub-shadow point
            val localAtGe = computeLocalSolarEclipseWithBesselian(jdGe, subPoint)
            centralDurationSec = localAtGe.centralDurationSeconds
            pathWidthKm = computePathWidthKm(jdGe, subPoint, obsGe)
        } else {
            // Non-central eclipse: evaluate at Earth's limb point closest to shadow axis (zeta = 0)
            val limbCoords = limbClosestPoint(bGe)
            greatestLatDeg = limbCoords.latitude
            greatestLngDeg = limbCoords.longitude

            val obsLimb = evaluateObserverSolar(jdGe, limbCoords)
            globalType = when {
                obsLimb.m < abs(obsLimb.l2Local) && obsLimb.l2Local < 0.0 -> SolarEclipseType.TOTAL
                obsLimb.m < abs(obsLimb.l2Local) && obsLimb.l2Local >= 0.0 -> SolarEclipseType.ANNULAR
                else -> SolarEclipseType.PARTIAL
            }
            globalMagnitude = obsLimb.magnitude
            globalObscuration = obsLimb.obscuration
        }

        // Global exterior contacts (P1, P4) and umbral exterior contacts (U1, U4)
        val p1Jd = findGlobalContact(jdGe - 0.30, jdGe, isStart = true) { b ->
            val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
            val eNorm = hypot(b.x, b.y / rho)
            val rE = if (eNorm > 1e-12) hypot(b.x, b.y) / eNorm else 1.0
            (rE + b.l1) - hypot(b.x, b.y)
        }
        val p4Jd = findGlobalContact(jdGe, jdGe + 0.30, isStart = false) { b ->
            val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
            val eNorm = hypot(b.x, b.y / rho)
            val rE = if (eNorm > 1e-12) hypot(b.x, b.y) / eNorm else 1.0
            (rE + b.l1) - hypot(b.x, b.y)
        }
        val u1Jd = if (globalType != SolarEclipseType.PARTIAL) {
            findGlobalContact(jdGe - 0.25, jdGe, isStart = true) { b ->
                val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
                val eNorm = hypot(b.x, b.y / rho)
                val rE = if (eNorm > 1e-12) hypot(b.x, b.y) / eNorm else 1.0
                (rE + abs(b.l2)) - hypot(b.x, b.y)
            }
        } else {
            null
        }
        val u4Jd = if (globalType != SolarEclipseType.PARTIAL) {
            findGlobalContact(jdGe, jdGe + 0.25, isStart = false) { b ->
                val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
                val eNorm = hypot(b.x, b.y / rho)
                val rE = if (eNorm > 1e-12) hypot(b.x, b.y) / eNorm else 1.0
                (rE + abs(b.l2)) - hypot(b.x, b.y)
            }
        } else {
            null
        }

        return GlobalSolarEclipse(
            type = globalType,
            greatestEclipseUtc = jdUtToInstant(bGe.jdUt),
            greatestEclipseJdTt = jdGe,
            deltaTSeconds = bGe.deltaT,
            lunationNumber = kInt,
            gamma = gamma,
            magnitude = globalMagnitude,
            obscuration = globalObscuration,
            centralDurationSeconds = centralDurationSec,
            pathWidthKm = pathWidthKm,
            greatestEclipseLatDeg = greatestLatDeg,
            greatestEclipseLngDeg = greatestLngDeg,
            p1Utc = p1Jd?.let { jdTtToInstant(it) },
            u1Utc = u1Jd?.let { jdTtToInstant(it) },
            u4Utc = u4Jd?.let { jdTtToInstant(it) },
            p4Utc = p4Jd?.let { jdTtToInstant(it) },
        )
    }

    private fun computeLocalSolarEclipse(
        global: GlobalSolarEclipse,
        coordinates: Coordinates,
    ): LocalSolarEclipse {
        val local = computeLocalSolarEclipseWithBesselian(global.greatestEclipseJdTt, coordinates)
        return local.copy(global = global)
    }

    private fun computeLocalSolarEclipseWithBesselian(
        jdGe: Double,
        coordinates: Coordinates,
    ): LocalSolarEclipse {
        val dummyGlobal = GlobalSolarEclipse(
            type = SolarEclipseType.NONE,
            greatestEclipseUtc = jdTtToInstant(jdGe),
            greatestEclipseJdTt = jdGe,
            deltaTSeconds = deltaTForJdUt(jdGe),
            lunationNumber = 0,
            gamma = 0.0,
            magnitude = 0.0,
            obscuration = 0.0,
            centralDurationSeconds = 0.0,
            pathWidthKm = 0.0,
            greatestEclipseLatDeg = 0.0,
            greatestEclipseLngDeg = 0.0,
            p1Utc = null,
            u1Utc = null,
            u4Utc = null,
            p4Utc = null,
        )

        // Minimize observer-to-shadow-axis separation m over [jdGe - 0.30, jdGe + 0.30] (~±7.2 h)
        val jdMax = minimize1D(jdGe - 0.30, jdGe + 0.30, coarseSteps = 36) { jd ->
            val snap = evaluateObserverSolar(jd, coordinates)
            // Penalize night-side solutions where observer is on the far side of Earth (zeta < -0.15)
            // only gently so we still detect genuine sunrise/sunset eclipses
            snap.m * snap.m + if (snap.zeta < -0.25) 10.0 else 0.0
        }
        val maxSnap = evaluateObserverSolar(jdMax, coordinates)

        if (maxSnap.phase == SolarEclipsePhase.NONE || maxSnap.zeta < -0.15) {
            return LocalSolarEclipse(
                global = dummyGlobal,
                localType = SolarEclipseType.NONE,
                visibility = LocalVisibility.NONE,
                c1 = null,
                c2 = null,
                maxEclipse = null,
                c3 = null,
                c4 = null,
                maxMagnitude = 0.0,
                maxObscuration = 0.0,
                centralDurationSeconds = 0.0,
                visibleMaxMagnitude = 0.0,
                visibleMaxObscuration = 0.0,
            )
        }

        // Solve C1 & C4: L1(t) - m(t) = 0
        val c1Jd = findLocalSolarContact(jdMax - 0.14, jdMax, isStart = true) { jd ->
            val s = evaluateObserverSolar(jd, coordinates)
            s.l1Local - s.m
        }
        val c4Jd = findLocalSolarContact(jdMax, jdMax + 0.14, isStart = false) { jd ->
            val s = evaluateObserverSolar(jd, coordinates)
            s.l1Local - s.m
        }

        // Solve C2 & C3: |L2(t)| - m(t) = 0 (only if Total or Annular locally)
        val isLocalCentral = maxSnap.phase == SolarEclipsePhase.TOTAL || maxSnap.phase == SolarEclipsePhase.ANNULAR
        val c2Jd = if (isLocalCentral) {
            findLocalSolarContact((c1Jd ?: (jdMax - 0.05)), jdMax, isStart = true) { jd ->
                val s = evaluateObserverSolar(jd, coordinates)
                abs(s.l2Local) - s.m
            }
        } else {
            null
        }
        val c3Jd = if (isLocalCentral) {
            findLocalSolarContact(jdMax, (c4Jd ?: (jdMax + 0.05)), isStart = false) { jd ->
                val s = evaluateObserverSolar(jd, coordinates)
                abs(s.l2Local) - s.m
            }
        } else {
            null
        }

        val c1Contact = c1Jd?.let { buildSolarContact(it, coordinates) }
        val c2Contact = c2Jd?.let { buildSolarContact(it, coordinates) }
        val maxContact = buildSolarContact(jdMax, coordinates)
        val c3Contact = c3Jd?.let { buildSolarContact(it, coordinates) }
        val c4Contact = c4Jd?.let { buildSolarContact(it, coordinates) }

        val centralDurSec = if (c2Jd != null && c3Jd != null && c3Jd > c2Jd) {
            (c3Jd - c2Jd) * SECONDS_PER_DAY
        } else {
            0.0
        }

        // Evaluate actual visible portion above the observer's apparent horizon
        val startJd = c1Jd ?: (jdMax - 0.05)
        val endJd = c4Jd ?: (jdMax + 0.05)
        var anyAbove = maxContact.isAboveHorizon ||
            (c1Contact?.isAboveHorizon == true) ||
            (c4Contact?.isAboveHorizon == true)
        var allAbove = maxContact.isAboveHorizon &&
            (c1Contact?.isAboveHorizon ?: true) &&
            (c4Contact?.isAboveHorizon ?: true)

        var visMaxMag = if (maxContact.isAboveHorizon) maxSnap.magnitude else 0.0
        var visMaxObs = if (maxContact.isAboveHorizon) maxSnap.obscuration else 0.0

        // Sample across [C1, C4] when horizon crossing occurs mid-eclipse
        if (!allAbove && endJd > startJd) {
            val steps = 40
            for (i in 0..steps) {
                val jd = startJd + (endJd - startJd) * (i.toDouble() / steps)
                val s = evaluateObserverSolar(jd, coordinates)
                val sunHorizon = coordinates.sunApparentHorizonAlt(s.bessel.sunDistanceAu)
                val above = s.sunAltitudeDeg >= sunHorizon
                if (above) {
                    anyAbove = true
                    if (s.magnitude > visMaxMag) visMaxMag = s.magnitude
                    if (s.obscuration > visMaxObs) visMaxObs = s.obscuration
                } else {
                    allAbove = false
                }
            }
        }

        val visibility = when {
            !anyAbove -> LocalVisibility.NONE
            allAbove -> LocalVisibility.FULL_VISIBILITY
            else -> LocalVisibility.PARTIAL_VISIBILITY
        }

        val localType = when {
            visibility == LocalVisibility.NONE -> SolarEclipseType.NONE
            maxSnap.phase == SolarEclipsePhase.TOTAL && maxContact.isAboveHorizon -> SolarEclipseType.TOTAL
            maxSnap.phase == SolarEclipsePhase.ANNULAR && maxContact.isAboveHorizon -> SolarEclipseType.ANNULAR
            maxSnap.phase == SolarEclipsePhase.TOTAL && (c2Contact?.isAboveHorizon == true || c3Contact?.isAboveHorizon == true) ->
                SolarEclipseType.TOTAL
            maxSnap.phase == SolarEclipsePhase.ANNULAR && (c2Contact?.isAboveHorizon == true || c3Contact?.isAboveHorizon == true) ->
                SolarEclipseType.ANNULAR
            else -> SolarEclipseType.PARTIAL
        }

        return LocalSolarEclipse(
            global = dummyGlobal,
            localType = localType,
            visibility = visibility,
            c1 = c1Contact,
            c2 = c2Contact,
            maxEclipse = maxContact,
            c3 = c3Contact,
            c4 = c4Contact,
            maxMagnitude = maxSnap.magnitude,
            maxObscuration = maxSnap.obscuration,
            centralDurationSeconds = centralDurSec,
            visibleMaxMagnitude = visMaxMag,
            visibleMaxObscuration = visMaxObs,
        )
    }

    private fun evaluateObserverSolar(
        jdTt: Double,
        coordinates: Coordinates,
    ): ObserverSolarSnapshot {
        val b = evaluateBesselian(jdTt)
        val latRad = Math.toRadians(coordinates.latitude)
        val lngRad = Math.toRadians(coordinates.longitude)
        val elevKm = coordinates.altitude / 1000.0

        val uGeo = atan(WGS84_B_OVER_A * tan(latRad))
        val rhoSinPhiPrime = WGS84_B_OVER_A * sin(uGeo) + (elevKm / EARTH_EQUATORIAL_RADIUS_KM) * sin(latRad)
        val rhoCosPhiPrime = cos(uGeo) + (elevKm / EARTH_EQUATORIAL_RADIUS_KM) * cos(latRad)

        val hRad = b.muRad + lngRad
        val sinH = sin(hRad)
        val cosH = cos(hRad)
        val sinD = sin(b.dRad)
        val cosD = cos(b.dRad)

        val xi = rhoCosPhiPrime * sinH
        val eta = rhoSinPhiPrime * cosD - rhoCosPhiPrime * sinD * cosH
        val zeta = rhoSinPhiPrime * sinD + rhoCosPhiPrime * cosD * cosH

        val u = b.x - xi
        val v = b.y - eta
        val m = hypot(u, v)

        val l1Local = b.l1 - zeta * b.tanF1
        val l2Local = b.l2 - zeta * b.tanF2
        val sunRadiusEr = (l1Local + l2Local) * 0.5
        val moonRadiusEr = (l1Local - l2Local) * 0.5

        val phase = when {
            m >= l1Local -> SolarEclipsePhase.NONE
            m < abs(l2Local) && l2Local < 0.0 -> SolarEclipsePhase.TOTAL
            m < abs(l2Local) && l2Local >= 0.0 -> SolarEclipsePhase.ANNULAR
            else -> SolarEclipsePhase.PARTIAL
        }

        // NASA / Espenak two-branch solar eclipse magnitude formula
        val magnitude = when (phase) {
            SolarEclipsePhase.NONE -> 0.0
            SolarEclipsePhase.PARTIAL -> ((l1Local - m) / (l1Local + l2Local)).coerceAtLeast(0.0)
            SolarEclipsePhase.TOTAL, SolarEclipsePhase.ANNULAR ->
                (l1Local - l2Local) / (l1Local + l2Local)
        }

        val obscuration = circleOverlapFraction(
            targetRadius = sunRadiusEr,
            occulterRadius = moonRadiusEr,
            separation = m,
        )

        // Exact topocentric solar horizontal coordinates & parallactic angle
        val sunH = normalizeSignedPi(b.muRad + b.aRad + lngRad - b.sunRaRad)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val sinSunDec = sin(b.sunDecRad)
        val cosSunDec = cos(b.sunDecRad)

        val sinAlt = (sinLat * sinSunDec + cosLat * cosSunDec * cos(sunH)).coerceIn(-1.0, 1.0)
        val sunAltDeg = Math.toDegrees(asin(sinAlt))
        val sunAzRad = atan2(
            -cosSunDec * sin(sunH),
            sinSunDec * cosLat - cosSunDec * sinLat * cos(sunH),
        )
        val sunAzDeg = ((Math.toDegrees(sunAzRad) % 360.0) + 360.0) % 360.0

        // Position angle of Moon relative to Sun in the fundamental plane (East of North):
        // (u, v) = (x - xi, y - eta) points from observer-projected Sun toward Moon (+u = East, +v = North)
        val paDeg = ((Math.toDegrees(atan2(u, v)) % 360.0) + 360.0) % 360.0
        val parallacticDeg = Math.toDegrees(
            atan2(sin(sunH), tan(latRad) * cosSunDec - sinSunDec * cos(sunH)),
        )
        val zenithAngleDeg = normalizeSigned180(paDeg - parallacticDeg)

        return ObserverSolarSnapshot(
            bessel = b,
            xi = xi,
            eta = eta,
            zeta = zeta,
            u = u,
            v = v,
            m = m,
            l1Local = l1Local,
            l2Local = l2Local,
            sunRadiusEr = sunRadiusEr,
            moonRadiusEr = moonRadiusEr,
            magnitude = magnitude,
            obscuration = obscuration,
            phase = phase,
            sunAltitudeDeg = sunAltDeg,
            sunAzimuthDeg = sunAzDeg,
            positionAngleDeg = paDeg,
            zenithAngleDeg = zenithAngleDeg,
        )
    }

    private fun buildSolarContact(jdTt: Double, coordinates: Coordinates): EclipseContact {
        val snap = evaluateObserverSolar(jdTt, coordinates)
        val sunHorizon = coordinates.sunApparentHorizonAlt(snap.bessel.sunDistanceAu)
        return EclipseContact(
            instantUtc = jdUtToInstant(snap.bessel.jdUt),
            altitudeDeg = snap.sunAltitudeDeg,
            azimuthDeg = snap.sunAzimuthDeg,
            isAboveHorizon = snap.sunAltitudeDeg >= sunHorizon,
        )
    }

    /**
     * Exact intersection of the shadow axis `(x, y)` with the WGS-84 oblate Earth spheroid
     * (Explanatory Supplement / Meeus Ch. 11).
     */
    private fun shadowAxisSurfacePoint(b: BesselianInstant): Coordinates? {
        val sinD = sin(b.dRad)
        val cosD = cos(b.dRad)
        val rho1 = sqrt(1.0 - WGS84_E2 * cosD * cosD)
        val y1 = b.y / rho1
        val z1Sq = 1.0 - b.x * b.x - y1 * y1
        if (z1Sq < 0.0) return null
        val z1 = sqrt(z1Sq)

        val sinD1 = sinD / rho1
        val cosD1 = WGS84_B_OVER_A * cosD / rho1

        val sinPhi1 = (y1 * cosD1 + z1 * sinD1).coerceIn(-1.0, 1.0)
        val cosPhi1CosH = -y1 * sinD1 + z1 * cosD1
        val cosPhi1SinH = b.x
        val cosPhi1 = hypot(cosPhi1CosH, cosPhi1SinH)

        val geodeticLatRad = atan2(sinPhi1, WGS84_B_OVER_A * cosPhi1)
        val hRad = atan2(cosPhi1SinH, cosPhi1CosH)
        val lngDeg = normalizeSigned180(Math.toDegrees(hRad - b.muRad))

        return Coordinates(
            latitude = Math.toDegrees(geodeticLatRad),
            longitude = lngDeg,
        )
    }

    /** Closest point on Earth's silhouette limb (`zeta = 0`) for non-central partial eclipses. */
    private fun limbClosestPoint(b: BesselianInstant): Coordinates {
        val sinD = sin(b.dRad)
        val cosD = cos(b.dRad)
        val rho1 = sqrt(1.0 - WGS84_E2 * cosD * cosD)
        val y1 = b.y / rho1
        val norm = hypot(b.x, y1).coerceAtLeast(1e-12)
        val xiLimb = b.x / norm
        val y1Limb = y1 / norm

        val sinD1 = sinD / rho1
        val cosD1 = WGS84_B_OVER_A * cosD / rho1

        val sinPhi1 = (y1Limb * cosD1).coerceIn(-1.0, 1.0)
        val cosPhi1CosH = -y1Limb * sinD1
        val cosPhi1SinH = xiLimb
        val cosPhi1 = hypot(cosPhi1CosH, cosPhi1SinH)

        val geodeticLatRad = atan2(sinPhi1, WGS84_B_OVER_A * cosPhi1)
        val hRad = atan2(cosPhi1SinH, cosPhi1CosH)
        val lngDeg = normalizeSigned180(Math.toDegrees(hRad - b.muRad))

        return Coordinates(
            latitude = Math.toDegrees(geodeticLatRad),
            longitude = lngDeg,
        )
    }

    private fun computePathWidthKm(
        jdGe: Double,
        subPoint: Coordinates,
        obsGe: ObserverSolarSnapshot,
    ): Double {
        val dtDays = 30.0 / SECONDS_PER_DAY
        val sMinus = evaluateObserverSolar(jdGe - dtDays, subPoint)
        val sPlus = evaluateObserverSolar(jdGe + dtDays, subPoint)
        val du = sPlus.u - sMinus.u
        val dv = sPlus.v - sMinus.v
        val speed = hypot(du, dv)
        if (speed < 1e-12) return 2.0 * abs(obsGe.l2Local) * EARTH_EQUATORIAL_RADIUS_KM

        // Unit vector perpendicular to relative shadow track in fundamental plane
        val px = -dv / speed
        val py = du / speed
        // Approximate surface normal in fundamental plane (oblate correction is <0.3%)
        val nz = obsGe.zeta.coerceAtLeast(0.02)
        val nDotP = obsGe.xi * px + obsGe.eta * py
        val foreshorten = sqrt(1.0 + (nDotP / nz) * (nDotP / nz))
        return 2.0 * abs(obsGe.l2Local) * EARTH_EQUATORIAL_RADIUS_KM * foreshorten
    }

    private fun findCentralLineInterval(jdGe: Double): Pair<Double, Double>? {
        fun margin(b: BesselianInstant): Double {
            val rho = sqrt(1.0 - WGS84_E2 * cos(b.dRad) * cos(b.dRad))
            val y1 = b.y / rho
            return 1.0 - (b.x * b.x + y1 * y1)
        }
        val start = findGlobalContact(jdGe - 0.22, jdGe, isStart = true, ::margin) ?: return null
        val end = findGlobalContact(jdGe, jdGe + 0.22, isStart = false, ::margin) ?: return null
        return start to end
    }

    // --- Core Lunar Eclipse Solver (Danjon Rule / NASA Five Millennium Canon) ---

    private fun evaluateLunarShadow(jdTt: Double): LunarShadowInstant {
        val t = (jdTt - 2_451_545.0) / 36_525.0
        val sun = SolarEphemeris.calculateVsop87dSolarState(t)

        val moonRaw = LunarEphemeris.calculateApparentGeocentric(t)
        val lightTimeDays = moonRaw.distanceKm / SPEED_OF_LIGHT_KM_PER_DAY
        val moon = LunarEphemeris.calculateApparentGeocentric(t - lightTimeDays / 36_525.0)

        val sunRaRad = Math.toRadians(sun.rightAscensionDeg)
        val sunDecRad = sun.declinationRad
        val shadowRaRad = normalizeRad2Pi(sunRaRad + PI)
        val shadowDecRad = -sunDecRad

        val moonRaRad = normalizeRad2Pi(moon.raRad)
        val moonDecRad = moon.decRad

        // Exact spherical angular separation between Moon center & Earth's anti-solar shadow center
        val dRa = normalizeSignedPi(moonRaRad - shadowRaRad)
        val dDec = moonDecRad - shadowDecRad
        val sinHalfSep = hypot(
            sin(dDec * 0.5),
            sqrt(cos(moonDecRad) * cos(shadowDecRad)) * sin(dRa * 0.5),
        ).coerceIn(0.0, 1.0)
        val separationDeg = Math.toDegrees(2.0 * asin(sinHalfSep))

        val sinPiMoon = (EARTH_EQUATORIAL_RADIUS_KM / moon.distanceKm).coerceIn(-1.0, 1.0)
        val piMoonDeg = Math.toDegrees(asin(sinPiMoon))
        val piSunDeg = Math.toDegrees(asin((1.0 / (sun.distanceAu * AU_IN_EARTH_RADII)).coerceIn(-1.0, 1.0)))
        val sdSunDeg = Math.toDegrees(asin((SOLAR_RADIUS_ER / (sun.distanceAu * AU_IN_EARTH_RADII)).coerceIn(-1.0, 1.0)))
        val sdMoonDeg = Math.toDegrees(asin((LUNAR_MEAN_RADIUS_RATIO * sinPiMoon).coerceIn(-1.0, 1.0)))

        // Danjon atmospheric shadow enlargement (Connaissance des Temps / NASA Canon)
        val effectivePiMoonDeg = DANJON_EARTH_SHADOW_FACTOR * piMoonDeg
        val penumbralRadiusDeg = effectivePiMoonDeg + piSunDeg + sdSunDeg
        val umbralRadiusDeg = effectivePiMoonDeg + piSunDeg - sdSunDeg

        val penumbralMag = (penumbralRadiusDeg + sdMoonDeg - separationDeg) / (2.0 * sdMoonDeg)
        val umbralMag = (umbralRadiusDeg + sdMoonDeg - separationDeg) / (2.0 * sdMoonDeg)

        val gammaMag = separationDeg / piMoonDeg
        val signedGamma = if (moonDecRad >= shadowDecRad) gammaMag else -gammaMag

        val deltaT = deltaTForJdUt(jdTt)
        val jdUt = jdTt - deltaT / SECONDS_PER_DAY

        return LunarShadowInstant(
            jdTt = jdTt,
            jdUt = jdUt,
            deltaT = deltaT,
            separationDeg = separationDeg,
            signedGamma = signedGamma,
            penumbralRadiusDeg = penumbralRadiusDeg,
            umbralRadiusDeg = umbralRadiusDeg,
            moonSemiDiameterDeg = sdMoonDeg,
            moonHorizontalParallaxDeg = piMoonDeg,
            penumbralMagnitude = penumbralMag,
            umbralMagnitude = umbralMag,
            moonDistanceKm = moon.distanceKm,
            moonRaRad = moonRaRad,
            moonDecRad = moonDecRad,
            shadowRaRad = shadowRaRad,
            shadowDecRad = shadowDecRad,
            eqOfEquinoxesDeg = moon.equationOfEquinoxesDeg,
        )
    }

    private fun computeGlobalLunarEclipse(kHalf: Double): GlobalLunarEclipse? {
        val jdCenter = approxSyzygyJdTt(kHalf)

        val jdGe = minimize1D(jdCenter - 0.55, jdCenter + 0.55, coarseSteps = 22) { jd ->
            val s = evaluateLunarShadow(jd)
            s.separationDeg * s.separationDeg
        }
        val ge = evaluateLunarShadow(jdGe)
        if (ge.penumbralMagnitude <= 0.0) return null

        val type = when {
            ge.umbralMagnitude >= 1.0 -> LunarEclipseType.TOTAL
            ge.umbralMagnitude > 0.0 -> LunarEclipseType.PARTIAL
            else -> LunarEclipseType.PENUMBRAL
        }

        val p1Jd = findLunarContact(jdGe - 0.25, jdGe, isStart = true) { s -> s.penumbralMagnitude }
            ?: return null
        val p4Jd = findLunarContact(jdGe, jdGe + 0.25, isStart = false) { s -> s.penumbralMagnitude }
            ?: return null

        val u1Jd = if (ge.umbralMagnitude > 0.0) {
            findLunarContact(p1Jd, jdGe, isStart = true) { s -> s.umbralMagnitude }
        } else {
            null
        }
        val u4Jd = if (ge.umbralMagnitude > 0.0) {
            findLunarContact(jdGe, p4Jd, isStart = false) { s -> s.umbralMagnitude }
        } else {
            null
        }
        val u2Jd = if (ge.umbralMagnitude >= 1.0) {
            findLunarContact(u1Jd ?: p1Jd, jdGe, isStart = true) { s -> s.umbralMagnitude - 1.0 }
        } else {
            null
        }
        val u3Jd = if (ge.umbralMagnitude >= 1.0) {
            findLunarContact(jdGe, u4Jd ?: p4Jd, isStart = false) { s -> s.umbralMagnitude - 1.0 }
        } else {
            null
        }

        val penDurSec = (p4Jd - p1Jd) * SECONDS_PER_DAY
        val umbDurSec = if (u1Jd != null && u4Jd != null) (u4Jd - u1Jd) * SECONDS_PER_DAY else 0.0
        val totDurSec = if (u2Jd != null && u3Jd != null) (u3Jd - u2Jd) * SECONDS_PER_DAY else 0.0

        return GlobalLunarEclipse(
            type = type,
            greatestEclipseUtc = jdUtToInstant(ge.jdUt),
            greatestEclipseJdTt = jdGe,
            deltaTSeconds = ge.deltaT,
            lunationNumber = floor(kHalf).toInt(),
            gamma = ge.signedGamma,
            penumbralMagnitude = ge.penumbralMagnitude,
            umbralMagnitude = ge.umbralMagnitude,
            penumbralRadiusDeg = ge.penumbralRadiusDeg,
            umbralRadiusDeg = ge.umbralRadiusDeg,
            axisSeparationDeg = ge.separationDeg,
            penumbralDurationSeconds = penDurSec,
            umbralDurationSeconds = umbDurSec,
            totalDurationSeconds = totDurSec,
            p1Utc = jdTtToInstant(p1Jd),
            u1Utc = u1Jd?.let { jdTtToInstant(it) },
            u2Utc = u2Jd?.let { jdTtToInstant(it) },
            u3Utc = u3Jd?.let { jdTtToInstant(it) },
            u4Utc = u4Jd?.let { jdTtToInstant(it) },
            p4Utc = jdTtToInstant(p4Jd),
        )
    }

    private fun computeLocalLunarEclipse(
        global: GlobalLunarEclipse,
        coordinates: Coordinates,
    ): LocalLunarEclipse {
        fun buildContact(instantUtc: Instant): EclipseContact {
            val jdUt = instantToJdUt(instantUtc)
            val jdTt = jdUt + deltaTForJdUt(jdUt) / SECONDS_PER_DAY
            val snap = evaluateLunarShadow(jdTt)
            val (alt, az, _) = topocentricMoonHorizontalAndParallactic(snap, coordinates)
            val moonHorizon = coordinates.moonApparentHorizonAlt(snap.moonDistanceKm)
            return EclipseContact(
                instantUtc = instantUtc,
                altitudeDeg = alt,
                azimuthDeg = az,
                isAboveHorizon = alt >= moonHorizon,
            )
        }

        val p1 = buildContact(global.p1Utc)
        val u1 = global.u1Utc?.let(::buildContact)
        val u2 = global.u2Utc?.let(::buildContact)
        val max = buildContact(global.greatestEclipseUtc)
        val u3 = global.u3Utc?.let(::buildContact)
        val u4 = global.u4Utc?.let(::buildContact)
        val p4 = buildContact(global.p4Utc)

        val p1JdTt = instantToJdUt(global.p1Utc) + global.deltaTSeconds / SECONDS_PER_DAY
        val p4JdTt = instantToJdUt(global.p4Utc) + global.deltaTSeconds / SECONDS_PER_DAY

        var anyAbove = p1.isAboveHorizon || max.isAboveHorizon || p4.isAboveHorizon
        var allAbove = p1.isAboveHorizon && max.isAboveHorizon && p4.isAboveHorizon
        var visMaxUmb = if (max.isAboveHorizon) global.umbralMagnitude else Double.NEGATIVE_INFINITY
        var visMaxPen = if (max.isAboveHorizon) global.penumbralMagnitude else 0.0

        if (!allAbove) {
            val steps = 40
            for (i in 0..steps) {
                val jdTt = p1JdTt + (p4JdTt - p1JdTt) * (i.toDouble() / steps)
                val snap = evaluateLunarShadow(jdTt)
                val (alt, _, _) = topocentricMoonHorizontalAndParallactic(snap, coordinates)
                val moonHorizon = coordinates.moonApparentHorizonAlt(snap.moonDistanceKm)
                if (alt >= moonHorizon) {
                    anyAbove = true
                    if (snap.umbralMagnitude > visMaxUmb) visMaxUmb = snap.umbralMagnitude
                    if (snap.penumbralMagnitude > visMaxPen) visMaxPen = snap.penumbralMagnitude
                } else {
                    allAbove = false
                }
            }
        }

        val visibility = when {
            !anyAbove -> LocalVisibility.NONE
            allAbove -> LocalVisibility.FULL_VISIBILITY
            else -> LocalVisibility.PARTIAL_VISIBILITY
        }
        val visibleType = when {
            !anyAbove -> LunarEclipseType.NONE
            visMaxUmb >= 1.0 -> LunarEclipseType.TOTAL
            visMaxUmb > 0.0 -> LunarEclipseType.PARTIAL
            visMaxPen > 0.0 -> LunarEclipseType.PENUMBRAL
            else -> LunarEclipseType.NONE
        }

        return LocalLunarEclipse(
            global = global,
            visibility = visibility,
            p1 = p1,
            u1 = u1,
            u2 = u2,
            maxEclipse = max,
            u3 = u3,
            u4 = u4,
            p4 = p4,
            visibleType = visibleType,
            visibleMaxUmbralMagnitude = if (anyAbove && visMaxUmb.isFinite()) visMaxUmb else 0.0,
            visibleMaxPenumbralMagnitude = if (anyAbove) visMaxPen else 0.0,
        )
    }

    // --- Numerical Solvers (Golden Section + Bracketed Bisection) ---

    private fun minimize1D(
        start: Double,
        end: Double,
        coarseSteps: Int,
        fn: (Double) -> Double,
    ): Double {
        val step = (end - start) / coarseSteps
        var bestIdx = 0
        var bestVal = Double.POSITIVE_INFINITY
        for (i in 0..coarseSteps) {
            val x = start + i * step
            val v = fn(x)
            if (v < bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        var a = (start + (bestIdx - 1) * step).coerceAtLeast(start)
        var b = (start + (bestIdx + 1) * step).coerceAtMost(end)
        var c = b - (b - a) * INV_PHI
        var d = a + (b - a) * INV_PHI
        var fc = fn(c)
        var fd = fn(d)
        // 42 golden-section iterations narrow a 0.05-day bracket to ~8×10^-11 days (< 10 µs)
        repeat(42) {
            if (fc < fd) {
                b = d
                d = c
                fd = fc
                c = b - (b - a) * INV_PHI
                fc = fn(c)
            } else {
                a = c
                c = d
                fc = fd
                d = a + (b - a) * INV_PHI
                fd = fn(d)
            }
        }
        return (a + b) * 0.5
    }

    private fun findGlobalContact(
        startJd: Double,
        endJd: Double,
        isStart: Boolean,
        signedMargin: (BesselianInstant) -> Double,
    ): Double? = findBracketedRoot(startJd, endJd, coarseSteps = 20, isStart = isStart) { jd ->
        signedMargin(evaluateBesselian(jd))
    }

    private fun findLocalSolarContact(
        startJd: Double,
        endJd: Double,
        isStart: Boolean,
        signedMargin: (Double) -> Double,
    ): Double? = findBracketedRoot(startJd, endJd, coarseSteps = 20, isStart = isStart, signedMargin = signedMargin)

    private fun findLunarContact(
        startJd: Double,
        endJd: Double,
        isStart: Boolean,
        signedMargin: (LunarShadowInstant) -> Double,
    ): Double? = findBracketedRoot(startJd, endJd, coarseSteps = 18, isStart = isStart) { jd ->
        signedMargin(evaluateLunarShadow(jd))
    }

    /**
     * Finds the root of a unimodal `signedMargin` curve (positive inside the eclipse phase,
     * negative outside) on `[startJd, endJd]`, refining to `< 0.05 s` via bisection.
     */
    private fun findBracketedRoot(
        startJd: Double,
        endJd: Double,
        coarseSteps: Int,
        isStart: Boolean,
        signedMargin: (Double) -> Double,
    ): Double? {
        if (endJd <= startJd) return null
        val step = (endJd - startJd) / coarseSteps
        var prevX = startJd
        var prevV = signedMargin(prevX)
        var bracketLo = Double.NaN
        var bracketHi = Double.NaN

        for (i in 1..coarseSteps) {
            val x = startJd + i * step
            val v = signedMargin(x)
            val crossed = if (isStart) (prevV <= 0.0 && v >= 0.0) else (prevV >= 0.0 && v <= 0.0)
            if (crossed) {
                bracketLo = prevX
                bracketHi = x
                if (!isStart) break // take first exit after max; for start, last entry before max
            }
            prevX = x
            prevV = v
        }
        if (bracketLo.isNaN()) return null

        var lo = bracketLo
        var hi = bracketHi
        repeat(32) {
            val mid = (lo + hi) * 0.5
            val vm = signedMargin(mid)
            if (isStart) {
                if (vm >= 0.0) hi = mid else lo = mid
            } else {
                if (vm >= 0.0) lo = mid else hi = mid
            }
        }
        return (lo + hi) * 0.5
    }

    // --- Shared Geometry & Time Helpers ---

    /**
     * Exact area overlap fraction (`0.0..1.0`) of an occulter circle of radius [occulterRadius]
     * covering a target circle of radius [targetRadius] at center-to-center distance [separation].
     */
    internal fun circleOverlapFraction(
        targetRadius: Double,
        occulterRadius: Double,
        separation: Double,
    ): Double {
        if (targetRadius <= 0.0 || occulterRadius <= 0.0) return 0.0
        if (separation >= targetRadius + occulterRadius) return 0.0
        if (separation <= abs(occulterRadius - targetRadius)) {
            return if (occulterRadius >= targetRadius) {
                1.0
            } else {
                val r = occulterRadius / targetRadius
                (r * r).coerceIn(0.0, 1.0)
            }
        }
        val r1 = targetRadius
        val r2 = occulterRadius
        val d = separation
        val cosAlpha = ((r1 * r1 + d * d - r2 * r2) / (2.0 * r1 * d)).coerceIn(-1.0, 1.0)
        val cosBeta = ((r2 * r2 + d * d - r1 * r1) / (2.0 * r2 * d)).coerceIn(-1.0, 1.0)
        val alpha = acos(cosAlpha)
        val beta = acos(cosBeta)
        val overlapArea = r1 * r1 * alpha + r2 * r2 * beta - r1 * d * sin(alpha)
        return (overlapArea / (PI * r1 * r1)).coerceIn(0.0, 1.0)
    }

    private fun classifyLunarPhase(penumbralMag: Double, umbralMag: Double): LunarEclipsePhase = when {
        umbralMag >= 1.0 -> LunarEclipsePhase.TOTAL
        umbralMag > 0.0 -> LunarEclipsePhase.PARTIAL
        penumbralMag > 0.0 -> LunarEclipsePhase.PENUMBRAL
        else -> LunarEclipsePhase.NONE
    }

    /**
     * Perceptual solar sky dimming factor (`0.0` normal daylight .. `1.0` deep totality).
     * Human vision responds logarithmically: dimming is barely noticeable below ~75% obscuration
     * and plunges steeply across 90% → 99% → 100% totality.
     */
    internal fun computeSolarSkyDimming(obscuration: Double, phase: SolarEclipsePhase): Double {
        if (phase == SolarEclipsePhase.TOTAL) return 1.0
        val o = obscuration.coerceIn(0.0, 1.0)
        if (o <= 0.50) return 0.0
        val norm = ((o - 0.50) / 0.50).coerceIn(0.0, 1.0)
        // Steep cubic-quartic ramp matching perceptual daylight drop during deep partial/annular
        return (norm * norm * norm * 0.88).coerceIn(0.0, 0.92)
    }

    /**
     * Coppery-red Blood Moon intensity (`0.0` normal Moon .. `1.0` deep totality).
     */
    internal fun computeBloodMoonIntensity(umbralMag: Double, umbralObscuration: Double): Double {
        if (umbralMag <= 0.0) return 0.0
        if (umbralMag >= 1.0) return 1.0
        // Subtle copper glow builds as the Moon immerses deeply (>70%) into Earth's umbra
        val deepT = ((umbralObscuration - 0.55) / 0.45).coerceIn(0.0, 1.0)
        return (deepT * deepT * 0.90).coerceIn(0.0, 0.95)
    }

    private fun topocentricMoonHorizontalAndParallactic(
        snap: LunarShadowInstant,
        coordinates: Coordinates,
    ): Triple<Double, Double, Double> {
        val latRad = Math.toRadians(coordinates.latitude)
        val lngRad = Math.toRadians(coordinates.longitude)
        val elevKm = coordinates.altitude / 1000.0

        val gastRad = apparentGreenwichSiderealRad(snap.jdUt, snap.eqOfEquinoxesDeg)
        val hRad = gastRad + lngRad - snap.moonRaRad

        val sinPi = (EARTH_EQUATORIAL_RADIUS_KM / snap.moonDistanceKm).coerceIn(-1.0, 1.0)
        val uGeo = atan(WGS84_B_OVER_A * tan(latRad))
        val rhoSinPhiPrime = WGS84_B_OVER_A * sin(uGeo) + (elevKm / EARTH_EQUATORIAL_RADIUS_KM) * sin(latRad)
        val rhoCosPhiPrime = cos(uGeo) + (elevKm / EARTH_EQUATORIAL_RADIUS_KM) * cos(latRad)

        val deltaRaNum = -rhoCosPhiPrime * sinPi * sin(hRad)
        val deltaRaDen = cos(snap.moonDecRad) - rhoCosPhiPrime * sinPi * cos(hRad)
        val deltaRa = atan2(deltaRaNum, deltaRaDen)
        val topoH = hRad - deltaRa
        val topoDec = atan2((sin(snap.moonDecRad) - rhoSinPhiPrime * sinPi) * cos(deltaRa), deltaRaDen)

        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val sinAlt = (sinLat * sin(topoDec) + cosLat * cos(topoDec) * cos(topoH)).coerceIn(-1.0, 1.0)
        val altDeg = Math.toDegrees(asin(sinAlt))

        val azRad = atan2(
            -cos(topoDec) * sin(topoH),
            sin(topoDec) * cosLat - cos(topoDec) * sinLat * cos(topoH),
        )
        val azDeg = ((Math.toDegrees(azRad) % 360.0) + 360.0) % 360.0

        val parallacticDeg = Math.toDegrees(
            atan2(sin(topoH), tan(latRad) * cos(topoDec) - sin(topoDec) * cos(topoH)),
        )
        return Triple(altDeg, azDeg, parallacticDeg)
    }

    private fun positionAngleDeg(
        fromRaRad: Double,
        fromDecRad: Double,
        toRaRad: Double,
        toDecRad: Double,
    ): Double {
        val dRa = toRaRad - fromRaRad
        val y = sin(dRa) * cos(toDecRad)
        val x = cos(fromDecRad) * sin(toDecRad) - sin(fromDecRad) * cos(toDecRad) * cos(dRa)
        return ((Math.toDegrees(atan2(y, x)) % 360.0) + 360.0) % 360.0
    }

    private fun apparentGreenwichSiderealRad(jdUt: Double, eqOfEquinoxesDeg: Double): Double {
        val t = (jdUt - 2_451_545.0) / 36_525.0
        val gmstDeg = 280.46061837 +
            360.98564736629 * (jdUt - 2_451_545.0) +
            0.000387933 * t * t -
            (t * t * t) / 38_710_000.0
        val gastDeg = ((gmstDeg + eqOfEquinoxesDeg) % 360.0 + 360.0) % 360.0
        return Math.toRadians(gastDeg)
    }

    private fun eventWindowUtc(event: LocalEclipseEvent): Pair<Instant, Instant> = when (event) {
        is LocalEclipseEvent.Solar -> {
            val d = event.details
            val start = d.c1?.instantUtc ?: d.global.p1Utc ?: d.global.greatestEclipseUtc.minusSeconds(10_800)
            val end = d.c4?.instantUtc ?: d.global.p4Utc ?: d.global.greatestEclipseUtc.plusSeconds(10_800)
            start to end
        }
        is LocalEclipseEvent.Lunar -> event.details.global.p1Utc to event.details.global.p4Utc
    }

    private fun instantToJdUt(instant: Instant): Double =
        JD_UNIX_EPOCH + instant.toEpochMilli() / MILLIS_PER_DAY

    private fun jdUtToInstant(jdUt: Double): Instant =
        Instant.ofEpochMilli(round((jdUt - JD_UNIX_EPOCH) * MILLIS_PER_DAY).toLong())

    private fun jdTtToInstant(jdTt: Double): Instant {
        val deltaT = deltaTForJdUt(jdTt)
        return jdUtToInstant(jdTt - deltaT / SECONDS_PER_DAY)
    }

    private fun deltaTForJdUt(jdUt: Double): Double {
        val zdt = jdUtToInstant(jdUt).atZone(ZoneOffset.UTC)
        return calculateDeltaT(zdt.year, zdt.monthValue)
    }

    private fun normalizeRad2Pi(rad: Double): Double {
        val twoPi = 2.0 * PI
        return ((rad % twoPi) + twoPi) % twoPi
    }

    private fun normalizeSignedPi(rad: Double): Double {
        var r = normalizeRad2Pi(rad)
        if (r > PI) r -= 2.0 * PI
        return r
    }

    private fun normalizeSigned180(deg: Double): Double {
        var d = ((deg % 360.0) + 360.0) % 360.0
        if (d > 180.0) d -= 360.0
        return d
    }
}
