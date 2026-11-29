import SwiftUI
import WidgetKit

@MainActor
final class ConsensusStore: ObservableObject {
    @Published var snapshot: ConsensusSnapshot?
    @Published var loading = false
    @Published var error: String?

    init() {
        snapshot = WeatherArchive.cachedConsensus()
    }

    func refresh(force: Bool = false) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }

        let result = await WeatherArchive.shared.consensus(force: force)
        guard !Task.isCancelled else { return }
        if let result {
            snapshot = result
            error = nil
            // Silently refresh free shared Cloud AI brief if active provider is .cloud
            if AIProviderChoice.current == .cloud {
                if let cloud = try? await CloudWeatherService.fetchBrief(),
                   let encoded = try? JSONEncoder().encode(cloud) {
                    UserDefaults.standard.set(encoded, forKey: "mentese.claude.lastBrief.v1")
                }
            }
            let aiHeadline = Self.savedAIHeadline()
            let shared = result.sharedSummary(aiHeadline: aiHeadline)
            WatchSyncManager.shared.push(shared)
            WidgetCenter.shared.reloadAllTimelines()
        } else if snapshot == nil {
            error = "Tahmin kaynaklarına ulaşılamadı. İnternet bağlantınızı kontrol edip yenileyin."
        } else {
            error = "Güncel veriler alınamadı, kayıtlı tahmin gösteriliyor."
        }
    }

    private static func savedAIHeadline() -> String? {
        guard let data = UserDefaults.standard.data(forKey: "mentese.claude.lastBrief.v1"),
              let saved = try? JSONDecoder().decode(SavedBrief.self, from: data) else { return nil }
        return saved.text.headline
    }
}

struct Dashboard: View {
    let openMap: (Date) -> Void
    let openClaude: () -> Void

    @StateObject private var store = ConsensusStore()
    @AppStorage("mentese.claude.lastBrief.v1") private var savedBriefData = Data()

    @State private var showSources = false
    @State private var selectedDayID: Date?
    @State private var selectedTime: Date?
    @State private var hourlyMetric: HourlyMetric = .temperature
    @State private var astronomy: [Date: AstronomyDay] = [:]

    @Environment(\.scenePhase) private var phase
    @Environment(\.dynamicTypeSize) private var typeSize

    private var savedBrief: SavedBrief? {
        try? JSONDecoder().decode(SavedBrief.self, from: savedBriefData)
    }

