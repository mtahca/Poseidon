import Foundation

enum ConfidenceLevel: String, Codable, Sendable {
    case high = "Yüksek"
    case medium = "Orta"
    case low = "Düşük"

    var detail: String {
        switch self {
        case .high: "Modeller güçlü biçimde hemfikir"
        case .medium: "Kaynaklar arasında küçük farklar var"
        case .low: "Modeller ayrışıyor, belirsizlik yüksek"
        }
    }
}

enum PressureTrend: String, Codable, Sendable {
    case rising = "Yükseliyor"
    case steady = "Sabit"
    case falling = "Düşüyor"

    var symbol: String {
        switch self {
        case .rising: "↑"
        case .steady: "="
        case .falling: "↓"
        }
    }
}

struct SourceAccuracyScore: Identifiable, Codable, Sendable {
    let source: WeatherSourceID
    let sampleDays: Int
    let tempMAE: Double?
    let lowBias: Double
    let highBias: Double
    let rainHitRate: Double?
    let dynamicWeight: Double

    var id: WeatherSourceID { source }

    var normalizedShareLabel: String {
        "\(Int((dynamicWeight * 100).rounded()))%"
    }
}

struct MultiSourceEdition: Codable, Sendable {
    let savedAt: Date
    let dailyBySource: [WeatherSourceID: [SourceDailySummary]]
}

struct ObservedDayRecord: Codable, Sendable {
    let dateKey: String // yyyy-MM-dd
    var minTemp: Double
    var maxTemp: Double
    var maxRainMM: Double
    var sampleCount: Int
}

struct ConsensusDay: Identifiable, Sendable {
    let id: Date
    let low: Double
    let high: Double
    let rainMM: Double
    let precipProbability: Int
    let condition: ForecastCondition
    let confidence: ConfidenceLevel
    let tempSpread: Double
    let sources: [WeatherSourceID: SourceDailySummary]
    let hourly: [RichHourlyPoint]
    let poseidonSlots: Int
}

struct CurrentConditions: Sendable {
    let time: Date
    let temperature: Double
    let feelsLike: Double
    let condition: ForecastCondition
    let isDaylight: Bool
    let humidity: Double
    let dewPoint: Double
    let pressure: Double
    let pressureTrend: PressureTrend
    let windSpeed: Double
    let windGusts: Double
    let windDirection: Double
    let cloudCover: Double
    let uvIndex: Double
    let visibilityKm: Double
    let rainRateMM: Double
    let precipProbability: Int
    let isFromOfficialStation: Bool
    let stationTimestamp: Date?

    var compassDirection: String {
        let dirs = ["K", "KD", "D", "GD", "G", "GB", "B", "KB"]
        let idx = Int(((windDirection.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360) + 22.5) / 45.0) % 8
        return dirs[idx]
    }

    var humidityComfort: String {
        switch humidity {
        case ..<35: "Kuru"
        case 35..<60: "İdeal"
        case 60..<75: "Nemli"
        default: "Bunaltıcı"
        }
    }

    var uvCategory: String {
        switch uvIndex {
        case ..<3: "Düşük"
        case 3..<6: "Orta"
        case 6..<8: "Yüksek"
        case 8..<11: "Çok Yüksek"
        default: "Aşırı"
        }
    }

    var cloudDescription: String {
        switch cloudCover {
        case ..<15: "Gökyüzü açık."
        case 15..<35: "Gökyüzü çoğunlukla açık."
        case 35..<65: "Yer yer bulutlu."
        case 65..<88: "Çoğunlukla bulutlu."
        default: "Gökyüzü kapalı."
        }
    }

    var visibilityDescription: String {
        switch visibilityKm {
        case 12...: "Görüş mesafesi son derece net."
        case 6..<12: "Görüş mesafesi iyi."
        case 2..<6: "Hafif puslu görüş."
        default: "Sis veya yağış nedeniyle görüş düşük."
        }
    }
}

