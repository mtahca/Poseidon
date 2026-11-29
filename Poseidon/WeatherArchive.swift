import Foundation

struct HistoricalWeatherDay: Codable, Identifiable, Sendable {
    let date: String
    let lowC, highC, totalPrecipitationMM: Double
    var id: String { date }
}

struct ForecastSnapshot: Codable, Sendable {
    struct Capture<Value: Codable & Sendable>: Codable, Sendable {
        let readAt: Date
        let values: [Value]

        func recent(at now: Date, limit: TimeInterval = 86_400) -> Bool {
            (0...limit).contains(now.timeIntervalSince(readAt))
        }
    }

    var poseidon: Capture<ForecastPoint>?
    var mgm: Capture<SourceDay>?
    var foreca: Capture<SourceDay>?

    func current(at now: Date) -> Self {
        var result = self
        if poseidon?.recent(at: now) != true || poseidon?.values.last.map({ $0.time >= now }) != true {
            result.poseidon = nil
        }
        if mgm?.recent(at: now) != true { result.mgm = nil }
        if foreca?.recent(at: now) != true { result.foreca = nil }
        return result
    }

    func rows(for dates: [Date]) -> [ComparedDay] {
        ComparisonFeed.rows(points: poseidon?.values ?? [], mgm: mgm?.values ?? [],
                            foreca: foreca?.values ?? [], dates: dates)
    }
}

