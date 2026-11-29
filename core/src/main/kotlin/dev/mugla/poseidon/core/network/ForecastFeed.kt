package dev.mugla.poseidon.core.network

import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.ForecastPoint
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.model.TimeFormat
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object ForecastFeed {
    const val POSEIDON_URL = "https://nodejs.hcmr.gr/forB/METEO/37.2153/28.3636"

    @Serializable
    private data class Row(
        val date: String,
        val data: String? = null
    )

    suspend fun download(timeoutSeconds: Long = 20): String =
        HttpClient.getText(POSEIDON_URL, timeoutSeconds = timeoutSeconds)

    fun points(rawJson: String): List<ForecastPoint> {
        val rows = HttpClient.json.decodeFromString<List<Row>>(rawJson)
        val byTime = LinkedHashMap<Long, ForecastPoint>()
        for (row in rows) {
            val timeMillis = TimeFormat.parseInstantMillis(row.date) ?: continue
            val fields = row.data?.split(",") ?: continue
            if (fields.size != 7) continue
            val values = fields.map { it.trim().toDoubleOrNull() }
            val t = values[0] ?: continue
            val wind = values[1] ?: continue
            val snow = values[4] ?: continue
            val rain = values[5] ?: continue
            val pressure = values[6] ?: continue
            if (t !in -100.0..65.0 || wind !in 0.0..150.0) continue
            if (!rain.isFinite() || rain < 0.0 || !snow.isFinite() || snow < 0.0) continue
            if (pressure !in 800.0..1150.0) continue
            val direction = values[2]?.takeIf { it.isFinite() && it in 0.0..360.0 }
            byTime[timeMillis] = ForecastPoint(
                timeMillis = timeMillis,
                temperature = t,
                wind = wind,
                snow = snow,
                rain = rain,
                pressure = pressure,
                cloudCode = values[3],
                windDirection = direction
            )
        }
        return byTime.values.sortedBy { it.timeMillis }
    }

    suspend fun fetchPoints(timeoutSeconds: Long = 20): List<ForecastPoint> =
        points(download(timeoutSeconds))
}

/**
 * Lightweight Open-Meteo + Poseidon helper used by Glance Widget & Wear OS.
 */
object QuickOpenMeteoFeed {
    @Serializable
    private data class Response(
        val hourly: Hourly,
        val daily: Daily
    ) {
        @Serializable
        data class Hourly(
            val time: List<String> = emptyList(),
            val temperature_2m: List<Double?> = emptyList(),
            val apparent_temperature: List<Double?> = emptyList(),
            val relative_humidity_2m: List<Double?>? = null,
            val precipitation: List<Double?> = emptyList(),
            val precipitation_probability: List<Int?>? = null,
            val weather_code: List<Int?> = emptyList(),
            val pressure_msl: List<Double?>? = null,
            val wind_speed_10m: List<Double?>? = null,
            val uv_index: List<Double?>? = null,
            val is_day: List<Int?>? = null
        )

        @Serializable
        data class Daily(
            val time: List<String> = emptyList(),
            val temperature_2m_min: List<Double?> = emptyList(),
            val temperature_2m_max: List<Double?> = emptyList(),
            val precipitation_sum: List<Double?> = emptyList(),
            val precipitation_probability_max: List<Int?>? = null,
            val weather_code: List<Int?> = emptyList()
        )
    }