struct ConsensusSnapshot: Sendable {
    let generatedAt: Date
    let current: CurrentConditions
    let days: [ConsensusDay]
    let hourly: [RichHourlyPoint]
    let scores: [SourceAccuracyScore]
    let activeSources: [WeatherSourceID]
    let officialStation: StationReading?
    let pwsStation: StationReading?
    let airQuality: AirQualitySnapshot?
    let poseidonPoints: [ForecastPoint]
    let sourceReadAt: [WeatherSourceID: Date]
    let bundle: MultiSourceBundle

    func sharedSummary(aiHeadline: String?) -> SharedForecastSummary {
        let now = Date()
        let today = days.first
        let upcomingHours = hourly.filter { $0.time >= now.addingTimeInterval(-1800) }
        let fallbackHeadline = today.map { ForecastSummary.consensusHero($0, isToday: true, now: now) }
            ?? "Menteşe için \(activeSources.count) kaynak sentezlendi."
        let confText = today.map { "\($0.confidence.rawValue) uyum · \(activeSources.count) kaynak" }
            ?? "\(activeSources.count) kaynak"
        return SharedForecastSummary(
            generatedAt: generatedAt,
            temperature: current.temperature,
            feelsLike: current.feelsLike,
            condition: current.condition,
            isDaylight: current.isDaylight,
            todayLow: today?.low ?? current.temperature,
            todayHigh: today?.high ?? current.temperature,
            rainMMToday: today?.rainMM ?? 0,
            precipProbability: today?.precipProbability ?? current.precipProbability,
            windSpeed: current.windSpeed,
            humidity: Int(current.humidity.rounded()),
            pressure: current.pressure,
            uvIndex: current.uvIndex,
            sourceCount: activeSources.count,
            confidenceLabel: confText,
            headline: (aiHeadline?.isEmpty == false ? aiHeadline! : fallbackHeadline),
            hourly: upcomingHours.prefix(12).map {
                .init(time: $0.time, temperature: $0.temperature, rainMM: $0.rainMM,
                      precipProbability: $0.precipProbability, condition: $0.condition,
                      isDaylight: $0.isDaylight)
            },
            daily: days.prefix(7).map {
                .init(day: $0.id, low: $0.low, high: $0.high, rainMM: $0.rainMM,
                      precipProbability: $0.precipProbability, condition: $0.condition)
            }
        )
    }
}

