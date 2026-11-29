import Foundation

enum ForecastFormatter {
    private static let lock = NSLock()
    private static var cache: [String: DateFormatter] = [:]

    static func string(from date: Date, format: String, english: Bool = false) -> String {
        let key = "\(english ? "en" : "tr")|\(format)"
        lock.lock()
        defer { lock.unlock() }
        let formatter: DateFormatter
        if let existing = cache[key] {
            formatter = existing
        } else {
            let f = DateFormatter()
            f.locale = Locale(identifier: english ? "en_US_POSIX" : "tr_TR")
            f.timeZone = ForecastPoint.calendar.timeZone
            f.dateFormat = format
            cache[key] = f
            formatter = f
        }
        return formatter.string(from: date)
    }
}

enum ForecastCondition: String, Codable, CaseIterable, Sendable {
    case clear = "açık"
    case partlyCloudy = "parçalı bulutlu"
    case cloudy = "bulutlu"
    case overcast = "kapalı"
    case fog = "sisli"
    case rain = "yağmur"
    case thunderstorm = "gök gürültülü sağanak"
    case snow = "kar"
    case mixed = "yağmur ve kar"

    var symbol: String {
        switch self {
        case .clear: "sun.max.fill"
        case .partlyCloudy: "cloud.sun.fill"
        case .cloudy: "cloud.fill"
        case .overcast: "smoke.fill"
        case .fog: "cloud.fog.fill"
        case .rain: "cloud.rain.fill"
        case .thunderstorm: "cloud.bolt.rain.fill"
        case .snow: "cloud.snow.fill"
        case .mixed: "cloud.sleet.fill"
        }
    }

    func symbol(daylight: Bool?) -> String {
        switch self {
        case .clear:
            return daylight == false ? "moon.stars.fill" : "sun.max.fill"
        case .partlyCloudy:
            return daylight == false ? "cloud.moon.fill" : "cloud.sun.fill"
        default:
            return symbol
        }
    }

    var isWet: Bool {
        switch self {
        case .rain, .thunderstorm, .snow, .mixed: true
        default: false
        }
    }

    var severityRank: Int {
        switch self {
        case .thunderstorm: 8
        case .mixed: 7
        case .snow: 6
        case .rain: 5
        case .fog: 4
        case .overcast: 3
        case .cloudy: 2
        case .partlyCloudy: 1
        case .clear: 0
        }
    }

    static func fromWMO(_ code: Int) -> ForecastCondition {
        switch code {
        case 0, 1: .clear
        case 2: .partlyCloudy
        case 3: .overcast
        case 45, 48: .fog
        case 51, 53, 55, 56, 57, 61, 63, 65, 80, 81, 82: .rain
        case 66, 67: .mixed
        case 71, 73, 75, 77, 85, 86: .snow
        case 95, 96, 99: .thunderstorm
        default: .cloudy
        }
    }

    static func fromMetNorway(_ symbolCode: String) -> ForecastCondition {
        let lower = symbolCode.lowercased()
        if lower.contains("thunder") { return .thunderstorm }
        if lower.contains("sleet") { return .mixed }
        if lower.contains("snow") { return .snow }
        if lower.contains("rain") || lower.contains("shower") { return .rain }
        if lower.contains("fog") { return .fog }
        if lower.contains("clearsky") || lower.contains("fair") { return .clear }
        if lower.contains("partlycloudy") { return .partlyCloudy }
        return .cloudy
    }

    static func fromMGMCode(_ code: String) -> ForecastCondition {
        switch code.uppercased() {
        case "A": .clear
        case "AB", "PB": .partlyCloudy
        case "CB": .cloudy
        case "SIS", "PUS", "DMN": .fog
        case "HY", "Y", "KY", "HSY", "SY", "KSY", "MSY": .rain
        case "GSY", "KGY": .thunderstorm
        case "KKY": .mixed
        case "HKY", "K", "YKY": .snow
        default: .cloudy
        }
    }

