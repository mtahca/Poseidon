package dev.mugla.poseidon.core.model

import dev.mugla.poseidon.core.model.TimeFormat.lowercaseTurkish
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class ForecastCondition(val label: String) {
    CLEAR("açık"),
    PARTLY_CLOUDY("parçalı bulutlu"),
    CLOUDY("bulutlu"),
    OVERCAST("kapalı"),
    FOG("sisli"),
    RAIN("yağmur"),
    THUNDERSTORM("gök gürültülü sağanak"),
    SNOW("kar"),
    MIXED("yağmur ve kar");

    val isWet: Boolean
        get() = this == RAIN || this == THUNDERSTORM || this == SNOW || this == MIXED

    val severityRank: Int
        get() = when (this) {
            THUNDERSTORM -> 8
            MIXED -> 7
            SNOW -> 6
            RAIN -> 5
            FOG -> 4
            OVERCAST -> 3
            CLOUDY -> 2
            PARTLY_CLOUDY -> 1
            CLEAR -> 0
        }

    companion object {
        fun fromWMO(code: Int): ForecastCondition = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY_CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            51, 53, 55, 56, 57, 61, 63, 65, 80, 81, 82 -> RAIN
            66, 67 -> MIXED
            71, 73, 75, 77, 85, 86 -> SNOW
            95, 96, 99 -> THUNDERSTORM
            else -> CLOUDY
        }

        fun fromMetNorway(symbolCode: String): ForecastCondition {
            val lower = symbolCode.lowercase()
            return when {
                "thunder" in lower -> THUNDERSTORM
                "sleet" in lower -> MIXED
                "snow" in lower -> SNOW
                "rain" in lower || "shower" in lower -> RAIN
                "fog" in lower -> FOG
                "clearsky" in lower || "fair" in lower -> CLEAR
                "partlycloudy" in lower -> PARTLY_CLOUDY
                else -> CLOUDY
            }
        }

        fun fromMGMCode(code: String): ForecastCondition = when (code.uppercase()) {
            "A" -> CLEAR
            "AB", "PB" -> PARTLY_CLOUDY
            "CB" -> CLOUDY
            "SIS", "PUS", "DMN" -> FOG
            "HY", "Y", "KY", "HSY", "SY", "KSY", "MSY" -> RAIN
            "GSY", "KGY" -> THUNDERSTORM
            "KKY" -> MIXED
            "HKY", "K", "YKY" -> SNOW
            else -> CLOUDY
        }

        fun fromTurkishPhrase(phrase: String): ForecastCondition {
            val p = phrase.lowercaseTurkish()
            return when {
                "gök" in p || "fırtına" in p -> THUNDERSTORM
                "karla karışık" in p -> MIXED
                "kar" in p -> SNOW
                "sağanak" in p || "yağmur" in p || "yağış" in p -> RAIN
                "sis" in p || "pus" in p -> FOG
                "açık" in p || "güneşli" in p -> CLEAR
                "az bulutlu" in p || "parçalı" in p -> PARTLY_CLOUDY
                "çok bulutlu" in p || "kapalı" in p -> OVERCAST
                else -> CLOUDY
            }
        }
    }
}

@Serializable
data class ForecastPoint(
    val timeMillis: Long,
    val temperature: Double,
    val wind: Double,
    val snow: Double,
    val rain: Double,
    val pressure: Double,
    val cloudCode: Double? = null,
    val windDirection: Double? = null
) {
    fun label(format: String): String = TimeFormat.format(timeMillis, format)

    val precipitation: ForecastCondition?
        get() = when {
            rain > 0 && snow > 0 -> ForecastCondition.MIXED
            snow > 0 -> ForecastCondition.SNOW
            rain > 0 -> ForecastCondition.RAIN
            else -> null
        }

    val condition: ForecastCondition?
        get() = precipitation ?: sky

    private val sky: ForecastCondition?
        get() {
            val c = cloudCode ?: return null
            if (c !in 0.0..13.0) return null
            return when {
                c <= 2.0 -> ForecastCondition.CLEAR
                c <= 4.0 -> ForecastCondition.PARTLY_CLOUDY
                c <= 8.0 -> ForecastCondition.CLOUDY
                else -> ForecastCondition.OVERCAST
            }
        }
}

