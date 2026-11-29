import Foundation

struct CloudAlertEvent: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let kind: String
    let severity: String
    let title: String
    let body: String
    let createdAt: String?

    var icon: String {
        switch kind {
        case "rainAlert": "cloud.rain.fill"
        case "coldAlert": "thermometer.snowflake"
        case "windAlert": "wind"
        default: "exclamationmark.triangle.fill"
        }
    }
}

struct CloudAlertFeed: Codable, Sendable {
    let updatedAt: String
    let asOfLocal: String
    let dailySummary: String
    let weeklySummary: String
    let events: [CloudAlertEvent]
}

struct CloudNotificationPrefs: Codable, Equatable, Sendable {
    var dailySummary: Bool = true
    var weeklySummary: Bool = true
    var rainAlert: Bool = true
    var coldAlert: Bool = true
    var windAlert: Bool = true
    var quietHours: Bool = true

    static let storageKey = "mentese.cloud.notif.prefs.v1"

    static func load() -> Self {
        guard let data = UserDefaults.standard.data(forKey: storageKey),
              let saved = try? JSONDecoder().decode(Self.self, from: data) else {
            return Self()
        }
        return saved
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) {
            UserDefaults.standard.set(data, forKey: Self.storageKey)
        }
    }

    func allows(kind: String) -> Bool {
        switch kind {
        case "dailySummary": dailySummary
        case "weeklySummary": weeklySummary
        case "rainAlert": rainAlert
        case "coldAlert": coldAlert
        case "windAlert": windAlert
        default: true
        }
    }
}

enum CloudWeatherService {
    static let baseURL = URL(string: "https://poseidon-mentese.teknofikir.workers.dev")!

    private struct CloudBriefResponse: Decodable {
        struct DayItem: Decodable {
            let date: String
            let poseidonSlots: Int?
            let consensus: BriefInput.ConsensusValues?
            let allModels: [String: BriefInput.Values]?
        }
        let generatedAt: String?
        let asOfLocal: String
        let sources: [String]?
        let liveStation: BriefInput.LiveStation?
        let days: [DayItem]?
        let text: BriefText
    }

    static func fetchBrief(timeout: TimeInterval = 14) async throws -> SavedBrief {
        let url = baseURL.appendingPathComponent("mentese/brief.json")
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw BriefError("Bulut sentez servisine ulaşılamadı.")
        }
        let decoded = try JSONDecoder().decode(CloudBriefResponse.self, from: data)

        let briefDays: [BriefInput.Day] = (decoded.days ?? []).map { d in
            BriefInput.Day(
                date: d.date,
                poseidonSlots: d.poseidonSlots ?? 0,
                poseidon: d.allModels?["Poseidon"],
                mgm: d.allModels?["MGM"],
                foreca: d.allModels?["Foreca"],
                consensus: d.consensus,
                allModels: d.allModels
            )
        }

        let input = BriefInput(
            asOfLocal: decoded.asOfLocal,
            days: briefDays,
            todayRemainingPoseidon: [],
            historicalWeather: nil,
            modelScores: nil,
            liveStation: decoded.liveStation
        )
        return SavedBrief(input: input, text: decoded.text)
    }

    static func fetchAlerts(timeout: TimeInterval = 12) async throws -> CloudAlertFeed {
        let url = baseURL.appendingPathComponent("mentese/alerts.json")
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(CloudAlertFeed.self, from: data)
    }

    static func registerDevice(tokenHex: String, prefs: CloudNotificationPrefs) async {
        let url = baseURL.appendingPathComponent("devices/register")
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")

        #if DEBUG
        let isSandbox = true
        #else
        let isSandbox = false
        #endif

        struct Payload: Encodable {
            let token: String
            let isSandbox: Bool
            let prefs: CloudNotificationPrefs
        }
        req.httpBody = try? JSONEncoder().encode(Payload(token: tokenHex, isSandbox: isSandbox, prefs: prefs))
        _ = try? await URLSession.shared.data(for: req)
    }
}