    var body: some View {
        NavigationStack {
            content
                .navigationTitle("Menteşe")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .primaryAction) {
                        Button {
                            showSources = true
                        } label: {
                            Label("Kaynaklar", systemImage: "chart.bar.xaxis")
                        }
                        Button {
                            Task { await store.refresh(force: true) }
                        } label: {
                            if store.loading {
                                ProgressView()
                            } else {
                                Label("Tahmini yenile", systemImage: "arrow.clockwise")
                            }
                        }
                        .disabled(store.loading)
                    }
                }
                .sheet(isPresented: $showSources) {
                    ComparisonView(liveSnapshot: store.snapshot)
                }
        }
        .task { await store.refresh(force: false) }
        .onChange(of: phase) { _, newPhase in
            if newPhase == .active,
               Date().timeIntervalSince(store.snapshot?.generatedAt ?? .distantPast) > 900 {
                Task { await store.refresh(force: false) }
            }
        }
        .onChange(of: selectedDayID) { _, _ in selectedTime = nil }
    }

    private var content: some View {
        GeometryReader { proxy in
            let wide = proxy.size.width >= 660 && !typeSize.isAccessibilitySize
            TimelineView(.periodic(from: .now, by: 300)) { tick in
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        if let message = store.error {
                            Label(message, systemImage: "wifi.exclamationmark")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                                .padding(.horizontal, 4)
                        }

                        if let snapshot = store.snapshot, !snapshot.days.isEmpty {
                            let days = snapshot.days
                            let activeDay = days.first { $0.id == selectedDayID } ?? days[0]
                            let isToday = ForecastPoint.calendar.isDate(activeDay.id, inSameDayAs: tick.date)

                            // Determine the 24-hour window to plot for charts & hourly curve
                            let hourlyWindow: [RichHourlyPoint] = {
                                if isToday {
                                    let future = snapshot.hourly.filter { $0.time >= tick.date.addingTimeInterval(-3600) }
                                    return Array(future.prefix(24))
                                } else {
                                    return activeDay.hourly
                                }
                            }()

                            let focusedHour: RichHourlyPoint? = {
                                if let sel = selectedTime {
                                    return hourlyWindow.first { abs($0.time.timeIntervalSince(sel)) < 1800 }
                                }
                                return nil
                            }()

                            let dayAstronomy = astronomy[activeDay.id] ?? AstronomyDay.local(for: activeDay.id)
                            let displayTemp = focusedHour?.temperature ?? (isToday ? snapshot.current.temperature : activeDay.high)
                            let displayFeels = focusedHour?.feelsLike ?? (isToday ? snapshot.current.feelsLike : activeDay.high)
                            let displayCond = focusedHour?.condition ?? (isToday ? snapshot.current.condition : activeDay.condition)
                            let displayDaylight = focusedHour?.isDaylight
                                ?? (isToday ? (dayAstronomy.isDaylight(at: tick.date) ?? snapshot.current.isDaylight) : true)
                            let displayHumidity = focusedHour?.humidity ?? snapshot.current.humidity
                            let displayDew = focusedHour?.dewPoint ?? snapshot.current.dewPoint
                            let displayPressure = focusedHour?.pressure ?? snapshot.current.pressure
                            let displayWind = focusedHour?.windSpeed ?? snapshot.current.windSpeed
                            let displayGusts = focusedHour?.windGusts ?? snapshot.current.windGusts
                            let displayCompass = focusedHour?.compassDirection ?? snapshot.current.compassDirection
                            let displayCloud = focusedHour?.cloudCover ?? snapshot.current.cloudCover
                            let displayVis = focusedHour?.visibilityKm ?? snapshot.current.visibilityKm
                            let displayPrecipProb = focusedHour?.precipProbability ?? activeDay.precipProbability
                            let focusDate = focusedHour?.time ?? (isToday ? tick.date : activeDay.id)

                            let heroText: String = {
                                if isToday, selectedTime == nil,
                                   let aiHead = savedBrief?.text.headline?.trimmingCharacters(in: .whitespacesAndNewlines),
                                   !aiHead.isEmpty {
                                    return aiHead
                                }
                                return ForecastSummary.consensusHero(activeDay, isToday: isToday, now: tick.date)
                            }()
                            let isAIHeadline = isToday && selectedTime == nil && !(savedBrief?.text.headline?.isEmpty ?? true)

                            let timestampLabel: String = {
                                if let h = focusedHour {
                                    return ForecastFormatter.string(from: h.time, format: "d MMMM EEEE · HH.mm") + " TSİ"
                                }
                                if isToday {
                                    return ForecastFormatter.string(from: tick.date, format: "d MMMM EEEE · HH.mm") + " TSİ"
                                }
                                return ForecastFormatter.string(from: activeDay.id, format: "d MMMM EEEE")
                            }()

                            let heroSection = VStack(spacing: 8) {
                                HeroSceneCard(
                                    temperature: displayTemp,
                                    feelsLike: displayFeels,
                                    condition: displayCond,
                                    daylight: displayDaylight,
                                    timestampLabel: timestampLabel,
                                    headline: heroText,
                                    isFromAI: isAIHeadline,
                                    sourceCount: max(1, activeDay.sources.count),
                                    confidence: activeDay.confidence,
                                    isLiveStation: snapshot.current.isFromOfficialStation && selectedTime == nil,
                                    isToday: isToday,
                                    low: activeDay.low,
                                    high: activeDay.high,
                                    humidity: displayHumidity,
                                    windSpeed: displayWind,
                                    precipProbability: displayPrecipProb,
                                    pressure: displayPressure
                                )
                                .id(activeDay.id)
                                .transition(.opacity)
                                .contentShape(Rectangle())
                                .simultaneousGesture(DragGesture(minimumDistance: 24).onEnded { drag in
                                    let horizontal = drag.translation.width
                                    guard abs(horizontal) >= 44, abs(horizontal) > abs(drag.translation.height) * 1.3 else { return }
                                    shiftDay(horizontal < 0 ? 1 : -1, from: activeDay.id, in: days)
                                })

                                // Compact page indicator dots
                                if days.count > 1 {
                                    HStack(spacing: 6) {
                                        ForEach(days.prefix(7)) { day in
                                            let chosen = day.id == activeDay.id
                                            Button {
                                                withAnimation(.easeInOut(duration: 0.2)) { selectedDayID = day.id }
                                            } label: {
                                                Capsule()
                                                    .fill(chosen ? WeatherStyle.accent : Color.secondary.opacity(0.28))
                                                    .frame(width: chosen ? 18 : 6, height: 6)
                                                    .padding(.vertical, 6)
                                                    .contentShape(Rectangle())
                                            }
                                            .buttonStyle(.plain)
                                            .accessibilityLabel(ForecastFormatter.string(from: day.id, format: "d MMMM EEEE"))
                                        }
                                    }
                                    .frame(maxWidth: .infinity)
                                }
                            }

                            let alertsBanner = Group {
                                if let alerts = savedBrief?.text.alerts, !alerts.isEmpty, isToday {
                                    Button(action: openClaude) {
                                        HStack(alignment: .top, spacing: 10) {
                                            Image(systemName: "exclamationmark.triangle.fill")
                                                .foregroundStyle(.orange)
                                                .font(.subheadline)
                                                .padding(.top, 2)
                                            VStack(alignment: .leading, spacing: 3) {
                                                Text("Menteşe Uyarıları")
                                                    .font(.caption.weight(.bold))
                                                    .foregroundStyle(.orange)
                                                Text(alerts.joined(separator: " • "))
                                                    .font(.caption)
                                                    .foregroundStyle(.primary)
                                                    .multilineTextAlignment(.leading)
                                            }
                                            Spacer(minLength: 4)
                                            Image(systemName: "chevron.right")
                                                .font(.caption2)
                                                .foregroundStyle(.tertiary)
                                        }
                                        .bentoCard(padding: 12)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }

                            let hourlyCard = HourlyCurveCard(
                                hours: hourlyWindow,
                                selectedTime: selectedTime,
                                astronomy: dayAstronomy,
                                metric: $hourlyMetric,
                                onSelect: { time in
                                    withAnimation(.easeInOut(duration: 0.15)) {
                                        if let current = selectedTime, abs(current.timeIntervalSince(time)) < 1800 {
                                            selectedTime = nil
                                        } else {
                                            selectedTime = time
                                        }
                                    }
                                }
                            )

                            let dailyCard = DailyForecastCard(
                                days: days,
                                selectedDayID: activeDay.id,
                                currentTemp: snapshot.current.temperature,
                                onSelectDay: { selectedDayID = $0 }
                            )

                            let sunMoonPair = HStack(alignment: .top, spacing: 12) {
                                SunArcCard(astronomy: dayAstronomy, referenceDate: focusDate)
                                MoonPhaseCard(astronomy: dayAstronomy, referenceDate: focusDate)
                            }

                            let windCard = WindChartCard(
                                hours: hourlyWindow,
                                currentSpeed: displayWind,
                                currentGusts: displayGusts,
                                compass: displayCompass
                            )

                            let uvCard = UVIndexCard(hours: hourlyWindow)

                            let humidityCard = HumidityCard(
                                humidity: displayHumidity,
                                dewPoint: displayDew,
                                comfort: humidityComfort(displayHumidity)
                            )

                            let precipCard = PrecipitationCard(
                                hours: hourlyWindow,
                                totalMM: activeDay.rainMM,
                                precipProbability: activeDay.precipProbability,
                                openMap: { openMap(focusDate) }
                            )

                            let pressureCloudPair = HStack(alignment: .top, spacing: 12) {
                                PressureGaugeCard(pressure: displayPressure, trend: snapshot.current.pressureTrend)
                                CloudCoverCard(cloudCover: displayCloud, description: cloudDesc(displayCloud))
                            }

                            let feelsLikeCard = FeelsLikeChartCard(hours: hourlyWindow)

                            let visAQIPair = HStack(alignment: .top, spacing: 12) {
                                VisibilityCard(visibilityKm: displayVis, description: visDesc(displayVis))
                                AirQualityCard(aqi: snapshot.airQuality)
                            }

                            // Adaptive iPhone Duo Layout:
                            // - Wide (unfolded): Left = Hero + visual metric cards, Right = Saatlik + Günlük + AI kartı
                            // - Narrow (folded / portrait): Hero -> Saatlik -> Günlük -> metrics
                            if wide {
                                HStack(alignment: .top, spacing: 14) {
                                    VStack(spacing: 14) {
                                        heroSection
                                        alertsBanner
                                        sunMoonPair
                                        windCard
                                        humidityCard
                                        precipCard
                                        pressureCloudPair
                                        visAQIPair
                                    }
                                    .frame(maxWidth: .infinity)

                                    VStack(spacing: 14) {
                                        hourlyCard
                                        dailyCard
                                        uvCard
                                        feelsLikeCard
                                    }
                                    .frame(width: min(500, max(340, proxy.size.width * 0.50)))
                                }
                            } else {
                                VStack(spacing: 14) {
                                    heroSection
                                    alertsBanner
                                    hourlyCard
                                    dailyCard
                                    sunMoonPair
                                    windCard
                                    humidityCard
                                    precipCard
                                    pressureCloudPair
                                    uvCard
                                    feelsLikeCard
                                    visAQIPair
                                }
                            }

                            // Footer attribution
                            footerBar(snapshot)
                                .task(id: activeDay.id) {
                                    await loadAstronomy(for: activeDay.id)
                                }
                        } else if store.loading {
                            VStack(spacing: 12) {
                                ProgressView()
                                Text("Menteşe çoklu kaynak tahmini hazırlanıyor…")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 84)
                        } else {
                            ContentUnavailableView {
                                Label("Tahmin görüntülenemiyor", systemImage: "cloud.slash")
                            } description: {
                                Text("Sağ üstteki yenile düğmesiyle tekrar deneyebilirsiniz.")
                            } actions: {
                                Button("Tekrar dene") { Task { await store.refresh(force: true) } }
                                    .buttonStyle(.borderedProminent)
                            }
                        }
                    }
                    .padding(.horizontal, wide ? 20 : 14)
                    .padding(.vertical, 14)
                    .frame(maxWidth: 1240)
                    .frame(maxWidth: .infinity)
                }
                .refreshable { await store.refresh(force: true) }
                .onChange(of: store.snapshot?.days.map(\.id) ?? [], initial: true) { _, ids in
                    if let first = ids.first, selectedDayID.map(ids.contains) != true {
                        selectedDayID = first
                    }
                }
            }
        }
        .background(WeatherStyle.background)
        .foregroundStyle(WeatherStyle.ink)
    }

    private func footerBar(_ snapshot: ConsensusSnapshot) -> some View {
        let names = snapshot.activeSources.map(\.shortName).joined(separator: " · ")
        let stamp = ForecastFormatter.string(from: snapshot.generatedAt, format: "d MMM HH.mm")
        return VStack(alignment: .leading, spacing: 3) {
            Text("Sentez: \(names.isEmpty ? "Poseidon" : names)")
            Text("Son güncelleme \(stamp) TSİ · Menteşe (37.22°K, 28.36°D)")
        }
        .font(.caption2)
        .foregroundStyle(.secondary)
        .padding(.horizontal, 6)
        .padding(.top, 4)
    }

    private func shiftDay(_ step: Int, from date: Date, in days: [ConsensusDay]) {
        guard let current = days.firstIndex(where: { $0.id == date }),
              days.indices.contains(current + step) else { return }
        withAnimation(.easeInOut(duration: 0.2)) { selectedDayID = days[current + step].id }
    }

    private func loadAstronomy(for day: Date) async {
        let key = ForecastPoint.calendar.startOfDay(for: day)
        guard astronomy[key] == nil else { return }
        if let loaded = try? await AstronomyDay.load(for: key) {
            if astronomy.count >= 12 { astronomy.removeAll() }
            astronomy[key] = loaded
        }
    }

    private func humidityComfort(_ h: Double) -> String {
        switch h {
        case ..<35: "Kuru"
        case 35..<60: "İdeal"
        case 60..<75: "Nemli"
        default: "Bunaltıcı"
        }
    }

    private func cloudDesc(_ c: Double) -> String {
        switch c {
        case ..<15: "Gökyüzü açık."
        case 15..<35: "Gökyüzü çoğunlukla açık."
        case 35..<65: "Yer yer bulutlu."
        case 65..<88: "Çoğunlukla bulutlu."
        default: "Gökyüzü kapalı."
        }
    }

    private func visDesc(_ km: Double) -> String {
        switch km {
        case 12...: "Görüş mesafesi son derece net."
        case 6..<12: "Görüş mesafesi iyi."
        case 2..<6: "Hafif puslu görüş."
        default: "Sis veya yağış nedeniyle görüş düşük."
        }
    }
}
