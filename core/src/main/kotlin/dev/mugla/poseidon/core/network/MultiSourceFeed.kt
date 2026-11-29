package dev.mugla.poseidon.core.network

import dev.mugla.poseidon.core.model.AirQualitySnapshot
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.ForecastPoint
import dev.mugla.poseidon.core.model.MultiSourceBundle
import dev.mugla.poseidon.core.model.RichHourlyPoint
import dev.mugla.poseidon.core.model.SourceDailySummary
import dev.mugla.poseidon.core.model.SourceHourlySample
import dev.mugla.poseidon.core.model.StationReading
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.core.model.WeatherSourceID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

object MultiSourceFeed {
    const val LAT = 37.2153
    const val LON = 28.3636

    // MARK: - 1. Open-Meteo Rich Hourly

    @Serializable
    private data class OpenMeteoRichResponse(val hourly: Hourly) {
        @Serializable
        data class Hourly(
            val time: List<String> = emptyList(),
            val temperature_2m: List<Double?> = emptyList(),
            val apparent_temperature: List<Double?> = emptyList(),
            val relative_humidity_2m: List<Double?> = emptyList(),
            val dew_point_2m: List<Double?> = emptyList(),
            val pressure_msl: List<Double?> = emptyList(),
            val wind_speed_10m: List<Double?> = emptyList(),
            val wind_gusts_10m: List<Double?> = emptyList(),
            val wind_direction_10m: List<Double?> = emptyList(),
            val rain: List<Double?> = emptyList(),
            val snowfall: List<Double?> = emptyList(),
            val precipitation: List<Double?> = emptyList(),
            val precipitation_probability: List<Int?>? = null,
            val cloud_cover: List<Double?> = emptyList(),
            val uv_index: List<Double?> = emptyList(),
            val visibility: List<Double?> = emptyList(),
            val weather_code: List<Int?> = emptyList(),
            val is_day: List<Int?> = emptyList()
        )
    }

    suspend fun fetchOpenMeteoRich(): List<RichHourlyPoint> {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$LAT&longitude=$LON" +
            "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,pressure_msl,wind_speed_10m,wind_gusts_10m,wind_direction_10m,rain,snowfall,precipitation,precipitation_probability,cloud_cover,uv_index,visibility,weather_code,is_day" +
            "&wind_speed_unit=ms&forecast_days=10&timezone=Europe%2FIstanbul"
        val decoded = runCatching {
            HttpClient.json.decodeFromString<OpenMeteoRichResponse>(HttpClient.getText(url, timeoutSeconds = 14))
        }.getOrNull() ?: return emptyList()

        val h = decoded.hourly
        return h.time.indices.mapNotNull { i ->
            val time = TimeFormat.parseLocalIsoDateTime(h.time[i]) ?: return@mapNotNull null
            val temp = h.temperature_2m.getOrNull(i) ?: return@mapNotNull null
            val rainVal = h.rain.getOrNull(i) ?: h.precipitation.getOrNull(i) ?: 0.0
            val snowVal = (h.snowfall.getOrNull(i) ?: 0.0) * 10.0
            val visKm = max(0.1, (h.visibility.getOrNull(i) ?: 16_000.0) / 1000.0)
            val wind = h.wind_speed_10m.getOrNull(i) ?: 0.0
            RichHourlyPoint(
                timeMillis = time,
                temperature = temp,
                feelsLike = h.apparent_temperature.getOrNull(i) ?: temp,
                humidity = h.relative_humidity_2m.getOrNull(i) ?: 50.0,
                dewPoint = h.dew_point_2m.getOrNull(i) ?: (temp - 5.0),
                pressure = h.pressure_msl.getOrNull(i) ?: 1015.0,
                windSpeed = wind,
                windGusts = h.wind_gusts_10m.getOrNull(i) ?: wind,
                windDirection = h.wind_direction_10m.getOrNull(i) ?: 0.0,
                rainMM = max(0.0, rainVal),
                snowMM = max(0.0, snowVal),
                precipProbability = h.precipitation_probability?.getOrNull(i) ?: if (rainVal > 0.1) 65 else 0,
                cloudCover = h.cloud_cover.getOrNull(i) ?: 0.0,
                uvIndex = max(0.0, h.uv_index.getOrNull(i) ?: 0.0),
                visibilityKm = visKm,
                condition = ForecastCondition.fromWMO(h.weather_code.getOrNull(i) ?: 2),
                isDaylight = (h.is_day.getOrNull(i) ?: 1) == 1
            )
        }
    }