enum ConsensusEngine {
    /// Evaluate rolling 30-day accuracy for each source against realized Menteşe weather.
    static func scoreSources(
        editions: [MultiSourceEdition],
        historical: [HistoricalWeatherDay],
        observed: [String: ObservedDayRecord]
    ) -> [SourceAccuracyScore] {
        // Build ground-truth lookup by yyyy-MM-dd (prefer official MGM observed days with >=6 samples, else Open-Meteo reanalysis)
        var truth: [String: (low: Double, high: Double, rain: Double)] = [:]
        for h in historical {
            truth[h.date] = (h.lowC, h.highC, h.totalPrecipitationMM)
        }
        for (key, obs) in observed where obs.sampleCount >= 4 {
            truth[key] = (obs.minTemp, obs.maxTemp, obs.maxRainMM)
        }

        // For each (source, targetDateKey), pick the most recent forecast made BEFORE that target day (1-day lead verification)
        let cal = ForecastPoint.calendar
        var latestLeadForecast: [WeatherSourceID: [String: (savedAt: Date, summary: SourceDailySummary)]] = [:]

        for edition in editions {
            let savedDay = cal.startOfDay(for: edition.savedAt)
            for (source, list) in edition.dailyBySource {
                for item in list {
                    let targetDay = cal.startOfDay(for: item.day)
                    let leadDays = cal.dateComponents([.day], from: savedDay, to: targetDay).day ?? -1
                    guard (1...3).contains(leadDays) else { continue }
                    if source == .poseidon, let slots = item.slots, slots < 6 { continue }
                    let key = ForecastFormatter.string(from: targetDay, format: "yyyy-MM-dd", english: true)
                    guard truth[key] != nil else { continue }
                    if let existing = latestLeadForecast[source]?[key], existing.savedAt > edition.savedAt {
                        continue
                    }
                    latestLeadForecast[source, default: [:]][key] = (edition.savedAt, item)
                }
            }
        }

        var rawScores: [(source: WeatherSourceID, samples: Int, mae: Double?, lowBias: Double, highBias: Double, rainHit: Double?, rawWeight: Double)] = []

        for source in WeatherSourceID.allCases {
            let matches = latestLeadForecast[source] ?? [:]
            if matches.isEmpty {
                rawScores.append((source, 0, nil, 0, 0, nil, source.baseWeight))
                continue
            }
            var absErrors: [Double] = []
            var lowDiffs: [Double] = []
            var highDiffs: [Double] = []
            var rainChecks = 0
            var rainHits = 0

            for (key, pair) in matches {
                guard let actual = truth[key] else { continue }
                let pred = pair.summary
                absErrors.append((abs(pred.low - actual.low) + abs(pred.high - actual.high)) / 2.0)
                lowDiffs.append(pred.low - actual.low)
                highDiffs.append(pred.high - actual.high)

                if let predRain = pred.rain {
                    rainChecks += 1
                    let actualWet = actual.rain >= 0.4
                    if predRain == actualWet { rainHits += 1 }
                }
            }

            let count = absErrors.count
            let mae = absErrors.reduce(0, +) / Double(max(1, count))
            let lowBias = lowDiffs.reduce(0, +) / Double(max(1, count))
            let highBias = highDiffs.reduce(0, +) / Double(max(1, count))
            let rainHit = rainChecks > 0 ? Double(rainHits) / Double(rainChecks) : nil

            // Empirical weight: inverse MAE boosted by rain accuracy, blended smoothly with prior baseWeight
            let empiricalTemp = 2.0 / max(0.75, mae)
            let empiricalRain = rainHit.map { 0.7 + 0.6 * $0 } ?? 1.0
            let empirical = empiricalTemp * empiricalRain
            let alpha = min(1.0, Double(count) / 14.0)
            let blendedWeight = source.baseWeight * (1.0 - alpha) + empirical * alpha

            rawScores.append((source, count, mae, lowBias, highBias, rainHit, max(0.35, blendedWeight)))
        }

        let totalWeight = max(0.001, rawScores.reduce(0.0) { $0 + $1.rawWeight })
        return rawScores.map { item in
            SourceAccuracyScore(
                source: item.source,
                sampleDays: item.samples,
                tempMAE: item.mae,
                lowBias: item.lowBias,
                highBias: item.highBias,
                rainHitRate: item.rainHit,
                dynamicWeight: item.rawWeight / totalWeight
            )
        }
        .sorted { $0.dynamicWeight > $1.dynamicWeight }
    }