@Serializable
enum class WeatherSourceID(
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val baseWeight: Double
) {
    POSEIDON("Poseidon · HCMR", "Poseidon", "Ege & Akdeniz yüksek çözünürlük", 1.30),
    ECMWF("ECMWF IFS", "ECMWF", "Avrupa Orta Vadeli Tahmin Merkezi", 1.35),
    ICON("DWD ICON", "ICON", "Alman Meteoroloji Servisi (EU)", 1.15),
    MGM("MGM", "MGM", "Meteoroloji Genel Müdürlüğü", 1.15),
    MET_NORWAY("MET Norway", "MET No", "Norveç Meteoroloji Enstitüsü", 1.05),
    ARPEGE("Météo-France", "ARPEGE", "Akdeniz bölgesel modeli", 1.00),
    GFS("NOAA GFS", "GFS", "ABD Küresel Tahmin Sistemi", 0.90),
    FORECA("Foreca", "Foreca", "Ticari çoklu model sentezi", 1.05)
}

@Serializable
data class RichHourlyPoint(
    val timeMillis: Long,
    val temperature: Double,
    val feelsLike: Double,
    val humidity: Double,
    val dewPoint: Double,
    val pressure: Double,
    val windSpeed: Double,
    val windGusts: Double,
    val windDirection: Double,
    val rainMM: Double,
    val snowMM: Double,
    val precipProbability: Int,
    val cloudCover: Double,
    val uvIndex: Double,
    val visibilityKm: Double,
    val condition: ForecastCondition,
    val isDaylight: Boolean
) {
    val compassDirection: String
        get() = compassFromDegrees(windDirection)
}

fun compassFromDegrees(degrees: Double): String {
    val dirs = arrayOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")
    val normalized = ((degrees % 360.0) + 360.0) % 360.0
    val idx = ((normalized + 22.5) / 45.0).toInt() % 8
    return dirs[idx]
}

@Serializable
data class SourceDailySummary(
    val source: WeatherSourceID,
    val dayMillis: Long,
    val low: Double,
    val high: Double,
    val rainMM: Double? = null,
    val precipProbability: Int? = null,
    val rain: Boolean? = null,
    val condition: ForecastCondition? = null,
    val detail: String,
    val slots: Int? = null
)

@Serializable
data class SourceHourlySample(
    val source: WeatherSourceID,
    val timeMillis: Long,
    val temperature: Double,
    val rainMM: Double? = null,
    val windSpeed: Double? = null
)

@Serializable
data class StationReading(
    val id: String,
    val name: String,
    val observedAtMillis: Long,
    val temperature: Double,
    val humidity: Double? = null,
    val pressure: Double? = null,
    val windSpeed: Double? = null,
    val windDirection: Double? = null,
    val rainMM: Double? = null,
    val condition: ForecastCondition? = null,
    val isOfficial: Boolean,
    val isOutlier: Boolean = false,
    val outlierReason: String? = null
)

@Serializable
data class AirQualitySnapshot(
    val europeanAQI: Int,
    val pm25: Double,
    val pm10: Double,
    val observedAtMillis: Long
) {
    val categoryLabel: String
        get() = when {
            europeanAQI < 20 -> "Çok İyi"
            europeanAQI < 40 -> "İyi"
            europeanAQI < 60 -> "Orta"
            europeanAQI < 80 -> "Hassas"
            europeanAQI < 100 -> "Kötü"
            else -> "Çok Kötü"
        }
}

@Serializable
data class MultiSourceBundle(
    val fetchedAtMillis: Long,
    val poseidonPoints: List<ForecastPoint> = emptyList(),
    val richHourly: List<RichHourlyPoint> = emptyList(),
    val dailyBySource: Map<WeatherSourceID, List<SourceDailySummary>> = emptyMap(),
    val hourlyBySource: Map<WeatherSourceID, List<SourceHourlySample>> = emptyMap(),
    val sourceReadAt: Map<WeatherSourceID, Long> = emptyMap(),
    val officialStation: StationReading? = null,
    val pwsStation: StationReading? = null,
    val airQuality: AirQualitySnapshot? = null
) {
    companion object {
        val EMPTY = MultiSourceBundle(fetchedAtMillis = 0L)
    }
}

