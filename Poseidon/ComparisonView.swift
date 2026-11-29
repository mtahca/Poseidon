import SwiftUI

struct ComparisonView: View {
    var liveSnapshot: ConsensusSnapshot? = nil

    @Environment(\.dismiss) private var dismiss
    @State private var snapshot: ConsensusSnapshot?
    @State private var editions: [MultiSourceEdition] = []
    @State private var selectedEdition: Date?
    @State private var loading = false

    private var activeSnapshot: ConsensusSnapshot? { snapshot ?? liveSnapshot }

    var body: some View {
        NavigationStack {
            List {
                // Live Ground Truth Stations
                Section("Menteşe · Anlık İstasyon Ölçümleri") {
                    if let official = activeSnapshot?.officialStation {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Label(official.name, systemImage: "checkmark.seal.fill")
                                    .font(.subheadline.bold())
                                    .foregroundStyle(WeatherStyle.teal)
                                Spacer()
                                Text("\(WeatherStyle.formatNumber(official.temperature, digits: 1)) °C")
                                    .font(.headline.monospacedDigit())
                            }
                            HStack(spacing: 12) {
                                if let hum = official.humidity {
                                    Text("Nem %\(Int(hum.rounded()))")
                                }
                                if let pres = official.pressure {
                                    Text("\(WeatherStyle.formatNumber(pres, digits: 0)) hPa")
                                }
                                if let ws = official.windSpeed {
                                    Text("Rüzgâr \(WeatherStyle.formatNumber(ws, digits: 1)) m/s")
                                }
                            }
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                            Text("Ölçüm: \(ForecastFormatter.string(from: official.observedAt, format: "d MMM HH.mm")) TSİ · Birincil referans")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                    } else {
                        Text(loading ? "MGM Menteşe istasyonu okunuyor…" : "MGM anlık istasyon verisine şu an ulaşılamadı.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }

                    if let pws = activeSnapshot?.pwsStation {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Link(pws.name, destination: ComparisonFeed.stationURL)
                                    .font(.subheadline.weight(.medium))
                                Spacer()
                                Text("\(WeatherStyle.formatNumber(pws.temperature, digits: 1)) °C")
                                    .font(.subheadline.bold().monospacedDigit())
                                    .foregroundStyle(pws.isOutlier ? .orange : .primary)
                            }
                            Text("Ölçüm: \(ForecastFormatter.string(from: pws.observedAt, format: "d MMM HH.mm")) TSİ")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                            if pws.isOutlier, let reason = pws.outlierReason {
                                Label("Aykırı değer uyarısı: \(reason). Konsensüs hesabına katılmadı.", systemImage: "exclamationmark.triangle.fill")
                                    .font(.caption2)
                                    .foregroundStyle(.orange)
                            }
                        }
                    } else {
                        Link("Weather Underground · IMULA18", destination: ComparisonFeed.stationURL)
                            .font(.subheadline)
                    }
                }

                // Rolling 30-Day Menteşe Accuracy Scorecard & Dynamic Weights
                if let scores = activeSnapshot?.scores, !scores.isEmpty {
                    Section {
                        ForEach(scores) { score in
                            let isActive = activeSnapshot?.activeSources.contains(score.source) ?? false
                            VStack(alignment: .leading, spacing: 5) {
                                HStack {
                                    VStack(alignment: .leading, spacing: 1) {
                                        HStack(spacing: 6) {
                                            Text(score.source.displayName)
                                                .font(.subheadline.bold())
                                            if !isActive {
                                                Text("Çevrimdışı")
                                                    .font(.caption2)
                                                    .padding(.horizontal, 6)
                                                    .padding(.vertical, 2)
                                                    .background(.secondary.opacity(0.15), in: Capsule())
                                                    .foregroundStyle(.secondary)
                                            }
                                        }
                                        Text(score.source.subtitle)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    VStack(alignment: .trailing, spacing: 1) {
                                        Text("Ağırlık \(score.normalizedShareLabel)")
                                            .font(.caption.bold().monospacedDigit())
                                            .foregroundStyle(WeatherStyle.accent)
                                        if let mae = score.tempMAE {
                                            Text("Ort. hata ±\(WeatherStyle.formatNumber(mae, digits: 1))°")
                                                .font(.caption2.monospacedDigit())
                                                .foregroundStyle(.secondary)
                                        } else {
                                            Text("Ön ağırlık")
                                                .font(.caption2)
                                                .foregroundStyle(.tertiary)
                                        }
                                    }
                                }

                                if score.sampleDays > 0 {
                                    HStack(spacing: 10) {
                                        Text("\(score.sampleDays) doğrulanan gün")
                                        if let rainHit = score.rainHitRate {
                                            Text("Yağış isabeti %\(Int((rainHit * 100).rounded()))")
                                        }
                                        if abs(score.lowBias) >= 0.5 {
                                            Text("Gece sapma \(score.lowBias > 0 ? "+" : "")\(WeatherStyle.formatNumber(score.lowBias, digits: 1))°")
                                        }
                                    }
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    } header: {
                        Text("Menteşe Doğruluk Karnesi & Ağırlıklar")
                    } footer: {
                        Text("Her gün kaydedilen tahminler gerçekleşen Menteşe ölçümleriyle kıyaslanır. Doğrulanan gün sayısı arttıkça model ağırlıkları ve sistematik sapma (bias) düzeltmesi otomatik iyileşir.")
                    }
                }

                // Historical Edition Switcher
                if !editions.isEmpty {
                    Section("Kayıtlı Tahmin Arşivi") {
                        Picker("Kayıt", selection: $selectedEdition) {
                            Text("Güncel Sentez").tag(nil as Date?)
                            ForEach(editions.reversed(), id: \.savedAt) { item in
                                Text("\(ForecastFormatter.string(from: item.savedAt, format: "d MMM HH.mm")) (\(item.dailyBySource.count) kaynak)")
                                    .tag(Optional(item.savedAt))
                            }
                        }
                    }
                }

                // Day-by-Day Multi-Source Breakdown
                if let selectedEdition,
                   let edition = editions.first(where: { $0.savedAt == selectedEdition }) {
                    let allDates = Set(edition.dailyBySource.values.flatMap { $0.map(\.day) }).sorted()
                    ForEach(allDates, id: \.self) { day in
                        Section(ForecastFormatter.string(from: day, format: "d MMMM EEEE")) {
                            ForEach(WeatherSourceID.allCases) { src in
                                if let item = edition.dailyBySource[src]?.first(where: { ForecastPoint.calendar.isDate($0.day, inSameDayAs: day) }) {
                                    sourceRow(src.displayName, item)
                                }
                            }
                        }
                    }
                } else if let days = activeSnapshot?.days {
                    ForEach(days.prefix(7)) { day in
                        Section {
                            // Consensus headline row
                            HStack {
                                Label("Konsensüs (\(day.confidence.rawValue) uyum)", systemImage: "sparkles")
                                    .font(.subheadline.bold())
                                    .foregroundStyle(WeatherStyle.accent)
                                Spacer()
                                Text("\(WeatherStyle.formatNumber(day.low, digits: 0))° / \(WeatherStyle.formatNumber(day.high, digits: 0))°")
                                    .font(.subheadline.bold().monospacedDigit())
                            }
                            if day.rainMM > 0.05 || day.precipProbability >= 20 {
                                Text("Yağış olasılığı %\(day.precipProbability) · Beklenen toplam \(WeatherStyle.formatNumber(day.rainMM, digits: 1)) mm · Model yayılımı ±\(WeatherStyle.formatNumber(day.tempSpread, digits: 1))°")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            ForEach(WeatherSourceID.allCases) { src in
                                if let item = day.sources[src] {
                                    sourceRow(src.displayName, item)
                                }
                            }
                        } header: {
                            Text(ForecastFormatter.string(from: day.id, format: "d MMMM EEEE"))
                        }
                    }
                }

                Section("Kaynak Bağlantıları") {
                    Link("Poseidon · HCMR (Menteşe)", destination: URL(string: "https://poseidon.hcmr.gr/")!)
                    Link("MGM · Muğla ve İlçeleri", destination: ComparisonFeed.mgmURL)
                    Link("Foreca · Muğla", destination: ComparisonFeed.forecaURL)
                    Link("Open-Meteo · ECMWF / ICON / GFS / ARPEGE", destination: URL(string: "https://open-meteo.com/")!)
                    Link("MET Norway · Yr.no", destination: URL(string: "https://www.yr.no/")!)
                    Link(" Weather · Veri Kaynakları", destination: URL(string: "https://weatherkit.apple.com/legal-attribution.html")!)
                }
            }
            .navigationTitle("Kaynaklar & Doğruluk")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Kapat") { dismiss() }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        Task { await refresh(force: true) }
                    } label: {
                        if loading { ProgressView() }
                        else { Image(systemName: "arrow.clockwise") }
                    }
                    .disabled(loading)
                    .accessibilityLabel("Kaynakları yenile")
                }
            }
            .task { await refresh(force: false) }
            .refreshable { await refresh(force: true) }
        }
    }

    private func sourceRow(_ name: String, _ item: SourceDailySummary) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack {
                Text(name).font(.subheadline.weight(.medium))
                Spacer()
                Text("\(WeatherStyle.formatNumber(item.low, digits: 1))° / \(WeatherStyle.formatNumber(item.high, digits: 1))°")
                    .font(.subheadline.monospacedDigit())
            }
            HStack {
                Text(item.detail)
                if let slots = item.slots, item.source == .poseidon, slots < 8 {
                    Text("· \(slots)/8 dilim")
                }
            }
            .font(.caption)
            .foregroundStyle(.secondary)
        }
    }

    @MainActor
    private func refresh(force: Bool) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        async let snapTask = WeatherArchive.shared.consensus(force: force)
        async let edTask = WeatherArchive.shared.savedEditions()
        let (snap, eds) = await (snapTask, edTask)
        guard !Task.isCancelled else { return }
        if let snap { snapshot = snap }
        editions = eds
    }
}
