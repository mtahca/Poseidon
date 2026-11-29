package dev.mugla.poseidon.core.network

import dev.mugla.poseidon.core.model.HistoricalWeatherDay
import dev.mugla.poseidon.core.model.TimeFormat
import kotlinx.serialization.Serializable

object HistoricalWeatherFeed {
    const val HISTORY_DAYS = 30

    @Serializable
    private data class Response(val daily: Daily) {
        @Serializable
        data class Daily(
            val time: List<String> = emptyList(),
            val temperature_2m_min: List<Double?> = emptyList(),
            val temperature_2m_max: List<Double?> = emptyList(),
            val precipitation_sum: List<Double?> = emptyList()
        )
    }

    fun dates(endingBeforeMillis: Long = System.currentTimeMillis()): List<String> {
        val end = TimeFormat.startOfDayMillis(endingBeforeMillis)
        return (-HISTORY_DAYS until 0).map { offset ->
            TimeFormat.format(TimeFormat.addDays(end, offset.toLong()), "yyyy-MM-dd", english = true)
        }
    }

    suspend fun load(dates: List<String>): List<HistoricalWeatherDay> {
        val first = dates.firstOrNull() ?: return emptyList()
        val last = dates.lastOrNull() ?: return emptyList()
        val url = "https://archive-api.open-meteo.com/v1/archive" +
            "?latitude=37.2153&longitude=28.3636" +
            "&start_date=$first&end_date=$last" +
            "&daily=temperature_2m_min,temperature_2m_max,precipitation_sum" +
            "&timezone=Europe%2FIstanbul"
        val raw = HttpClient.getText(url, timeoutSeconds = 12)
        val daily = HttpClient.json.decodeFromString<Response>(raw).daily
        val requested = dates.toSet()
        return daily.time.indices.mapNotNull { i ->
            val date = daily.time[i]
            if (date !in requested) return@mapNotNull null
            val low = daily.temperature_2m_min.getOrNull(i) ?: return@mapNotNull null
            val high = daily.temperature_2m_max.getOrNull(i) ?: return@mapNotNull null
            val precip = daily.precipitation_sum.getOrNull(i) ?: return@mapNotNull null
            if (low !in -100.0..65.0 || high !in -100.0..65.0 || low > high) return@mapNotNull null
            if (!precip.isFinite() || precip < 0.0) return@mapNotNull null
            HistoricalWeatherDay(date = date, lowC = low, highC = high, totalPrecipitationMM = precip)
        }
    }
}