@Serializable
enum class ConfidenceLevel(val label: String, val detail: String) {
    HIGH("Yüksek", "Modeller güçlü biçimde hemfikir"),
    MEDIUM("Orta", "Kaynaklar arasında küçük farklar var"),
    LOW("Düşük", "Modeller ayrışıyor, belirsizlik yüksek")
}

@Serializable
enum class PressureTrend(val label: String, val symbol: String) {
    RISING("Yükseliyor", "↑"),
    STEADY("Sabit", "="),
    FALLING("Düşüyor", "↓")
}

@Serializable
data class SourceAccuracyScore(
    val source: WeatherSourceID,
    val sampleDays: Int,
    val tempMAE: Double? = null,
    val lowBias: Double,
    val highBias: Double,
    val rainHitRate: Double? = null,
    val dynamicWeight: Double
) {
    val normalizedShareLabel: String
        get() = "${(dynamicWeight * 100.0).roundToInt()}%"
}

@Serializable
data class MultiSourceEdition(
    val savedAtMillis: Long,
    val dailyBySource: Map<WeatherSourceID, List<SourceDailySummary>>
)

@Serializable
data class ObservedDayRecord(
    val dateKey: String,
    val minTemp: Double,
    val maxTemp: Double,
    val maxRainMM: Double,
    val sampleCount: Int
)

@Serializable
data class HistoricalWeatherDay(
    val date: String,
    val lowC: Double,
    val highC: Double,
    val totalPrecipitationMM: Double
)

@Serializable
data class SourceDay(
    val dayMillis: Long,
    val low: Double,
    val high: Double,
    val rain: Boolean? = null,
    val detail: String,
    val precipitationMM: Double? = null
)

data class ConsensusDay(
    val dayMillis: Long,
    val low: Double,
    val high: Double,
    val rainMM: Double,
    val precipProbability: Int,
    val condition: ForecastCondition,
    val confidence: ConfidenceLevel,
    val tempSpread: Double,
    val sources: Map<WeatherSourceID, SourceDailySummary>,
    val hourly: List<RichHourlyPoint>,
    val poseidonSlots: Int
)

data class CurrentConditions(
    val timeMillis: Long,
    val temperature: Double,
    val feelsLike: Double,
    val condition: ForecastCondition,
    val isDaylight: Boolean,
    val humidity: Double,
    val dewPoint: Double,
    val pressure: Double,
    val pressureTrend: PressureTrend,
    val windSpeed: Double,
    val windGusts: Double,
    val windDirection: Double,
    val cloudCover: Double,
    val uvIndex: Double,
    val visibilityKm: Double,
    val rainRateMM: Double,
    val precipProbability: Int,
    val isFromOfficialStation: Boolean,
    val stationTimestampMillis: Long?
) {
    val compassDirection: String get() = compassFromDegrees(windDirection)

    val humidityComfort: String
        get() = when {
            humidity < 35 -> "Kuru"
            humidity < 60 -> "İdeal"
            humidity < 75 -> "Nemli"
            else -> "Bunaltıcı"
        }

    val uvCategory: String
        get() = when {
            uvIndex < 3 -> "Düşük"
            uvIndex < 6 -> "Orta"
            uvIndex < 8 -> "Yüksek"
            uvIndex < 11 -> "Çok Yüksek"
            else -> "Aşırı"
        }

    val cloudDescription: String
        get() = when {
            cloudCover < 15 -> "Gökyüzü açık."
            cloudCover < 35 -> "Gökyüzü çoğunlukla açık."
            cloudCover < 65 -> "Yer yer bulutlu."
            cloudCover < 88 -> "Çoğunlukla bulutlu."
            else -> "Gökyüzü kapalı."
        }

    val visibilityDescription: String
        get() = when {
            visibilityKm >= 12 -> "Görüş mesafesi son derece net."
            visibilityKm >= 6 -> "Görüş mesafesi iyi."
            visibilityKm >= 2 -> "Hafif puslu görüş."
            else -> "Sis veya yağış nedeniyle görüş düşük."
        }
}

