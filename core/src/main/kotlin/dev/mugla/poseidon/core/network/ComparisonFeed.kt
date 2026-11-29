package dev.mugla.poseidon.core.network

import dev.mugla.poseidon.core.model.SourceDay
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.lowercaseTurkish

object ComparisonFeed {
    const val MGM_URL = "https://antalya.mgm.gov.tr/tahmin-tum-merkezler.aspx?i=MUGLA"
    const val FORECA_URL = "https://www.foreca.com/100304184/Mu%C4%9Fla-Turkey/10-day-forecast"
    const val STATION_URL = "https://www.wunderground.com/dashboard/pws/IMULA18"

    suspend fun html(url: String): String =
        HttpClient.getText(
            url = url,
            headers = mapOf(
                "Accept" to "text/html,application/xhtml+xml",
                "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
            ),
            timeoutSeconds = 20
        )

    private fun captures(pattern: String, input: String): List<String> {
        val regex = Regex(pattern, setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return regex.findAll(input).mapNotNull { it.groups[1]?.value }.toList()
    }

    private fun parseNum(value: String): Double? =
        value.replace(',', '.').toDoubleOrNull()

    fun mgm(html: String, dates: List<Long>): List<SourceDay> {
        val table = captures("""<table[^>]*>(?:(?!<table).)*?(<th class="th">Merkez</th>.*?)</table>""", html).firstOrNull()
            ?: return emptyList()
        val city = captures("""<th[^>]*rowspan="3"[^>]*>\s*Muğla\s*</th>(.*?</tr>\s*<tr>.*?</tr>\s*<tr>.*?</tr>)""", table).firstOrNull()
            ?: return emptyList()
        val headings = captures("""<th[^>]*>\s*(\d+\s+[^<>]+<br\s*/?>[^<>]+)</th>""", table)
        val lows = captures("""class="renkMin">(-?\d+)</strong>""", city)
        val highs = captures("""class="renkMax">(-?\d+)</strong>""", city)
        val events = captures("""alt="([^"]+)"""", city)
        if (headings.size != lows.size || highs.size != lows.size || events.size != lows.size) {
            return emptyList()
        }
        val wetTokens = listOf("sağanak", "yağmur", "yağışlı")
        val dryTokens = listOf("açık", "güneşli", "bulutlu", "sisli", "puslu")
        return headings.indices.mapNotNull { i ->
            val heading = headings[i].replace(Regex("""<br\s*/?>"""), " ").trim()
            val day = dates.firstOrNull { TimeFormat.format(it, "d MMMM EEEE") == heading } ?: return@mapNotNull null
            val low = parseNum(lows[i]) ?: return@mapNotNull null
            val high = parseNum(highs[i]) ?: return@mapNotNull null
            if (low > high) return@mapNotNull null
            val phrase = events[i].lowercaseTurkish()
            val wet = wetTokens.any { it in phrase } && "kar yağışlı" !in phrase
            val dry = dryTokens.any { it in phrase }
            SourceDay(
                dayMillis = day,
                low = low,
                high = high,
                rain = when {
                    wet -> true
                    dry -> false
                    else -> null
                },
                detail = phrase
            )
        }
    }

    fun foreca(html: String, dates: List<Long>): List<SourceDay> {
        if ("Muğla 10 day forecast" !in html) return emptyList()
        return html.split("""class="day-container"""").drop(1).mapNotNull { block ->
            val label = captures("""class="value time time_24h">([^<]+)""", block).firstOrNull() ?: return@mapNotNull null
            val day = dates.firstOrNull { TimeFormat.format(it, "EEE d", english = true) == label } ?: return@mapNotNull null
            val lo = captures("""class="value temp temp_c">(?:&nbsp;)?(-?\d+)""", block).firstOrNull()?.let(::parseNum) ?: return@mapNotNull null
            val hi = captures("""class="value temp temp_c max">(?:&nbsp;)?(-?\d+)""", block).firstOrNull()?.let(::parseNum) ?: return@mapNotNull null
            val mm = captures("""class="value rain rain_mm">([\d.]+)""", block).firstOrNull()?.let(::parseNum) ?: return@mapNotNull null
            if (mm < 0 || lo > hi) return@mapNotNull null
            SourceDay(
                dayMillis = day,
                low = lo,
                high = hi,
                rain = mm > 0.0,
                detail = "${TimeFormat.formatNumber(mm, 1)} mm",
                precipitationMM = mm
            )
        }
    }
}
