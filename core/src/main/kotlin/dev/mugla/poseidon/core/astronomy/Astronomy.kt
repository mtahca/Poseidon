package dev.mugla.poseidon.core.astronomy

import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.network.HttpClient
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

@Serializable
data class AstronomyDay(
    val sundata: List<Event> = emptyList(),
    val moondata: List<Event> = emptyList(),
    val curphase: String? = null,
    val fracillum: String? = null
) {
    @Serializable
    data class Event(
        val phen: String,
        val time: String? = null
    )

    val sunrise: String? get() = sundata.firstOrNull { it.phen == "Rise" }?.time
    val sunset: String? get() = sundata.firstOrNull { it.phen == "Set" }?.time
    val moonrise: String? get() = moondata.firstOrNull { it.phen == "Rise" }?.time
    val moonset: String? get() = moondata.firstOrNull { it.phen == "Set" }?.time

    fun isDaylight(atMillis: Long): Boolean? {
        val rise = parseMinutes(sunrise) ?: return null
        val set = parseMinutes(sunset) ?: return null
        if (rise >= set) return null
        val mins = TimeFormat.minuteOfDay(atMillis)
        return mins in rise until set
    }

    val phaseTurkishName: String?
        get() = when (curphase) {
            "New Moon" -> "Yeni ay"
            "Waxing Crescent" -> "Büyüyen hilal"
            "First Quarter" -> "İlk dördün"
            "Waxing Gibbous" -> "Büyüyen şişkin ay"
            "Full Moon" -> "Dolunay"
            "Waning Gibbous" -> "Küçülen şişkin ay"
            "Last Quarter", "Third Quarter" -> "Son dördün"
            "Waning Crescent" -> "Küçülen hilal"
            else -> null
        }

    val illuminationFraction: Double
        get() {
            val digits = fracillum?.filter { it.isDigit() || it == '.' } ?: return 0.5
            return ((digits.toDoubleOrNull() ?: 50.0) / 100.0).coerceIn(0.0, 1.0)
        }

    val isWaxing: Boolean
        get() {
            val p = (curphase ?: "").lowercase()
            return "waxing" in p || "first" in p || "full" in p
        }

    companion object {
        @Serializable
        private data class UsnoResponse(val properties: Properties) {
            @Serializable
            data class Properties(val data: AstronomyDay)
        }

        fun local(forMillis: Long): AstronomyDay =
            LocalAstronomy.compute(forMillis, latitude = 37.2153, longitude = 28.3636)

        suspend fun load(forMillis: Long): AstronomyDay? = runCatching {
            val zdt = TimeFormat.zonedDateTime(forMillis)
            val offsetHours = zdt.offset.totalSeconds / 3600
            val dateStr = TimeFormat.format(forMillis, "yyyy-MM-dd", english = true)
            val url = "https://aa.usno.navy.mil/api/rstt/oneday?date=$dateStr&coords=37.2153,28.3636&tz=$offsetHours"
            val body = HttpClient.getText(url, timeoutSeconds = 8)
            HttpClient.json.decodeFromString<UsnoResponse>(body).properties.data
        }.getOrNull()

        fun parseMinutes(hhmm: String?): Int? {
            val parts = hhmm?.split(":") ?: return null
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }
    }
}

/**
 * Pure Kotlin NOAA Solar + Jean Meeus Lunar ephemeris calculator.
 * Instant offline calculation for Menteşe (37.2153°N, 28.3636°E, Europe/Istanbul).
 */
object LocalAstronomy {
    private const val DEG2RAD = PI / 180.0
    private const val RAD2DEG = 180.0 / PI

    fun compute(forMillis: Long, latitude: Double, longitude: Double): AstronomyDay {
        val dayStart = TimeFormat.startOfDayMillis(forMillis)
        val zdt = TimeFormat.zonedDateTime(dayStart)
        val tzHours = zdt.offset.totalSeconds / 3600.0
        val noon = TimeFormat.atLocalTime(dayStart, 12, 0)

        val (riseMin, setMin) = solarRiseSetMinutes(noon, latitude, longitude, tzHours)
        val sunEvents = buildList {
            riseMin?.let { add(AstronomyDay.Event("Rise", formatHHMM(it))) }
            setMin?.let { add(AstronomyDay.Event("Set", formatHHMM(it))) }
        }

        val (phaseName, illumPct) = lunarPhase(noon)
        val (mRise, mSet) = lunarRiseSetMinutes(dayStart, latitude, longitude)
        val moonEvents = buildList {
            mRise?.let { add(AstronomyDay.Event("Rise", formatHHMM(it))) }
            mSet?.let { add(AstronomyDay.Event("Set", formatHHMM(it))) }
        }

        return AstronomyDay(
            sundata = sunEvents,
            moondata = moonEvents,
            curphase = phaseName,
            fracillum = "$illumPct%"
        )
    }

    private fun julianDay(millis: Long): Double =
        (millis / 1000.0) / 86_400.0 + 2_440_587.5

    private fun solarRiseSetMinutes(
        millis: Long,
        lat: Double,
        lon: Double,
        tzHours: Double
    ): Pair<Double?, Double?> {
        val jd = julianDay(millis)
        val t = (jd - 2_451_545.0) / 36_525.0

        val l0 = (280.46646 + t * (36_000.76983 + 0.0003032 * t)) % 360.0
        val m = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)

        val mRad = m * DEG2RAD
        val c = (1.914602 - t * (0.004817 + 0.000014 * t)) * sin(mRad) +
            (0.019993 - 0.000101 * t) * sin(2 * mRad) +
            0.000289 * sin(3 * mRad)