data class ConsensusSnapshot(
    val generatedAtMillis: Long,
    val current: CurrentConditions,
    val days: List<ConsensusDay>,
    val hourly: List<RichHourlyPoint>,
    val scores: List<SourceAccuracyScore>,
    val activeSources: List<WeatherSourceID>,
    val officialStation: StationReading?,
    val pwsStation: StationReading?,
    val airQuality: AirQualitySnapshot?,
    val poseidonPoints: List<ForecastPoint>,
    val sourceReadAt: Map<WeatherSourceID, Long>,
    val bundle: MultiSourceBundle
) {
    fun sharedSummary(aiHeadline: String?, nowMillis: Long = System.currentTimeMillis()): SharedForecastSummary {
        val today = days.firstOrNull()
        val upcomingHours = hourly.filter { it.timeMillis >= nowMillis - 1_800_000L }
        val fallbackHeadline = today?.let { dev.mugla.poseidon.core.engine.ForecastSummary.consensusHero(it, isToday = true, nowMillis = nowMillis) }
            ?: "Menteşe için ${activeSources.size} kaynak sentezlendi."
        val confText = today?.let { "${it.confidence.label} uyum · ${activeSources.size} kaynak" }
            ?: "${activeSources.size} kaynak"
        return SharedForecastSummary(
            generatedAtMillis = generatedAtMillis,
            temperature = current.temperature,
            feelsLike = current.feelsLike,
            condition = current.condition,
            isDaylight = current.isDaylight,
            todayLow = today?.low ?: current.temperature,
            todayHigh = today?.high ?: current.temperature,
            rainMMToday = today?.rainMM ?: 0.0,
            precipProbability = today?.precipProbability ?: current.precipProbability,
            windSpeed = current.windSpeed,
            humidity = current.humidity.roundToInt(),
            pressure = current.pressure,
            uvIndex = current.uvIndex,
            sourceCount = activeSources.size,
            confidenceLabel = confText,
            headline = if (!aiHeadline.isNullOrBlank()) aiHeadline else fallbackHeadline,
            hourly = upcomingHours.take(12).map {
                SharedForecastSummary.HourItem(
                    timeMillis = it.timeMillis,
                    temperature = it.temperature,
                    rainMM = it.rainMM,
                    precipProbability = it.precipProbability,
                    condition = it.condition,
                    isDaylight = it.isDaylight
                )
            },
            daily = days.take(7).map {
                SharedForecastSummary.DayItem(
                    dayMillis = it.dayMillis,
                    low = it.low,
                    high = it.high,
                    rainMM = it.rainMM,
                    precipProbability = it.precipProbability,
                    condition = it.condition
                )
            }
        )
    }
}

@Serializable
data class SharedForecastSummary(
    val generatedAtMillis: Long,
    val temperature: Double,
    val feelsLike: Double,
    val condition: ForecastCondition,
    val isDaylight: Boolean,
    val todayLow: Double,
    val todayHigh: Double,
    val rainMMToday: Double,
    val precipProbability: Int,
    val windSpeed: Double,
    val humidity: Int? = null,
    val pressure: Double,
    val uvIndex: Double? = null,
    val sourceCount: Int,
    val confidenceLabel: String,
    val headline: String,
    val hourly: List<HourItem>,
    val daily: List<DayItem>
) {
    @Serializable
    data class HourItem(
        val timeMillis: Long,
        val temperature: Double,
        val rainMM: Double,
        val precipProbability: Int,
        val condition: ForecastCondition,
        val isDaylight: Boolean
    )

    @Serializable
    data class DayItem(
        val dayMillis: Long,
        val low: Double,
        val high: Double,
        val rainMM: Double,
        val precipProbability: Int,
        val condition: ForecastCondition
    )
}