    static func fromTurkishPhrase(_ phrase: String) -> ForecastCondition {
        let p = phrase.lowercased(with: Locale(identifier: "tr_TR"))
        if p.contains("gök") || p.contains("fırtına") { return .thunderstorm }
        if p.contains("karla karışık") { return .mixed }
        if p.contains("kar") { return .snow }
        if p.contains("sağanak") || p.contains("yağmur") || p.contains("yağış") { return .rain }
        if p.contains("sis") || p.contains("pus") { return .fog }
        if p.contains("açık") || p.contains("güneşli") { return .clear }
        if p.contains("az bulutlu") || p.contains("parçalı") { return .partlyCloudy }
        if p.contains("çok bulutlu") || p.contains("kapalı") { return .overcast }
        return .cloudy
    }
}

struct ForecastPoint: Identifiable, Codable, Sendable {
    let time: Date
    let temperature, wind, snow, rain, pressure: Double
    let cloudCode: Double?
    let windDirection: Double?
    var id: Date { time }

    init(time: Date, temperature: Double, wind: Double, snow: Double, rain: Double,
         pressure: Double, cloudCode: Double?, windDirection: Double? = nil) {
        self.time = time
        self.temperature = temperature
        self.wind = wind
        self.snow = snow
        self.rain = rain
        self.pressure = pressure
        self.cloudCode = cloudCode
        self.windDirection = windDirection
    }

    static var calendar: Calendar {
        var value = Calendar(identifier: .gregorian)
        value.timeZone = TimeZone(identifier: "Europe/Istanbul")!
        return value
    }

    func label(_ format: String) -> String {
        ForecastFormatter.string(from: time, format: format)
    }

    var precipitation: ForecastCondition? {
        if rain > 0 && snow > 0 { return .mixed }
        if snow > 0 { return .snow }
        if rain > 0 { return .rain }
        return nil
    }

    var condition: ForecastCondition? { precipitation ?? sky }

    // POSEIDON's selectIcon uses these cloud classes. The field is not a percentage.
    private var sky: ForecastCondition? {
        guard let cloudCode, (0...13).contains(cloudCode) else { return nil }
        switch cloudCode {
        case ...2: return .clear
        case ...4: return .partlyCloudy
        case ...8: return .cloudy
        default: return .overcast
        }
    }
}

struct ForecastFeed {
    static let url = URL(string: "https://nodejs.hcmr.gr/forB/METEO/37.2153/28.3636")!
    private struct Row: Decodable { let date: Date; let data: String? }

    static func download(timeout: TimeInterval = 20) async throws -> Data {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (bytes, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return bytes
    }

    static func points(from bytes: Data) throws -> [ForecastPoint] {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        var points = [Date: ForecastPoint]()
        for row in try decoder.decode([Row].self, from: bytes) {
            guard let fields = row.data?.components(separatedBy: ","), fields.count == 7 else { continue }
            let values = fields.map { Double($0.trimmingCharacters(in: .whitespaces)) }
            guard let t = values[0], let wind = values[1], let snow = values[4],
                  let rain = values[5], let pressure = values[6],
                  (-100...65).contains(t), (0...150).contains(wind),
                  rain.isFinite, rain >= 0, snow.isFinite, snow >= 0,
                  (800...1150).contains(pressure) else { continue }
            let direction = values[2].flatMap { ($0.isFinite && (0...360).contains($0)) ? $0 : nil }
            points[row.date] = ForecastPoint(
                time: row.date, temperature: t, wind: wind, snow: snow,
                rain: rain, pressure: pressure, cloudCode: values[3], windDirection: direction
            )
        }
        guard !points.isEmpty else { throw URLError(.cannotParseResponse) }
        return points.values.sorted { $0.time < $1.time }
    }
}

struct ForecastDay: Identifiable {
    let id: Date
    let points: [ForecastPoint]
    var low: Double { points.map(\.temperature).min()! }
    var high: Double { points.map(\.temperature).max()! }

    func focusedPoint(selection: Date?, now: Date) -> ForecastPoint {
        if let point = points.first(where: { $0.time == selection }) { return point }
        let calendar = ForecastPoint.calendar
        let reference = calendar.isDate(id, inSameDayAs: now) ? now : calendar.date(bySettingHour: 12, minute: 0, second: 0, of: id)!
        return points.min {
            abs($0.time.timeIntervalSince(reference)) < abs($1.time.timeIntervalSince(reference))
        }!
    }

