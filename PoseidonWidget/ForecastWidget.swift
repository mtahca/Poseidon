import SwiftUI
import WidgetKit

private struct WeatherEntry: TimelineEntry {
    let date: Date
    let summary: SharedForecastSummary?
}

private struct WeatherTimeline: TimelineProvider {
    func placeholder(in context: Context) -> WeatherEntry {
        let now = Date()
        let cal = ForecastPoint.calendar
        let hours = (0..<6).compactMap { offset -> SharedForecastSummary.HourItem? in
            guard let t = cal.date(byAdding: .hour, value: offset, to: now) else { return nil }
            return .init(time: t, temperature: 17 - Double(offset) * 0.7, rainMM: 0,
                         precipProbability: 5, condition: offset < 3 ? .clear : .partlyCloudy,
                         isDaylight: offset < 3)
        }
        let days = (0..<5).compactMap { offset -> SharedForecastSummary.DayItem? in
            guard let d = cal.date(byAdding: .day, value: offset, to: cal.startOfDay(for: now)) else { return nil }
            return .init(day: d, low: 7, high: 17 - Double(offset), rainMM: offset == 2 ? 3.2 : 0,
                         precipProbability: offset == 2 ? 65 : 10, condition: offset == 2 ? .rain : .clear)
        }
        return WeatherEntry(date: now, summary: SharedForecastSummary(
            generatedAt: now, temperature: 17, feelsLike: 17, condition: .clear, isDaylight: true,
            todayLow: 7, todayHigh: 17, rainMMToday: 0, precipProbability: 5, windSpeed: 2.5,
            humidity: 50, pressure: 1018, uvIndex: 2, sourceCount: 6,
            confidenceLabel: "Yüksek uyum", headline: "Bugün hava açık, yağış beklenmiyor.",
            hourly: hours, daily: days
        ))
    }

    func getSnapshot(in context: Context, completion: @escaping (WeatherEntry) -> Void) {
        if context.isPreview {
            completion(placeholder(in: context))
        } else {
            Task { completion(await loadTimeline().entries[0]) }
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<WeatherEntry>) -> Void) {
        Task { completion(await loadTimeline()) }
    }

    private func loadTimeline() async -> Timeline<WeatherEntry> {
        let now = Date()

        // Prefer fresh shared consensus from main app if updated within 25 minutes
        if let shared = SharedWeatherBridge.load(),
           now.timeIntervalSince(shared.generatedAt) < 1500 {
            let entries = buildEntries(from: shared, now: now)
            return Timeline(entries: entries, policy: .after(now.addingTimeInterval(2700)))
        }

        // Otherwise fetch Poseidon + Open-Meteo lightweight consensus concurrently
        async let poseidonTask: [ForecastPoint] = {
            guard let bytes = try? await ForecastFeed.download(timeout: 10),
                  let pts = try? ForecastFeed.points(from: bytes) else { return [] }
            return pts
        }()
        let poseidon = await poseidonTask
        let summary = await QuickOpenMeteoFeed.fetchQuickSummary(poseidon: poseidon, timeout: 10)
            ?? SharedWeatherBridge.load()

        if let summary {
            let entries = buildEntries(from: summary, now: now)
            return Timeline(entries: entries, policy: .after(now.addingTimeInterval(3600)))
        }
        return Timeline(entries: [WeatherEntry(date: now, summary: nil)], policy: .after(now.addingTimeInterval(1800)))
    }

    private func buildEntries(from summary: SharedForecastSummary, now: Date) -> [WeatherEntry] {
        var entries = [WeatherEntry(date: now, summary: summary)]
        for hour in summary.hourly where hour.time > now.addingTimeInterval(1800) {
            let shifted = SharedForecastSummary(
                generatedAt: summary.generatedAt,
                temperature: hour.temperature,
                feelsLike: summary.feelsLike + (hour.temperature - summary.temperature),
                condition: hour.condition,
                isDaylight: hour.isDaylight,
                todayLow: summary.todayLow,
                todayHigh: summary.todayHigh,
                rainMMToday: summary.rainMMToday,
                precipProbability: max(hour.precipProbability, summary.precipProbability),
                windSpeed: summary.windSpeed,
                humidity: summary.humidity,
                pressure: summary.pressure,
                uvIndex: summary.uvIndex,
                sourceCount: summary.sourceCount,
                confidenceLabel: summary.confidenceLabel,
                headline: summary.headline,
                hourly: summary.hourly.filter { $0.time >= hour.time },
                daily: summary.daily
            )
            entries.append(WeatherEntry(date: hour.time, summary: shifted))
        }
        return entries
    }
}

