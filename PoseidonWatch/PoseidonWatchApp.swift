import SwiftUI
import WatchConnectivity

@main
struct PoseidonWatchApp: App {
    var body: some Scene {
        WindowGroup {
            WatchForecastRoot()
                .environment(\.locale, Locale(identifier: "tr_TR"))
                .tint(.cyan)
        }
    }
}

@MainActor
private final class WatchWeatherStore: NSObject, ObservableObject, WCSessionDelegate {
    @Published var summary: SharedForecastSummary?
    @Published var loading = false
    @Published var failed = false

    private let cacheKey = "watch.consensus.summary.v2"

    override init() {
        super.init()
        if let data = UserDefaults.standard.data(forKey: cacheKey),
           let saved = try? JSONDecoder().decode(SharedForecastSummary.self, from: data) {
            summary = saved
        }
        if WCSession.isSupported() {
            let session = WCSession.default
            session.delegate = self
            session.activate()
        }
    }

    func refresh() async {
        guard !loading else { return }
        loading = true
        defer { loading = false }

        async let poseidonTask: [ForecastPoint] = {
            guard let bytes = try? await ForecastFeed.download(timeout: 12),
                  let pts = try? ForecastFeed.points(from: bytes) else { return [] }
            return pts
        }()
        let poseidon = await poseidonTask
        if let fresh = await QuickOpenMeteoFeed.fetchQuickSummary(poseidon: poseidon, timeout: 12) {
            // Preserve iPhone AI headline if fresh summary doesn't have a newer AI one
            let mergedHeadline: String
            if let existing = summary, Date().timeIntervalSince(existing.generatedAt) < 21_600,
               existing.sourceCount >= 3 {
                mergedHeadline = existing.headline
            } else {
                mergedHeadline = fresh.headline
            }
            let final = SharedForecastSummary(
                generatedAt: fresh.generatedAt,
                temperature: fresh.temperature,
                feelsLike: fresh.feelsLike,
                condition: fresh.condition,
                isDaylight: fresh.isDaylight,
                todayLow: fresh.todayLow,
                todayHigh: fresh.todayHigh,
                rainMMToday: fresh.rainMMToday,
                precipProbability: fresh.precipProbability,
                windSpeed: fresh.windSpeed,
                humidity: fresh.humidity,
                pressure: fresh.pressure,
                uvIndex: fresh.uvIndex,
                sourceCount: fresh.sourceCount,
                confidenceLabel: fresh.confidenceLabel,
                headline: mergedHeadline,
                hourly: fresh.hourly,
                daily: fresh.daily
            )
            store(final)
            failed = false
        } else {
            failed = true
        }
    }

    private func store(_ value: SharedForecastSummary) {
        summary = value
        if let data = try? JSONEncoder().encode(value) {
            UserDefaults.standard.set(data, forKey: cacheKey)
        }
    }

    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        let context = session.receivedApplicationContext
        if let data = context["consensus"] as? Data,
           let decoded = try? JSONDecoder().decode(SharedForecastSummary.self, from: data) {
            Task { @MainActor in
                self.store(decoded)
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        guard let data = applicationContext["consensus"] as? Data,
              let decoded = try? JSONDecoder().decode(SharedForecastSummary.self, from: data) else { return }
        Task { @MainActor in
            self.store(decoded)
        }
    }
}

private struct WatchForecastRoot: View {
    @StateObject private var store = WatchWeatherStore()

    var body: some View {
        NavigationStack {
            if let s = store.summary {
                TabView {
                    heroPage(s)
                    hourlyPage(s)
                    dailyAndMetricsPage(s)
                }
                .tabViewStyle(.verticalPage)
                .navigationTitle("Menteşe")
            } else if store.loading {
                ProgressView("Menteşe alınıyor…")
                    .navigationTitle("Menteşe")
            } else {
                VStack(spacing: 10) {
                    Image(systemName: "cloud.slash")
                        .font(.title2)
                        .foregroundStyle(.secondary)
                    Text("Tahmin alınamadı")
                        .font(.footnote)
                    Button("Yenile") { Task { await store.refresh() } }
                        .buttonStyle(.borderedProminent)
                }
                .navigationTitle("Menteşe")
            }
        }
        .task {
            if store.summary == nil || Date().timeIntervalSince(store.summary?.generatedAt ?? .distantPast) > 900 {
                await store.refresh()
            }
        }
    }

    // MARK: - Page 1: Vibrant Sky Hero

    private func heroPage(_ s: SharedForecastSummary) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .center, spacing: 10) {
                Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                    .symbolRenderingMode(.multicolor)
                    .font(.system(size: 30))
                VStack(alignment: .leading, spacing: 0) {
                    Text(deg(s.temperature))
                        .font(.system(size: 38, weight: .bold, design: .rounded))
                        .monospacedDigit()
                    Text("Hiss. \(deg(s.feelsLike))")
                        .font(.caption2)
                        .foregroundStyle(.white.opacity(0.85))
                }
            }