    static func nextFive(_ all: [ForecastPoint], now: Date) -> [Self] {
        let calendar = ForecastPoint.calendar
        let start = calendar.startOfDay(for: now)
        let end = calendar.date(byAdding: .day, value: 5, to: start)!
        let grouped = Dictionary(grouping: all.filter { $0.time >= start && $0.time < end }) { calendar.startOfDay(for: $0.time) }
        return grouped.keys.sorted().map { Self(id: $0, points: grouped[$0]!) }
    }
}

/// Lightweight shared payload used by Widget, WatchConnectivity, and quick local cache.
struct SharedForecastSummary: Codable, Sendable {
    struct HourItem: Codable, Identifiable, Sendable {
        let time: Date
        let temperature: Double
        let rainMM: Double
        let precipProbability: Int
        let condition: ForecastCondition
        let isDaylight: Bool
        var id: Date { time }
    }

    struct DayItem: Codable, Identifiable, Sendable {
        let day: Date
        let low: Double
        let high: Double
        let rainMM: Double
        let precipProbability: Int
        let condition: ForecastCondition
        var id: Date { day }
    }

    let generatedAt: Date
    let temperature: Double
    let feelsLike: Double
    let condition: ForecastCondition
    let isDaylight: Bool
    let todayLow: Double
    let todayHigh: Double
    let rainMMToday: Double
    let precipProbability: Int
    let windSpeed: Double
    let humidity: Int?
    let pressure: Double
    let uvIndex: Double?
    let sourceCount: Int
    let confidenceLabel: String
    let headline: String
    let hourly: [HourItem]
    let daily: [DayItem]
}

enum SharedWeatherBridge {
    static let storageKey = "mentese.shared.consensus.v1"
    static let appGroupID = "group.dev.mugla.poseidon"

    static func save(_ summary: SharedForecastSummary) {
        guard let data = try? JSONEncoder().encode(summary) else { return }
        UserDefaults.standard.set(data, forKey: storageKey)
        UserDefaults(suiteName: appGroupID)?.set(data, forKey: storageKey)
    }

    static func load() -> SharedForecastSummary? {
        let decoder = JSONDecoder()
        if let data = UserDefaults(suiteName: appGroupID)?.data(forKey: storageKey),
           let value = try? decoder.decode(SharedForecastSummary.self, from: data) {
            return value
        }
        if let data = UserDefaults.standard.data(forKey: storageKey),
           let value = try? decoder.decode(SharedForecastSummary.self, from: data) {
            return value
        }
        return nil
    }
}

/// Lightweight Open-Meteo helper usable by Widget & Watch without heavy dependencies.
enum QuickOpenMeteoFeed {
    private struct Response: Decodable {
        struct Hourly: Decodable {
            let time: [String]
            let temperature_2m: [Double?]
            let apparent_temperature: [Double?]
            let relative_humidity_2m: [Double?]?
            let precipitation: [Double?]
            let precipitation_probability: [Int?]?
            let weather_code: [Int?]
            let pressure_msl: [Double?]?
            let wind_speed_10m: [Double?]?
            let uv_index: [Double?]?
            let is_day: [Int?]?
        }
        struct Daily: Decodable {
            let time: [String]
            let temperature_2m_min: [Double?]
            let temperature_2m_max: [Double?]
            let precipitation_sum: [Double?]
            let precipitation_probability_max: [Int?]?
            let weather_code: [Int?]
        }
        let hourly: Hourly
        let daily: Daily
    }