    /// Synthesize a complete Menteşe consensus forecast from all available sources.
    static func synthesize(
        bundle: MultiSourceBundle,
        scores: [SourceAccuracyScore],
        now: Date = Date()
    ) -> ConsensusSnapshot? {
        let cal = ForecastPoint.calendar
        let weightMap = Dictionary(uniqueKeysWithValues: scores.map { ($0.source, $0) })
        let activeSources = WeatherSourceID.allCases.filter { !(bundle.dailyBySource[$0]?.isEmpty ?? true) }

        // Build unified hourly timeline (prefer Open-Meteo rich base, fallback to interpolated Poseidon)
        let hourly = buildBlendedHourly(bundle: bundle, weightMap: weightMap, now: now)
        guard !hourly.isEmpty || !bundle.poseidonPoints.isEmpty else { return nil }

        // Collect next 10 calendar days
        let todayStart = cal.startOfDay(for: now)
        let candidateDates = (0..<10).compactMap { cal.date(byAdding: .day, value: $0, to: todayStart) }

        var consensusDays: [ConsensusDay] = []

        for date in candidateDates {
            var daySources: [WeatherSourceID: SourceDailySummary] = [:]
            for source in WeatherSourceID.allCases {
                if let match = bundle.dailyBySource[source]?.first(where: { cal.isDate($0.day, inSameDayAs: date) }) {
                    daySources[source] = match
                }
            }
            let dayHours = hourly.filter { cal.isDate($0.time, inSameDayAs: date) }
            guard !daySources.isEmpty || !dayHours.isEmpty else { continue }

            let poseidonSlots = daySources[.poseidon]?.slots ?? 0

            // Weighted & gently bias-corrected low/high
            var lowNum = 0.0, lowDen = 0.0
            var highNum = 0.0, highDen = 0.0
            var lowSamples: [Double] = []
            var highSamples: [Double] = []

            var rainNum = 0.0, rainDen = 0.0
            var wetVotes = 0.0, totalRainVotes = 0.0
            var explicitProbs: [Int] = []
            var conditionVotes: [ForecastCondition: Double] = [:]

            for (source, item) in daySources {
                let score = weightMap[source]
                var w = score?.dynamicWeight ?? (source.baseWeight / 8.0)

                // Downweight partial Poseidon days for daily min/max
                if source == .poseidon, let slots = item.slots, slots < 7 {
                    w *= 0.35
                }

                // Gentle bias correction once we have >= 5 verified days
                let lowCorr = (score?.sampleDays ?? 0) >= 5 ? clamp((score?.lowBias ?? 0) * 0.35, min: -2.0, max: 2.0) : 0
                let highCorr = (score?.sampleDays ?? 0) >= 5 ? clamp((score?.highBias ?? 0) * 0.35, min: -2.0, max: 2.0) : 0

                let adjLow = item.low - lowCorr
                let adjHigh = max(adjLow, item.high - highCorr)

                lowNum += adjLow * w
                lowDen += w
                highNum += adjHigh * w
                highDen += w
                lowSamples.append(adjLow)
                highSamples.append(adjHigh)

                if let mm = item.rainMM {
                    rainNum += mm * w
                    rainDen += w
                }
                if let wet = item.rain {
                    totalRainVotes += w
                    if wet { wetVotes += w }
                }
                if let prob = item.precipProbability {
                    explicitProbs.append(prob)
                }
                if let cond = item.condition {
                    conditionVotes[cond, default: 0] += w
                }
            }

            let finalLow = lowDen > 0 ? (lowNum / lowDen) : (dayHours.map(\.temperature).min() ?? 10)
            let finalHigh = max(finalLow, highDen > 0 ? (highNum / highDen) : (dayHours.map(\.temperature).max() ?? 15))
            let finalRainMM = rainDen > 0 ? (rainNum / rainDen) : dayHours.reduce(0.0) { $0 + $1.rainMM }

            // Combine model wet-vote ratio + explicit precip probability
            let voteProb = totalRainVotes > 0 ? Int(((wetVotes / totalRainVotes) * 100.0).rounded()) : nil
            let avgExplicit = explicitProbs.isEmpty ? nil : explicitProbs.reduce(0, +) / explicitProbs.count
            let hourlyMaxProb = dayHours.map(\.precipProbability).max()
            let combinedProb: Int
            if let v = voteProb, let e = avgExplicit {
                combinedProb = Int((Double(v) * 0.55 + Double(e) * 0.45).rounded())
            } else if let v = voteProb {
                combinedProb = v
            } else if let e = avgExplicit ?? hourlyMaxProb {
                combinedProb = e
            } else {
                combinedProb = finalRainMM >= 0.4 ? 65 : 5
            }

            // Compute inter-model spread for confidence
            let lowSpread = (lowSamples.max() ?? finalLow) - (lowSamples.min() ?? finalLow)
            let highSpread = (highSamples.max() ?? finalHigh) - (highSamples.min() ?? finalHigh)
            let avgSpread = (lowSpread + highSpread) / 2.0
            let rainDisagreement = (voteProb.map { (25...75).contains($0) } ?? false) && totalRainVotes > 0

            let confidence: ConfidenceLevel
            if daySources.count <= 1 {
                confidence = .medium
            } else if avgSpread <= 2.2 && !rainDisagreement {
                confidence = .high
            } else if avgSpread <= 4.0 {
                confidence = .medium
            } else {
                confidence = .low
            }

            let dominantCondition: ForecastCondition
            if finalRainMM >= 0.5 || combinedProb >= 50 {
                let wetChoice = conditionVotes.filter { $0.key.isWet }.max { $0.value < $1.value }?.key
                dominantCondition = wetChoice ?? dayHours.first(where: { $0.condition.isWet })?.condition ?? .rain
            } else {
                dominantCondition = conditionVotes.max { $0.value < $1.value }?.key
                    ?? dayHours.first(where: { cal.component(.hour, from: $0.time) == 12 })?.condition
                    ?? dayHours.first?.condition
                    ?? .partlyCloudy
            }

            consensusDays.append(ConsensusDay(
                id: date,
                low: finalLow,
                high: finalHigh,
                rainMM: max(0, finalRainMM),
                precipProbability: clampInt(combinedProb, min: 0, max: 100),
                condition: dominantCondition,
                confidence: confidence,
                tempSpread: avgSpread,
                sources: daySources,
                hourly: dayHours,
                poseidonSlots: poseidonSlots
            ))
        }

        let current = buildCurrentConditions(hourly: hourly, station: bundle.officialStation, now: now)

        return ConsensusSnapshot(
            generatedAt: bundle.fetchedAt,
            current: current,
            days: consensusDays,
            hourly: hourly,
            scores: scores,
            activeSources: activeSources,
            officialStation: bundle.officialStation,
            pwsStation: bundle.pwsStation,
            airQuality: bundle.airQuality,
            poseidonPoints: bundle.poseidonPoints,
            sourceReadAt: bundle.sourceReadAt,
            bundle: bundle
        )
    }

