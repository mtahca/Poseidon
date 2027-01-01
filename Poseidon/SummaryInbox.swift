import BackgroundTasks
import SwiftUI
import UserNotifications

enum SummarySchedule: String, Codable, CaseIterable, Hashable {
    case daily, weekly

    var title: String { self == .daily ? "Günlük hava özeti" : "Haftalık hava özeti" }
    var label: String { self == .daily ? "Her gün 09.00" : "Pazar 20.00" }
    var icon: String { self == .daily ? "sun.max" : "calendar" }

    private var interval: Int { self == .daily ? 1 : 7 }
    private var calendar: Calendar { ForecastPoint.calendar }

    func latest(at now: Date) -> Date {
        let today = calendar.startOfDay(for: now)
        let daysSinceSunday = calendar.component(.weekday, from: today) - 1
        let day = self == .daily ? today : calendar.date(byAdding: .day, value: -daysSinceSunday, to: today)!
        let time = calendar.date(bySettingHour: self == .daily ? 9 : 20, minute: 0, second: 0, of: day)!
        return time <= now ? time : calendar.date(byAdding: .day, value: -interval, to: time)!
    }

    func next(after time: Date) -> Date {
        calendar.date(byAdding: .day, value: interval, to: time)!
    }

    func expires(after time: Date) -> Date {
        calendar.date(byAdding: .day, value: self == .daily ? 1 : 2, to: calendar.startOfDay(for: time))!
    }

    func forecastStart(for time: Date) -> Date {
        calendar.date(byAdding: .day, value: self == .daily ? 0 : 1, to: calendar.startOfDay(for: time))!
    }
}

struct SummaryMessage: Codable, Identifiable, Hashable {
    let period: SummarySchedule
    let scheduled: Date
    let created: Date
    let text: String
    let sources: [String]
    let customID: String?
    let customTitle: String?
    let customIcon: String?

    init(period: SummarySchedule, scheduled: Date, created: Date, text: String, sources: [String],
         customID: String? = nil, customTitle: String? = nil, customIcon: String? = nil) {
        self.period = period
        self.scheduled = scheduled
        self.created = created
        self.text = text
        self.sources = sources
        self.customID = customID
        self.customTitle = customTitle
        self.customIcon = customIcon
    }

    var id: String { customID ?? "mugla.summary.\(period.rawValue).\(Int(scheduled.timeIntervalSince1970))" }
    fileprivate var notificationRequestID: String {
        let remotePrefix = "mugla.remote."
        return id.hasPrefix(remotePrefix) ? String(id.dropFirst(remotePrefix.count)) : id
    }
    var displayTitle: String { customTitle ?? period.title }
    var displayIcon: String { customIcon ?? period.icon }
}

@MainActor
final class SummaryInbox: ObservableObject {
    static let refreshID = "dev.mugla.poseidon.summary"
    private static let retryDelay: TimeInterval = 3600
    private static let maximumAttempts = 3

    private struct Attempt: Codable {
        let occurrence: Date
        let last: Date
        let count: Int
    }

    private struct Archive: Codable {
        var messages: [SummaryMessage] = []
        var completed: [SummarySchedule: Date] = [:]
        var attempts: [SummarySchedule: Attempt] = [:]
        var deliveredAlertIDs: [String] = []

        init() {}

        init(from decoder: Decoder) throws {
            let archive = try decoder.container(keyedBy: CodingKeys.self)
            messages = try archive.decode([SummaryMessage].self, forKey: .messages)
            completed = try archive.decode([SummarySchedule: Date].self, forKey: .completed)
            attempts = try archive.decode([SummarySchedule: Attempt].self, forKey: .attempts)
            deliveredAlertIDs = try archive.decodeIfPresent([String].self, forKey: .deliveredAlertIDs) ?? []
        }
    }

    @Published private(set) var enabled: Set<SummarySchedule>
    @Published var alertPrefs: CloudNotificationPrefs
    @Published private var archive: Archive