    static func fetchQuickSummary(poseidon: [ForecastPoint], timeout: TimeInterval = 10) async -> SharedForecastSummary? {
        var comps = URLComponents(string: "https://api.open-meteo.com/v1/forecast")!
        comps.queryItems = [
            URLQueryItem(name: "latitude", value: "37.2153"),
            URLQueryItem(name: "longitude", value: "28.3636"),
            URLQueryItem(name: "hourly", value: "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,precipitation_probability,weather_code,pressure_msl,wind_speed_10m,uv_index,is_day"),
            URLQueryItem(name: "daily", value: "temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,weather_code"),
            URLQueryItem(name: "wind_speed_unit", value: "ms"),
            URLQueryItem(name: "forecast_days", value: "7"),
            URLQueryItem(name: "timezone", value: "Europe/Istanbul")
        ]
        guard let url = comps.url else { return nil }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
              let decoded = try? JSONDecoder().decode(Response.self, from: data) else {
            return fallbackFromPoseidon(poseidon)
        }

        let now = Date()
        let cal = ForecastPoint.calendar
        let isoHour = DateFormatter()
        isoHour.locale = Locale(identifier: "en_US_POSIX")
        isoHour.timeZone = cal.timeZone
        isoHour.dateFormat = "yyyy-MM-dd'T'HH:mm"

        let isoDay = DateFormatter()
        isoDay.locale = Locale(identifier: "en_US_POSIX")
        isoDay.timeZone = cal.timeZone
        isoDay.dateFormat = "yyyy-MM-dd"

        var hours: [SharedForecastSummary.HourItem] = []
        var currentMeta: (feels: Double, humidity: Int?, pressure: Double, wind: Double, uv: Double?)?

        for i in decoded.hourly.time.indices {
            guard let date = isoHour.date(from: decoded.hourly.time[i]),
                  let omTemp = decoded.hourly.temperature_2m[i] else { continue }
            let omRain = decoded.hourly.precipitation[i] ?? 0
            let prob = decoded.hourly.precipitation_probability?[i] ?? (omRain > 0.1 ? 65 : 5)
            let code = decoded.hourly.weather_code[i] ?? 2
            let isDay = (decoded.hourly.is_day?[i] ?? 1) == 1

            // Blend with nearest Poseidon point within 90 minutes when available
            let nearestPoseidon = poseidon.min {
                abs($0.time.timeIntervalSince(date)) < abs($1.time.timeIntervalSince(date))
            }.flatMap { abs($0.time.timeIntervalSince(date)) <= 5400 ? $0 : nil }

            let blendedTemp = nearestPoseidon.map { ($0.temperature * 0.55 + omTemp * 0.45) } ?? omTemp
            let blendedRain = nearestPoseidon.map { max(omRain, $0.rain / 3.0) } ?? omRain
            let condition = nearestPoseidon?.precipitation ?? ForecastCondition.fromWMO(code)

            if date >= now.addingTimeInterval(-3600) {
                if currentMeta == nil {
                    let feels = decoded.hourly.apparent_temperature[i] ?? blendedTemp
                    let hum = decoded.hourly.relative_humidity_2m?[i].map { Int($0.rounded()) }
                    let pres = nearestPoseidon?.pressure ?? decoded.hourly.pressure_msl?[i] ?? 1015
                    let wind = nearestPoseidon?.wind ?? decoded.hourly.wind_speed_10m?[i] ?? 0
                    let uv = decoded.hourly.uv_index?[i]
                    currentMeta = (feels, hum, pres, wind, uv)
                }
                hours.append(.init(
                    time: date, temperature: blendedTemp, rainMM: blendedRain,
                    precipProbability: prob, condition: condition, isDaylight: isDay
                ))
            }
        }

        var days: [SharedForecastSummary.DayItem] = []
        for i in decoded.daily.time.indices {
            guard let date = isoDay.date(from: decoded.daily.time[i]),
                  let omLo = decoded.daily.temperature_2m_min[i],
                  let omHi = decoded.daily.temperature_2m_max[i] else { continue }
            let omRain = decoded.daily.precipitation_sum[i] ?? 0
            let prob = decoded.daily.precipitation_probability_max?[i] ?? (omRain > 0.2 ? 60 : 5)
            let code = decoded.daily.weather_code[i] ?? 2

            let pDay = poseidon.filter { cal.isDate($0.time, inSameDayAs: date) }
            let lo: Double
            let hi: Double
            let rain: Double
            if pDay.count >= 6, let pLo = pDay.map(\.temperature).min(), let pHi = pDay.map(\.temperature).max() {
                lo = pLo * 0.5 + omLo * 0.5
                hi = pHi * 0.5 + omHi * 0.5
                rain = (pDay.reduce(0) { $0 + $1.rain } + omRain) * 0.5
            } else {
                lo = omLo
                hi = omHi
                rain = omRain
            }
            days.append(.init(
                day: date, low: lo, high: hi, rainMM: rain,
                precipProbability: prob, condition: ForecastCondition.fromWMO(code)
            ))
        }

        guard let firstHour = hours.first, let today = days.first else {
            return fallbackFromPoseidon(poseidon)
        }
        let meta = currentMeta ?? (firstHour.temperature, nil, 1015, 0, nil)
        let sourceCount = poseidon.isEmpty ? 1 : 2
        let headline: String
        if today.rainMM >= 1.0 || today.precipProbability >= 45 {
            headline = "Bugün Menteşe'de yağış olasılığı %\(today.precipProbability)."
        } else {
            headline = "Bugün hava \(firstHour.condition.rawValue), en yüksek \(Int(today.high.rounded()))°."
        }
        return SharedForecastSummary(
            generatedAt: now,
            temperature: firstHour.temperature,
            feelsLike: meta.feels,
            condition: firstHour.condition,
            isDaylight: firstHour.isDaylight,
            todayLow: today.low,
            todayHigh: today.high,
            rainMMToday: today.rainMM,
            precipProbability: today.precipProbability,
            windSpeed: meta.wind,
            humidity: meta.humidity,
            pressure: meta.pressure,
            uvIndex: meta.uv,
            sourceCount: sourceCount,
            confidenceLabel: sourceCount > 1 ? "Poseidon + Konsensüs" : "Open-Meteo",
            headline: headline,
            hourly: Array(hours.prefix(12)),
            daily: Array(days.prefix(7))
        )
    }

