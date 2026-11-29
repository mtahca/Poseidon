package dev.mugla.poseidon.core.engine

import dev.mugla.poseidon.core.model.ConsensusDay
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.core.model.TimeFormat.lowercaseTurkish
import kotlin.math.max
import kotlin.math.roundToInt

object ForecastSummary {

    fun consensusHero(
        day: ConsensusDay,
        isToday: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val subject = if (isToday) "Bugün" else TimeFormat.format(day.dayMillis, "EEEE")
        val futureHours = if (isToday) {
            day.hourly.filter { it.timeMillis >= nowMillis - 1_800_000L }
        } else {
            day.hourly
        }
        val firstRain = futureHours.firstOrNull { it.rainMM >= 0.3 || it.precipProbability >= 55 }
        if (firstRain != null) {
            val hourText = TimeFormat.format(firstRain.timeMillis, "HH.mm")
            if (day.rainMM >= 5.0) {
                return "$subject $hourText civarında başlayacak kuvvetli yağış (${TimeFormat.formatNumber(day.rainMM, 1)} mm) bekleniyor."
            }
            val prob = max(day.precipProbability, firstRain.precipProbability)
            return "$subject $hourText sonrası yağış olasılığı %$prob. En yüksek ${day.high.roundToInt()}°."
        }
        if (day.precipProbability >= 40 || day.rainMM >= 0.5) {
            return "$subject yer yer yağış ihtimali (%${day.precipProbability}) var. Sıcaklık ${day.low.roundToInt()}° – ${day.high.roundToInt()}°."
        }
        return "$subject hava ${day.condition.label}, yağış beklenmiyor. Sıcaklık ${day.low.roundToInt()}° ile ${day.high.roundToInt()}° arasında."
    }

    fun consensusOutlook(days: List<ConsensusDay>): String {
        val upcoming = days.take(7)
        val first = upcoming.firstOrNull() ?: return "Çoklu kaynak tahmini bekleniyor."
        val wetDays = upcoming
            .filter { it.rainMM >= 0.8 || it.precipProbability >= 45 }
            .map { TimeFormat.format(it.dayMillis, "EEEE").lowercaseTurkish() }

        val parts = mutableListOf<String>()
        if (wetDays.isNotEmpty()) {
            val listed = if (wetDays.size == 1) {
                wetDays[0]
            } else {
                wetDays.dropLast(1).joinToString(", ") + " ve " + wetDays.last()
            }
            val cap = listed.capitalizeTurkish()
            parts.add("$cap ${if (wetDays.size == 1) "günü" else "günleri"} yağış bekleniyor.")
        } else {
            parts.add("Önümüzdeki 7 günde belirgin yağış beklenmiyor.")
        }

        val coolest = upcoming.minByOrNull { it.high }
        val warmest = upcoming.maxByOrNull { it.high }
        if (coolest != null && warmest != null && warmest.high - coolest.high >= 3.0) {
            val coolName = TimeFormat.format(coolest.dayMillis, "EEEE")
            val warmName = TimeFormat.format(warmest.dayMillis, "EEEE")
            if (coolest.dayMillis > first.dayMillis) {
                parts.add("$coolName günü en yüksek sıcaklık ${coolest.high.roundToInt()}°’ye geriliyor.")
            } else {
                parts.add("$warmName günü sıcaklık ${warmest.high.roundToInt()}°’ye çıkıyor.")
            }
        }
        return parts.joinToString(" ")
    }
}