    suspend fun fetchQuickSummary(
        poseidon: List<ForecastPoint>,
        timeoutSeconds: Long = 10
    ): SharedForecastSummary? {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=37.2153&longitude=28.3636" +
            "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,precipitation_probability,weather_code,pressure_msl,wind_speed_10m,uv_index,is_day" +
            "&daily=temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,weather_code" +
            "&wind_speed_unit=ms&forecast_days=7&timezone=Europe%2FIstanbul"

        val decoded = runCatching {
            val raw = HttpClient.getText(url, timeoutSeconds = timeoutSeconds)
            HttpClient.json.decodeFromString<Response>(raw)
        }.getOrNull() ?: return fallbackFromPoseidon(poseidon)

        val now = System.currentTimeMillis()
        val hours = mutableListOf<SharedForecastSummary.HourItem>()
        var feelsMeta: Double? = null
        var humidityMeta: Int? = null
        var pressureMeta = 1015.0
        var windMeta = 0.0
        var uvMeta: Double? = null

        val h = decoded.hourly
        for (i in h.time.indices) {
            val millis = TimeFormat.parseLocalIsoDateTime(h.time[i]) ?: continue
            val omTemp = h.temperature_2m.getOrNull(i) ?: continue
            val omRain = h.precipitation.getOrNull(i) ?: 0.0
            val prob = h.precipitation_probability?.getOrNull(i) ?: if (omRain > 0.1) 65 else 5
            val code = h.weather_code.getOrNull(i) ?: 2
            val isDay = (h.is_day?.getOrNull(i) ?: 1) == 1

            val nearestPoseidon = poseidon.minByOrNull { abs(it.timeMillis - millis) }
                ?.takeIf { abs(it.timeMillis - millis) <= 5_400_000L }

            val blendedTemp = nearestPoseidon?.let { it.temperature * 0.55 + omTemp * 0.45 } ?: omTemp
            val blendedRain = nearestPoseidon?.let { max(omRain, it.rain / 3.0) } ?: omRain
            val cond = nearestPoseidon?.precipitation ?: ForecastCondition.fromWMO(code)

            if (millis >= now - 3_600_000L) {
                if (feelsMeta == null) {
                    feelsMeta = h.apparent_temperature.getOrNull(i) ?: blendedTemp
                    humidityMeta = h.relative_humidity_2m?.getOrNull(i)?.roundToInt()
                    pressureMeta = nearestPoseidon?.pressure ?: h.pressure_msl?.getOrNull(i) ?: 1015.0
                    windMeta = nearestPoseidon?.wind ?: h.wind_speed_10m?.getOrNull(i) ?: 0.0
                    uvMeta = h.uv_index?.getOrNull(i)
                }
                hours.add(
                    SharedForecastSummary.HourItem(
                        timeMillis = millis,
                        temperature = blendedTemp,
                        rainMM = blendedRain,
                        precipProbability = prob,
                        condition = cond,
                        isDaylight = isDay
                    )
                )
            }
        }

        val days = mutableListOf<SharedForecastSummary.DayItem>()
        val d = decoded.daily
        for (i in d.time.indices) {
            val dayMillis = TimeFormat.parseLocalIsoDate(d.time[i]) ?: continue
            val omLo = d.temperature_2m_min.getOrNull(i) ?: continue
            val omHi = d.temperature_2m_max.getOrNull(i) ?: continue
            val omRain = d.precipitation_sum.getOrNull(i) ?: 0.0
            val prob = d.precipitation_probability_max?.getOrNull(i) ?: if (omRain > 0.2) 60 else 5
            val code = d.weather_code.getOrNull(i) ?: 2

            val pDay = poseidon.filter { TimeFormat.isSameDay(it.timeMillis, dayMillis) }
            val lo: Double
            val hi: Double
            val rain: Double
            if (pDay.size >= 6) {
                lo = pDay.minOf { it.temperature } * 0.5 + omLo * 0.5
                hi = pDay.maxOf { it.temperature } * 0.5 + omHi * 0.5
                rain = (pDay.sumOf { it.rain } + omRain) * 0.5
            } else {
                lo = omLo
                hi = omHi
                rain = omRain
            }
            days.add(
                SharedForecastSummary.DayItem(
                    dayMillis = dayMillis,
                    low = lo,
                    high = hi,
                    rainMM = rain,
                    precipProbability = prob,
                    condition = ForecastCondition.fromWMO(code)
                )
            )
        }

        val firstHour = hours.firstOrNull() ?: return fallbackFromPoseidon(poseidon)
        val today = days.firstOrNull() ?: return fallbackFromPoseidon(poseidon)
        val sourceCount = if (poseidon.isEmpty()) 1 else 2
        val headline = if (today.rainMM >= 1.0 || today.precipProbability >= 45) {
            "Bugün Menteşe'de yağış olasılığı %${today.precipProbability}."
        } else {
            "Bugün hava ${firstHour.condition.label}, en yüksek ${today.high.roundToInt()}°."
        }
        return SharedForecastSummary(
            generatedAtMillis = now,
            temperature = firstHour.temperature,
            feelsLike = feelsMeta ?: firstHour.temperature,
            condition = firstHour.condition,
            isDaylight = firstHour.isDaylight,
            todayLow = today.low,
            todayHigh = today.high,
            rainMMToday = today.rainMM,
            precipProbability = today.precipProbability,
            windSpeed = windMeta,
            humidity = humidityMeta,
            pressure = pressureMeta,
            uvIndex = uvMeta,
            sourceCount = sourceCount,
            confidenceLabel = if (sourceCount > 1) "Poseidon + Konsensüs" else "Open-Meteo",
            headline = headline,
            hourly = hours.take(12),
            daily = days.take(7)
        )
    }