    static func fallbackFromPoseidon(_ poseidon: [ForecastPoint]) -> SharedForecastSummary? {
        let now = Date()
        let upcoming = poseidon.filter { $0.time >= now.addingTimeInterval(-5400) }
        guard let first = upcoming.first else { return nil }
        let days = ForecastDay.nextFive(poseidon, now: now)
        let today = days.first
        let hour = ForecastPoint.calendar.component(.hour, from: first.time)
        let isDay = (7...19).contains(hour)
        let cond = first.condition ?? .partlyCloudy
        let rainToday = today?.points.reduce(0) { $0 + $1.rain } ?? first.rain
        return SharedForecastSummary(
            generatedAt: now,
            temperature: first.temperature,
            feelsLike: first.temperature,
            condition: cond,
            isDaylight: isDay,
            todayLow: today?.low ?? first.temperature,
            todayHigh: today?.high ?? first.temperature,
            rainMMToday: rainToday,
            precipProbability: rainToday > 0.2 ? 70 : 10,
            windSpeed: first.wind,
            humidity: nil,
            pressure: first.pressure,
            uvIndex: nil,
            sourceCount: 1,
            confidenceLabel: "Poseidon",
            headline: rainToday > 0.2 ? "Bugün yağış bekleniyor (\(rainToday.formatted(.number.precision(.fractionLength(0...1)))) mm)." : "Yağış beklenmiyor.",
            hourly: upcoming.prefix(8).map {
                let h = ForecastPoint.calendar.component(.hour, from: $0.time)
                return .init(time: $0.time, temperature: $0.temperature, rainMM: $0.rain,
                             precipProbability: $0.rain > 0 ? 75 : 5, condition: $0.condition ?? .partlyCloudy,
                             isDaylight: (7...19).contains(h))
            },
            daily: days.map { d in
                let r = d.points.reduce(0) { $0 + $1.rain }
                let c = d.points.first { $0.precipitation != nil }?.condition ?? d.focusedPoint(selection: nil, now: now).condition ?? .partlyCloudy
                return .init(day: d.id, low: d.low, high: d.high, rainMM: r,
                             precipProbability: r > 0.2 ? 70 : 10, condition: c)
            }
        )
    }
}