    // MARK: - Hourly Blending

    private static func buildBlendedHourly(
        bundle: MultiSourceBundle,
        weightMap: [WeatherSourceID: SourceAccuracyScore],
        now: Date
    ) -> [RichHourlyPoint] {
        // Base hourly grid from Open-Meteo rich hourly; if missing, synthesize 1-hour grid from Poseidon
        let baseGrid: [RichHourlyPoint]
        if !bundle.richHourly.isEmpty {
            baseGrid = bundle.richHourly
        } else {
            baseGrid = hourlyFromPoseidonOnly(bundle.poseidonPoints)
        }
        guard !baseGrid.isEmpty else { return [] }

        // Index source hourly samples by rounded hour timestamp for O(1) lookup
        var indexed: [WeatherSourceID: [Int: SourceHourlySample]] = [:]
        for (source, samples) in bundle.hourlyBySource {
            var map: [Int: SourceHourlySample] = [:]
            for s in samples {
                let bucket = Int((s.time.timeIntervalSince1970 / 3600.0).rounded())
                map[bucket] = s
            }
            indexed[source] = map
        }

        return baseGrid.map { base in
            let bucket = Int((base.time.timeIntervalSince1970 / 3600.0).rounded())
            var tempNum = base.temperature * 0.65
            var tempDen = 0.65
            var windNum = base.windSpeed * 0.65
            var windDen = 0.65
            var rainNum = base.rainMM * 0.65
            var rainDen = 0.65
            var wetModels = base.rainMM >= 0.15 ? 1 : 0
            var totalModels = 1

            // Interpolate Poseidon 3-hourly value smoothly onto this hour
            var poseidonPressure: Double?
            var poseidonDirection: Double?
            if let interp = interpolatePoseidon(bundle.poseidonPoints, at: base.time) {
                let w = (weightMap[.poseidon]?.dynamicWeight ?? 0.18) * 6.0
                tempNum += interp.temperature * w
                tempDen += w
                windNum += interp.wind * w
                windDen += w
                let pRainHr = interp.rain / 3.0
                rainNum += pRainHr * w
                rainDen += w
                totalModels += 1
                if pRainHr >= 0.12 { wetModels += 1 }
                poseidonPressure = interp.pressure
                poseidonDirection = interp.windDirection
            }

            // Blend other hourly models (ECMWF, ICON, GFS, ARPEGE, MET Norway, MGM)
            for source in [WeatherSourceID.ecmwf, .icon, .gfs, .arpege, .metNorway, .mgm] {
                guard let sample = indexed[source]?[bucket] else { continue }
                let w = (weightMap[source]?.dynamicWeight ?? 0.12) * 6.0
                tempNum += sample.temperature * w
                tempDen += w
                if let ws = sample.windSpeed {
                    windNum += ws * w
                    windDen += w
                }
                if let r = sample.rainMM {
                    rainNum += r * w
                    rainDen += w
                    totalModels += 1
                    if r >= 0.15 { wetModels += 1 }
                }
            }

            let blendedTemp = tempNum / tempDen
            let tempDelta = blendedTemp - base.temperature
            let blendedWind = windNum / windDen
            let blendedRain = max(0, rainNum / rainDen)
            let blendedPressure = poseidonPressure.map { ($0 + base.pressure) * 0.5 } ?? base.pressure
            let blendedDir = poseidonDirection ?? base.windDirection

            let modelRainPct = totalModels > 1 ? Int((Double(wetModels) / Double(totalModels) * 100.0).rounded()) : base.precipProbability
            let blendedProb = totalModels > 1
                ? Int((Double(base.precipProbability) * 0.55 + Double(modelRainPct) * 0.45).rounded())
                : base.precipProbability

            let condition: ForecastCondition
            if blendedRain >= 0.25 && !base.condition.isWet {
                condition = .rain
            } else {
                condition = base.condition
            }

            return RichHourlyPoint(
                time: base.time,
                temperature: blendedTemp,
                feelsLike: base.feelsLike + tempDelta,
                humidity: base.humidity,
                dewPoint: base.dewPoint,
                pressure: blendedPressure,
                windSpeed: blendedWind,
                windGusts: max(base.windGusts, blendedWind * 1.25),
                windDirection: blendedDir,
                rainMM: blendedRain,
                snowMM: base.snowMM,
                precipProbability: clampInt(blendedProb, min: 0, max: 100),
                cloudCover: base.cloudCover,
                uvIndex: base.uvIndex,
                visibilityKm: base.visibilityKm,
                condition: condition,
                isDaylight: base.isDaylight
            )
        }
    }