    // MARK: - 2. Open-Meteo Multi-Model (ECMWF, ICON, GFS, ARPEGE)

    @Serializable
    private data class SingleModelResponse(
        val hourly: Hourly? = null,
        val daily: Daily? = null
    ) {
        @Serializable
        data class Hourly(
            val time: List<String> = emptyList(),
            val temperature_2m: List<Double?> = emptyList(),
            val precipitation: List<Double?> = emptyList(),
            val wind_speed_10m: List<Double?>? = null
        )

        @Serializable
        data class Daily(
            val time: List<String> = emptyList(),
            val temperature_2m_min: List<Double?> = emptyList(),
            val temperature_2m_max: List<Double?> = emptyList(),
            val precipitation_sum: List<Double?> = emptyList(),
            val precipitation_probability_max: List<Int?>? = null,
            val weather_code: List<Int?>? = null
        )
    }

    suspend fun fetchOpenMeteoModel(
        source: WeatherSourceID,
        modelKey: String
    ): Pair<List<SourceDailySummary>, List<SourceHourlySample>> {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$LAT&longitude=$LON&models=$modelKey" +
            "&hourly=temperature_2m,precipitation,wind_speed_10m" +
            "&daily=temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,weather_code" +
            "&wind_speed_unit=ms&forecast_days=10&timezone=Europe%2FIstanbul"

        val decoded = runCatching {
            HttpClient.json.decodeFromString<SingleModelResponse>(HttpClient.getText(url, timeoutSeconds = 14))
        }.getOrNull() ?: return emptyList<SourceDailySummary>() to emptyList()

        val daily = decoded.daily?.let { d ->
            d.time.indices.mapNotNull { i ->
                val day = TimeFormat.parseLocalIsoDate(d.time[i]) ?: return@mapNotNull null
                val lo = d.temperature_2m_min.getOrNull(i) ?: return@mapNotNull null
                val hi = d.temperature_2m_max.getOrNull(i) ?: return@mapNotNull null
                if (lo > hi) return@mapNotNull null
                val mm = max(0.0, d.precipitation_sum.getOrNull(i) ?: 0.0)
                val prob = d.precipitation_probability_max?.getOrNull(i)
                val cond = d.weather_code?.getOrNull(i)?.let(ForecastCondition::fromWMO)
                val rainText = "${TimeFormat.formatNumber(mm, 1)} mm"
                val detail = cond?.let { "${it.label.capitalizeTurkish()} · $rainText" } ?: rainText
                SourceDailySummary(
                    source = source,
                    dayMillis = day,
                    low = lo,
                    high = hi,
                    rainMM = mm,
                    precipProbability = prob,
                    rain = mm >= 0.2,
                    condition = cond,
                    detail = detail,
                    slots = null
                )
            }
        }.orEmpty()

        val hourly = decoded.hourly?.let { h ->
            h.time.indices.mapNotNull { i ->
                val t = TimeFormat.parseLocalIsoDateTime(h.time[i]) ?: return@mapNotNull null
                val temp = h.temperature_2m.getOrNull(i) ?: return@mapNotNull null
                SourceHourlySample(
                    source = source,
                    timeMillis = t,
                    temperature = temp,
                    rainMM = h.precipitation.getOrNull(i)?.let { max(0.0, it) },
                    windSpeed = h.wind_speed_10m?.getOrNull(i)
                )
            }
        }.orEmpty()

        return daily to hourly
    }

    // MARK: - 3. Open-Meteo Air Quality

    @Serializable
    private data class AirQualityResponse(val current: Current? = null) {
        @Serializable
        data class Current(
            val european_aqi: Int? = null,
            val pm2_5: Double? = null,
            val pm10: Double? = null
        )
    }