@main
struct ForecastWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "dev.mugla.poseidon.widget", provider: WeatherTimeline()) { entry in
            WidgetForecastView(entry: entry)
                .environment(\.locale, Locale(identifier: "tr_TR"))
                .containerBackground(for: .widget) {
                    widgetBackground(for: entry.summary)
                }
        }
        .configurationDisplayName("Menteşe Hava Durumu")
        .description("Poseidon ve çoklu kaynak sentezli Menteşe hava tahmini.")
        .supportedFamilies([
            .systemSmall, .systemMedium, .systemLarge,
            .accessoryCircular, .accessoryRectangular, .accessoryInline
        ])
    }

    @ViewBuilder
    private func widgetBackground(for summary: SharedForecastSummary?) -> some View {
        let cond = summary?.condition ?? .clear
        let day = summary?.isDaylight ?? true
        let colors: [Color] = {
            if !day {
                return [Color(red: 0.07, green: 0.14, blue: 0.36), Color(red: 0.14, green: 0.25, blue: 0.54)]
            }
            switch cond {
            case .clear, .partlyCloudy:
                return [Color(red: 0.10, green: 0.43, blue: 0.92), Color(red: 0.24, green: 0.62, blue: 0.96)]
            case .rain, .thunderstorm:
                return [Color(red: 0.16, green: 0.30, blue: 0.52), Color(red: 0.26, green: 0.45, blue: 0.66)]
            default:
                return [Color(red: 0.26, green: 0.39, blue: 0.56), Color(red: 0.40, green: 0.52, blue: 0.67)]
            }
        }()
        LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

private struct WidgetForecastView: View {
    let entry: WeatherEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        switch family {
        case .accessoryCircular:
            accessoryCircular
        case .accessoryRectangular:
            accessoryRectangular
        case .accessoryInline:
            accessoryInline
        case .systemSmall:
            smallWidget
        case .systemMedium:
            mediumWidget
        case .systemLarge:
            largeWidget
        default:
            smallWidget
        }
    }

    // MARK: - Home Screen Small

    private var smallWidget: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Label("Menteşe", systemImage: "location.fill")
                    .font(.caption.weight(.bold))
                Spacer()
                if let s = entry.summary {
                    Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                        .symbolRenderingMode(.multicolor)
                        .font(.title3)
                }
            }

            if let s = entry.summary {
                Text(deg(s.temperature))
                    .font(.system(size: 42, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .widgetAccentable()

                Text(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR")))
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)

                Spacer(minLength: 0)

                HStack {
                    Text("\(deg(s.todayLow)) / \(deg(s.todayHigh))")
                    Spacer()
                    if s.precipProbability >= 20 {
                        Label("%\(s.precipProbability)", systemImage: "drop.fill")
                    } else {
                        Text("Hiss. \(deg(s.feelsLike))")
                    }
                }
                .font(.caption2.weight(.medium))
                .foregroundStyle(.white.opacity(0.88))
                .monospacedDigit()
            } else {
                Spacer()
                Text("Tahmin alınamadı")
                    .font(.caption)
            }
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    // MARK: - Home Screen Medium

    private var mediumWidget: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let s = entry.summary {
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Menteşe, Muğla", systemImage: "location.fill")
                            .font(.caption.weight(.bold))
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Text(deg(s.temperature))
                                .font(.system(size: 38, weight: .semibold, design: .rounded))
                                .monospacedDigit()
                                .widgetAccentable()
                            VStack(alignment: .leading, spacing: 1) {
                                Text(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR")))
                                    .font(.caption.weight(.semibold))
                                Text("\(deg(s.todayLow)) / \(deg(s.todayHigh)) · Hiss. \(deg(s.feelsLike))")
                                    .font(.caption2)
                                    .foregroundStyle(.white.opacity(0.85))
                                    .monospacedDigit()
                            }
                        }
                    }
                    Spacer()
                    Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                        .symbolRenderingMode(.multicolor)
                        .font(.system(size: 34))
                }

                // 5-hour mini strip
                HStack(spacing: 0) {
                    ForEach(s.hourly.prefix(6)) { hr in
                        VStack(spacing: 4) {
                            Text(ForecastFormatter.string(from: hr.time, format: "HH"))
                                .font(.caption2)
                                .foregroundStyle(.white.opacity(0.8))
                            Image(systemName: hr.condition.symbol(daylight: hr.isDaylight))
                                .symbolRenderingMode(.multicolor)
                                .font(.caption)
                            Text(deg(hr.temperature))
                                .font(.caption.weight(.bold))
                        }
                        .monospacedDigit()
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(.vertical, 6)
                .padding(.horizontal, 4)
                .background(.white.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            } else {
                Text("Menteşe tahmini alınamadı")
                    .font(.subheadline)
            }
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    // MARK: - Home Screen Large

    private var largeWidget: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let s = entry.summary {
                // Header
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Menteşe, Muğla", systemImage: "location.fill")
                            .font(.subheadline.weight(.bold))
                        Text(deg(s.temperature))
                            .font(.system(size: 46, weight: .semibold, design: .rounded))
                            .monospacedDigit()
                            .widgetAccentable()
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: 4) {
                        Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                            .symbolRenderingMode(.multicolor)
                            .font(.system(size: 36))
                        Text(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR")))
                            .font(.caption.weight(.semibold))
                        Text("\(deg(s.todayLow)) / \(deg(s.todayHigh))")
                            .font(.caption2)
                            .foregroundStyle(.white.opacity(0.85))
                            .monospacedDigit()
                    }
                }

                Text(s.headline)
                    .font(.caption)
                    .lineLimit(2)
                    .foregroundStyle(.white.opacity(0.92))

                // Hourly strip
                HStack(spacing: 0) {
                    ForEach(s.hourly.prefix(6)) { hr in
                        VStack(spacing: 4) {
                            Text(ForecastFormatter.string(from: hr.time, format: "HH"))
                                .font(.caption2)
                                .foregroundStyle(.white.opacity(0.8))
                            Image(systemName: hr.condition.symbol(daylight: hr.isDaylight))
                                .symbolRenderingMode(.multicolor)
                                .font(.caption)
                            Text(deg(hr.temperature))
                                .font(.caption.weight(.bold))
                        }
                        .monospacedDigit()
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(.vertical, 6)
                .background(.white.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))

                // 4-day outlook
                let days = Array(s.daily.prefix(4))
                let loAll = days.map(\.low).min() ?? 0
                let hiAll = days.map(\.high).max() ?? 1
                let span = max(1.0, hiAll - loAll)

                VStack(spacing: 6) {
                    ForEach(days) { d in
                        HStack(spacing: 8) {
                            Text(ForecastFormatter.string(from: d.day, format: "EEE"))
                                .font(.caption.weight(.semibold))
                                .frame(width: 34, alignment: .leading)
                            Image(systemName: d.condition.symbol(daylight: true))
                                .symbolRenderingMode(.multicolor)
                                .font(.caption)
                                .frame(width: 20)
                            Text(deg(d.low))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.white.opacity(0.75))
                                .frame(width: 26, alignment: .trailing)
                            GeometryReader { geo in
                                let w = geo.size.width
                                let x = w * CGFloat((d.low - loAll) / span)
                                let bw = max(8, w * CGFloat((d.high - d.low) / span))
                                ZStack(alignment: .leading) {
                                    Capsule().fill(.white.opacity(0.22)).frame(height: 4)
                                    Capsule()
                                        .fill(LinearGradient(colors: [.cyan, .mint, .yellow, .orange], startPoint: .leading, endPoint: .trailing))
                                        .frame(width: bw, height: 4)
                                        .offset(x: x)
                                }
                                .frame(maxHeight: .infinity, alignment: .center)
                            }
                            .frame(height: 12)
                            Text(deg(d.high))
                                .font(.caption.weight(.bold).monospacedDigit())
                                .frame(width: 26, alignment: .trailing)
                        }
                    }
                }

                Spacer(minLength: 0)
            } else {
                Text("Menteşe tahmini alınamadı")
                    .font(.subheadline)
            }
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    // MARK: - Lock Screen Accessories

    private var accessoryCircular: some View {
        VStack(spacing: 1) {
            if let s = entry.summary {
                Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                    .font(.caption)
                Text(deg(s.temperature))
                    .font(.system(.title3, design: .rounded, weight: .bold))
                    .monospacedDigit()
            } else {
                Image(systemName: "cloud")
            }
        }
        .widgetAccentable()
    }

    private var accessoryRectangular: some View {
        VStack(alignment: .leading, spacing: 2) {
            if let s = entry.summary {
                HStack(spacing: 4) {
                    Image(systemName: s.condition.symbol(daylight: s.isDaylight))
                    Text("Menteşe \(deg(s.temperature))")
                        .font(.headline.weight(.bold))
                }
                Text("\(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR"))) · \(deg(s.todayLow))/\(deg(s.todayHigh))")
                    .font(.caption2)
                    .lineLimit(1)
                if s.precipProbability >= 20 {
                    Text("Yağış olasılığı %\(s.precipProbability)")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                } else {
                    Text("Hissedilen \(deg(s.feelsLike)) · \(s.confidenceLabel)")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
            } else {
                Text("Menteşe · Veri yok").font(.caption)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var accessoryInline: some View {
        if let s = entry.summary {
            Label("Menteşe \(deg(s.temperature)) · \(s.condition.rawValue.capitalized(with: Locale(identifier: "tr_TR")))",
                  systemImage: s.condition.symbol(daylight: s.isDaylight))
        } else {
            Label("Menteşe", systemImage: "cloud")
        }
    }

    private func deg(_ value: Double) -> String {
        value.formatted(.number.locale(Locale(identifier: "tr_TR")).precision(.fractionLength(0))) + "°"
    }
}
