package dev.mugla.poseidon.core

import dev.mugla.poseidon.core.ai.BriefInput
import dev.mugla.poseidon.core.ai.LocalBriefSynthesizer
import dev.mugla.poseidon.core.astronomy.AstronomyDay
import dev.mugla.poseidon.core.engine.ConsensusEngine
import dev.mugla.poseidon.core.model.ConfidenceLevel
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.HistoricalWeatherDay
import dev.mugla.poseidon.core.model.MultiSourceBundle
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.model.RichHourlyPoint
import dev.mugla.poseidon.core.model.SourceDailySummary
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.WeatherSourceID
import dev.mugla.poseidon.core.network.ForecastFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreUnitTests {

    @Test
    fun localAstronomyComputesValidMenteseSunriseSunset() {
        val nov22 = TimeFormat.parseLocalIsoDate("2026-11-22")!!
        val astro = AstronomyDay.local(nov22)
        assertNotNull(astro.sunrise)
        assertNotNull(astro.sunset)
        val rise = AstronomyDay.parseMinutes(astro.sunrise)!!
        val set = AstronomyDay.parseMinutes(astro.sunset)!!
        assertTrue("Sunrise expected between 06:00 and 09:00, was ${astro.sunrise}", rise in 360..540)
        assertTrue("Sunset expected between 16:30 and 19:30, was ${astro.sunset}", set in 990..1170)
        assertNotNull(astro.phaseTurkishName)
    }

    @Test
    fun forecastFeedParsesValidPoseidonRows() {
        val sampleJson = """
            [
              {"date": "2026-11-22T12:00:00.000Z", "data": "14.5, 3.2, 180, 2, 0, 0, 1018.4"},
              {"date": "2026-11-22T15:00:00.000Z", "data": "11.2, 4.1, 210, 6, 0, 1.4, 1016.8"}
            ]
        """.trimIndent()
        val pts = ForecastFeed.points(sampleJson)
        assertEquals(2, pts.size)
        assertEquals(ForecastCondition.CLEAR, pts[0].condition)
        assertEquals(ForecastCondition.RAIN, pts[1].condition)
        assertEquals(1.4, pts[1].rain, 0.001)
    }

    @Test
    fun consensusEngineSynthesizesAndScoresSources() {
        val today = TimeFormat.parseLocalIsoDate("2026-11-25")!!
        val yesterday = TimeFormat.addDays(today, -1)
        val prevDay = TimeFormat.addDays(today, -2)

        val editions = listOf(
            MultiSourceEdition(
                savedAtMillis = prevDay,
                dailyBySource = mapOf(
                    WeatherSourceID.ECMWF to listOf(
                        SourceDailySummary(WeatherSourceID.ECMWF, yesterday, 8.0, 16.0, 0.0, 10, false, ForecastCondition.CLEAR, "Açık", null)
                    ),
                    WeatherSourceID.GFS to listOf(
                        SourceDailySummary(WeatherSourceID.GFS, yesterday, 4.0, 20.0, 5.0, 70, true, ForecastCondition.RAIN, "Yağmur", null)
                    )
                )
            )
        )
        val historical = listOf(
            HistoricalWeatherDay(TimeFormat.format(yesterday, "yyyy-MM-dd", english = true), 8.2, 15.8, 0.0)
        )
        val scores = ConsensusEngine.scoreSources(editions, historical, emptyMap())
        val ecmwfScore = scores.first { it.source == WeatherSourceID.ECMWF }
        val gfsScore = scores.first { it.source == WeatherSourceID.GFS }
        assertTrue("ECMWF should outrank GFS when closer to truth", ecmwfScore.dynamicWeight > gfsScore.dynamicWeight)

        val hourly = (0..11).map { h ->
            RichHourlyPoint(
                timeMillis = TimeFormat.atLocalTime(today, 9 + h),
                temperature = 14.0 + (h % 4),
                feelsLike = 13.5 + (h % 4),
                humidity = 52.0,
                dewPoint = 6.0,
                pressure = 1017.0,
                windSpeed = 3.0,
                windGusts = 4.5,
                windDirection = 225.0,
                rainMM = 0.0,
                snowMM = 0.0,
                precipProbability = 10,
                cloudCover = 20.0,
                uvIndex = 3.0,
                visibilityKm = 16.0,
                condition = ForecastCondition.PARTLY_CLOUDY,
                isDaylight = true
            )
        }
        val bundle = MultiSourceBundle(
            fetchedAtMillis = TimeFormat.atLocalTime(today, 10),
            richHourly = hourly,
            dailyBySource = mapOf(
                WeatherSourceID.ECMWF to listOf(
                    SourceDailySummary(WeatherSourceID.ECMWF, today, 7.0, 17.0, 0.0, 10, false, ForecastCondition.PARTLY_CLOUDY, "Parçalı bulutlu")
                ),
                WeatherSourceID.POSEIDON to listOf(
                    SourceDailySummary(WeatherSourceID.POSEIDON, today, 7.5, 16.5, 0.0, 5, false, ForecastCondition.CLEAR, "0 mm", slots = 8)
                )
            )
        )
        val snap = ConsensusEngine.synthesize(bundle, scores, nowMillis = TimeFormat.atLocalTime(today, 10))
        assertNotNull(snap)
        assertEquals(ConfidenceLevel.HIGH, snap!!.days.first().confidence)

        val briefInput = BriefInput.fromConsensus(snap, nowMillis = TimeFormat.atLocalTime(today, 10))
        val brief = LocalBriefSynthesizer.synthesize(briefInput)
        assertTrue(brief.headline!!.isNotBlank())
        assertTrue(brief.daily.isNotBlank())
        assertTrue(brief.weekly.isNotBlank())
        assertTrue(brief.comparison.isNotBlank())
    }
}