    suspend fun fetchAirQuality(): AirQualitySnapshot? {
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=$LAT&longitude=$LON&current=european_aqi,pm2_5,pm10&timezone=Europe%2FIstanbul"
        val current = runCatching {
            HttpClient.json.decodeFromString<AirQualityResponse>(HttpClient.getText(url, timeoutSeconds = 10)).current
        }.getOrNull() ?: return null
        val aqi = current.european_aqi ?: return null
        return AirQualitySnapshot(
            europeanAQI = aqi,
            pm25 = current.pm2_5 ?: 0.0,
            pm10 = current.pm10 ?: 0.0,
            observedAtMillis = System.currentTimeMillis()
        )
    }

    // MARK: - 4. MET Norway (Yr.no Locationforecast 2.0)

    @Serializable
    private data class MetNorwayResponse(val properties: Properties) {
        @Serializable
        data class Properties(val timeseries: List<Entry> = emptyList()) {
            @Serializable
            data class Entry(val time: String, val data: DataBlock) {
                @Serializable
                data class DataBlock(
                    val instant: InstantBlock,
                    val next_1_hours: NextBlock? = null,
                    val next_6_hours: NextBlock? = null
                ) {
                    @Serializable
                    data class InstantBlock(val details: Details) {
                        @Serializable
                        data class Details(
                            val air_temperature: Double? = null,
                            val wind_speed: Double? = null
                        )
                    }

                    @Serializable
                    data class NextBlock(
                        val summary: Summary? = null,
                        val details: Details? = null
                    ) {
                        @Serializable
                        data class Summary(val symbol_code: String? = null)

                        @Serializable
                        data class Details(val precipitation_amount: Double? = null)
                    }
                }
            }
        }
    }

    suspend fun fetchMetNorway(): Pair<List<SourceDailySummary>, List<SourceHourlySample>> {
        val url = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$LAT&lon=$LON"
        val decoded = runCatching {
            val raw = HttpClient.getText(
                url = url,
                headers = mapOf("User-Agent" to "PoseidonMenteseWeather/2.0 (dev.mugla.poseidon)"),
                timeoutSeconds = 14
            )
            HttpClient.json.decodeFromString<MetNorwayResponse>(raw)
        }.getOrNull() ?: return emptyList<SourceDailySummary>() to emptyList()

        val hourly = mutableListOf<SourceHourlySample>()
        data class Sample(val temp: Double, val rain: Double, val cond: ForecastCondition?)
        val byDay = LinkedHashMap<Long, MutableList<Sample>>()

        for (entry in decoded.properties.timeseries) {
            val millis = TimeFormat.parseInstantMillis(entry.time) ?: continue
            val temp = entry.data.instant.details.air_temperature ?: continue
            val rain1h = entry.data.next_1_hours?.details?.precipitation_amount
            val rain6h = entry.data.next_6_hours?.details?.precipitation_amount
            val rain = max(0.0, rain1h ?: rain6h?.div(6.0) ?: 0.0)
            val sym = entry.data.next_1_hours?.summary?.symbol_code ?: entry.data.next_6_hours?.summary?.symbol_code
            val cond = sym?.let(ForecastCondition::fromMetNorway)

            hourly.add(
                SourceHourlySample(
                    source = WeatherSourceID.MET_NORWAY,
                    timeMillis = millis,
                    temperature = temp,
                    rainMM = rain,
                    windSpeed = entry.data.instant.details.wind_speed
                )
            )
            val dayStart = TimeFormat.startOfDayMillis(millis)
            byDay.getOrPut(dayStart) { mutableListOf() }.add(Sample(temp, rain, cond))
        }

        val daily = byDay.entries.sortedBy { it.key }.mapNotNull { (day, samples) ->
            if (samples.size < 3) return@mapNotNull null
            val lo = samples.minOf { it.temp }
            val hi = samples.maxOf { it.temp }
            val totalRain = samples.sumOf { it.rain }
            val dominant = samples.mapNotNull { it.cond }.maxByOrNull { it.severityRank }
            val rainStr = "${TimeFormat.formatNumber(totalRain, 1)} mm"
            val detail = dominant?.let { "${it.label.capitalizeTurkish()} · $rainStr" } ?: rainStr
            SourceDailySummary(
                source = WeatherSourceID.MET_NORWAY,
                dayMillis = day,
                low = lo,
                high = hi,
                rainMM = totalRain,
                precipProbability = null,
                rain = totalRain >= 0.2,
                condition = dominant,
                detail = detail,
                slots = samples.size
            )
        }
        return daily to hourly
    }