    fun fallbackFromPoseidon(poseidon: List<ForecastPoint>): SharedForecastSummary? {
        val now = System.currentTimeMillis()
        val upcoming = poseidon.filter { it.timeMillis >= now - 5_400_000L }
        val first = upcoming.firstOrNull() ?: return null
        val start = TimeFormat.startOfDayMillis(now)
        val end = TimeFormat.addDays(start, 5)
        val grouped = poseidon
            .filter { it.timeMillis in start until end }
            .groupBy { TimeFormat.startOfDayMillis(it.timeMillis) }
            .toSortedMap()

        val todayPoints = grouped.values.firstOrNull().orEmpty()
        val hour = TimeFormat.hourOfDay(first.timeMillis)
        val isDay = hour in 7..19
        val cond = first.condition ?: ForecastCondition.PARTLY_CLOUDY
        val rainToday = if (todayPoints.isNotEmpty()) todayPoints.sumOf { it.rain } else first.rain
        val low = todayPoints.minOfOrNull { it.temperature } ?: first.temperature
        val high = todayPoints.maxOfOrNull { it.temperature } ?: first.temperature

        return SharedForecastSummary(
            generatedAtMillis = now,
            temperature = first.temperature,
            feelsLike = first.temperature,
            condition = cond,
            isDaylight = isDay,
            todayLow = low,
            todayHigh = high,
            rainMMToday = rainToday,
            precipProbability = if (rainToday > 0.2) 70 else 10,
            windSpeed = first.wind,
            humidity = null,
            pressure = first.pressure,
            uvIndex = null,
            sourceCount = 1,
            confidenceLabel = "Poseidon",
            headline = if (rainToday > 0.2) {
                "Bugün yağış bekleniyor (${TimeFormat.formatNumber(rainToday, 1)} mm)."
            } else {
                "Yağış beklenmiyor."
            },
            hourly = upcoming.take(8).map {
                val h = TimeFormat.hourOfDay(it.timeMillis)
                SharedForecastSummary.HourItem(
                    timeMillis = it.timeMillis,
                    temperature = it.temperature,
                    rainMM = it.rain,
                    precipProbability = if (it.rain > 0) 75 else 5,
                    condition = it.condition ?: ForecastCondition.PARTLY_CLOUDY,
                    isDaylight = h in 7..19
                )
            },
            daily = grouped.entries.map { (dayMillis, pts) ->
                val r = pts.sumOf { it.rain }
                val c = pts.firstOrNull { it.precipitation != null }?.condition
                    ?: pts.firstOrNull()?.condition
                    ?: ForecastCondition.PARTLY_CLOUDY
                SharedForecastSummary.DayItem(
                    dayMillis = dayMillis,
                    low = pts.minOf { it.temperature },
                    high = pts.maxOf { it.temperature },
                    rainMM = r,
                    precipProbability = if (r > 0.2) 70 else 10,
                    condition = c
                )
            }
        )
    }
}