    private static func interpolatePoseidon(_ points: [ForecastPoint], at target: Date) -> ForecastPoint? {
        guard !points.isEmpty else { return nil }
        let t = target.timeIntervalSince1970
        guard let first = points.first, let last = points.last,
              t >= first.time.timeIntervalSince1970 - 1800,
              t <= last.time.timeIntervalSince1970 + 1800 else { return nil }

        // Find bracketing 3-hour Poseidon points
        var prev = first
        for p in points {
            if p.time >= target {
                let dt = p.time.timeIntervalSince(prev.time)
                if dt <= 1 || dt > 14_400 { return p }
                let f = clamp(target.timeIntervalSince(prev.time) / dt, min: 0, max: 1)
                let dir: Double?
                if let d1 = prev.windDirection, let d2 = p.windDirection {
                    dir = d1 + (d2 - d1) * f
                } else {
                    dir = p.windDirection ?? prev.windDirection
                }
                return ForecastPoint(
                    time: target,
                    temperature: prev.temperature + (p.temperature - prev.temperature) * f,
                    wind: prev.wind + (p.wind - prev.wind) * f,
                    snow: prev.snow + (p.snow - prev.snow) * f,
                    rain: prev.rain + (p.rain - prev.rain) * f,
                    pressure: prev.pressure + (p.pressure - prev.pressure) * f,
                    cloudCode: f < 0.5 ? prev.cloudCode : p.cloudCode,
                    windDirection: dir
                )
            }
            prev = p
        }
        return last
    }

    private static func hourlyFromPoseidonOnly(_ points: [ForecastPoint]) -> [RichHourlyPoint] {
        let cal = ForecastPoint.calendar
        return points.map { p in
            let hr = cal.component(.hour, from: p.time)
            let isDay = (7...18).contains(hr)
            let cloudPct: Double = {
                guard let c = p.cloudCode else { return 30 }
                return clamp((c / 13.0) * 100.0, min: 0, max: 100)
            }()
            return RichHourlyPoint(
                time: p.time,
                temperature: p.temperature,
                feelsLike: p.temperature,
                humidity: 55,
                dewPoint: p.temperature - 5,
                pressure: p.pressure,
                windSpeed: p.wind,
                windGusts: p.wind * 1.3,
                windDirection: p.windDirection ?? 0,
                rainMM: p.rain / 3.0,
                snowMM: p.snow / 3.0,
                precipProbability: p.rain > 0 ? 75 : 5,
                cloudCover: cloudPct,
                uvIndex: isDay ? 2 : 0,
                visibilityKm: 16,
                condition: p.condition ?? .partlyCloudy,
                isDaylight: isDay
            )
        }
    }

