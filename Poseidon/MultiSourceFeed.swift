import Foundation

enum WeatherSourceID: String, Codable, CaseIterable, Identifiable, Sendable {
    case poseidon
    case ecmwf
    case icon
    case mgm
    case metNorway
    case arpege
    case gfs
    case foreca

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .poseidon: "Poseidon · HCMR"
        case .ecmwf: "ECMWF IFS"
        case .icon: "DWD ICON"
        case .mgm: "MGM"
        case .metNorway: "MET Norway"
        case .arpege: "Météo-France"
        case .gfs: "NOAA GFS"
        case .foreca: "Foreca"
        }
    }

    var shortName: String {
        switch self {
        case .poseidon: "Poseidon"
        case .ecmwf: "ECMWF"
        case .icon: "ICON"
        case .mgm: "MGM"
        case .metNorway: "MET No"
        case .arpege: "ARPEGE"
        case .gfs: "GFS"
        case .foreca: "Foreca"
        }
    }

    var subtitle: String {
        switch self {
        case .poseidon: "Ege & Akdeniz yüksek çözünürlük"
        case .ecmwf: "Avrupa Orta Vadeli Tahmin Merkezi"
        case .icon: "Alman Meteoroloji Servisi (EU)"
        case .mgm: "Meteoroloji Genel Müdürlüğü"
        case .metNorway: "Norveç Meteoroloji Enstitüsü"
        case .arpege: "Akdeniz bölgesel modeli"
        case .gfs: "ABD Küresel Tahmin Sistemi"
        case .foreca: "Ticari çoklu model sentezi"
        }
    }

    /// Prior base weights tuned for Menteşe (Aegean/Mediterranean ~650m inland basin).
    var baseWeight: Double {
        switch self {
        case .ecmwf: 1.35
        case .poseidon: 1.30
        case .icon: 1.15
        case .mgm: 1.15
        case .metNorway: 1.05
        case .foreca: 1.05
        case .arpege: 1.00
        case .gfs: 0.90
        }
    }
}

struct RichHourlyPoint: Identifiable, Codable, Sendable {
    let time: Date
    let temperature: Double
    let feelsLike: Double
    let humidity: Double
    let dewPoint: Double
    let pressure: Double
    let windSpeed: Double
    let windGusts: Double
    let windDirection: Double
    let rainMM: Double
    let snowMM: Double
    let precipProbability: Int
    let cloudCover: Double
    let uvIndex: Double
    let visibilityKm: Double
    let condition: ForecastCondition
    let isDaylight: Bool

    var id: Date { time }

    var compassDirection: String {
        let dirs = ["K", "KD", "D", "GD", "G", "GB", "B", "KB"]
        let idx = Int(((windDirection.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360) + 22.5) / 45.0) % 8
        return dirs[idx]
    }
}

struct SourceDailySummary: Codable, Sendable {
    let source: WeatherSourceID
    let day: Date
    let low: Double
    let high: Double
    let rainMM: Double?
    let precipProbability: Int?
    let rain: Bool?
    let condition: ForecastCondition?
    let detail: String
    let slots: Int?
}

struct SourceHourlySample: Codable, Sendable {
    let source: WeatherSourceID
    let time: Date
    let temperature: Double
    let rainMM: Double?
    let windSpeed: Double?
}

struct StationReading: Codable, Sendable {
    let id: String
    let name: String
    let observedAt: Date
    let temperature: Double
    let humidity: Double?
    let pressure: Double?
    let windSpeed: Double?
    let windDirection: Double?
    let rainMM: Double?
    let condition: ForecastCondition?
    let isOfficial: Bool
    var isOutlier: Bool = false
    var outlierReason: String? = nil
}

struct AirQualitySnapshot: Codable, Sendable {
    let europeanAQI: Int
    let pm25: Double
    let pm10: Double
    let observedAt: Date

    var categoryLabel: String {
        switch europeanAQI {
        case ..<20: "Çok İyi"
        case 20..<40: "İyi"
        case 40..<60: "Orta"
        case 60..<80: "Hassas"
        case 80..<100: "Kötü"
        default: "Çok Kötü"
        }
    }
}