    // MARK: - 5. MGM Official JSON API (+ HTML fallback)

    @Serializable
    private data class MGMMerkez(
        val merkezId: Int,
        val ilce: String? = null,
        val gunlukTahminIstNo: Int? = null,
        val saatlikTahminIstNo: Int? = null
    )

    @Serializable
    private data class MGMSonDurum(
        val sicaklik: Double? = null,
        val nem: Double? = null,
        val aktuelBasinc: Double? = null,
        val denizeIndirgenmisBasinc: Double? = null,
        val ruzgarHiz: Double? = null,
        val ruzgarYon: Double? = null,
        val yagis00Now: Double? = null,
        val hadiseKodu: String? = null,
        val veriZamani: String? = null
    )

    @Serializable
    private data class MGMGunluk(
        val tarihGun1: String? = null, val enDusukGun1: Double? = null, val enYuksekGun1: Double? = null, val hadiseGun1: String? = null,
        val tarihGun2: String? = null, val enDusukGun2: Double? = null, val enYuksekGun2: Double? = null, val hadiseGun2: String? = null,
        val tarihGun3: String? = null, val enDusukGun3: Double? = null, val enYuksekGun3: Double? = null, val hadiseGun3: String? = null,
        val tarihGun4: String? = null, val enDusukGun4: Double? = null, val enYuksekGun4: Double? = null, val hadiseGun4: String? = null,
        val tarihGun5: String? = null, val enDusukGun5: Double? = null, val enYuksekGun5: Double? = null, val hadiseGun5: String? = null
    )

    @Serializable
    private data class MGMSaatlikWrapper(val tahmin: List<Tahmin>? = null) {
        @Serializable
        data class Tahmin(
            val tarih: String? = null,
            val sicaklik: Double? = null,
            val ruzgarHizi: Double? = null
        )
    }

    private val mgmHeaders = mapOf(
        "Origin" to "https://www.mgm.gov.tr",
        "Referer" to "https://www.mgm.gov.tr/",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36"
    )

    private fun mgmValid(value: Double?, range: ClosedFloatingPointRange<Double>): Double? =
        value?.takeIf { it.isFinite() && it > -900.0 && it in range }