            Text(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR")))
                .font(.caption.weight(.semibold))

            HStack(spacing: 8) {
                Label("\(deg(s.todayLow))/\(deg(s.todayHigh))", systemImage: "thermometer.medium")
                if s.precipProbability >= 15 {
                    Label("%\(s.precipProbability)", systemImage: "drop.fill")
                        .foregroundStyle(.cyan)
                }
            }
            .font(.caption2.monospacedDigit())
            .foregroundStyle(.white.opacity(0.9))

            Text(s.headline)
                .font(.caption2)
                .foregroundStyle(.white.opacity(0.92))
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)

            Spacer(minLength: 0)

            HStack {
                Text(s.confidenceLabel)
                    .font(.system(size: 10, weight: .medium))
                    .foregroundStyle(.white.opacity(0.75))
                Spacer()
                Button {
                    Task { await store.refresh() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.caption2)
                }
                .buttonStyle(.plain)
                .disabled(store.loading)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .foregroundStyle(.white)
        .containerBackground(watchGradient(for: s), for: .tabView)
    }

    // MARK: - Page 2: Hourly Forecast

    private func hourlyPage(_ s: SharedForecastSummary) -> some View {
        List {
            Section("Saatlik tahmin") {
                ForEach(s.hourly.prefix(10)) { hr in
                    HStack {
                        Text(ForecastFormatter.string(from: hr.time, format: "HH.mm"))
                            .font(.caption.monospacedDigit())
                            .frame(width: 42, alignment: .leading)
                        Image(systemName: hr.condition.symbol(daylight: hr.isDaylight))
                            .symbolRenderingMode(.multicolor)
                            .frame(width: 22)
                        if hr.precipProbability >= 20 {
                            Text("%\(hr.precipProbability)")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(.cyan)
                        }
                        Spacer()
                        Text(deg(hr.temperature))
                            .font(.caption.bold().monospacedDigit())
                    }
                }
            }
        }
    }

    // MARK: - Page 3: 7-Day & Key Metrics

    private func dailyAndMetricsPage(_ s: SharedForecastSummary) -> some View {
        List {
            Section("Önümüzdeki günler") {
                ForEach(s.daily.prefix(7)) { d in
                    HStack(spacing: 6) {
                        Text(ForecastFormatter.string(from: d.day, format: "EEE d"))
                            .font(.caption2.weight(.medium))
                            .frame(width: 44, alignment: .leading)
                        Image(systemName: d.condition.symbol(daylight: true))
                            .symbolRenderingMode(.multicolor)
                            .font(.caption)
                        Spacer()
                        Text("\(deg(d.low)) / \(deg(d.high))")
                            .font(.caption2.bold().monospacedDigit())
                    }
                }
            }

            Section("Detaylar") {
                LabeledContent("Rüzgâr", value: "\(s.windSpeed.formatted(.number.precision(.fractionLength(1)))) m/s")
                if let h = s.humidity {
                    LabeledContent("Nem", value: "%\(h)")
                }
                LabeledContent("Basınç", value: "\(Int(s.pressure.rounded())) hPa")
                if let uv = s.uvIndex {
                    LabeledContent("UV", value: "\(Int(uv.rounded()))")
                }
                LabeledContent("Yağış", value: "\(s.rainMMToday.formatted(.number.precision(.fractionLength(0...1)))) mm")
            }
            .font(.caption2)

            Section {
                Button {
                    Task { await store.refresh() }
                } label: {
                    Label(store.loading ? "Yenileniyor…" : "Yenile", systemImage: "arrow.clockwise")
                }
                .disabled(store.loading)
                if store.failed {
                    Text("Son yenileme başarısız oldu, kayıtlı veri gösteriliyor.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
        }
    }

    private func watchGradient(for s: SharedForecastSummary) -> LinearGradient {
        let colors: [Color]
        if !s.isDaylight {
            colors = [Color(red: 0.08, green: 0.14, blue: 0.36), Color(red: 0.14, green: 0.24, blue: 0.50)]
        } else if s.condition.isWet {
            colors = [Color(red: 0.15, green: 0.28, blue: 0.48), Color(red: 0.24, green: 0.42, blue: 0.62)]
        } else {
            colors = [Color(red: 0.10, green: 0.42, blue: 0.90), Color(red: 0.22, green: 0.58, blue: 0.94)]
        }
        return LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom)
    }

    private func deg(_ value: Double) -> String {
        value.formatted(.number.locale(Locale(identifier: "tr_TR")).precision(.fractionLength(0))) + "°"
    }
}
