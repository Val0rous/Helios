package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.R
import com.ephemeris.helios.data.WeatherApiClient
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ExposureAndWeatherTest {

    private val rome = Coordinates(
        latitude = 41.9028,
        longitude = 12.4964,
        altitude = 21.0,
        locationName = "Rome",
        timezoneId = "Europe/Rome",
    )

    private val summerNoon = ZonedDateTime.of(2026, 6, 21, 13, 0, 0, 0, ZoneId.of("Europe/Rome"))
    private val summerAfternoon = ZonedDateTime.of(2026, 6, 21, 15, 0, 0, 0, ZoneId.of("Europe/Rome"))
    private val midnight = ZonedDateTime.of(2026, 6, 21, 1, 0, 0, 0, ZoneId.of("Europe/Rome"))

    @Test
    fun burnTimeRespectsSkinTypeSpfAndClouds() {
        val type1Bare = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_I,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
        )
        val type5Bare = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_V,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
        )
        val type1Spf30 = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_I,
            spf = SpfOption.SPF_30,
            activity = OutdoorActivity.SUNBATHING,
        )
        val type1Cloudy = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions(cloudCoverPercent = 85, cloudType = CloudType.LOW_THICK),
            skinType = FitzpatrickSkinType.TYPE_I,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
        )

        val type1BareMin = requireNotNull(type1Bare.unprotectedMinutes)
        val type5BareMin = requireNotNull(type5Bare.unprotectedMinutes)
        val type1Spf30Min = requireNotNull(type1Spf30.protectedMinutes)
        val type1CloudyMin = requireNotNull(type1Cloudy.unprotectedMinutes)

        assertTrue(type1BareMin < type5BareMin)
        assertTrue(type1Spf30Min > type1BareMin)
        assertTrue(type1CloudyMin > type1BareMin)
    }

    @Test
    fun burnTimeAtNightReportsNoBurn() {
        val res = ExposureEngine.calculateBurnTime(
            startTime = midnight,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_I,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.EVERYDAY,
        )
        assertTrue(res.unprotectedNoBurnToday)
        assertTrue(res.protectedNoBurnToday)
        assertNull(res.unprotectedMinutes)
    }

    @Test
    fun coverageAddsClothingAndAccessories() {
        val swimBare = ExposureEngine.calculateCoverage(ClothingCoverage.SWIMWEAR, emptySet())
        val fullGeared = ExposureEngine.calculateCoverage(
            ClothingCoverage.FULL_COVER,
            setOf(ProtectionAccessory.HAT, ProtectionAccessory.GLOVES, ProtectionAccessory.NECK_GAITER, ProtectionAccessory.LIP_BALM, ProtectionAccessory.SUNGLASSES),
        )
        assertTrue(fullGeared.coveredPercent > swimBare.coveredPercent)
        assertEquals(100, swimBare.coveredPercent + swimBare.exposedPercent)
        assertEquals(100, fullGeared.coveredPercent + fullGeared.exposedPercent)
        assertTrue(fullGeared.stillExposedZones.isEmpty())
    }

    @Test
    fun activityAdviceNeverDiscouragesGoingOutside() {
        val forbiddenPhrases = listOf("don't go outside", "stay indoors", "avoid going outside", "stay inside")
        for (activity in OutdoorActivity.entries) {
            val advice = ExposureEngine.buildActivityAdvice(
                activity = activity,
                currentUvIndex = 12.0,
                altitudeMeters = 2000.0,
                conditions = AtmosphericConditions(groundSurface = GroundSurface.SNOW),
                clothing = ClothingCoverage.SWIMWEAR,
                accessories = emptySet(),
                spf = SpfOption.NONE,
            )
            val allText = (listOf(advice.headline) + advice.tips).joinToString(" ").lowercase()
            for (phrase in forbiddenPhrases) {
                assertFalse("Advice for $activity should not contain '$phrase'", allText.contains(phrase))
            }
            assertTrue(advice.tips.isNotEmpty())
        }
    }

    @Test
    fun sunbathingFixedSchedulePreservesOrderCountAndInterval() {
        val customOrder = listOf(
            SunbathingPosition.BACK_REVERSED,
            SunbathingPosition.FRONT_PRIMARY,
        )
        val schedule = ExposureEngine.buildSunbathingSchedule(
            mode = RotationTimerMode.FIXED,
            orderedPositions = customOrder,
            alignment = HorizontalSunAlignment.SIDEWAYS,
            fixedMinutesPerSegment = 20,
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.SPF_15,
        )
        assertEquals(2, schedule.segments.size)
        assertEquals(SunbathingPosition.BACK_REVERSED, schedule.segments[0].position)
        assertEquals(SunbathingPosition.FRONT_PRIMARY, schedule.segments[1].position)
        assertEquals(1200, schedule.segments[0].durationSeconds)
        assertEquals(1200, schedule.segments[1].durationSeconds)
        assertEquals(2400, schedule.totalDurationSeconds)
    }

    @Test
    fun sunbathingDynamicScheduleExtendsDurationAsAfternoonUvDrops() {
        val positions = listOf(
            SunbathingPosition.FRONT_PRIMARY,
            SunbathingPosition.BACK_PRIMARY,
            SunbathingPosition.FRONT_REVERSED,
            SunbathingPosition.BACK_REVERSED,
        )
        val schedule = ExposureEngine.buildSunbathingSchedule(
            mode = RotationTimerMode.DYNAMIC_UV,
            orderedPositions = positions,
            alignment = HorizontalSunAlignment.INLINE,
            fixedMinutesPerSegment = 20,
            startTime = summerAfternoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
        )
        assertEquals(4, schedule.segments.size)
        // As UV falls in the afternoon, later same-side segment should require >= duration for equal dose
        assertTrue(schedule.segments[2].durationSeconds >= schedule.segments[0].durationSeconds)
        assertTrue(schedule.segments[3].durationSeconds >= schedule.segments[1].durationSeconds)
    }

    @Test
    fun weatherApiParserMapsSnapshotAndPreservesGroundSurface() {
        val baseEpoch = 1_782_000_000L
        val hoursJson = (0 until 10).joinToString(",") { i ->
            val t = baseEpoch + i * 3600L
            """
            {
              "time_epoch": $t,
              "temp_c": ${24.0 + i * 0.5},
              "temp_f": ${75.2 + i * 0.9},
              "is_day": 1,
              "condition": { "text": "Partly cloudy", "code": 1003 },
              "wind_kph": 12.0,
              "wind_mph": 7.5,
              "humidity": 55,
              "cloud": ${20 + i * 5},
              "chance_of_rain": ${if (i == 3) 40 else 0},
              "chance_of_snow": 0,
              "precip_mm": 0.0,
              "uv": ${6.0 + i * 0.2}
            }
            """.trimIndent()
        }
        val sampleJson = """
        {
          "location": { "name": "Rome", "tz_id": "Europe/Rome" },
          "current": {
            "last_updated_epoch": $baseEpoch,
            "temp_c": 26.5,
            "temp_f": 79.7,
            "feelslike_c": 27.0,
            "feelslike_f": 80.6,
            "is_day": 1,
            "condition": { "text": "Partly cloudy", "code": 1003 },
            "wind_kph": 14.0,
            "wind_mph": 8.7,
            "wind_dir": "SW",
            "pressure_mb": 1015.0,
            "precip_mm": 0.0,
            "humidity": 48,
            "cloud": 40,
            "vis_km": 10.0,
            "uv": 7.0
          },
          "forecast": {
            "forecastday": [
              { "hour": [ $hoursJson ] }
            ]
          }
        }
        """.trimIndent()

        val snapshot = WeatherApiClient.parseForecastJson(
            rawJson = sampleJson,
            latitude = rome.latitude,
            longitude = rome.longitude,
            fetchedAtEpochMs = baseEpoch * 1000L,
        )

        assertEquals("Rome", snapshot.locationName)
        assertEquals(40, snapshot.current.cloudCoverPercent)
        val nextSix = snapshot.nextHours(count = 6, nowEpochSec = baseEpoch + 600L)
        assertEquals(6, nextSix.size)
        assertEquals(baseEpoch, nextSix.first().timeEpochSec)

        val atmospheric = snapshot.toAtmosphericConditions(groundSurface = GroundSurface.BEACH)
        assertEquals(40, atmospheric.cloudCoverPercent)
        assertEquals(GroundSurface.BEACH, atmospheric.groundSurface)
        assertEquals(CloudType.MID_MODERATE, atmospheric.cloudType)
    }

    @Test
    fun weatherApiIconMappingCoversDayNightAndConditions() {
        assertEquals(R.drawable.ic_weather_clear_day, WeatherApiClient.iconResForCondition(1000, isDay = true, cloudCoverPercent = 0))
        assertEquals(R.drawable.ic_weather_clear_night, WeatherApiClient.iconResForCondition(1000, isDay = false, cloudCoverPercent = 0))
        assertEquals(R.drawable.ic_weather_partly_cloudy_day, WeatherApiClient.iconResForCondition(1003, isDay = true, cloudCoverPercent = 40))
        assertEquals(R.drawable.ic_weather_partly_cloudy_night, WeatherApiClient.iconResForCondition(1003, isDay = false, cloudCoverPercent = 40))
        assertEquals(R.drawable.ic_weather_overcast_day, WeatherApiClient.iconResForCondition(1006, isDay = true, cloudCoverPercent = 75))
        assertEquals(R.drawable.ic_weather_overcast_night, WeatherApiClient.iconResForCondition(1006, isDay = false, cloudCoverPercent = 75))
        assertEquals(R.drawable.ic_weather_overcast, WeatherApiClient.iconResForCondition(1009, isDay = true, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_mist, WeatherApiClient.iconResForCondition(1030, isDay = true, cloudCoverPercent = 90))
        assertEquals(R.drawable.ic_weather_fog_day, WeatherApiClient.iconResForCondition(1135, isDay = true, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_fog_night, WeatherApiClient.iconResForCondition(1147, isDay = false, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_drizzle, WeatherApiClient.iconResForCondition(1153, isDay = true, cloudCoverPercent = 85))
        assertEquals(R.drawable.ic_weather_partly_cloudy_day_rain, WeatherApiClient.iconResForCondition(1063, isDay = true, cloudCoverPercent = 50))
        assertEquals(R.drawable.ic_weather_partly_cloudy_night_rain, WeatherApiClient.iconResForCondition(1240, isDay = false, cloudCoverPercent = 50))
        assertEquals(R.drawable.ic_weather_rain, WeatherApiClient.iconResForCondition(1189, isDay = true, cloudCoverPercent = 90))
        assertEquals(R.drawable.ic_weather_extreme_rain, WeatherApiClient.iconResForCondition(1195, isDay = true, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_partly_cloudy_day_snow, WeatherApiClient.iconResForCondition(1066, isDay = true, cloudCoverPercent = 50))
        assertEquals(R.drawable.ic_weather_snow, WeatherApiClient.iconResForCondition(1219, isDay = false, cloudCoverPercent = 90))
        assertEquals(R.drawable.ic_weather_extreme_snow, WeatherApiClient.iconResForCondition(1117, isDay = true, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_sleet, WeatherApiClient.iconResForCondition(1204, isDay = true, cloudCoverPercent = 90))
        assertEquals(R.drawable.ic_weather_hail, WeatherApiClient.iconResForCondition(1237, isDay = true, cloudCoverPercent = 90))
        assertEquals(R.drawable.ic_weather_thunderstorms_day, WeatherApiClient.iconResForCondition(1087, isDay = true, cloudCoverPercent = 70))
        assertEquals(R.drawable.ic_weather_thunderstorms_night, WeatherApiClient.iconResForCondition(1087, isDay = false, cloudCoverPercent = 70))
        assertEquals(R.drawable.ic_weather_thunderstorms_day_rain, WeatherApiClient.iconResForCondition(1273, isDay = true, cloudCoverPercent = 80))
        assertEquals(R.drawable.ic_weather_thunderstorms_night_rain, WeatherApiClient.iconResForCondition(1273, isDay = false, cloudCoverPercent = 80))
        assertEquals(R.drawable.ic_weather_thunderstorms_extreme_rain, WeatherApiClient.iconResForCondition(1276, isDay = true, cloudCoverPercent = 100))
        assertEquals(R.drawable.ic_weather_thunderstorms_day_snow, WeatherApiClient.iconResForCondition(1279, isDay = true, cloudCoverPercent = 80))
        assertEquals(R.drawable.ic_weather_thunderstorms_extreme_snow, WeatherApiClient.iconResForCondition(1282, isDay = false, cloudCoverPercent = 100))
        // Fallback when condition code is unknown
        assertEquals(R.drawable.ic_weather_mostly_clear_day, WeatherApiClient.iconResForCondition(9999, isDay = true, cloudCoverPercent = 15))
        assertEquals(R.drawable.ic_weather_mostly_clear_night, WeatherApiClient.iconResForCondition(9999, isDay = false, cloudCoverPercent = 15))
    }

    @Test
    fun vitaminDSynthesisScalesWithExposureSkinSpfAndGoal() {
        val base1000 = ExposureEngine.calculateVitaminD(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_II,
            spf = SpfOption.NONE,
            exposedPercent = 45,
            goalIu = 1000,
        )
        val higherGoal4000 = ExposureEngine.calculateVitaminD(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_II,
            spf = SpfOption.NONE,
            exposedPercent = 45,
            goalIu = 4000,
        )
        val darkerSkin = ExposureEngine.calculateVitaminD(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_V,
            spf = SpfOption.NONE,
            exposedPercent = 45,
            goalIu = 1000,
        )
        val moreCovered = ExposureEngine.calculateVitaminD(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_II,
            spf = SpfOption.NONE,
            exposedPercent = 12,
            goalIu = 1000,
        )
        val withSpf30 = ExposureEngine.calculateVitaminD(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_II,
            spf = SpfOption.SPF_30,
            exposedPercent = 45,
            goalIu = 1000,
        )

        assertTrue(base1000.isUvbSufficientNow)
        val baseMin = requireNotNull(base1000.minutesToGoal)
        val goal4000Min = requireNotNull(higherGoal4000.minutesToGoal)
        val darkerMin = requireNotNull(darkerSkin.minutesToGoal)
        val coveredMin = requireNotNull(moreCovered.minutesToGoal)
        val spf30Min = requireNotNull(withSpf30.minutesToGoal)

        assertTrue(baseMin in 1..20)
        assertTrue(goal4000Min > baseMin)
        assertTrue(darkerMin > baseMin)
        assertTrue(coveredMin > baseMin)
        assertTrue(spf30Min > baseMin)
        assertTrue(base1000.iuIn30Min > base1000.iuIn15Min)
    }

    @Test
    fun vitaminDAtNightIsZeroAndPresetsSpan400To5000() {
        val nightVitD = ExposureEngine.calculateVitaminD(
            startTime = midnight,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            exposedPercent = 45,
            goalIu = 1000,
        )
        assertFalse(nightVitD.isUvbSufficientNow)
        assertEquals(0.0, nightVitD.currentRateIuPerMin, 1e-6)
        assertEquals(0, nightVitD.iuIn15Min)

        assertEquals(400, VitaminDGoalPreset.entries.first().iu)
        assertEquals(5000, VitaminDGoalPreset.entries.last().iu)
        assertEquals(VitaminDGoalPreset.OPTIMAL_2000, VitaminDGoalPreset.nearestFor(2100))

        val durationYield = ExposureEngine.estimateVitaminDForDuration(
            startTime = summerNoon,
            durationMinutes = 20,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            exposedPercent = 45,
        )
        assertTrue(durationYield > 500)
    }

    @Test
    fun burnTimeDoesNotInvertAroundTwelveDegreesSunAltitude() {
        // Late November in Rome: early morning (< 12° alt) has UVI < 0.5 and must report Low UV,
        // while solar noon (~26° alt) has active UV (> 0.5) and must NOT report Low UV.
        val novEarlyMorning = ZonedDateTime.of(2026, 11, 29, 8, 15, 0, 0, ZoneId.of("Europe/Rome"))
        val novNoon = ZonedDateTime.of(2026, 11, 29, 12, 0, 0, 0, ZoneId.of("Europe/Rome"))

        val morningPos = SolarEphemeris.calculatePosition(novEarlyMorning, rome)
        val noonPos = SolarEphemeris.calculatePosition(novNoon, rome)
        assertTrue("Expected morning alt < 12°, was ${morningPos.altitude}", morningPos.altitude in 3.0..12.0)
        assertTrue("Expected noon alt > 20°, was ${noonPos.altitude}", noonPos.altitude > 20.0)

        val morningBurn = ExposureEngine.calculateBurnTime(
            startTime = novEarlyMorning,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.EVERYDAY,
        )
        val noonBurn = ExposureEngine.calculateBurnTime(
            startTime = novNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.EVERYDAY,
        )

        assertTrue("Low sun (<12°) should be classified as low UV now", morningBurn.isLowUvNow)
        assertNull("Low sun (<12°) should not report an all-day burn time", morningBurn.protectedMinutes)
        assertFalse("Solar noon (>20°) must never be classified as low UV now", noonBurn.isLowUvNow)
        assertTrue("Solar noon should provide instantaneous burn reference", (noonBurn.instantaneousProtectedMinutes ?: 0) > 0)

        // Same check in summer with SPF 30: early morning low sun (<12°) vs midday (>60°)
        val summerEarly = ZonedDateTime.of(2026, 6, 21, 6, 30, 0, 0, ZoneId.of("Europe/Rome"))
        val summerEarlyBurn = ExposureEngine.calculateBurnTime(
            startTime = summerEarly,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.SPF_30,
            activity = OutdoorActivity.SUNBATHING,
        )
        val summerNoonSpf30 = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.SPF_30,
            activity = OutdoorActivity.SUNBATHING,
        )
        assertTrue(summerEarlyBurn.isLowUvNow)
        assertNull(summerEarlyBurn.protectedMinutes)
        assertFalse(summerNoonSpf30.isLowUvNow)
        assertTrue("Summer noon with SPF 30 should have realistic burn time", (summerNoonSpf30.protectedMinutes ?: 0) in 60..300)
    }

    @Test
    fun burnFormulaMatchesCieMedAndRealisticSpfScaling() {
        // Exact WHO/CIE: 1 UVI = 1.5 J/(min·m²), Type III MED = 350 J/m² -> at UVI 10: 350 / 15 = 23.33 min
        val type3AtUvi10 = requireNotNull(
            ExposureEngine.instantaneousBurnMinutes(10.0, FitzpatrickSkinType.TYPE_III, SpfOption.NONE)
        )
        assertEquals(350.0 / 15.0, type3AtUvi10, 1e-6)

        // Real-world SPF^0.55 scaling: SPF 30 -> ~6.49x (between 5x and 8x, much safer than lab 30x)
        assertTrue(SpfOption.SPF_30.effectiveFactor in 5.5..7.5)
        assertTrue(SpfOption.SPF_50.effectiveFactor in 7.5..10.0)
        assertNull(ExposureEngine.instantaneousBurnMinutes(0.3, FitzpatrickSkinType.TYPE_I))
    }

    @Test
    fun tanningWindowRespectsFitzpatrickSkinTypes() {
        val type1 = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_I,
            spf = SpfOption.NONE,
        )
        assertFalse(type1.isAdvisable)
        assertEquals(TanningSuitability.NOT_ADVISABLE, type1.suitability)
        assertNull(type1.minMinutes)
        assertNull(type1.optimalMinutes)
        assertFalse(type1.note.lowercase().contains("don't go outside"))

        val type2 = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_II,
            spf = SpfOption.NONE,
        )
        val type3 = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
        )
        val type3Burn = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
        )

        assertTrue(type2.isAdvisable)
        assertEquals(TanningSuitability.NARROW_MARGIN, type2.suitability)
        assertTrue(type3.isAdvisable)
        assertEquals(4, type3.tiers.size)
        val min3 = requireNotNull(type3.minMinutes)
        val opt3 = requireNotNull(type3.optimalMinutes)
        val elev3 = requireNotNull(type3.elevatedMinutes)
        val max3 = requireNotNull(type3.maxMinutes)
        val burn3 = requireNotNull(type3Burn.protectedMinutes)
        assertEquals(45, type3.minMedPercent)
        assertEquals(55, type3.optimalMedPercent)
        assertEquals(75, type3.elevatedMedPercent)
        assertEquals(100, type3.maxMedPercent)
        assertEquals("55–74%", type3.tiers[1].percentRangeLabel)
        assertTrue(
            "Expected min ($min3) < optimal ($opt3) < elevated ($elev3) < max ($max3) <= burn+2 ($burn3)",
            min3 < opt3 && opt3 < elev3 && elev3 < max3 && kotlin.math.abs(max3 - burn3) <= 2,
        )

        // Evaluate planned per-side exposure duration against contiguous tier ranges (Type IV: Optimal = 50..69%)
        val type4Optimal = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 20,
            plannedPerSideMedPercent = 62.0,
        )
        assertEquals(TanningTier.OPTIMAL, type4Optimal.activeTier)
        assertEquals(62, type4Optimal.plannedMedPercent)
        assertEquals("50–69%", type4Optimal.tiers[1].percentRangeLabel)

        val type4Below = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 10,
            plannedPerSideMedPercent = 28.0,
        )
        assertEquals(TanningTier.BELOW_MIN, type4Below.activeTier)

        val type4Over = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 45,
            plannedPerSideMedPercent = 115.0,
        )
        assertEquals(TanningTier.OVER_MAX, type4Over.activeTier)

        // Low UV at midnight reports isUvTooLowNow = true and 0% MED
        val midnightTan = ExposureEngine.calculateTanningWindow(
            startTime = midnight,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 20,
        )
        assertTrue(midnightTan.isUvTooLowNow)
        assertEquals(0, midnightTan.plannedMedPercent)
        assertNull(midnightTan.activeTier)
    }

    @Test
    fun dynamicUvHonorsMinimumWindowAndLengthensWithLowerUv() {
        val positions = listOf(
            SunbathingPosition.FRONT_PRIMARY,
            SunbathingPosition.BACK_PRIMARY,
            SunbathingPosition.FRONT_REVERSED,
            SunbathingPosition.BACK_REVERSED,
        )
        val min20 = ExposureEngine.buildSunbathingSchedule(
            mode = RotationTimerMode.DYNAMIC_UV,
            orderedPositions = positions,
            alignment = HorizontalSunAlignment.INLINE,
            fixedMinutesPerSegment = 20,
            startTime = summerAfternoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
        )
        val min10 = ExposureEngine.buildSunbathingSchedule(
            mode = RotationTimerMode.DYNAMIC_UV,
            orderedPositions = positions,
            alignment = HorizontalSunAlignment.INLINE,
            fixedMinutesPerSegment = 10,
            startTime = summerAfternoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
        )

        assertTrue("Every segment must be >= 20m minimum", min20.segments.all { it.durationSeconds >= 20 * 60 })
        assertTrue("Later lower-UV segments should lengthen past initial segment",
            min20.segments.last().durationSeconds > min20.segments.first().durationSeconds)
        assertTrue("Larger minimum window should produce longer total schedule",
            min20.totalDurationSeconds > min10.totalDurationSeconds)

        // Vitamin D µg formatting check
        assertEquals("10 µg", VitaminDGoalPreset.NHS_400.mcgLabel)
        assertEquals("37.5 µg", VitaminDGoalPreset.ENDOCRINE_1500.mcgLabel)
        assertEquals("125 µg", VitaminDGoalPreset.REPLETION_5000.mcgLabel)
    }

    @Test
    fun sunbathingScheduleInsertsBreaksAndSerializationPreservesOrder() {
        val customOrder = listOf(
            SunbathingPosition.BACK_REVERSED,
            SunbathingPosition.FRONT_PRIMARY,
            SunbathingPosition.BACK_PRIMARY,
        )
        val serialized = SunbathingPosition.serializeList(customOrder)
        assertEquals(customOrder, SunbathingPosition.parseList(serialized))
        assertTrue(SunbathingPosition.parseList("").isEmpty())

        val withBreaks = ExposureEngine.buildSunbathingSchedule(
            mode = RotationTimerMode.FIXED,
            orderedPositions = customOrder,
            alignment = HorizontalSunAlignment.INLINE,
            fixedMinutesPerSegment = 15,
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            breakAfterEachMinutes = 4,
        )
        // 3 positions + 2 breaks between them = 5 segments
        assertEquals(5, withBreaks.segments.size)
        assertFalse(withBreaks.segments[0].isBreak)
        assertTrue(withBreaks.segments[1].isBreak)
        assertEquals(240, withBreaks.segments[1].durationSeconds)
        assertNull(withBreaks.segments[1].position)
        assertFalse(withBreaks.segments[2].isBreak)
        assertTrue(withBreaks.segments[3].isBreak)
        assertFalse(withBreaks.segments[4].isBreak)
        assertEquals(45 * 60, withBreaks.exposureDurationSeconds)
        assertEquals((45 + 8) * 60, withBreaks.totalDurationSeconds)
    }

    @Test
    fun customMedMultiplierScalesBurnTimeAndPreservesVitaminDRate() {
        val half = requireNotNull(
            ExposureEngine.instantaneousBurnMinutes(10.0, FitzpatrickSkinType.TYPE_III, SpfOption.NONE, medMultiplier = 0.5)
        )
        val standard = requireNotNull(
            ExposureEngine.instantaneousBurnMinutes(10.0, FitzpatrickSkinType.TYPE_III, SpfOption.NONE, medMultiplier = 1.0)
        )
        val maximal = requireNotNull(
            ExposureEngine.instantaneousBurnMinutes(10.0, FitzpatrickSkinType.TYPE_III, SpfOption.NONE, medMultiplier = 2.0)
        )
        val beyond = requireNotNull(
            ExposureEngine.instantaneousBurnMinutes(10.0, FitzpatrickSkinType.TYPE_III, SpfOption.NONE, medMultiplier = 3.5)
        )

        assertEquals(standard * 0.5, half, 1e-6)
        assertEquals(standard * 2.0, maximal, 1e-6)
        assertEquals(standard * 3.5, beyond, 1e-6)

        val burnHalf = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
            medMultiplier = 0.5,
        )
        val burnStd = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
            medMultiplier = 1.0,
        )
        val burnMax = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
            medMultiplier = 2.0,
        )
        val burnBeyond = ExposureEngine.calculateBurnTime(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_III,
            spf = SpfOption.NONE,
            activity = OutdoorActivity.SUNBATHING,
            medMultiplier = 3.25,
        )

        val mHalf = requireNotNull(burnHalf.protectedMinutes)
        val mStd = requireNotNull(burnStd.protectedMinutes)
        val mMax = requireNotNull(burnMax.protectedMinutes)
        val mBeyond = requireNotNull(burnBeyond.protectedMinutes)
        assertTrue("Expected 0.5x ($mHalf) < 1.0x ($mStd) < 2.0x ($mMax) < 3.25x ($mBeyond)",
            mHalf < mStd && mStd < mMax && mMax < mBeyond)
        assertEquals(700.0, burnMax.targetMedJoulesPerSqM, 1e-6)
        assertEquals("2.0×", ExposureEngine.formatMedMultiplier(2.0))
        assertEquals("3.25×", ExposureEngine.formatMedMultiplier(3.25))

        // Modified MED also serves as the default MED baseline for Tanning Window & Sunbathing Schedule
        val tanStd = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 20,
            medMultiplier = 1.0,
        )
        val tanAcclimated = ExposureEngine.calculateTanningWindow(
            startTime = summerNoon,
            coordinates = rome,
            conditions = AtmosphericConditions.DEFAULT,
            skinType = FitzpatrickSkinType.TYPE_IV,
            spf = SpfOption.NONE,
            plannedPerSideMinutes = 20,
            medMultiplier = 2.0,
        )
        assertTrue(
            "Expected 2.0x MED tanning window (${tanAcclimated.optimalMinutes}m) > 1.0x (${tanStd.optimalMinutes}m)",
            requireNotNull(tanAcclimated.optimalMinutes) > requireNotNull(tanStd.optimalMinutes),
        )
        assertTrue(
            "Expected same 20m exposure to be lower % of acclimated 2.0x MED",
            requireNotNull(tanAcclimated.plannedMedPercent) < requireNotNull(tanStd.plannedMedPercent),
        )

        assertEquals(MedDoseTier.SUB, MedDoseTier.forMultiplier(0.5))
        assertEquals(MedDoseTier.MINIMAL, MedDoseTier.forMultiplier(1.0))
        assertEquals(MedDoseTier.MODERATE, MedDoseTier.forMultiplier(1.5))
        assertEquals(MedDoseTier.MAXIMAL, MedDoseTier.forMultiplier(2.0))
        assertEquals(MedDoseTier.EXTREME, MedDoseTier.forMultiplier(2.5))
        assertTrue(MedDoseTier.isAboveTanningCapacity(FitzpatrickSkinType.TYPE_I, 1.8))
        assertTrue(!MedDoseTier.isAboveTanningCapacity(FitzpatrickSkinType.TYPE_IV, 2.5))
        assertTrue(MedDoseTier.isAboveTanningCapacity(FitzpatrickSkinType.TYPE_IV, 3.2))
        assertTrue(MedDoseTier.tanningCorrespondence(FitzpatrickSkinType.TYPE_I, 1.8).lowercase().contains("cannot tan"))
        assertTrue(MedDoseTier.tanningCorrespondence(FitzpatrickSkinType.TYPE_IV, 1.8).lowercase().contains("moderate tan"))
    }

    @Test
    fun customSpfSupportsLessCommonValuesAndCapsAbove50As50Plus() {
        val spf6 = SpfOption.fromValue(6)
        val spf10 = SpfOption.fromValue(10)
        val spf20 = SpfOption.fromValue(20)
        val spf25 = SpfOption.fromValue(25)
        val spf50 = SpfOption.SPF_50
        val spf50Plus = SpfOption.SPF_50_PLUS

        assertEquals("SPF 6", spf6.label)
        assertEquals("SPF 20", spf20.label)
        assertEquals("SPF 50+", spf50Plus.label)
        assertNull(SpfOption.exactPresetFor(spf20))
        assertEquals(SpfOption.SPF_30, SpfOption.exactPresetFor(SpfOption.fromValue(30)))

        // SPF 70, 80, 100 normalize to SPF 50+ (same ~98-99% UVB blocking)
        assertEquals(spf50Plus, SpfOption.fromValue(70))
        assertEquals(spf50Plus, SpfOption.fromValue(100))
        assertEquals(SpfOption.MAX_SPF, SpfOption.sliderValues.last())

        // Monotonic scaling across uncommon values up to 50+
        assertTrue(
            SpfOption.NONE.effectiveFactor < spf6.effectiveFactor &&
                spf6.effectiveFactor < spf10.effectiveFactor &&
                spf10.effectiveFactor < spf20.effectiveFactor &&
                spf20.effectiveFactor < spf25.effectiveFactor &&
                spf25.effectiveFactor < spf50.effectiveFactor &&
                spf50.effectiveFactor < spf50Plus.effectiveFactor,
        )

        // Nearest slider snapping including jump across the 50..50+ gap
        assertEquals(6, SpfOption.nearestSliderValue(6.2f))
        assertEquals(20, SpfOption.nearestSliderValue(19f))
        assertEquals(50, SpfOption.nearestSliderValue(54f))
        assertEquals(60, SpfOption.nearestSliderValue(56f))

        // Lower bounds
        assertEquals(0, SpfOption.fromValue(-5).spfValue)
        assertEquals(0, SpfOption.fromValue(1).spfValue)
    }
}