actor WeatherArchive {
    static let shared = WeatherArchive()
    static let historyDays = 30

    private struct Archive: Codable {
        var forecast = ForecastSnapshot()
        var history: [HistoricalWeatherDay] = []
        var multiBundle: MultiSourceBundle?
        var editions: [MultiSourceEdition] = []
        var observedDays: [String: ObservedDayRecord] = [:]
    }

    private struct LegacyPoseidonSnapshot: Decodable {
        let data: Data
        let date: Date
    }

    private struct LegacyForecastEdition: Decodable {
        let saved: Date
        let rows: [ComparedDay]
    }

    private static let storageKey = "mentese.weather.archive.v1"
    private let defaults: UserDefaults
    private var archive: Archive
    private var forecastRequest: Task<Void, Never>?
    private var historyRequest: Task<Void, Never>?
    private var bundleRequest: Task<Void, Never>?
    private var lastForecastAttempt: Date?
    private var lastHistoryAttempt: Date?
    private var lastBundleAttempt: Date?

    init(suiteName: String? = nil) {
        let defaults = suiteName.flatMap(UserDefaults.init(suiteName:)) ?? .standard
        self.defaults = defaults
        archive = Self.read(from: defaults)
    }

    static func cachedPoseidon() -> ForecastSnapshot.Capture<ForecastPoint>? {
        read(from: .standard).forecast.poseidon
    }

    static func cachedConsensus() -> ConsensusSnapshot? {
        let saved = read(from: .standard)
        guard let bundle = saved.multiBundle,
              (!bundle.richHourly.isEmpty || !bundle.poseidonPoints.isEmpty) else {
            // Synthesize fallback from legacy Poseidon cache if available
            if let legacy = saved.forecast.poseidon?.values, !legacy.isEmpty {
                let cal = ForecastPoint.calendar
                let today = cal.startOfDay(for: Date())
                let dates = (0..<6).compactMap { cal.date(byAdding: .day, value: $0, to: today) }
                let locale = Locale(identifier: "tr_TR")
                let pDaily: [SourceDailySummary] = dates.compactMap { date in
                    let slots = legacy.filter { cal.isDate($0.time, inSameDayAs: date) }
                    guard let lo = slots.map(\.temperature).min(), let hi = slots.map(\.temperature).max() else { return nil }
                    let mm = slots.reduce(0.0) { $0 + $1.rain }
                    let cond = slots.compactMap(\.condition).max { $0.severityRank < $1.severityRank }
                    return SourceDailySummary(
                        source: .poseidon, day: date, low: lo, high: hi, rainMM: mm,
                        precipProbability: nil, rain: mm > 0 ? true : (slots.count == 8 ? false : nil),
                        condition: cond, detail: "\(mm.formatted(.number.locale(locale))) mm", slots: slots.count
                    )
                }
                var b = MultiSourceBundle.empty
                b = MultiSourceBundle(
                    fetchedAt: saved.forecast.poseidon?.readAt ?? Date(),
                    poseidonPoints: legacy,
                    richHourly: [],
                    dailyBySource: pDaily.isEmpty ? [:] : [.poseidon: pDaily],
                    hourlyBySource: [:],
                    sourceReadAt: [.poseidon: saved.forecast.poseidon?.readAt ?? Date()],
                    officialStation: nil, pwsStation: nil, airQuality: nil
                )
                let scores = ConsensusEngine.scoreSources(editions: saved.editions, historical: saved.history, observed: saved.observedDays)
                return ConsensusEngine.synthesize(bundle: b, scores: scores)
            }
            return nil
        }
        let scores = ConsensusEngine.scoreSources(editions: saved.editions, historical: saved.history, observed: saved.observedDays)
        return ConsensusEngine.synthesize(bundle: bundle, scores: scores)
    }

    func prepare() async {
        async let bundle = multiBundle()
        async let history = pastWeather()
        _ = await (bundle, history)
    }

    func consensus(force: Bool = false) async -> ConsensusSnapshot? {
        async let bundleTask = multiBundle(force: force)
        async let historyTask = pastWeather()
        let (bundle, history) = await (bundleTask, historyTask)
        let scores = ConsensusEngine.scoreSources(
            editions: archive.editions,
            historical: history,
            observed: archive.observedDays
        )
        return ConsensusEngine.synthesize(bundle: bundle, scores: scores)
    }

    func multiBundle(force: Bool = false) async -> MultiSourceBundle {
        let now = Date()
        let cachedValid = archive.multiBundle.map { now.timeIntervalSince($0.fetchedAt) < 900 && (!$0.richHourly.isEmpty || !$0.poseidonPoints.isEmpty) } ?? false
        if let bundleRequest {
            await bundleRequest.value
        } else if force || !cachedValid || lastBundleAttempt.map({ now.timeIntervalSince($0) >= 900 }) != false {
            lastBundleAttempt = now
            let task = Task { await refreshMultiBundle(now: now) }
            bundleRequest = task
            await task.value
            bundleRequest = nil
        }
        return archive.multiBundle ?? .empty
    }

    func savedEditions() -> [MultiSourceEdition] {
        archive.editions
    }

    func forecasts(force: Bool = false) async -> ForecastSnapshot {
        let now = Date()
        let current = archive.forecast.current(at: now)
        let noCachedForecasts = current.poseidon == nil && current.mgm == nil && current.foreca == nil
        if let forecastRequest {
            await forecastRequest.value
        } else if force || noCachedForecasts || lastForecastAttempt.map({ now.timeIntervalSince($0) >= 900 }) != false {
            lastForecastAttempt = now
            let task = Task { await refreshForecasts(now: now, force: force) }
            forecastRequest = task
            await task.value
            forecastRequest = nil
        }
        return archive.forecast.current(at: Date())
    }

    func pastWeather(at now: Date = .now) async -> [HistoricalWeatherDay] {
        let window = HistoricalWeatherFeed.dates(endingBefore: now)
        if let historyRequest {
            await historyRequest.value
        } else if history(in: window).count < Self.historyDays,
                  lastHistoryAttempt.map({ Date().timeIntervalSince($0) >= 900 }) != false {
            lastHistoryAttempt = .now
            let task = Task { await refreshHistory(in: window) }
            historyRequest = task
            await task.value
            historyRequest = nil
        }
        return history(in: window)
    }

    private func refreshMultiBundle(now: Date) async {
        let fresh = await MultiSourceFeed.fetchAll()
        let readAt = Date()

        // Merge with cached Poseidon if fresh Poseidon temporarily failed
        var merged = fresh
        if merged.poseidonPoints.isEmpty, let cached = archive.multiBundle?.poseidonPoints,
           cached.last.map({ $0.time >= readAt }) == true {
            merged.poseidonPoints = cached
            if let oldDaily = archive.multiBundle?.dailyBySource[.poseidon] {
                merged.dailyBySource[.poseidon] = oldDaily
            }
            if let oldHourly = archive.multiBundle?.hourlyBySource[.poseidon] {
                merged.hourlyBySource[.poseidon] = oldHourly
            }
            if let oldRead = archive.multiBundle?.sourceReadAt[.poseidon] {
                merged.sourceReadAt[.poseidon] = oldRead
            }
        }
        if merged.richHourly.isEmpty, let oldRich = archive.multiBundle?.richHourly, !oldRich.isEmpty {
            merged.richHourly = oldRich
        }

        archive.multiBundle = merged

        // Keep legacy ForecastSnapshot synchronized too
        if !merged.poseidonPoints.isEmpty {
            recordPoseidon(merged.poseidonPoints, readAt: readAt)
        }
        if let mgmList = merged.dailyBySource[.mgm], !mgmList.isEmpty {
            archive.forecast.mgm = .init(readAt: readAt, values: mgmList.map {
                SourceDay(day: $0.day, low: $0.low, high: $0.high, rain: $0.rain, detail: $0.detail, precipitationMM: $0.rainMM)
            })
        }
        if let forecaList = merged.dailyBySource[.foreca], !forecaList.isEmpty {
            archive.forecast.foreca = .init(readAt: readAt, values: forecaList.map {
                SourceDay(day: $0.day, low: $0.low, high: $0.high, rain: $0.rain, detail: $0.detail, precipitationMM: $0.rainMM)
            })
        }

        // Record official MGM ground truth observation for today's rolling verification
        if let station = merged.officialStation, !station.isOutlier {
            let key = ForecastFormatter.string(from: station.observedAt, format: "yyyy-MM-dd", english: true)
            if var existing = archive.observedDays[key] {
                existing.minTemp = min(existing.minTemp, station.temperature)
                existing.maxTemp = max(existing.maxTemp, station.temperature)
                existing.maxRainMM = max(existing.maxRainMM, station.rainMM ?? 0)
                existing.sampleCount += 1
                archive.observedDays[key] = existing
            } else {
                archive.observedDays[key] = ObservedDayRecord(
                    dateKey: key,
                    minTemp: station.temperature,
                    maxTemp: station.temperature,
                    maxRainMM: station.rainMM ?? 0,
                    sampleCount: 1
                )
            }
            // Keep last 60 observed day records
            if archive.observedDays.count > 60 {
                let sortedKeys = archive.observedDays.keys.sorted()
                for oldKey in sortedKeys.prefix(archive.observedDays.count - 60) {
                    archive.observedDays.removeValue(forKey: oldKey)
                }
            }
        }

        // Save daily MultiSourceEdition snapshot once per day (when >= 2 sources present)
        let cal = ForecastPoint.calendar
        if merged.dailyBySource.count >= 2 {
            if let idx = archive.editions.lastIndex(where: { cal.isDate($0.savedAt, inSameDayAs: readAt) }) {
                // Upgrade today's snapshot if we captured more sources than earlier today
                if merged.dailyBySource.count > archive.editions[idx].dailyBySource.count {
                    archive.editions[idx] = MultiSourceEdition(savedAt: readAt, dailyBySource: merged.dailyBySource)
                }
            } else {
                archive.editions.append(MultiSourceEdition(savedAt: readAt, dailyBySource: merged.dailyBySource))
                if archive.editions.count > 90 {
                    archive.editions = Array(archive.editions.suffix(90))
                }
            }
        }

        persist()
    }

    private func refreshForecasts(now: Date, force: Bool) async {
        let calendar = ForecastPoint.calendar
        let today = calendar.startOfDay(for: now)
        let dates = (0..<10).compactMap { calendar.date(byAdding: .day, value: $0, to: today) }
        let needsPoseidon = force || archive.forecast.poseidon?.recent(at: now, limit: 900) != true
        async let poseidon = needsPoseidon ? try? ComparisonFeed.pointForecast() : nil
        async let mgm = try? ComparisonFeed.html(ComparisonFeed.mgmURL)
        async let foreca = try? ComparisonFeed.html(ComparisonFeed.forecaURL)
        let (points, mgmPage, forecaPage) = await (poseidon, mgm, foreca)
        let readAt = Date()
        if let points { recordPoseidon(points, readAt: readAt) }
        let mgmDays = ComparisonFeed.mgm(mgmPage ?? "", dates: dates)
        let forecaDays = ComparisonFeed.foreca(forecaPage ?? "", dates: dates)
        if !mgmDays.isEmpty { archive.forecast.mgm = .init(readAt: readAt, values: mgmDays) }
        if !forecaDays.isEmpty { archive.forecast.foreca = .init(readAt: readAt, values: forecaDays) }
        persist()
    }

    func recordPoseidon(_ points: [ForecastPoint], readAt: Date) {
        guard points.last.map({ $0.time >= readAt }) == true,
              archive.forecast.poseidon.map({ readAt >= $0.readAt }) != false else { return }
        archive.forecast.poseidon = .init(readAt: readAt, values: points)
        persist()
    }

    private func history(in dates: [String]) -> [HistoricalWeatherDay] {
        let window = Set(dates)
        return archive.history.filter { window.contains($0.date) }
    }

    private func refreshHistory(in dates: [String]) async {
        let old = history(in: dates)
        let fresh = (try? await HistoricalWeatherFeed.load(dates: dates)) ?? []
        let rows = Dictionary((old + fresh).map { ($0.date, $0) }, uniquingKeysWith: { _, latest in latest })
        archive.history = dates.compactMap { rows[$0] }
        persist()
    }

    private func persist() {
        if let data = try? JSONEncoder().encode(archive) { defaults.set(data, forKey: Self.storageKey) }
    }

    private static func read(from defaults: UserDefaults) -> Archive {
        let decoder = JSONDecoder()
        var archive: Archive
        if let data = defaults.data(forKey: storageKey),
           let saved = try? decoder.decode(Archive.self, from: data) {
            archive = saved
        } else {
            archive = Archive()
            if let data = defaults.data(forKey: "mugla.forecast.v1"),
               let saved = try? decoder.decode(LegacyPoseidonSnapshot.self, from: data),
               let points = try? ForecastFeed.points(from: saved.data) {
                archive.forecast.poseidon = .init(readAt: saved.date, values: points)
            }
        }

        // Seed bundled Mentese-2026-11-22.json and legacy editions into multi-source verification archive
        let cal = ForecastPoint.calendar
        var legacyEditions: [LegacyForecastEdition] = []
        if let data = defaults.data(forKey: "mentese.forecast.editions.v1"),
           let stored = try? decoder.decode([LegacyForecastEdition].self, from: data) {
            legacyEditions.append(contentsOf: stored)
        }
        if let url = Bundle.main.url(forResource: "Mentese-2026-11-22", withExtension: "json"),
           let data = try? Data(contentsOf: url),
           let bundled = try? decoder.decode(LegacyForecastEdition.self, from: data) {
            legacyEditions.append(bundled)
        }
        for leg in legacyEditions {
            guard !archive.editions.contains(where: { cal.isDate($0.savedAt, inSameDayAs: leg.saved) }) else { continue }
            var map: [WeatherSourceID: [SourceDailySummary]] = [:]
            for row in leg.rows {
                if let p = row.poseidon {
                    map[.poseidon, default: []].append(SourceDailySummary(
                        source: .poseidon, day: p.day, low: p.low, high: p.high,
                        rainMM: p.precipitationMM, precipProbability: nil, rain: p.rain,
                        condition: nil, detail: p.detail, slots: row.slots
                    ))
                }
                if let m = row.mgm {
                    map[.mgm, default: []].append(SourceDailySummary(
                        source: .mgm, day: m.day, low: m.low, high: m.high,
                        rainMM: m.precipitationMM, precipProbability: nil, rain: m.rain,
                        condition: ForecastCondition.fromTurkishPhrase(m.detail), detail: m.detail, slots: nil
                    ))
                }
                if let f = row.foreca {
                    map[.foreca, default: []].append(SourceDailySummary(
                        source: .foreca, day: f.day, low: f.low, high: f.high,
                        rainMM: f.precipitationMM, precipProbability: nil, rain: f.rain,
                        condition: nil, detail: f.detail, slots: nil
                    ))
                }
            }
            if !map.isEmpty {
                archive.editions.append(MultiSourceEdition(savedAt: leg.saved, dailyBySource: map))
            }
        }
        archive.editions.sort { $0.savedAt < $1.savedAt }
        return archive
    }
}