        val trueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        val lambda = trueLong - 0.00569 - 0.00478 * sin(omega * DEG2RAD)

        val obliq0 = 23.0 + (26.0 + ((21.448 - t * (46.815 + t * (0.00059 - t * 0.001813)))) / 60.0) / 60.0
        val obliq = obliq0 + 0.00256 * cos(omega * DEG2RAD)

        val decl = asin(sin(obliq * DEG2RAD) * sin(lambda * DEG2RAD))
        val y = tan((obliq / 2.0) * DEG2RAD).pow(2)
        val l0Rad = l0 * DEG2RAD
        val eqTimeMin = 4.0 * RAD2DEG * (
            y * sin(2 * l0Rad) -
                2 * e * sin(mRad) +
                4 * e * y * sin(mRad) * cos(2 * l0Rad) -
                0.5 * y * y * sin(4 * l0Rad) -
                1.25 * e * e * sin(2 * mRad)
            )

        val latRad = lat * DEG2RAD
        val zenith = 90.833 * DEG2RAD
        val cosHA = (cos(zenith) / (cos(latRad) * cos(decl))) - tan(latRad) * tan(decl)
        if (cosHA !in -1.0..1.0) return null to null

        val haDeg = acos(cosHA) * RAD2DEG
        val solarNoonMin = 720.0 - 4.0 * lon - eqTimeMin + tzHours * 60.0
        return (solarNoonMin - 4.0 * haDeg) to (solarNoonMin + 4.0 * haDeg)
    }

    private fun lunarPhase(millis: Long): Pair<String, Int> {
        val d = julianDay(millis) - 2_451_545.0
        val t = d / 36_525.0
        val elong = norm360(297.8501921 + 445_267.1114034 * t - 0.0018819 * t * t)
        val mSun = norm360(357.5291092 + 35_999.0502909 * t) * DEG2RAD
        val mMoon = norm360(134.9633964 + 477_198.8675055 * t) * DEG2RAD

        val iDeg = 180.0 - elong -
            6.289 * sin(mMoon) +
            2.100 * sin(mSun) -
            1.274 * sin(2 * elong * DEG2RAD - mMoon) -
            0.658 * sin(2 * elong * DEG2RAD) -
            0.214 * sin(2 * mMoon) -
            0.110 * sin(elong * DEG2RAD)

        val illum = (((1.0 + cos(iDeg * DEG2RAD)) / 2.0) * 100.0).roundToInt().coerceIn(0, 100)
        val name = when {
            elong < 11.25 || elong >= 348.75 -> "New Moon"
            elong < 78.75 -> "Waxing Crescent"
            elong < 101.25 -> "First Quarter"
            elong < 168.75 -> "Waxing Gibbous"
            elong < 191.25 -> "Full Moon"
            elong < 258.75 -> "Waning Gibbous"
            elong < 281.25 -> "Last Quarter"
            else -> "Waning Crescent"
        }
        return name to illum
    }

    private fun moonAltitudeDeg(millis: Long, lat: Double, lon: Double): Double {
        val d = julianDay(millis) - 2_451_545.0
        val l = norm360(218.316 + 13.176396 * d) * DEG2RAD
        val m = norm360(134.963 + 13.064993 * d) * DEG2RAD
        val f = norm360(93.272 + 13.229350 * d) * DEG2RAD

        val eclLon = l + 6.289 * DEG2RAD * sin(m)
        val eclLat = 5.128 * DEG2RAD * sin(f)
        val eps = 23.4397 * DEG2RAD

        val ra = atan2(sin(eclLon) * cos(eps) - tan(eclLat) * sin(eps), cos(eclLon))
        val dec = asin(sin(eclLat) * cos(eps) + cos(eclLat) * sin(eps) * sin(eclLon))

        val gmst = norm360(280.46061837 + 360.98564736629 * d)
        val lst = (gmst + lon) * DEG2RAD
        val ha = lst - ra

        val latRad = lat * DEG2RAD
        val sinAlt = sin(latRad) * sin(dec) + cos(latRad) * cos(dec) * cos(ha)
        return asin(max(-1.0, min(1.0, sinAlt))) * RAD2DEG
    }

    private fun lunarRiseSetMinutes(dayStartMillis: Long, lat: Double, lon: Double): Pair<Double?, Double?> {
        val horizon = 0.125
        var riseMin: Double? = null
        var setMin: Double? = null
        var prevAlt = moonAltitudeDeg(dayStartMillis, lat, lon) - horizon

        for (step in 1..48) {
            val mins = step * 30.0
            val t = dayStartMillis + (mins * 60_000.0).toLong()
            val alt = moonAltitudeDeg(t, lat, lon) - horizon
            if (prevAlt < 0 && alt >= 0 && riseMin == null) {
                val frac = -prevAlt / max(0.0001, alt - prevAlt)
                riseMin = (step - 1) * 30.0 + frac * 30.0
            } else if (prevAlt >= 0 && alt < 0 && setMin == null) {
                val frac = prevAlt / max(0.0001, prevAlt - alt)
                setMin = (step - 1) * 30.0 + frac * 30.0
            }
            prevAlt = alt
        }
        return riseMin to setMin
    }

    private fun norm360(angle: Double): Double {
        val r = angle % 360.0
        return if (r < 0) r + 360.0 else r
    }

    private fun formatHHMM(totalMinutes: Double): String {
        val wrapped = totalMinutes.roundToInt() % 1440
        val positive = if (wrapped < 0) wrapped + 1440 else wrapped
        return "%02d:%02d".format(positive / 60, positive % 60)
    }
}
