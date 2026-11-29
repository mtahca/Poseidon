package dev.mugla.poseidon.core.engine

import dev.mugla.poseidon.core.model.ConfidenceLevel
import dev.mugla.poseidon.core.model.ConsensusDay
import dev.mugla.poseidon.core.model.ConsensusSnapshot
import dev.mugla.poseidon.core.model.CurrentConditions
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.ForecastPoint
import dev.mugla.poseidon.core.model.HistoricalWeatherDay
import dev.mugla.poseidon.core.model.MultiSourceBundle
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.model.ObservedDayRecord
import dev.mugla.poseidon.core.model.PressureTrend
import dev.mugla.poseidon.core.model.RichHourlyPoint
import dev.mugla.poseidon.core.model.SourceAccuracyScore
import dev.mugla.poseidon.core.model.SourceDailySummary
import dev.mugla.poseidon.core.model.SourceHourlySample
import dev.mugla.poseidon.core.model.StationReading
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.WeatherSourceID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ConsensusEngine {

    /**
     * Evaluate rolling 30-day accuracy for each source against realized Menteşe weather.
     */
    fun scoreSources(
        editions: List<MultiSourceEdition>,
        historical: List<HistoricalWeatherDay>,
        observed: Map<String, ObservedDayRecord>
    ): List<SourceAccuracyScore> {
        data class Truth(val low: Double, val high: Double, val rain: Double)
        val truth = HashMap<String, Truth>()
        for (h in historical) {
            truth[h.date] = Truth(h.lowC, h.highC, h.totalPrecipitationMM)
        }
        for ((key, obs) in observed) {
            if (obs.sampleCount >= 4) {
                truth[key] = Truth(obs.minTemp, obs.maxTemp, obs.maxRainMM)
            }
        }

        data class LeadForecast(val savedAtMillis: Long, val summary: SourceDailySummary)
        val latestLeadForecast = HashMap<WeatherSourceID, HashMap<String, LeadForecast>>()

        for (edition in editions) {
            val savedDay = TimeFormat.startOfDayMillis(edition.savedAtMillis)
            for ((source, list) in edition.dailyBySource) {
                for (item in list) {
                    val targetDay = TimeFormat.startOfDayMillis(item.dayMillis)
                    val leadDays = TimeFormat.dayDifference(savedDay, targetDay)
                    if (leadDays !in 1L..3L) continue
                    if (source == WeatherSourceID.POSEIDON && (item.slots ?: 8) < 6) continue
                    val key = TimeFormat.format(targetDay, "yyyy-MM-dd", english = true)
                    if (key !in truth) continue
                    val perSource = latestLeadForecast.getOrPut(source) { HashMap() }
                    val existing = perSource[key]
                    if (existing != null && existing.savedAtMillis > edition.savedAtMillis) continue
                    perSource[key] = LeadForecast(edition.savedAtMillis, item)
                }
            }
        }

        data class RawScore(
            val source: WeatherSourceID,
            val samples: Int,
            val mae: Double?,
            val lowBias: Double,
            val highBias: Double,
            val rainHit: Double?,
            val rawWeight: Double
        )

        val rawScores = mutableListOf<RawScore>()
        for (source in WeatherSourceID.entries) {
            val matches = latestLeadForecast[source].orEmpty()
            if (matches.isEmpty()) {
                rawScores.add(RawScore(source, 0, null, 0.0, 0.0, null, source.baseWeight))
                continue
            }

            val absErrors = mutableListOf<Double>()
            val lowDiffs = mutableListOf<Double>()
            val highDiffs = mutableListOf<Double>()
            var rainChecks = 0
            var rainHits = 0

            for ((key, pair) in matches) {
                val actual = truth[key] ?: continue
                val pred = pair.summary
                absErrors.add((abs(pred.low - actual.low) + abs(pred.high - actual.high)) / 2.0)
                lowDiffs.add(pred.low - actual.low)
                highDiffs.add(pred.high - actual.high)

                pred.rain?.let { predRain ->
                    rainChecks += 1
                    val actualWet = actual.rain >= 0.4
                    if (predRain == actualWet) rainHits += 1
                }
            }

            val count = absErrors.size
            val mae = absErrors.sum() / max(1, count)
            val lowBias = lowDiffs.sum() / max(1, count)
            val highBias = highDiffs.sum() / max(1, count)
            val rainHit = if (rainChecks > 0) rainHits.toDouble() / rainChecks else null

            val empiricalTemp = 2.0 / max(0.75, mae)
            val empiricalRain = rainHit?.let { 0.7 + 0.6 * it } ?: 1.0
            val empirical = empiricalTemp * empiricalRain
            val alpha = min(1.0, count / 14.0)
            val blendedWeight = source.baseWeight * (1.0 - alpha) + empirical * alpha

            rawScores.add(
                RawScore(
                    source = source,
                    samples = count,
                    mae = mae,
                    lowBias = lowBias,
                    highBias = highBias,
                    rainHit = rainHit,
                    rawWeight = max(0.35, blendedWeight)
                )
            )
        }

        val totalWeight = max(0.001, rawScores.sumOf { it.rawWeight })
        return rawScores.map { item ->
            SourceAccuracyScore(
                source = item.source,
                sampleDays = item.samples,
                tempMAE = item.mae,
                lowBias = item.lowBias,
                highBias = item.highBias,
                rainHitRate = item.rainHit,
                dynamicWeight = item.rawWeight / totalWeight
            )
        }.sortedByDescending { it.dynamicWeight }
    }

    /**
     * Synthesize a complete Menteşe consensus forecast from all available sources.
     */
    fun synthesize(
        bundle: MultiSourceBundle,
        scores: List<SourceAccuracyScore>,
        nowMillis: Long = System.currentTimeMillis()
    ): ConsensusSnapshot? {
        val weightMap = scores.associateBy { it.source }
        val activeSources = WeatherSourceID.entries.filter { !bundle.dailyBySource[it].isNullOrEmpty() }

        val hourly = buildBlendedHourly(bundle, weightMap)
        if (hourly.isEmpty() && bundle.poseidonPoints.isEmpty()) return null

        val todayStart = TimeFormat.startOfDayMillis(nowMillis)
        val candidateDates = (0L until 10L).map { TimeFormat.addDays(todayStart, it) }

        val consensusDays = mutableListOf<ConsensusDay>()

        for (date in candidateDates) {
            val daySources = LinkedHashMap<WeatherSourceID, SourceDailySummary>()
            for (source in WeatherSourceID.entries) {
                val match = bundle.dailyBySource[source]?.firstOrNull { TimeFormat.isSameDay(it.dayMillis, date) }
                if (match != null) daySources[source] = match
            }
            val dayHours = hourly.filter { TimeFormat.isSameDay(it.timeMillis, date) }
            if (daySources.isEmpty() && dayHours.isEmpty()) continue

            val poseidonSlots = daySources[WeatherSourceID.POSEIDON]?.slots ?: 0

            var lowNum = 0.0
            var lowDen = 0.0
            var highNum = 0.0
            var highDen = 0.0
            val lowSamples = mutableListOf<Double>()
            val highSamples = mutableListOf<Double>()

            var rainNum = 0.0
            var rainDen = 0.0
            var wetVotes = 0.0
            var totalRainVotes = 0.0
            val explicitProbs = mutableListOf<Int>()
            val conditionVotes = HashMap<ForecastCondition, Double>()

            for ((source, item) in daySources) {
                val score = weightMap[source]
                var w = score?.dynamicWeight ?: (source.baseWeight / 8.0)

                if (source == WeatherSourceID.POSEIDON && (item.slots ?: 8) < 7) {
                    w *= 0.35
                }

                val lowCorr = if ((score?.sampleDays ?: 0) >= 5) {
                    ((score?.lowBias ?: 0.0) * 0.35).coerceIn(-2.0, 2.0)
                } else 0.0
                val highCorr = if ((score?.sampleDays ?: 0) >= 5) {
                    ((score?.highBias ?: 0.0) * 0.35).coerceIn(-2.0, 2.0)
                } else 0.0

                val adjLow = item.low - lowCorr
                val adjHigh = max(adjLow, item.high - highCorr)

                lowNum += adjLow * w
                lowDen += w
                highNum += adjHigh * w
                highDen += w
                lowSamples.add(adjLow)
                highSamples.add(adjHigh)

                item.rainMM?.let { mm ->
                    rainNum += mm * w
                    rainDen += w
                }
                item.rain?.let { wet ->
                    totalRainVotes += w
                    if (wet) wetVotes += w
                }
                item.precipProbability?.let { explicitProbs.add(it) }
                item.condition?.let { cond ->
                    conditionVotes[cond] = (conditionVotes[cond] ?: 0.0) + w
                }
            }

            val finalLow = if (lowDen > 0) lowNum / lowDen else (dayHours.minOfOrNull { it.temperature } ?: 10.0)
            val finalHigh = max(
                finalLow,
                if (highDen > 0) highNum / highDen else (dayHours.maxOfOrNull { it.temperature } ?: 15.0)
            )
            val finalRainMM = if (rainDen > 0) rainNum / rainDen else dayHours.sumOf { it.rainMM }

            val voteProb = if (totalRainVotes > 0) ((wetVotes / totalRainVotes) * 100.0).roundToInt() else null
            val avgExplicit = if (explicitProbs.isEmpty()) null else explicitProbs.sum() / explicitProbs.size
            val hourlyMaxProb = dayHours.maxOfOrNull { it.precipProbability }
            val combinedProb = when {
                voteProb != null && avgExplicit != null -> (voteProb * 0.55 + avgExplicit * 0.45).roundToInt()
                voteProb != null -> voteProb
                avgExplicit != null -> avgExplicit
                hourlyMaxProb != null -> hourlyMaxProb
                else -> if (finalRainMM >= 0.4) 65 else 5
            }

            val lowSpread = (lowSamples.maxOrNull() ?: finalLow) - (lowSamples.minOrNull() ?: finalLow)
            val highSpread = (highSamples.maxOrNull() ?: finalHigh) - (highSamples.minOrNull() ?: finalHigh)
            val avgSpread = (lowSpread + highSpread) / 2.0
            val rainDisagreement = (voteProb in 25..75) && totalRainVotes > 0

            val confidence = when {
                daySources.size <= 1 -> ConfidenceLevel.MEDIUM
                avgSpread <= 2.2 && !rainDisagreement -> ConfidenceLevel.HIGH
                avgSpread <= 4.0 -> ConfidenceLevel.MEDIUM
                else -> ConfidenceLevel.LOW
            }

            val dominantCondition = if (finalRainMM >= 0.5 || combinedProb >= 50) {
                conditionVotes.filter { it.key.isWet }.maxByOrNull { it.value }?.key
                    ?: dayHours.firstOrNull { it.condition.isWet }?.condition
                    ?: ForecastCondition.RAIN
            } else {
                conditionVotes.maxByOrNull { it.value }?.key
                    ?: dayHours.firstOrNull { TimeFormat.hourOfDay(it.timeMillis) == 12 }?.condition
                    ?: dayHours.firstOrNull()?.condition
                    ?: ForecastCondition.PARTLY_CLOUDY
            }

            consensusDays.add(
                ConsensusDay(
                    dayMillis = date,
                    low = finalLow,
                    high = finalHigh,
                    rainMM = max(0.0, finalRainMM),
                    precipProbability = combinedProb.coerceIn(0, 100),
                    condition = dominantCondition,
                    confidence = confidence,
                    tempSpread = avgSpread,
                    sources = daySources,
                    hourly = dayHours,
                    poseidonSlots = poseidonSlots
                )
            )
        }

        val current = buildCurrentConditions(hourly, bundle.officialStation, nowMillis)

        return ConsensusSnapshot(
            generatedAtMillis = bundle.fetchedAtMillis,
            current = current,
            days = consensusDays,
            hourly = hourly,
            scores = scores,
            activeSources = activeSources,
            officialStation = bundle.officialStation,
            pwsStation = bundle.pwsStation,
            airQuality = bundle.airQuality,
            poseidonPoints = bundle.poseidonPoints,
            sourceReadAt = bundle.sourceReadAt,
            bundle = bundle
        )
    }

    private fun buildBlendedHourly(
        bundle: MultiSourceBundle,
        weightMap: Map<WeatherSourceID, SourceAccuracyScore>
    ): List<RichHourlyPoint> {
        val baseGrid = if (bundle.richHourly.isNotEmpty()) {
            bundle.richHourly
        } else {
            hourlyFromPoseidonOnly(bundle.poseidonPoints)
        }
        if (baseGrid.isEmpty()) return emptyList()

        val indexed = HashMap<WeatherSourceID, HashMap<Long, SourceHourlySample>>()
        for ((source, samples) in bundle.hourlyBySource) {
            val map = HashMap<Long, SourceHourlySample>()
            for (s in samples) {
                val bucket = Math.round(s.timeMillis / 3_600_000.0)
                map[bucket] = s
            }
            indexed[source] = map
        }

        val blendSources = listOf(
            WeatherSourceID.ECMWF,
            WeatherSourceID.ICON,
            WeatherSourceID.GFS,
            WeatherSourceID.ARPEGE,
            WeatherSourceID.MET_NORWAY,
            WeatherSourceID.MGM
        )

        return baseGrid.map { base ->
            val bucket = Math.round(base.timeMillis / 3_600_000.0)
            var tempNum = base.temperature * 0.65
            var tempDen = 0.65
            var windNum = base.windSpeed * 0.65
            var windDen = 0.65
            var rainNum = base.rainMM * 0.65
            var rainDen = 0.65
            var wetModels = if (base.rainMM >= 0.15) 1 else 0
            var totalModels = 1

            var poseidonPressure: Double? = null
            var poseidonDirection: Double? = null
            val interp = interpolatePoseidon(bundle.poseidonPoints, base.timeMillis)
            if (interp != null) {
                val w = (weightMap[WeatherSourceID.POSEIDON]?.dynamicWeight ?: 0.18) * 6.0
                tempNum += interp.temperature * w
                tempDen += w
                windNum += interp.wind * w
                windDen += w
                val pRainHr = interp.rain / 3.0
                rainNum += pRainHr * w
                rainDen += w
                totalModels += 1
                if (pRainHr >= 0.12) wetModels += 1
                poseidonPressure = interp.pressure
                poseidonDirection = interp.windDirection
            }

            for (source in blendSources) {
                val sample = indexed[source]?.get(bucket) ?: continue
                val w = (weightMap[source]?.dynamicWeight ?: 0.12) * 6.0
                tempNum += sample.temperature * w
                tempDen += w
                sample.windSpeed?.let { ws ->
                    windNum += ws * w
                    windDen += w
                }
                sample.rainMM?.let { r ->
                    rainNum += r * w
                    rainDen += w
                    totalModels += 1
                    if (r >= 0.15) wetModels += 1
                }
            }

            val blendedTemp = tempNum / tempDen
            val tempDelta = blendedTemp - base.temperature
            val blendedWind = windNum / windDen
            val blendedRain = max(0.0, rainNum / rainDen)
            val blendedPressure = poseidonPressure?.let { (it + base.pressure) * 0.5 } ?: base.pressure
            val blendedDir = poseidonDirection ?: base.windDirection

            val modelRainPct = if (totalModels > 1) {
                ((wetModels.toDouble() / totalModels) * 100.0).roundToInt()
            } else {
                base.precipProbability
            }
            val blendedProb = if (totalModels > 1) {
                (base.precipProbability * 0.55 + modelRainPct * 0.45).roundToInt()
            } else {
                base.precipProbability
            }

            val condition = if (blendedRain >= 0.25 && !base.condition.isWet) {
                ForecastCondition.RAIN
            } else {
                base.condition
            }

            base.copy(
                temperature = blendedTemp,
                feelsLike = base.feelsLike + tempDelta,
                pressure = blendedPressure,
                windSpeed = blendedWind,
                windGusts = max(base.windGusts, blendedWind * 1.25),
                windDirection = blendedDir,
                rainMM = blendedRain,
                precipProbability = blendedProb.coerceIn(0, 100),
                condition = condition
            )
        }
    }

    private fun interpolatePoseidon(points: List<ForecastPoint>, targetMillis: Long): ForecastPoint? {
        if (points.isEmpty()) return null
        val first = points.first()
        val last = points.last()
        if (targetMillis < first.timeMillis - 1_800_000L || targetMillis > last.timeMillis + 1_800_000L) {
            return null
        }

        var prev = first
        for (p in points) {
            if (p.timeMillis >= targetMillis) {
                val dt = (p.timeMillis - prev.timeMillis).toDouble()
                if (dt <= 1000.0 || dt > 14_400_000.0) return p
                val f = ((targetMillis - prev.timeMillis) / dt).coerceIn(0.0, 1.0)
                val dir = if (prev.windDirection != null && p.windDirection != null) {
                    prev.windDirection + (p.windDirection - prev.windDirection) * f
                } else {
                    p.windDirection ?: prev.windDirection
                }
                return ForecastPoint(
                    timeMillis = targetMillis,
                    temperature = prev.temperature + (p.temperature - prev.temperature) * f,
                    wind = prev.wind + (p.wind - prev.wind) * f,
                    snow = prev.snow + (p.snow - prev.snow) * f,
                    rain = prev.rain + (p.rain - prev.rain) * f,
                    pressure = prev.pressure + (p.pressure - prev.pressure) * f,
                    cloudCode = if (f < 0.5) prev.cloudCode else p.cloudCode,
                    windDirection = dir
                )
            }
            prev = p
        }
        return last
    }

    private fun hourlyFromPoseidonOnly(points: List<ForecastPoint>): List<RichHourlyPoint> =
        points.map { p ->
            val hr = TimeFormat.hourOfDay(p.timeMillis)
            val isDay = hr in 7..18
            val cloudPct = p.cloudCode?.let { ((it / 13.0) * 100.0).coerceIn(0.0, 100.0) } ?: 30.0
            RichHourlyPoint(
                timeMillis = p.timeMillis,
                temperature = p.temperature,
                feelsLike = p.temperature,
                humidity = 55.0,
                dewPoint = p.temperature - 5.0,
                pressure = p.pressure,
                windSpeed = p.wind,
                windGusts = p.wind * 1.3,
                windDirection = p.windDirection ?: 0.0,
                rainMM = p.rain / 3.0,
                snowMM = p.snow / 3.0,
                precipProbability = if (p.rain > 0) 75 else 5,
                cloudCover = cloudPct,
                uvIndex = if (isDay) 2.0 else 0.0,
                visibilityKm = 16.0,
                condition = p.condition ?: ForecastCondition.PARTLY_CLOUDY,
                isDaylight = isDay
            )
        }

    private fun buildCurrentConditions(
        hourly: List<RichHourlyPoint>,
        station: StationReading?,
        nowMillis: Long
    ): CurrentConditions {
        val nearestIdx = hourly.indices.minByOrNull { abs(hourly[it].timeMillis - nowMillis) }
        val base = nearestIdx?.let { hourly[it] } ?: RichHourlyPoint(
            timeMillis = nowMillis, temperature = 15.0, feelsLike = 15.0, humidity = 50.0,
            dewPoint = 6.0, pressure = 1015.0, windSpeed = 2.0, windGusts = 3.0,
            windDirection = 0.0, rainMM = 0.0, snowMM = 0.0, precipProbability = 0,
            cloudCover = 20.0, uvIndex = 0.0, visibilityKm = 16.0,
            condition = ForecastCondition.PARTLY_CLOUDY, isDaylight = true
        )

        val trend = when {
            nearestIdx != null && nearestIdx >= 3 -> {
                val delta = hourly[nearestIdx].pressure - hourly[nearestIdx - 3].pressure
                when {
                    delta >= 0.8 -> PressureTrend.RISING
                    delta <= -0.8 -> PressureTrend.FALLING
                    else -> PressureTrend.STEADY
                }
            }
            nearestIdx != null && nearestIdx + 3 < hourly.size -> {
                val delta = hourly[nearestIdx + 3].pressure - hourly[nearestIdx].pressure
                when {
                    delta >= 0.8 -> PressureTrend.RISING
                    delta <= -0.8 -> PressureTrend.FALLING
                    else -> PressureTrend.STEADY
                }
            }
            else -> PressureTrend.STEADY
        }

        if (station != null && !station.isOutlier && abs(nowMillis - station.observedAtMillis) <= 5_400_000L) {
            val temp = station.temperature
            val tempDiff = temp - base.temperature
            val wind = station.windSpeed ?: base.windSpeed
            return CurrentConditions(
                timeMillis = nowMillis,
                temperature = temp,
                feelsLike = base.feelsLike + tempDiff * 0.85,
                condition = station.condition ?: base.condition,
                isDaylight = base.isDaylight,
                humidity = station.humidity ?: base.humidity,
                dewPoint = base.dewPoint,
                pressure = station.pressure ?: base.pressure,
                pressureTrend = trend,
                windSpeed = wind,
                windGusts = max(base.windGusts, wind * 1.25),
                windDirection = station.windDirection ?: base.windDirection,
                cloudCover = base.cloudCover,
                uvIndex = base.uvIndex,
                visibilityKm = base.visibilityKm,
                rainRateMM = base.rainMM,
                precipProbability = base.precipProbability,
                isFromOfficialStation = true,
                stationTimestampMillis = station.observedAtMillis
            )
        }

        return CurrentConditions(
            timeMillis = nowMillis,
            temperature = base.temperature,
            feelsLike = base.feelsLike,
            condition = base.condition,
            isDaylight = base.isDaylight,
            humidity = base.humidity,
            dewPoint = base.dewPoint,
            pressure = base.pressure,
            pressureTrend = trend,
            windSpeed = base.windSpeed,
            windGusts = base.windGusts,
            windDirection = base.windDirection,
            cloudCover = base.cloudCover,
            uvIndex = base.uvIndex,
            visibilityKm = base.visibilityKm,
            rainRateMM = base.rainMM,
            precipProbability = base.precipProbability,
            isFromOfficialStation = false,
            stationTimestampMillis = null
        )
    }
}