struct MultiSourceBundle: Codable, Sendable {
    let fetchedAt: Date
    var poseidonPoints: [ForecastPoint]
    var richHourly: [RichHourlyPoint]
    var dailyBySource: [WeatherSourceID: [SourceDailySummary]]
    var hourlyBySource: [WeatherSourceID: [SourceHourlySample]]
    var sourceReadAt: [WeatherSourceID: Date]
    var officialStation: StationReading?
    var pwsStation: StationReading?
    var airQuality: AirQualitySnapshot?

    static let empty = MultiSourceBundle(
        fetchedAt: .distantPast,
        poseidonPoints: [],
        richHourly: [],
        dailyBySource: [:],
        hourlyBySource: [:],
        sourceReadAt: [:],
        officialStation: nil,
        pwsStation: nil,
        airQuality: nil
    )
}

enum MultiSourceFeed {
    static let lat = 37.2153
    static let lon = 28.3636

    private static func parseLocalISO(_ string: String, withTime: Bool) -> Date? {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = ForecastPoint.calendar.timeZone
        f.dateFormat = withTime ? "yyyy-MM-dd'T'HH:mm" : "yyyy-MM-dd"
        return f.date(from: string)
    }

    private static func data(from url: URL, headers: [String: String] = [:], timeout: TimeInterval = 15) async throws -> Data {
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        let (bytes, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return bytes
    }

    // MARK: - 1. Open-Meteo Rich Hourly (Full Physical Metrics)

    private struct OpenMeteoRichResponse: Decodable {
        struct Hourly: Decodable {
            let time: [String]
            let temperature_2m: [Double?]
            let apparent_temperature: [Double?]
            let relative_humidity_2m: [Double?]
            let dew_point_2m: [Double?]
            let pressure_msl: [Double?]
            let wind_speed_10m: [Double?]
            let wind_gusts_10m: [Double?]
            let wind_direction_10m: [Double?]
            let rain: [Double?]
            let snowfall: [Double?]
            let precipitation: [Double?]
            let precipitation_probability: [Int?]?
            let cloud_cover: [Double?]
            let uv_index: [Double?]
            let visibility: [Double?]
            let weather_code: [Int?]
            let is_day: [Int?]
        }
        let hourly: Hourly
    }

    static func fetchOpenMeteoRich() async -> [RichHourlyPoint] {
        var comps = URLComponents(string: "https://api.open-meteo.com/v1/forecast")!
        comps.queryItems = [
            URLQueryItem(name: "latitude", value: "\(lat)"),
            URLQueryItem(name: "longitude", value: "\(lon)"),
            URLQueryItem(name: "hourly", value: "temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,pressure_msl,wind_speed_10m,wind_gusts_10m,wind_direction_10m,rain,snowfall,precipitation,precipitation_probability,cloud_cover,uv_index,visibility,weather_code,is_day"),
            URLQueryItem(name: "wind_speed_unit", value: "ms"),
            URLQueryItem(name: "forecast_days", value: "10"),
            URLQueryItem(name: "timezone", value: "Europe/Istanbul")
        ]
        guard let url = comps.url,
              let bytes = try? await data(from: url, timeout: 14),
              let decoded = try? JSONDecoder().decode(OpenMeteoRichResponse.self, from: bytes) else {
            return []
        }
        let h = decoded.hourly
        return h.time.indices.compactMap { i in
            guard let time = parseLocalISO(h.time[i], withTime: true),
                  let temp = h.temperature_2m[i] else { return nil }
            let rainVal = h.rain[i] ?? h.precipitation[i] ?? 0
            let snowVal = (h.snowfall[i] ?? 0) * 10.0 // cm -> mm water eq approx
            let visKm = max(0.1, (h.visibility[i] ?? 16_000) / 1000.0)
            return RichHourlyPoint(
                time: time,
                temperature: temp,
                feelsLike: h.apparent_temperature[i] ?? temp,
                humidity: h.relative_humidity_2m[i] ?? 50,
                dewPoint: h.dew_point_2m[i] ?? (temp - 5),
                pressure: h.pressure_msl[i] ?? 1015,
                windSpeed: h.wind_speed_10m[i] ?? 0,
                windGusts: h.wind_gusts_10m[i] ?? (h.wind_speed_10m[i] ?? 0),
                windDirection: h.wind_direction_10m[i] ?? 0,
                rainMM: max(0, rainVal),
                snowMM: max(0, snowVal),
                precipProbability: h.precipitation_probability?[i] ?? (rainVal > 0.1 ? 65 : 0),
                cloudCover: h.cloud_cover[i] ?? 0,
                uvIndex: max(0, h.uv_index[i] ?? 0),
                visibilityKm: visKm,
                condition: ForecastCondition.fromWMO(h.weather_code[i] ?? 2),
                isDaylight: (h.is_day[i] ?? 1) == 1
            )
        }
    }

    // MARK: - 2. Open-Meteo Multi-Model (ECMWF, ICON, GFS, ARPEGE)

    private struct SingleModelResponse: Decodable {
        struct Hourly: Decodable {
            let time: [String]
            let temperature_2m: [Double?]
            let precipitation: [Double?]
            let wind_speed_10m: [Double?]?
        }
        struct Daily: Decodable {
            let time: [String]
            let temperature_2m_min: [Double?]
            let temperature_2m_max: [Double?]
            let precipitation_sum: [Double?]
            let precipitation_probability_max: [Int?]?
            let weather_code: [Int?]?
        }
        let hourly: Hourly?
        let daily: Daily?
    }

    static func fetchOpenMeteoModel(source: WeatherSourceID, modelKey: String) async -> ([SourceDailySummary], [SourceHourlySample]) {
        var comps = URLComponents(string: "https://api.open-meteo.com/v1/forecast")!
        comps.queryItems = [
            URLQueryItem(name: "latitude", value: "\(lat)"),
            URLQueryItem(name: "longitude", value: "\(lon)"),
            URLQueryItem(name: "models", value: modelKey),
            URLQueryItem(name: "hourly", value: "temperature_2m,precipitation,wind_speed_10m"),
            URLQueryItem(name: "daily", value: "temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,weather_code"),
            URLQueryItem(name: "wind_speed_unit", value: "ms"),
            URLQueryItem(name: "forecast_days", value: "10"),
            URLQueryItem(name: "timezone", value: "Europe/Istanbul")
        ]
        guard let url = comps.url,
              let bytes = try? await data(from: url, timeout: 14),
              let decoded = try? JSONDecoder().decode(SingleModelResponse.self, from: bytes) else {
            return ([], [])
        }

        let locale = Locale(identifier: "tr_TR")
        var daily: [SourceDailySummary] = []
        if let d = decoded.daily {
            for i in d.time.indices {
                guard let day = parseLocalISO(d.time[i], withTime: false),
                      let lo = d.temperature_2m_min[i],
                      let hi = d.temperature_2m_max[i],
                      lo <= hi else { continue }
                let mm = max(0, d.precipitation_sum[i] ?? 0)
                let prob = d.precipitation_probability_max?[i]
                let cond = d.weather_code?[i].map(ForecastCondition.fromWMO)
                let rainText = mm.formatted(.number.locale(locale).precision(.fractionLength(0...1))) + " mm"
                let detail = cond.map { "\($0.rawValue.capitalized(with: locale)) · \(rainText)" } ?? rainText
                daily.append(SourceDailySummary(
                    source: source, day: day, low: lo, high: hi,
                    rainMM: mm, precipProbability: prob, rain: mm >= 0.2,
                    condition: cond, detail: detail, slots: nil
                ))
            }
        }

        var hourly: [SourceHourlySample] = []
        if let h = decoded.hourly {
            for i in h.time.indices {
                guard let t = parseLocalISO(h.time[i], withTime: true),
                      let temp = h.temperature_2m[i] else { continue }
                hourly.append(SourceHourlySample(
                    source: source, time: t, temperature: temp,
                    rainMM: h.precipitation[i].map { max(0, $0) },
                    windSpeed: h.wind_speed_10m?[i]
                ))
            }
        }
        return (daily, hourly)
    }

    // MARK: - 3. Open-Meteo Air Quality

    private struct AirQualityResponse: Decodable {
        struct Current: Decodable {
            let european_aqi: Int?
            let pm2_5: Double?
            let pm10: Double?
        }
        let current: Current?
    }

    static func fetchAirQuality() async -> AirQualitySnapshot? {
        var comps = URLComponents(string: "https://air-quality-api.open-meteo.com/v1/air-quality")!
        comps.queryItems = [
            URLQueryItem(name: "latitude", value: "\(lat)"),
            URLQueryItem(name: "longitude", value: "\(lon)"),
            URLQueryItem(name: "current", value: "european_aqi,pm2_5,pm10"),
            URLQueryItem(name: "timezone", value: "Europe/Istanbul")
        ]
        guard let url = comps.url,
              let bytes = try? await data(from: url, timeout: 10),
              let decoded = try? JSONDecoder().decode(AirQualityResponse.self, from: bytes),
              let current = decoded.current,
              let aqi = current.european_aqi else { return nil }
        return AirQualitySnapshot(
            europeanAQI: aqi,
            pm25: current.pm2_5 ?? 0,
            pm10: current.pm10 ?? 0,
            observedAt: Date()
        )
    }

    // MARK: - 4. MET Norway (Yr.no Locationforecast 2.0)

    private struct MetNorwayResponse: Decodable {
        struct Properties: Decodable {
            struct Entry: Decodable {
                struct DataBlock: Decodable {
                    struct Instant: Decodable {
                        struct Details: Decodable {
                            let air_temperature: Double?
                            let wind_speed: Double?
                        }
                        let details: Details
                    }
                    struct NextBlock: Decodable {
                        struct Summary: Decodable { let symbol_code: String? }
                        struct Details: Decodable { let precipitation_amount: Double? }
                        let summary: Summary?
                        let details: Details?
                    }
                    let instant: Instant
                    let next_1_hours: NextBlock?
                    let next_6_hours: NextBlock?
                }
                let time: String
                let data: DataBlock
            }
            let timeseries: [Entry]
        }
        let properties: Properties
    }

    static func fetchMetNorway() async -> ([SourceDailySummary], [SourceHourlySample]) {
        guard let url = URL(string: "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=\(lat)&lon=\(lon)") else {
            return ([], [])
        }
        let headers = ["User-Agent": "PoseidonMenteseWeather/2.0 (dev.mugla.poseidon)"]
        guard let bytes = try? await data(from: url, headers: headers, timeout: 14),
              let decoded = try? JSONDecoder().decode(MetNorwayResponse.self, from: bytes) else {
            return ([], [])
        }

        let iso = ISO8601DateFormatter()
        let cal = ForecastPoint.calendar
        let locale = Locale(identifier: "tr_TR")

        var hourly: [SourceHourlySample] = []
        var byDay: [Date: [(temp: Double, rain: Double, cond: ForecastCondition?)]] = [:]

        for entry in decoded.properties.timeseries {
            guard let date = iso.date(from: entry.time),
                  let temp = entry.data.instant.details.air_temperature else { continue }
            let rain1h = entry.data.next_1_hours?.details?.precipitation_amount
            let rain6h = entry.data.next_6_hours?.details?.precipitation_amount
            let rain = rain1h ?? (rain6h.map { $0 / 6.0 }) ?? 0
            let sym = entry.data.next_1_hours?.summary?.symbol_code ?? entry.data.next_6_hours?.summary?.symbol_code
            let cond = sym.map(ForecastCondition.fromMetNorway)

            hourly.append(SourceHourlySample(
                source: .metNorway, time: date, temperature: temp,
                rainMM: max(0, rain), windSpeed: entry.data.instant.details.wind_speed
            ))
            let dayStart = cal.startOfDay(for: date)
            byDay[dayStart, default: []].append((temp, max(0, rain), cond))
        }

        let daily: [SourceDailySummary] = byDay.keys.sorted().compactMap { day in
            guard let samples = byDay[day], samples.count >= 3 else { return nil }
            guard let lo = samples.map(\.temp).min(), let hi = samples.map(\.temp).max() else { return nil }
            // Sum hourly rain where spaced ~1h, scaled cleanly for 6h tail
            let totalRain = samples.reduce(0.0) { $0 + $1.rain }
            let dominantCond = samples.compactMap(\.cond).max { $0.severityRank < $1.severityRank }
            let rainStr = totalRain.formatted(.number.locale(locale).precision(.fractionLength(0...1))) + " mm"
            let detail = dominantCond.map { "\($0.rawValue.capitalized(with: locale)) · \(rainStr)" } ?? rainStr
            return SourceDailySummary(
                source: .metNorway, day: day, low: lo, high: hi,
                rainMM: totalRain, precipProbability: nil, rain: totalRain >= 0.2,
                condition: dominantCond, detail: detail, slots: samples.count
            )
        }
        return (daily, hourly)
    }

    // MARK: - 5. MGM Official JSON API (+ HTML fallback)

    private struct MGMMerkez: Decodable {
        let merkezId: Int
        let ilce: String?
        let gunlukTahminIstNo: Int?
        let saatlikTahminIstNo: Int?
    }

    private struct MGMSonDurum: Decodable {
        let sicaklik: Double?
        let nem: Double?
        let aktuelBasinc: Double?
        let denizeIndirgenmisBasinc: Double?
        let ruzgarHiz: Double?
        let ruzgarYon: Double?
        let yagis00Now: Double?
        let hadiseKodu: String?
        let veriZamani: String?
    }

    private struct MGMGunluk: Decodable {
        let tarihGun1: String?; let enDusukGun1: Double?; let enYuksekGun1: Double?; let hadiseGun1: String?
        let tarihGun2: String?; let enDusukGun2: Double?; let enYuksekGun2: Double?; let hadiseGun2: String?
        let tarihGun3: String?; let enDusukGun3: Double?; let enYuksekGun3: Double?; let hadiseGun3: String?
        let tarihGun4: String?; let enDusukGun4: Double?; let enYuksekGun4: Double?; let hadiseGun4: String?
        let tarihGun5: String?; let enDusukGun5: Double?; let enYuksekGun5: Double?; let hadiseGun5: String?
    }

    private struct MGMSaatlikWrapper: Decodable {
        struct Tahmin: Decodable {
            let tarih: String?
            let sicaklik: Double?
            let ruzgarHizi: Double?
        }
        let tahmin: [Tahmin]?
    }

    private static let mgmHeaders = [
        "Origin": "https://www.mgm.gov.tr",
        "Referer": "https://www.mgm.gov.tr/",
        "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15"
    ]

    private static func mgmValid(_ value: Double?, range: ClosedRange<Double>) -> Double? {
        guard let v = value, v.isFinite, v > -900, range.contains(v) else { return nil }
        return v
    }

    private static func parseMGMDate(_ str: String?) -> Date? {
        guard let str else { return nil }
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = iso.date(from: str) { return d }
        iso.formatOptions = [.withInternetDateTime]
        if let d = iso.date(from: str) { return d }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(secondsFromGMT: 0)
        f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        return f.date(from: str)
    }

    static func fetchMGM(dates: [Date]) async -> ([SourceDailySummary], [SourceHourlySample], StationReading?) {
        // 1. Discover Menteşe / Muğla center IDs (fallback to well-known Muğla Merkez IDs)
        var merkezId = 94801
        var gunlukIst = 17292
        var saatlikIst = 17292

        if let mUrl = URL(string: "https://servis.mgm.gov.tr/web/merkezler?il=Mugla"),
           let bytes = try? await data(from: mUrl, headers: mgmHeaders, timeout: 10),
           let list = try? JSONDecoder().decode([MGMMerkez].self, from: bytes),
           let target = list.first(where: { ($0.ilce ?? "").localizedCaseInsensitiveContains("Menteşe") || ($0.ilce ?? "").localizedCaseInsensitiveContains("Merkez") }) ?? list.first {
            merkezId = target.merkezId
            if let g = target.gunlukTahminIstNo { gunlukIst = g }
            if let s = target.saatlikTahminIstNo { saatlikIst = s }
        }

        let resolvedMerkez = merkezId
        let resolvedGunluk = gunlukIst
        let resolvedSaatlik = saatlikIst

        async let liveTask: StationReading? = {
            guard let url = URL(string: "https://servis.mgm.gov.tr/web/sondurumlar?merkezid=\(resolvedMerkez)"),
                  let bytes = try? await data(from: url, headers: mgmHeaders, timeout: 10),
                  let items = try? JSONDecoder().decode([MGMSonDurum].self, from: bytes),
                  let s = items.first,
                  let temp = mgmValid(s.sicaklik, range: -50...60) else { return nil }
            let obsDate = parseMGMDate(s.veriZamani) ?? Date()
            let windMs = mgmValid(s.ruzgarHiz, range: 0...250).map { $0 / 3.6 } // km/h -> m/s
            let pressure = mgmValid(s.denizeIndirgenmisBasinc, range: 850...1100) ?? mgmValid(s.aktuelBasinc, range: 850...1100)
            return StationReading(
                id: "MGM-\(resolvedMerkez)",
                name: "MGM Menteşe İstasyonu",
                observedAt: obsDate,
                temperature: temp,
                humidity: mgmValid(s.nem, range: 0...100),
                pressure: pressure,
                windSpeed: windMs,
                windDirection: mgmValid(s.ruzgarYon, range: 0...360),
                rainMM: mgmValid(s.yagis00Now, range: 0...500),
                condition: s.hadiseKodu.map(ForecastCondition.fromMGMCode),
                isOfficial: true
            )
        }()

        async let dailyTask: [SourceDailySummary] = {
            guard let url = URL(string: "https://servis.mgm.gov.tr/web/tahminler/gunluk?istno=\(resolvedGunluk)"),
                  let bytes = try? await data(from: url, headers: mgmHeaders, timeout: 10),
                  let items = try? JSONDecoder().decode([MGMGunluk].self, from: bytes),
                  let g = items.first else { return [] }
            let tuples: [(String?, Double?, Double?, String?)] = [
                (g.tarihGun1, g.enDusukGun1, g.enYuksekGun1, g.hadiseGun1),
                (g.tarihGun2, g.enDusukGun2, g.enYuksekGun2, g.hadiseGun2),
                (g.tarihGun3, g.enDusukGun3, g.enYuksekGun3, g.hadiseGun3),
                (g.tarihGun4, g.enDusukGun4, g.enYuksekGun4, g.hadiseGun4),
                (g.tarihGun5, g.enDusukGun5, g.enYuksekGun5, g.hadiseGun5)
            ]
            let cal = ForecastPoint.calendar
            return tuples.compactMap { tStr, lo, hi, code in
                guard let parsed = parseMGMDate(tStr),
                      let low = mgmValid(lo, range: -50...60),
                      let high = mgmValid(hi, range: -50...60),
                      low <= high else { return nil }
                let day = cal.startOfDay(for: parsed)
                let cond = code.map(ForecastCondition.fromMGMCode) ?? .partlyCloudy
                return SourceDailySummary(
                    source: .mgm, day: day, low: low, high: high,
                    rainMM: nil, precipProbability: nil, rain: cond.isWet,
                    condition: cond, detail: cond.rawValue, slots: nil
                )
            }
        }()

        async let hourlyTask: [SourceHourlySample] = {
            guard let url = URL(string: "https://servis.mgm.gov.tr/web/tahminler/saatlik?istno=\(resolvedSaatlik)"),
                  let bytes = try? await data(from: url, headers: mgmHeaders, timeout: 10),
                  let items = try? JSONDecoder().decode([MGMSaatlikWrapper].self, from: bytes),
                  let list = items.first?.tahmin else { return [] }
            return list.compactMap { item in
                guard let date = parseMGMDate(item.tarih),
                      let temp = mgmValid(item.sicaklik, range: -50...60) else { return nil }
                let windMs = mgmValid(item.ruzgarHizi, range: 0...250).map { $0 / 3.6 }
                return SourceHourlySample(source: .mgm, time: date, temperature: temp, rainMM: nil, windSpeed: windMs)
            }
        }()

        let (live, apiDaily, apiHourly) = await (liveTask, dailyTask, hourlyTask)

        // Fallback to HTML table scraper if MGM JSON daily failed
        var finalDaily = apiDaily
        if finalDaily.isEmpty, let html = try? await ComparisonFeed.html(ComparisonFeed.mgmURL) {
            let scraped = ComparisonFeed.mgm(html, dates: dates)
            finalDaily = scraped.map { item in
                SourceDailySummary(
                    source: .mgm, day: item.day, low: item.low, high: item.high,
                    rainMM: item.precipitationMM, precipProbability: nil, rain: item.rain,
                    condition: ForecastCondition.fromTurkishPhrase(item.detail),
                    detail: item.detail, slots: nil
                )
            }
        }
        return (finalDaily, apiHourly, live)
    }

    // MARK: - 6. Weather Underground PWS (with Outlier Detection)

    static func fetchPWS(referenceTemp: Double?, referencePressure: Double?) async -> StationReading? {
        guard let html = try? await ComparisonFeed.html(ComparisonFeed.stationURL) else { return nil }
        guard let regexWidget = try? NSRegularExpression(pattern: #"(<temp-widget-view[^>]*>)"#, options: [.caseInsensitive]),
              let match = regexWidget.firstMatch(in: html, range: NSRange(html.startIndex..., in: html)),
              let range = Range(match.range(at: 1), in: html) else { return nil }
        let widget = String(html[range])
        guard widget.contains(#"data-pws-id="IMULA18""#), widget.contains(#"data-unit="m""#) else { return nil }

        func extract(_ pattern: String, in text: String) -> String? {
            guard let r = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]),
                  let m = r.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
                  let rg = Range(m.range(at: 1), in: text) else { return nil }
            return String(text[rg])
        }

        guard let tempStr = extract(#"data-temp="(-?[\d.]+)""#, in: widget),
              let temp = Double(tempStr),
              let stamp = extract(#"data-obs-time-utc="([^"]+) \("#, in: html) else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "EEE MMM dd yyyy HH:mm:ss 'GMT'Z"
        guard let obsDate = f.date(from: stamp) else { return nil }

        var isOutlier = false
        var reason: String? = nil
        if let ref = referenceTemp, abs(temp - ref) > 5.0 {
            isOutlier = true
            reason = "Referans sıcaklıktan \(abs(temp - ref).formatted(.number.precision(.fractionLength(1)))) °C sapma"
        }
        if Date().timeIntervalSince(obsDate) > 7200 {
            isOutlier = true
            reason = "2 saatten eski istasyon verisi"
        }
        return StationReading(
            id: "IMULA18",
            name: "Weather Underground · IMULA18",
            observedAt: obsDate,
            temperature: temp,
            humidity: nil,
            pressure: nil,
            windSpeed: nil,
            windDirection: nil,
            rainMM: nil,
            condition: nil,
            isOfficial: false,
            isOutlier: isOutlier,
            outlierReason: reason
        )
    }

    // MARK: - Unified Concurrent Fetch

    static func fetchAll(existingPoseidon: [ForecastPoint]? = nil) async -> MultiSourceBundle {
        let now = Date()
        let cal = ForecastPoint.calendar
        let today = cal.startOfDay(for: now)
        let dates = (0..<10).compactMap { cal.date(byAdding: .day, value: $0, to: today) }

        async let poseidonTask: [ForecastPoint] = {
            if let existing = existingPoseidon, !existing.isEmpty { return existing }
            return (try? await ComparisonFeed.pointForecast()) ?? []
        }()
        async let richTask = fetchOpenMeteoRich()
        async let ecmwfTask = fetchOpenMeteoModel(source: .ecmwf, modelKey: "ecmwf_ifs025")
        async let iconTask = fetchOpenMeteoModel(source: .icon, modelKey: "icon_seamless")
        async let gfsTask = fetchOpenMeteoModel(source: .gfs, modelKey: "gfs_seamless")
        async let arpegeTask = fetchOpenMeteoModel(source: .arpege, modelKey: "meteofrance_seamless")
        async let metNoTask = fetchMetNorway()
        async let mgmTask = fetchMGM(dates: dates)
        async let forecaTask: [SourceDailySummary] = {
            guard let html = try? await ComparisonFeed.html(ComparisonFeed.forecaURL) else { return [] }
            return ComparisonFeed.foreca(html, dates: dates).map { item in
                SourceDailySummary(
                    source: .foreca, day: item.day, low: item.low, high: item.high,
                    rainMM: item.precipitationMM, precipProbability: nil, rain: item.rain,
                    condition: (item.rain == true) ? .rain : nil, detail: item.detail, slots: nil
                )
            }
        }()
        async let aqiTask = fetchAirQuality()

        let (poseidon, richHourly, ecmwf, icon, gfs, arpege, metNo, mgmResult, foreca, aqi) = await (
            poseidonTask, richTask, ecmwfTask, iconTask, gfsTask, arpegeTask, metNoTask, mgmTask, forecaTask, aqiTask
        )

        let readAt = Date()
        var dailyBySource: [WeatherSourceID: [SourceDailySummary]] = [:]
        var hourlyBySource: [WeatherSourceID: [SourceHourlySample]] = [:]
        var sourceReadAt: [WeatherSourceID: Date] = [:]

        // Build Poseidon daily & hourly
        if !poseidon.isEmpty {
            let locale = Locale(identifier: "tr_TR")
            let pDaily: [SourceDailySummary] = dates.compactMap { date in
                let slots = poseidon.filter { cal.isDate($0.time, inSameDayAs: date) }
                guard let lo = slots.map(\.temperature).min(), let hi = slots.map(\.temperature).max() else { return nil }
                let mm = slots.reduce(0.0) { $0 + $1.rain }
                let cond = slots.compactMap(\.condition).max { $0.severityRank < $1.severityRank }
                let detail = "\(mm.formatted(.number.precision(.fractionLength(0...2)).locale(locale))) mm"
                return SourceDailySummary(
                    source: .poseidon, day: date, low: lo, high: hi,
                    rainMM: mm, precipProbability: nil, rain: mm > 0 ? true : (slots.count == 8 ? false : nil),
                    condition: cond, detail: detail, slots: slots.count
                )
            }
            if !pDaily.isEmpty {
                dailyBySource[.poseidon] = pDaily
                hourlyBySource[.poseidon] = poseidon.map {
                    SourceHourlySample(source: .poseidon, time: $0.time, temperature: $0.temperature,
                                       rainMM: $0.rain / 3.0, windSpeed: $0.wind)
                }
                sourceReadAt[.poseidon] = readAt
            }
        }

        func register(_ id: WeatherSourceID, daily: [SourceDailySummary], hourly: [SourceHourlySample] = []) {
            if !daily.isEmpty {
                dailyBySource[id] = daily
                sourceReadAt[id] = readAt
            }
            if !hourly.isEmpty {
                hourlyBySource[id] = hourly
            }
        }

        register(.ecmwf, daily: ecmwf.0, hourly: ecmwf.1)
        register(.icon, daily: icon.0, hourly: icon.1)
        register(.gfs, daily: gfs.0, hourly: gfs.1)
        register(.arpege, daily: arpege.0, hourly: arpege.1)
        register(.metNorway, daily: metNo.0, hourly: metNo.1)
        register(.mgm, daily: mgmResult.0, hourly: mgmResult.1)
        register(.foreca, daily: foreca)

        let refTemp = mgmResult.2?.temperature ?? richHourly.first(where: { abs($0.time.timeIntervalSince(now)) <= 3600 })?.temperature
        let refPress = mgmResult.2?.pressure ?? richHourly.first(where: { abs($0.time.timeIntervalSince(now)) <= 3600 })?.pressure
        let pws = await fetchPWS(referenceTemp: refTemp, referencePressure: refPress)

        return MultiSourceBundle(
            fetchedAt: readAt,
            poseidonPoints: poseidon,
            richHourly: richHourly,
            dailyBySource: dailyBySource,
            hourlyBySource: hourlyBySource,
            sourceReadAt: sourceReadAt,
            officialStation: mgmResult.2,
            pwsStation: pws,
            airQuality: aqi
        )
    }
}
