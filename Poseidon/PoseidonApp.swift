import SwiftUI

@main
struct PoseidonApp: App {
    @UIApplicationDelegateAdaptor(WeatherAppDelegate.self) private var appDelegate
    @StateObject private var inbox = SummaryInbox()
    @AppStorage("mentese.app.theme.v1") private var themeRaw = AppThemePreference.system.rawValue

    init() {
        _ = WatchSyncManager.shared
    }

    private var theme: AppThemePreference {
        AppThemePreference(rawValue: themeRaw) ?? .system
    }

    var body: some Scene {
        let inbox = inbox
        WindowGroup {
            WeatherTabs(inbox: inbox, appDelegate: appDelegate)
                .environment(\.locale, Locale(identifier: "tr_TR"))
                .tint(WeatherStyle.accent)
                .preferredColorScheme(theme.colorScheme)
        }
        .backgroundTask(.appRefresh(SummaryInbox.refreshID)) {
            await inbox.makeDueSummaries()
        }
    }
}

private struct WeatherTabs: View {
    private enum Destination: Hashable { case forecast, map, claude, inbox, settings }

    @ObservedObject var inbox: SummaryInbox
    @ObservedObject var appDelegate: WeatherAppDelegate
    @State private var openedSummary: SummaryMessage?
    @State private var destination = Destination.forecast
    @State private var mapTime: Date?
    @StateObject private var credential = ClaudeCredential()
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        TabView(selection: $destination) {
            Dashboard(
                openMap: { time in
                    mapTime = time
                    destination = .map
                },
                openClaude: {
                    destination = .claude
                }
            )
            .tabItem { Label("Tahmin", systemImage: "cloud.sun") }
            .tag(Destination.forecast)

            RainMap(forecastTime: mapTime)
                .id(mapTime)
                .tabItem { Label("Harita", systemImage: "map") }
                .tag(Destination.map)

            ClaudeBriefView(credential: credential) { destination = .settings }
                .tabItem { Label("AI Sentez", systemImage: "sparkles") }
                .tag(Destination.claude)

            InboxView(inbox: inbox, openedSummary: $openedSummary) { destination = .settings }
                .tabItem { Label("Bildirimler", systemImage: "bell") }
                .tag(Destination.inbox)

            WeatherSettings(credential: credential, inbox: inbox)
                .tabItem { Label("Ayarlar", systemImage: "gearshape") }
                .tag(Destination.settings)
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            if phase == .active { credential.reload() }
            if phase == .background { inbox.scheduleBackground() }
        }
        .onChange(of: appDelegate.openedSummary, initial: true) { _, id in
            guard let id, id.hasPrefix("mugla.summary.") else { return }
            destination = .inbox
            openedSummary = inbox.messages.first { $0.id == id }
            appDelegate.openedSummary = nil
        }
        .onChange(of: appDelegate.incomingRemotePush, initial: true) { _, payload in
            guard let payload else { return }
            let saved = inbox.recordRemotePush(id: payload.id, title: payload.title, body: payload.body, category: payload.category)
            if payload.openedByUser {
                destination = .inbox
                openedSummary = saved
            }
            appDelegate.incomingRemotePush = nil
        }
        .task(id: ForegroundSchedule(active: scenePhase == .active, periods: inbox.enabled, hasAlerts: inbox.hasAnyAlertsEnabled)) {
            guard scenePhase == .active, inbox.hasAnyAlertsEnabled else { return }
            await inbox.runForeground()
        }
    }

    private struct ForegroundSchedule: Equatable {
        let active: Bool
        let periods: Set<SummarySchedule>
        let hasAlerts: Bool
    }
}