enum HistoricalWeatherFeed {
    static let source = "Open-Meteo"
    static let documentation = URL(string: "https://open-meteo.com/en/docs/historical-weather-api")!

    private struct Response: Decodable {
        struct Daily: Decodable {
            let time: [String]
            let temperature_2m_min, temperature_2m_max, precipitation_sum: [Double?]
        }
        let daily: Daily
    }

    static func dates(endingBefore now: Date) -> [String] {
        let calendar = ForecastPoint.calendar
        let end = calendar.startOfDay(for: now)
        return (-WeatherArchive.historyDays..<0).compactMap { calendar.date(byAdding: .day, value: $0, to: end) }
            .map { ComparisonFeed.format($0, "yyyy-MM-dd", english: true) }
    }

    static func load(dates: [String]) async throws -> [HistoricalWeatherDay] {
        guard let first = dates.first, let last = dates.last else { return [] }
        var url = URLComponents(string: "https://archive-api.open-meteo.com/v1/archive")!
        url.queryItems = [
            URLQueryItem(name: "latitude", value: "37.2153"),
            URLQueryItem(name: "longitude", value: "28.3636"),
            URLQueryItem(name: "start_date", value: first),
            URLQueryItem(name: "end_date", value: last),
            URLQueryItem(name: "daily", value: "temperature_2m_min,temperature_2m_max,precipitation_sum"),
            URLQueryItem(name: "timezone", value: ForecastPoint.calendar.timeZone.identifier)
        ]
        let (bytes, response) = try await URLSession.shared.data(for: URLRequest(url: url.url!, timeoutInterval: 12))
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return try parse(bytes, dates: dates)
    }

    static func parse(_ bytes: Data, dates: [String]) throws -> [HistoricalWeatherDay] {
        let daily = try JSONDecoder().decode(Response.self, from: bytes).daily
        guard [daily.temperature_2m_min.count, daily.temperature_2m_max.count, daily.precipitation_sum.count]
                .allSatisfy({ $0 == daily.time.count }) else { throw URLError(.cannotParseResponse) }
        let requested = Set(dates)
        return daily.time.indices.compactMap { index in
            guard requested.contains(daily.time[index]), let low = daily.temperature_2m_min[index],
                  let high = daily.temperature_2m_max[index], let precipitation = daily.precipitation_sum[index],
                  (-100...65).contains(low), (-100...65).contains(high), low <= high,
                  precipitation.isFinite, precipitation >= 0 else { return nil }
            return HistoricalWeatherDay(date: daily.time[index], lowC: low, highC: high,
                                        totalPrecipitationMM: precipitation)
        }
    }
}
