package dev.mugla.poseidon.core.model

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object TimeFormat {
    val istanbulZone: ZoneId = ZoneId.of("Europe/Istanbul")
    val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")
    val posixLocale: Locale = Locale.US

    private val formatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

    fun format(epochMillis: Long, pattern: String, english: Boolean = false): String {
        val key = "${if (english) "en" else "tr"}|$pattern"
        val formatter = formatterCache.computeIfAbsent(key) {
            DateTimeFormatter.ofPattern(pattern, if (english) posixLocale else turkishLocale)
                .withZone(istanbulZone)
        }
        return formatter.format(Instant.ofEpochMilli(epochMillis))
    }

    fun startOfDayMillis(epochMillis: Long): Long {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(istanbulZone)
        return zdt.toLocalDate().atStartOfDay(istanbulZone).toInstant().toEpochMilli()
    }

    fun localDate(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(istanbulZone).toLocalDate()

    fun zonedDateTime(epochMillis: Long): ZonedDateTime =
        Instant.ofEpochMilli(epochMillis).atZone(istanbulZone)

    fun isSameDay(aMillis: Long, bMillis: Long): Boolean =
        localDate(aMillis) == localDate(bMillis)

    fun isToday(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean =
        localDate(epochMillis) == localDate(nowMillis)

    fun addDays(epochMillis: Long, days: Long): Long =
        Instant.ofEpochMilli(epochMillis).atZone(istanbulZone).plusDays(days).toInstant().toEpochMilli()

    fun dayDifference(fromDayMillis: Long, toDayMillis: Long): Long =
        ChronoUnit.DAYS.between(localDate(fromDayMillis), localDate(toDayMillis))

    fun hourOfDay(epochMillis: Long): Int =
        Instant.ofEpochMilli(epochMillis).atZone(istanbulZone).hour

    fun minuteOfDay(epochMillis: Long): Int {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(istanbulZone)
        return zdt.hour * 60 + zdt.minute
    }

    fun atLocalTime(dayMillis: Long, hour: Int, minute: Int = 0): Long {
        val date = localDate(dayMillis)
        return date.atTime(hour, minute).atZone(istanbulZone).toInstant().toEpochMilli()
    }

    fun parseLocalIsoDateTime(value: String): Long? = runCatching {
        LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", posixLocale))
            .atZone(istanbulZone)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()

    fun parseLocalIsoDate(value: String): Long? = runCatching {
        LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE)
            .atStartOfDay(istanbulZone)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()

    fun parseInstantMillis(value: String): Long? = runCatching {
        Instant.parse(value).toEpochMilli()
    }.getOrElse {
        runCatching {
            ZonedDateTime.parse(value).toInstant().toEpochMilli()
        }.getOrNull()
    }

    fun formatNumber(value: Double, maxFractionDigits: Int = 1): String {
        val symbols = DecimalFormatSymbols(turkishLocale).apply {
            decimalSeparator = ','
        }
        val pattern = if (maxFractionDigits <= 0) "0" else "0." + "#".repeat(maxFractionDigits)
        val df = DecimalFormat(pattern, symbols)
        df.isGroupingUsed = false
        val safe = if (value.isFinite()) value else 0.0
        val rounded = if (maxFractionDigits <= 0) kotlin.math.round(safe) else safe
        return df.format(if (rounded == -0.0) 0.0 else rounded)
    }

    fun String.capitalizeTurkish(): String {
        if (isEmpty()) return this
        return replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(turkishLocale) else ch.toString()
        }
    }

    fun String.lowercaseTurkish(): String = lowercase(turkishLocale)
    fun String.uppercaseTurkish(): String = uppercase(turkishLocale)
}
