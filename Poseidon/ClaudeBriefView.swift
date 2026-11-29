import SwiftUI
import WidgetKit

struct ClaudeBriefView: View {
    @ObservedObject var credential: ClaudeCredential
    let openSettings: () -> Void

    @AppStorage("mentese.claude.lastBrief.v1") private var saved = Data()
    @AppStorage(AIProviderChoice.storageKey) private var providerRaw = AIProviderChoice.current.rawValue
    @State private var error: String?
    @State private var progress: String?

    private var report: SavedBrief? { try? JSONDecoder().decode(SavedBrief.self, from: saved) }

    private var selectedProvider: AIProviderChoice {
        AIProviderChoice(rawValue: providerRaw) ?? .cloud
    }

    private var activeModelLabel: String {
        switch selectedProvider {
        case .cloud: "Bulut AI (Ücretsiz)"
        case .onDevice: "Cihaz İçi (Çevrimdışı)"
        case .gemini: GeminiModelOption.current.shortTitle
        case .claude: ClaudeModelOption.current.shortTitle
        }
    }

    var body: some View {
        NavigationStack {
            GeometryReader { proxy in
                let wide = proxy.size.width >= 660
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        heroBanner

                        if let error {
                            HStack(spacing: 10) {
                                Image(systemName: "exclamationmark.octagon.fill")
                                    .foregroundStyle(.red)
                                Text(error)
                                    .font(.caption)
                                    .fixedSize(horizontal: false, vertical: true)
                                Spacer()
                                if selectedProvider != .onDevice && !credential.hasKey(for: selectedProvider) {
                                    Button("Ayarlar", action: openSettings)
                                        .font(.caption.bold())
                                }
                            }
                            .bentoCard(padding: 12)
                        }

                        if let report {
                            if let alerts = report.text.alerts, !alerts.isEmpty {
                                alertsStrip(alerts)
                            }

                            if wide {
                                HStack(alignment: .top, spacing: 14) {
                                    VStack(spacing: 14) {
                                        insightCard(
                                            title: "Günün Analizi",
                                            icon: "sun.max.fill",
                                            accent: Color(red: 0.96, green: 0.58, blue: 0.14),
                                            text: report.text.daily
                                        )
                                        weeklyCard(report)
                                    }
                                    .frame(maxWidth: .infinity)

                                    VStack(spacing: 14) {
                                        comparisonCard(report)
                                        evidenceCard(report.input)
                                    }
                                    .frame(maxWidth: .infinity)
                                }
                            } else {
                                insightCard(
                                    title: "Günün Analizi",
                                    icon: "sun.max.fill",
                                    accent: Color(red: 0.96, green: 0.58, blue: 0.14),
                                    text: report.text.daily
                                )
                                weeklyCard(report)
                                comparisonCard(report)
                                evidenceCard(report.input)
                            }
                        } else if progress == nil {
                            emptyStateCard
                        }
                    }
                    .padding(.horizontal, wide ? 20 : 14)
                    .padding(.vertical, 14)
                    .frame(maxWidth: 1120)
                    .frame(maxWidth: .infinity)
                }
                .background(WeatherStyle.background)
                .foregroundStyle(WeatherStyle.ink)
            }
            .navigationTitle("AI Sentez")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        generate()
                    } label: {
                        if progress != nil {
                            ProgressView()
                        } else {
                            Label("Yenile", systemImage: "arrow.clockwise")
                        }
                    }
                    .disabled(progress != nil)
                }
            }
            .task {
                // Auto-load free Cloud AI (or On-Device) brief on first visit if nothing is saved yet
                if report == nil && progress == nil {
                    let fallback: AIProviderChoice = credential.hasKey(for: selectedProvider) ? selectedProvider : .cloud
                    generate(providerOverride: fallback)
                }
            }
        }
    }

    // MARK: - Editorial Gradient Hero Banner

    private var heroBanner: some View {
        let heroGradient = LinearGradient(
            colors: selectedProvider == .cloud
                ? [Color(red: 0.08, green: 0.34, blue: 0.78), Color(red: 0.14, green: 0.48, blue: 0.86), Color(red: 0.08, green: 0.52, blue: 0.64)]
                : selectedProvider == .gemini
                    ? [Color(red: 0.11, green: 0.34, blue: 0.86), Color(red: 0.32, green: 0.24, blue: 0.82), Color(red: 0.14, green: 0.50, blue: 0.80)]
                    : selectedProvider == .claude
                        ? [Color(red: 0.16, green: 0.24, blue: 0.54), Color(red: 0.38, green: 0.24, blue: 0.56), Color(red: 0.62, green: 0.32, blue: 0.26)]
                        : [Color(red: 0.08, green: 0.36, blue: 0.54), Color(red: 0.08, green: 0.48, blue: 0.56), Color(red: 0.16, green: 0.32, blue: 0.62)],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )

        return VStack(alignment: .leading, spacing: 14) {
            // Top bar: Horizontally scrollable provider selector pills
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(AIProviderChoice.allCases) { choice in
                        let active = choice == selectedProvider
                        let hasAccess = credential.hasKey(for: choice)
                        Button {
                            withAnimation(.easeInOut(duration: 0.18)) {
                                providerRaw = choice.rawValue
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: choice.icon)
                                    .font(.caption2)
                                Text(choice.shortTitle)
                                    .font(.caption.weight(.semibold))
                                if !hasAccess {
                                    Image(systemName: "lock.fill")
                                        .font(.system(size: 9))
                                        .opacity(0.75)
                                }
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(active ? .white : .white.opacity(0.16), in: Capsule())
                            .foregroundStyle(active ? Color(red: 0.09, green: 0.22, blue: 0.48) : .white)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            // Headline text
            if let headline = report?.text.headline, !headline.isEmpty {
                Text(headline)
                    .font(.title3.weight(.bold))
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("Menteşe Çoklu Model Meteoroloji Sentezi")
                    .font(.title3.weight(.bold))
                    .foregroundStyle(.white)
            }

            // Confidence + metadata row
            if let report {
                VStack(alignment: .leading, spacing: 6) {
                    if let conf = report.text.confidenceNote, !conf.isEmpty {
                        Label(conf, systemImage: "checkmark.seal.fill")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.white.opacity(0.92))
                    }
                    HStack(spacing: 8) {
                        Label(report.text.providerLabel ?? activeModelLabel, systemImage: "cpu")
                        Text("·")
                        Text("\(report.input.sources.count) kaynak")
                        Text("·")
                        Text("\(report.input.asOfLocal) TSİ")
                    }
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.78))
                }
            }

            // Action button row
            HStack(spacing: 10) {
                if let progress {
                    HStack(spacing: 8) {
                        ProgressView().tint(.white)
                        Text(progress)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                    }
                    .padding(.vertical, 6)
                } else if !credential.hasKey(for: selectedProvider) {
                    Button(action: openSettings) {
                        Label("\(selectedProvider.shortTitle) API anahtarı ekle", systemImage: "key.fill")
                            .font(.caption.weight(.bold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(.white, in: Capsule())
                            .foregroundStyle(Color(red: 0.10, green: 0.25, blue: 0.56))
                    }
                    .buttonStyle(.plain)

                    Button {
                        providerRaw = AIProviderChoice.cloud.rawValue
                        generate(providerOverride: .cloud)
                    } label: {
                        Text("Ücretsiz bulut sentez")
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 12)
                            .padding(.vertical, 9)
                            .background(.white.opacity(0.20), in: Capsule())
                            .foregroundStyle(.white)
                    }
                    .buttonStyle(.plain)
                } else {
                    Button {
                        generate()
                    } label: {
                        Label(report == nil ? "Sentez oluştur" : "Sentezi güncelle (\(activeModelLabel))", systemImage: "sparkles")
                            .font(.caption.weight(.bold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(.white, in: Capsule())
                            .foregroundStyle(Color(red: 0.10, green: 0.25, blue: 0.56))
                    }
                    .buttonStyle(.plain)
                }
                Spacer()
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(heroGradient, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .shadow(color: .black.opacity(0.10), radius: 10, y: 4)
    }

    // MARK: - Alerts Strip

    private func alertsStrip(_ alerts: [String]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .foregroundStyle(.orange)
                Text("DİKKAT & UYARILAR")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.orange)
            }
            ForEach(alerts, id: \.self) { item in
                HStack(alignment: .top, spacing: 8) {
                    Circle()
                        .fill(.orange)
                        .frame(width: 6, height: 6)
                        .padding(.top, 6)
                    Text(item)
                        .font(.subheadline.weight(.medium))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.orange.opacity(0.12), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(Color.orange.opacity(0.30), lineWidth: 1)
        }
    }

    // MARK: - Rich Insight Cards

    private func insightCard(title: String, icon: String, accent: Color, text: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: icon)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 28, height: 28)
                    .background(accent.gradient, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                Text(title)
                    .font(.headline)
                Spacer()
            }
            Text(text)
                .font(.subheadline)
                .lineSpacing(3)
                .foregroundStyle(.primary.opacity(0.92))
                .fixedSize(horizontal: false, vertical: true)
        }
        .bentoCard()
    }

    private func weeklyCard(_ report: SavedBrief) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "calendar")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 28, height: 28)
                    .background(WeatherStyle.accent.gradient, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                Text("Haftalık Görünüm")
                    .font(.headline)
                Spacer()
            }

            // Compact 5-day visual temperature & rain pills
            if !report.input.days.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(report.input.days.prefix(6), id: \.date) { day in
                            if let c = day.consensus {
                                VStack(spacing: 4) {
                                    Text(shortLabel(day.date))
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(.secondary)
                                    Text("\(Int(c.highC.rounded()))°")
                                        .font(.subheadline.weight(.bold).monospacedDigit())
                                        .foregroundStyle(WeatherStyle.temperatureColor(c.highC))
                                    Text("\(Int(c.lowC.rounded()))°")
                                        .font(.caption2.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                    if c.precipProbability >= 20 {
                                        Text("%\(c.precipProbability)")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundStyle(Color(red: 0.14, green: 0.54, blue: 0.96))
                                    } else {
                                        Text("—")
                                            .font(.system(size: 10))
                                            .foregroundStyle(.tertiary)
                                    }
                                }
                                .frame(width: 56)
                                .padding(.vertical, 8)
                                .background(Color.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                        }
                    }
                }
            }

            Text(report.text.weekly)
                .font(.subheadline)
                .lineSpacing(3)
                .foregroundStyle(.primary.opacity(0.92))
                .fixedSize(horizontal: false, vertical: true)
        }
        .bentoCard()
    }

    private func comparisonCard(_ report: SavedBrief) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "chart.bar.xaxis")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 28, height: 28)
                    .background(Color.purple.gradient, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                Text("Modeller Ne Diyor?")
                    .font(.headline)
                Spacer()
                if let spread = report.input.days.first?.consensus?.tempSpreadC {
                    Text("±\(WeatherStyle.formatNumber(spread, digits: 1))° yayılım")
                        .font(.caption2.weight(.semibold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Color.purple.opacity(0.14), in: Capsule())
                        .foregroundStyle(.purple)
                }
            }

            // Today's model-by-model mini comparison chips
            if let todayModels = report.input.days.first?.allModels, !todayModels.isEmpty {
                let sorted = todayModels.sorted { $0.key < $1.key }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 8)], spacing: 8) {
                    ForEach(sorted, id: \.key) { name, val in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(name)
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(.secondary)
                            Text("\(Int(val.lowC.rounded()))° / \(Int(val.highC.rounded()))°")
                                .font(.caption.weight(.bold).monospacedDigit())
                            if let mm = val.precipitationMM, mm >= 0.1 {
                                Text("\(WeatherStyle.formatNumber(mm, digits: 1)) mm")
                                    .font(.system(size: 10, weight: .semibold))
                                    .foregroundStyle(Color(red: 0.14, green: 0.54, blue: 0.96))
                            }
                        }
                        .padding(8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                }
            }

            Text(report.text.comparison)
                .font(.subheadline)
                .lineSpacing(3)
                .foregroundStyle(.primary.opacity(0.92))
                .fixedSize(horizontal: false, vertical: true)
        }
        .bentoCard()
    }

    private func evidenceCard(_ input: BriefInput) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            WeatherStyle.cardHeader("İstasyon & Model Ağırlıkları", icon: "waveform.path.ecg")

            if let station = input.liveStation {
                HStack(spacing: 10) {
                    Image(systemName: "dot.radiowaves.left.and.right")
                        .foregroundStyle(WeatherStyle.teal)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(station.name)
                            .font(.caption.weight(.bold))
                        Text("Son ölçüm: \(station.observedLocal) TSİ")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Text("\(WeatherStyle.formatNumber(station.temperatureC, digits: 1))°")
                        .font(.headline.monospacedDigit())
                        .foregroundStyle(WeatherStyle.teal)
                }
                .padding(10)
                .background(WeatherStyle.teal.opacity(0.10), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            if let scores = input.modelScores, !scores.isEmpty {
                VStack(spacing: 7) {
                    ForEach(scores.prefix(6), id: \.source) { s in
                        HStack(spacing: 8) {
                            Text(s.source)
                                .font(.caption.weight(.semibold))
                                .frame(width: 64, alignment: .leading)
                            GeometryReader { geo in
                                let pct = max(0.06, min(1.0, Double(s.weightPercent) / 30.0))
                                ZStack(alignment: .leading) {
                                    Capsule().fill(Color.primary.opacity(0.07))
                                    Capsule().fill(WeatherStyle.accent.gradient)
                                        .frame(width: geo.size.width * pct)
                                }
                            }
                            .frame(height: 6)
                            Text("%\(s.weightPercent)")
                                .font(.caption2.bold().monospacedDigit())
                                .frame(width: 32, alignment: .trailing)
                            if let mae = s.tempMAEC {
                                Text("±\(WeatherStyle.formatNumber(mae, digits: 1))°")
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(.secondary)
                                    .frame(width: 36, alignment: .trailing)
                            }
                        }
                    }
                }
            }

            if let history = input.historicalWeather, !history.isEmpty {
                Divider()
                DisclosureGroup("Geçmiş 30 gün · \(history.count) gün (Open-Meteo)") {
                    ForEach(history.suffix(10).reversed()) { day in
                        LabeledContent(day.date) {
                            Text("\(day.lowC.formatted())° / \(day.highC.formatted())° · \(day.totalPrecipitationMM.formatted()) mm")
                                .monospacedDigit()
                        }
                        .font(.caption)
                    }
                }
                .font(.caption.weight(.semibold))
            }
        }
        .bentoCard()
    }

    private var emptyStateCard: some View {
        VStack(spacing: 12) {
            Image(systemName: "sparkles")
                .font(.largeTitle)
                .foregroundStyle(WeatherStyle.accent)
            Text("Menteşe Sentezini Oluşturun")
                .font(.headline)
            Text("API anahtarınız olmasa bile “Cihaz İçi (Ücretsiz)” modu ile tüm 8 modeli anında sentezleyebilirsiniz.")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button("Şimdi sentezle") { generate(providerOverride: .onDevice) }
                .buttonStyle(.borderedProminent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
        .bentoCard()
    }

    private func shortLabel(_ dateStr: String) -> String {
        let parts = dateStr.split(separator: " ")
        if parts.count >= 2 { return String(parts[1].prefix(3)) }
        return String(dateStr.prefix(5))
    }

    private func generate(providerOverride: AIProviderChoice? = nil) {
        guard progress == nil else { return }
        let provider = providerOverride ?? selectedProvider
        error = nil
        progress = "8 kaynak ve istasyon verileri toplanıyor…"
        Task {
            defer { progress = nil }
            do {
                if provider == .cloud {
                    progress = "Bulut AI sentezi alınıyor…"
                    if let cloudBrief = try? await CloudWeatherService.fetchBrief() {
                        saved = try JSONEncoder().encode(cloudBrief)
                        if let snap = await WeatherArchive.shared.consensus(force: false) {
                            WatchSyncManager.shared.push(snap.sharedSummary(aiHeadline: cloudBrief.text.headline))
                            WidgetCenter.shared.reloadAllTimelines()
                        }
                        return
                    }
                }
                let input = try await BriefInput.load()
                progress = provider == .onDevice || provider == .cloud
                    ? "Cihaz içi meteoroloji sentezi hazırlanıyor…"
                    : "\(provider.shortTitle) tahminleri analiz ediyor…"
                let text = try await AIWeatherEngine.interpret(input, provider: provider)
                saved = try JSONEncoder().encode(SavedBrief(input: input, text: text))

                if let snap = await WeatherArchive.shared.consensus(force: false) {
                    WatchSyncManager.shared.push(snap.sharedSummary(aiHeadline: text.headline))
                    WidgetCenter.shared.reloadAllTimelines()
                }
            } catch {
                self.error = error.localizedDescription
            }
        }
    }
}