    private static func buildCurrentConditions(
        hourly: [RichHourlyPoint],
        station: StationReading?,
        now: Date
    ) -> CurrentConditions {
        let nearestIdx = hourly.indices.min {
            abs(hourly[$0].time.timeIntervalSince(now)) < abs(hourly[$1].time.timeIntervalSince(now))
        }
        let base = nearestIdx.map { hourly[$0] } ?? RichHourlyPoint(
            time: now, temperature: 15, feelsLike: 15, humidity: 50, dewPoint: 6,
            pressure: 1015, windSpeed: 2, windGusts: 3, windDirection: 0,
            rainMM: 0, snowMM: 0, precipProbability: 0, cloudCover: 20, uvIndex: 0,
            visibilityKm: 16, condition: .partlyCloudy, isDaylight: true
        )

        // Compute 3-hour pressure trend
        let trend: PressureTrend
        if let idx = nearestIdx, idx >= 3 {
            let delta = hourly[idx].pressure - hourly[idx - 3].pressure
            if delta >= 0.8 { trend = .rising }
            else if delta <= -0.8 { trend = .falling }
            else { trend = .steady }
        } else if let idx = nearestIdx, idx + 3 < hourly.count {
            let delta = hourly[idx + 3].pressure - hourly[idx].pressure
            if delta >= 0.8 { trend = .rising }
            else if delta <= -0.8 { trend = .falling }
            else { trend = .steady }
        } else {
            trend = .steady
        }

        // Use fresh MGM official Menteşe station measurement when available (<90 min old & non-outlier)
        if let s = station, !s.isOutlier, abs(now.timeIntervalSince(s.observedAt)) <= 5400 {
            let temp = s.temperature
            let tempDiff = temp - base.temperature
            return CurrentConditions(
                time: now,
                temperature: temp,
                feelsLike: base.feelsLike + tempDiff * 0.85,
                condition: s.condition ?? base.condition,
                isDaylight: base.isDaylight,
                humidity: s.humidity ?? base.humidity,
                dewPoint: base.dewPoint,
                pressure: s.pressure ?? base.pressure,
                pressureTrend: trend,
                windSpeed: s.windSpeed ?? base.windSpeed,
                windGusts: max(base.windGusts, (s.windSpeed ?? base.windSpeed) * 1.25),
                windDirection: s.windDirection ?? base.windDirection,
                cloudCover: base.cloudCover,
                uvIndex: base.uvIndex,
                visibilityKm: base.visibilityKm,
                rainRateMM: base.rainMM,
                precipProbability: base.precipProbability,
                isFromOfficialStation: true,
                stationTimestamp: s.observedAt
            )
        }

        return CurrentConditions(
            time: now,
            temperature: base.temperature,
            feelsLike: base.feelsLike,
            condition: base.condition,
            isDaylight: base.isDaylight,
            humidity: base.humidity,
            dewPoint: base.dewPoint,
            pressure: base.pressure,
            pressureTrend: trend,
            windSpeed: base.windSpeed,
            windGusts: base.windGusts,
            windDirection: base.windDirection,
            cloudCover: base.cloudCover,
            uvIndex: base.uvIndex,
            visibilityKm: base.visibilityKm,
            rainRateMM: base.rainMM,
            precipProbability: base.precipProbability,
            isFromOfficialStation: false,
            stationTimestamp: nil
        )
    }

    private static func clamp(_ v: Double, min lo: Double, max hi: Double) -> Double {
        Swift.max(lo, Swift.min(hi, v))
    }

    private static func clampInt(_ v: Int, min lo: Int, max hi: Int) -> Int {
        Swift.max(lo, Swift.min(hi, v))
    }
}