    private fun parseMGMDate(str: String?): Long? {
        if (str.isNullOrBlank()) return null
        TimeFormat.parseInstantMillis(str)?.let { return it }
        return runCatching {
            LocalDateTime.parse(str.substringBefore('.'), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        }.getOrNull()
    }

    suspend fun fetchMGM(dates: List<Long>): Triple<List<SourceDailySummary>, List<SourceHourlySample>, StationReading?> = coroutineScope {
        var merkezId = 94801
        var gunlukIst = 17292
        var saatlikIst = 17292

        runCatching {
            val raw = HttpClient.getText("https://servis.mgm.gov.tr/web/merkezler?il=Mugla", mgmHeaders, 10)
            val list = HttpClient.json.decodeFromString<List<MGMMerkez>>(raw)
            val target = list.firstOrNull {
                val ilce = it.ilce.orEmpty()
                ilce.contains("Menteşe", ignoreCase = true) || ilce.contains("Merkez", ignoreCase = true)
            } ?: list.firstOrNull()
            if (target != null) {
                merkezId = target.merkezId
                target.gunlukTahminIstNo?.let { gunlukIst = it }
                target.saatlikTahminIstNo?.let { saatlikIst = it }
            }
        }

        val liveDeferred = async {
            runCatching {
                val raw = HttpClient.getText("https://servis.mgm.gov.tr/web/sondurumlar?merkezid=$merkezId", mgmHeaders, 10)
                val s = HttpClient.json.decodeFromString<List<MGMSonDurum>>(raw).firstOrNull() ?: return@runCatching null
                val temp = mgmValid(s.sicaklik, -50.0..60.0) ?: return@runCatching null
                val obsMillis = parseMGMDate(s.veriZamani) ?: System.currentTimeMillis()
                val windMs = mgmValid(s.ruzgarHiz, 0.0..250.0)?.div(3.6)
                val pressure = mgmValid(s.denizeIndirgenmisBasinc, 850.0..1100.0)
                    ?: mgmValid(s.aktuelBasinc, 850.0..1100.0)
                StationReading(
                    id = "MGM-$merkezId",
                    name = "MGM Menteşe İstasyonu",
                    observedAtMillis = obsMillis,
                    temperature = temp,
                    humidity = mgmValid(s.nem, 0.0..100.0),
                    pressure = pressure,
                    windSpeed = windMs,
                    windDirection = mgmValid(s.ruzgarYon, 0.0..360.0),
                    rainMM = mgmValid(s.yagis00Now, 0.0..500.0),
                    condition = s.hadiseKodu?.let(ForecastCondition::fromMGMCode),
                    isOfficial = true
                )
            }.getOrNull()
        }

        val dailyDeferred = async {
            runCatching {
                val raw = HttpClient.getText("https://servis.mgm.gov.tr/web/tahminler/gunluk?istno=$gunlukIst", mgmHeaders, 10)
                val g = HttpClient.json.decodeFromString<List<MGMGunluk>>(raw).firstOrNull() ?: return@runCatching emptyList()
                data class MgmRow(val date: String?, val low: Double?, val high: Double?, val code: String?)
                val entries = listOf(
                    MgmRow(g.tarihGun1, g.enDusukGun1, g.enYuksekGun1, g.hadiseGun1),
                    MgmRow(g.tarihGun2, g.enDusukGun2, g.enYuksekGun2, g.hadiseGun2),
                    MgmRow(g.tarihGun3, g.enDusukGun3, g.enYuksekGun3, g.hadiseGun3),
                    MgmRow(g.tarihGun4, g.enDusukGun4, g.enYuksekGun4, g.hadiseGun4),
                    MgmRow(g.tarihGun5, g.enDusukGun5, g.enYuksekGun5, g.hadiseGun5)
                )
                entries.mapNotNull { row ->
                    val parsed = parseMGMDate(row.date) ?: return@mapNotNull null
                    val low = mgmValid(row.low, -50.0..60.0) ?: return@mapNotNull null
                    val high = mgmValid(row.high, -50.0..60.0) ?: return@mapNotNull null
                    if (low > high) return@mapNotNull null
                    val cond = row.code?.let(ForecastCondition::fromMGMCode) ?: ForecastCondition.PARTLY_CLOUDY
                    SourceDailySummary(
                        source = WeatherSourceID.MGM,
                        dayMillis = TimeFormat.startOfDayMillis(parsed),
                        low = low,
                        high = high,
                        rainMM = null,
                        precipProbability = null,
                        rain = cond.isWet,
                        condition = cond,
                        detail = cond.label,
                        slots = null
                    )
                }
            }.getOrElse { emptyList() }
        }

        val hourlyDeferred = async {
            runCatching {
                val raw = HttpClient.getText("https://servis.mgm.gov.tr/web/tahminler/saatlik?istno=$saatlikIst", mgmHeaders, 10)
                val list = HttpClient.json.decodeFromString<List<MGMSaatlikWrapper>>(raw).firstOrNull()?.tahmin
                    ?: return@runCatching emptyList()
                list.mapNotNull { item ->
                    val millis = parseMGMDate(item.tarih) ?: return@mapNotNull null
                    val temp = mgmValid(item.sicaklik, -50.0..60.0) ?: return@mapNotNull null
                    val windMs = mgmValid(item.ruzgarHizi, 0.0..250.0)?.div(3.6)
                    SourceHourlySample(
                        source = WeatherSourceID.MGM,
                        timeMillis = millis,
                        temperature = temp,
                        rainMM = null,
                        windSpeed = windMs
                    )
                }
            }.getOrElse { emptyList() }
        }

        val live = liveDeferred.await()
        var finalDaily = dailyDeferred.await()
        val apiHourly = hourlyDeferred.await()

        if (finalDaily.isEmpty()) {
            val html = runCatching { ComparisonFeed.html(ComparisonFeed.MGM_URL) }.getOrNull()
            if (html != null) {
                finalDaily = ComparisonFeed.mgm(html, dates).map { item ->
                    SourceDailySummary(
                        source = WeatherSourceID.MGM,
                        dayMillis = item.dayMillis,
                        low = item.low,
                        high = item.high,
                        rainMM = item.precipitationMM,
                        precipProbability = null,
                        rain = item.rain,
                        condition = ForecastCondition.fromTurkishPhrase(item.detail),
                        detail = item.detail,
                        slots = null
                    )
                }
            }
        }
        Triple(finalDaily, apiHourly, live)
    }

    // MARK: - 6. Weather Underground PWS (with Outlier Detection)

    suspend fun fetchPWS(referenceTemp: Double?): StationReading? {
        val html = runCatching { ComparisonFeed.html(ComparisonFeed.STATION_URL) }.getOrNull() ?: return null
        val widget = Regex("""(<temp-widget-view[^>]*>)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: return null
        if ("""data-pws-id="IMULA18"""" !in widget || """data-unit="m"""" !in widget) return null

        val tempStr = Regex("""data-temp="(-?[\d.]+)"""", RegexOption.IGNORE_CASE).find(widget)?.groupValues?.get(1)
            ?: return null
        val temp = tempStr.toDoubleOrNull() ?: return null
        val stamp = Regex("""data-obs-time-utc="([^"]+) \(""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: return null

        val obsMillis = runCatching {
            val formatter = DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'Z", Locale.US)
            ZonedDateTime.parse(stamp, formatter).toInstant().toEpochMilli()
        }.getOrNull() ?: return null

        var isOutlier = false
        var reason: String? = null
        if (referenceTemp != null && abs(temp - referenceTemp) > 5.0) {
            isOutlier = true
            reason = "Referans sıcaklıktan ${TimeFormat.formatNumber(abs(temp - referenceTemp), 1)} °C sapma"
        }
        if (System.currentTimeMillis() - obsMillis > 7_200_000L) {
            isOutlier = true
            reason = "2 saatten eski istasyon verisi"
        }
        return StationReading(
            id = "IMULA18",
            name = "Weather Underground · IMULA18",
            observedAtMillis = obsMillis,
            temperature = temp,
            isOfficial = false,
            isOutlier = isOutlier,
            outlierReason = reason
        )
    }

    // MARK: - Unified Concurrent Fetch

    suspend fun fetchAll(existingPoseidon: List<ForecastPoint>? = null): MultiSourceBundle = coroutineScope {
        val now = System.currentTimeMillis()
        val today = TimeFormat.startOfDayMillis(now)
        val dates = (0L until 10L).map { TimeFormat.addDays(today, it) }

        val poseidonDef = async {
            if (!existingPoseidon.isNullOrEmpty()) existingPoseidon
            else runCatching { ForecastFeed.fetchPoints() }.getOrElse { emptyList() }
        }
        val richDef = async { fetchOpenMeteoRich() }
        val ecmwfDef = async { fetchOpenMeteoModel(WeatherSourceID.ECMWF, "ecmwf_ifs025") }
        val iconDef = async { fetchOpenMeteoModel(WeatherSourceID.ICON, "icon_seamless") }
        val gfsDef = async { fetchOpenMeteoModel(WeatherSourceID.GFS, "gfs_seamless") }
        val arpegeDef = async { fetchOpenMeteoModel(WeatherSourceID.ARPEGE, "meteofrance_seamless") }
        val metNoDef = async { fetchMetNorway() }
        val mgmDef = async { fetchMGM(dates) }
        val forecaDef = async {
            val html = runCatching { ComparisonFeed.html(ComparisonFeed.FORECA_URL) }.getOrNull() ?: return@async emptyList()
            ComparisonFeed.foreca(html, dates).map { item ->
                SourceDailySummary(
                    source = WeatherSourceID.FORECA,
                    dayMillis = item.dayMillis,
                    low = item.low,
                    high = item.high,
                    rainMM = item.precipitationMM,
                    precipProbability = null,
                    rain = item.rain,
                    condition = if (item.rain == true) ForecastCondition.RAIN else null,
                    detail = item.detail,
                    slots = null
                )
            }
        }
        val aqiDef = async { fetchAirQuality() }

        val poseidon = poseidonDef.await()
        val richHourly = richDef.await()
        val ecmwf = ecmwfDef.await()
        val icon = iconDef.await()
        val gfs = gfsDef.await()
        val arpege = arpegeDef.await()
        val metNo = metNoDef.await()
        val mgmResult = mgmDef.await()
        val foreca = forecaDef.await()
        val aqi = aqiDef.await()

        val readAt = System.currentTimeMillis()
        val dailyBySource = LinkedHashMap<WeatherSourceID, List<SourceDailySummary>>()
        val hourlyBySource = LinkedHashMap<WeatherSourceID, List<SourceHourlySample>>()
        val sourceReadAt = LinkedHashMap<WeatherSourceID, Long>()

        if (poseidon.isNotEmpty()) {
            val pDaily = dates.mapNotNull { date ->
                val slots = poseidon.filter { TimeFormat.isSameDay(it.timeMillis, date) }
                if (slots.isEmpty()) return@mapNotNull null
                val lo = slots.minOf { it.temperature }
                val hi = slots.maxOf { it.temperature }
                val mm = slots.sumOf { it.rain }
                val cond = slots.mapNotNull { it.condition }.maxByOrNull { it.severityRank }
                val detail = "${TimeFormat.formatNumber(mm, 2)} mm"
                SourceDailySummary(
                    source = WeatherSourceID.POSEIDON,
                    dayMillis = date,
                    low = lo,
                    high = hi,
                    rainMM = mm,
                    precipProbability = null,
                    rain = if (mm > 0) true else if (slots.size == 8) false else null,
                    condition = cond,
                    detail = detail,
                    slots = slots.size
                )
            }
            if (pDaily.isNotEmpty()) {
                dailyBySource[WeatherSourceID.POSEIDON] = pDaily
                hourlyBySource[WeatherSourceID.POSEIDON] = poseidon.map {
                    SourceHourlySample(
                        source = WeatherSourceID.POSEIDON,
                        timeMillis = it.timeMillis,
                        temperature = it.temperature,
                        rainMM = it.rain / 3.0,
                        windSpeed = it.wind
                    )
                }
                sourceReadAt[WeatherSourceID.POSEIDON] = readAt
            }
        }

        fun register(
            id: WeatherSourceID,
            daily: List<SourceDailySummary>,
            hourly: List<SourceHourlySample> = emptyList()
        ) {
            if (daily.isNotEmpty()) {
                dailyBySource[id] = daily
                sourceReadAt[id] = readAt
            }
            if (hourly.isNotEmpty()) {
                hourlyBySource[id] = hourly
            }
        }

        register(WeatherSourceID.ECMWF, ecmwf.first, ecmwf.second)
        register(WeatherSourceID.ICON, icon.first, icon.second)
        register(WeatherSourceID.GFS, gfs.first, gfs.second)
        register(WeatherSourceID.ARPEGE, arpege.first, arpege.second)
        register(WeatherSourceID.MET_NORWAY, metNo.first, metNo.second)
        register(WeatherSourceID.MGM, mgmResult.first, mgmResult.second)
        register(WeatherSourceID.FORECA, foreca)

        val refTemp = mgmResult.third?.temperature
            ?: richHourly.firstOrNull { abs(it.timeMillis - now) <= 3_600_000L }?.temperature
        val pws = fetchPWS(refTemp)

        MultiSourceBundle(
            fetchedAtMillis = readAt,
            poseidonPoints = poseidon,
            richHourly = richHourly,
            dailyBySource = dailyBySource,
            hourlyBySource = hourlyBySource,
            sourceReadAt = sourceReadAt,
            officialStation = mgmResult.third,
            pwsStation = pws,
            airQuality = aqi
        )
    }
}