    private let defaults: UserDefaults
    private let archiveKey = "mugla.summary.inbox.v1"
    private let preferencesKey = "mugla.summary.enabled.v1"
    private var running = false
    private var lastAlertCheck: Date?

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        enabled = Set((defaults.stringArray(forKey: preferencesKey) ?? []).compactMap(SummarySchedule.init(rawValue:)))
        alertPrefs = CloudNotificationPrefs.load()
        archive = defaults.data(forKey: archiveKey)
            .flatMap { try? JSONDecoder().decode(Archive.self, from: $0) } ?? Archive()
    }

    var messages: [SummaryMessage] { archive.messages }

    /// True once APNs remote push token is registered with our Cloudflare Worker.
    /// When active, Cloudflare APNs is the single notification sender so local banners don't duplicate it.
    var isRemotePushActive: Bool {
        !(defaults.string(forKey: "mentese.apns.token.v1") ?? "").isEmpty
    }

    var hasAnyAlertsEnabled: Bool {
        !enabled.isEmpty || alertPrefs.rainAlert || alertPrefs.coldAlert || alertPrefs.windAlert
    }

    func recordRemotePush(id: String, title: String, body: String, category: String?) -> SummaryMessage {
        if let existing = archive.messages.first(where: { $0.id == id || ($0.displayTitle == title && $0.text == body && abs($0.created.timeIntervalSinceNow) < 3600) }) {
            return existing
        }
        let now = Date()
        let period: SummarySchedule = (category == "weeklySummary") ? .weekly : .daily
        let icon: String = switch category {
        case "weeklySummary": "calendar"
        case "rainAlert": "cloud.rain.fill"
        case "coldAlert": "thermometer.snowflake"
        case "windAlert": "wind"
        default: "sun.max"
        }
        let msg = SummaryMessage(
            period: period,
            scheduled: now,
            created: now,
            text: body,
            sources: ["Bulut APNs"],
            customID: id,
            customTitle: title,
            customIcon: icon
        )
        if category == "dailySummary" { archive.completed[.daily] = SummarySchedule.daily.latest(at: now) }
        if category == "weeklySummary" { archive.completed[.weekly] = SummarySchedule.weekly.latest(at: now) }
        archive.messages.insert(msg, at: 0)
        persist()
        return msg
    }

    func set(_ period: SummarySchedule, enabled value: Bool) {
        if value { enabled.insert(period) } else { enabled.remove(period) }
        defaults.set(enabled.map(\.rawValue), forKey: preferencesKey)
        if period == .daily { alertPrefs.dailySummary = value }
        if period == .weekly { alertPrefs.weeklySummary = value }
        alertPrefs.save()
        syncPushPreferences()
        scheduleBackground()
    }

    func updateAlertPrefs(_ mutate: (inout CloudNotificationPrefs) -> Void) {
        mutate(&alertPrefs)
        alertPrefs.save()
        syncPushPreferences()
        scheduleBackground()
    }

    func syncPushPreferences() {
        guard let token = defaults.string(forKey: "mentese.apns.token.v1"), !token.isEmpty else { return }
        let prefs = alertPrefs
        Task { await CloudWeatherService.registerDevice(tokenHex: token, prefs: prefs) }
    }

    func remove(_ message: SummaryMessage) {
        archive.messages.removeAll { $0.id == message.id }
        persist()
        removeNotifications(withIDs: [message.notificationRequestID])
    }

    func removeAll() {
        guard !archive.messages.isEmpty else { return }
        let requestIDs = archive.messages.map(\.notificationRequestID)
        archive.messages.removeAll()
        persist()
        removeNotifications(withIDs: requestIDs)
    }

    private func removeNotifications(withIDs ids: [String]) {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ids)
        center.removeDeliveredNotifications(withIdentifiers: ids)
    }

    func runForeground() async {
        while !Task.isCancelled && hasAnyAlertsEnabled {
            await makeDueSummaries()
            let remaining = nextCheck(from: .now)?.timeIntervalSinceNow ?? 900
            let wait = remaining <= 0 ? 60 : min(remaining, 900)
            do { try await Task.sleep(for: .seconds(wait)) }
            catch { return }
        }
    }

    func scheduleBackground() {
        let scheduler = BGTaskScheduler.shared
        guard hasAnyAlertsEnabled else {
            scheduler.cancel(taskRequestWithIdentifier: Self.refreshID)
            return
        }
        let next = nextCheck(from: .now) ?? Date(timeIntervalSinceNow: 1800)
        let request = BGAppRefreshTaskRequest(identifier: Self.refreshID)
        request.earliestBeginDate = next > .now ? min(next, Date(timeIntervalSinceNow: 3600)) : Date(timeIntervalSinceNow: 900)
        try? scheduler.submit(request)
    }

    func makeDueSummaries() async {
        guard !running, hasAnyAlertsEnabled, !Task.isCancelled else { return }
        running = true
        defer {
            running = false
            scheduleBackground()
        }

        // 1. Check Worker's event-driven Menteşe weather alerts (rain approaching, frost, wind)
        await checkCloudAlerts()

        // 2. Generate due scheduled Daily / Weekly summaries
        for period in SummarySchedule.allCases where enabled.contains(period) {
            guard !Task.isCancelled else { return }
            let now = Date()
            let time = period.latest(at: now)
            guard readyAt(period, time: time, now: now).map({ $0 <= now }) == true else { continue }
            let attempt = archive.attempts[period]
            archive.attempts[period] = Attempt(occurrence: time, last: now,
                                               count: attempt?.occurrence == time ? (attempt?.count ?? 0) + 1 : 1)
            persist()
            do {
                let input = try await BriefInput.load(startingOn: period.forecastStart(for: time), dayCount: period == .daily ? 1 : 7)
                try Task.checkCancellation()
                guard enabled.contains(period), Date() < period.expires(after: time) else { continue }
                let text = try await AIWeatherEngine.scheduledSummary(input, period: period)
                try Task.checkCancellation()
                let created = Date()
                guard enabled.contains(period), created < period.expires(after: time) else { continue }
                let message = SummaryMessage(period: period, scheduled: time, created: created,
                                             text: text, sources: input.sources)
                archive.completed[period] = time
                archive.messages.insert(message, at: 0)
                persist()
                await deliver(message, bypassQuiet: false)
            } catch {
                if Task.isCancelled { return }
            }
        }
    }

    private func checkCloudAlerts() async {
        guard alertPrefs.rainAlert || alertPrefs.coldAlert || alertPrefs.windAlert else { return }
        let now = Date()
        if let last = lastAlertCheck, now.timeIntervalSince(last) < 600 { return }
        lastAlertCheck = now

        guard let feed = try? await CloudWeatherService.fetchAlerts() else { return }
        guard !Task.isCancelled else { return }

        let seen = Set(archive.deliveredAlertIDs)
        for ev in feed.events {
            guard alertPrefs.allows(kind: ev.kind), !seen.contains(ev.id) else { continue }
            let msg = SummaryMessage(
                period: .daily,
                scheduled: now,
                created: now,
                text: ev.body,
                sources: ["Bulut Uyarı"],
                customID: "mugla.summary.alert.\(ev.id)",
                customTitle: ev.title,
                customIcon: ev.icon
            )
            archive.deliveredAlertIDs.append(ev.id)
            if archive.deliveredAlertIDs.count > 60 {
                archive.deliveredAlertIDs = Array(archive.deliveredAlertIDs.suffix(60))
            }
            archive.messages.insert(msg, at: 0)
            persist()
            await deliver(msg, bypassQuiet: ev.severity == "high")
        }
    }

    private func readyAt(_ period: SummarySchedule, time: Date, now: Date) -> Date? {
        let cutoff = period.expires(after: time)
        guard (archive.completed[period] ?? .distantPast) < time, now < cutoff else { return nil }
        guard let attempt = archive.attempts[period], attempt.occurrence == time else { return now }
        let retry = attempt.last.addingTimeInterval(Self.retryDelay)
        return attempt.count < Self.maximumAttempts && retry < cutoff ? max(now, retry) : nil
    }

    private func nextCheck(from now: Date) -> Date? {
        let schedMin = enabled.map { period in
            let time = period.latest(at: now)
            return readyAt(period, time: time, now: now) ?? period.next(after: time)
        }.min()
        if alertPrefs.rainAlert || alertPrefs.coldAlert || alertPrefs.windAlert {
            let alertNext = now.addingTimeInterval(1800)
            return schedMin.map { min($0, alertNext) } ?? alertNext
        }
        return schedMin
    }

    private func persist() {
        if let data = try? JSONEncoder().encode(archive) { defaults.set(data, forKey: archiveKey) }
    }

    private func deliver(_ message: SummaryMessage, bypassQuiet: Bool) async {
        // When APNs remote push is active, Cloudflare Worker already delivers the push banner —
        // skip firing a duplicate local notification while keeping the message in Inbox history.
        guard !isRemotePushActive else { return }

        let hour = ForecastPoint.calendar.component(.hour, from: Date())
        let isQuiet = (hour >= 23 || hour < 7)
        if isQuiet && alertPrefs.quietHours && !bypassQuiet { return }

        let center = UNUserNotificationCenter.current()
        let settings = await center.notificationSettings()
        guard archive.messages.contains(where: { $0.id == message.id }),
              [.authorized, .provisional, .ephemeral].contains(settings.authorizationStatus) else { return }
        let content = UNMutableNotificationContent()
        content.title = message.displayTitle
        content.body = message.text
        content.sound = .default
        try? await center.add(UNNotificationRequest(identifier: message.id, content: content, trigger: nil))
        if !archive.messages.contains(where: { $0.id == message.id }) {
            removeNotifications(withIDs: [message.notificationRequestID])
        }
    }
}

struct RemotePushPayload: Equatable {
    let id: String
    let title: String
    let body: String
    let category: String?
    let openedByUser: Bool
}

final class WeatherAppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, ObservableObject {
    @Published var openedSummary: String?
    @Published var incomingRemotePush: RemotePushPayload?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        application.registerForRemoteNotifications()
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        let hex = deviceToken.map { String(format: "%02x", $0) }.joined()
        UserDefaults.standard.set(hex, forKey: "mentese.apns.token.v1")
        let prefs = CloudNotificationPrefs.load()
        Task { await CloudWeatherService.registerDevice(tokenHex: hex, prefs: prefs) }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completion: @escaping (UNNotificationPresentationOptions) -> Void) {
        if notification.request.trigger is UNPushNotificationTrigger {
            let content = notification.request.content
            let category = content.userInfo["category"] as? String
            let payload = RemotePushPayload(
                id: "mugla.remote.\(notification.request.identifier)",
                title: content.title,
                body: content.body,
                category: category,
                openedByUser: false
            )
            DispatchQueue.main.async { self.incomingRemotePush = payload }
        }
        completion([.banner, .list, .sound])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completion: @escaping () -> Void) {
        let request = response.notification.request
        if request.trigger is UNPushNotificationTrigger {
            let content = request.content
            let category = content.userInfo["category"] as? String
            let payload = RemotePushPayload(
                id: "mugla.remote.\(request.identifier)",
                title: content.title,
                body: content.body,
                category: category,
                openedByUser: true
            )
            DispatchQueue.main.async {
                self.incomingRemotePush = payload
                completion()
            }
            return
        }
        let id = request.identifier
        DispatchQueue.main.async {
            self.openedSummary = id
            completion()
        }
    }
}
