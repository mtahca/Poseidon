import SwiftUI

enum HourlyMetric: String, CaseIterable, Identifiable {
    case temperature = "Sıcaklık"
    case feelsLike = "Hissedilen"
    case precipChance = "Yağış %"
    case precipAmount = "Yağış mm"
    case wind = "Rüzgâr"
    case pressure = "Basınç"

    var id: String { rawValue }

    var unit: String {
        switch self {
        case .temperature, .feelsLike: "°C"
        case .precipChance: "%"
        case .precipAmount: "mm"
        case .wind: "m/s"
        case .pressure: "hPa"
        }
    }

    func value(for point: RichHourlyPoint) -> Double {
        switch self {
        case .temperature: point.temperature
        case .feelsLike: point.feelsLike
        case .precipChance: Double(point.precipProbability)
        case .precipAmount: point.rainMM + point.snowMM
        case .wind: point.windSpeed
        case .pressure: point.pressure
        }
    }

    func label(for point: RichHourlyPoint) -> String {
        let v = value(for: point)
        switch self {
        case .temperature, .feelsLike:
            return WeatherStyle.formatNumber(v, digits: 0)
        case .precipChance:
            return "%\(Int(v.rounded()))"
        case .precipAmount:
            return v < 0.05 ? "0" : WeatherStyle.formatNumber(v, digits: 1)
        case .wind:
            return WeatherStyle.formatNumber(v, digits: 1)
        case .pressure:
            return WeatherStyle.formatNumber(v, digits: 0)
        }
    }

    func color(for value: Double) -> Color {
        switch self {
        case .temperature, .feelsLike:
            return WeatherStyle.temperatureColor(value)
        case .precipChance, .precipAmount:
            return Color(red: 0.14, green: 0.54, blue: 0.96)
        case .wind:
            return Color(red: 0.18, green: 0.74, blue: 0.42)
        case .pressure:
            return Color.indigo
        }
    }
}

struct HourlyCurveCard: View {
    let hours: [RichHourlyPoint]
    let selectedTime: Date?
    let astronomy: AstronomyDay?
    @Binding var metric: HourlyMetric
    let onSelect: (Date) -> Void

    private let colWidth: CGFloat = 52
    private let curveHeight: CGFloat = 56

    private struct Slot: Identifiable {
        enum Kind {
            case hour(RichHourlyPoint)
            case sunEvent(label: String, isSunrise: Bool, approxTemp: Double, time: Date)
        }
        let id: String
        let kind: Kind
    }

    private var slots: [Slot] {
        guard !hours.isEmpty else { return [] }
        var result: [Slot] = []
        let cal = ForecastPoint.calendar

        let riseDate = sunEventDate(astronomy?.sunrise, matchingDayOf: hours.first!.time)
        let setDate = sunEventDate(astronomy?.sunset, matchingDayOf: hours.first!.time)

        for i in hours.indices {
            let h = hours[i]
            result.append(Slot(id: "h-\(Int(h.time.timeIntervalSince1970))", kind: .hour(h)))

            // Insert inline sunrise / sunset marker if it falls between this hour and the next
            if i + 1 < hours.count {
                let next = hours[i + 1]
                if let rise = riseDate, rise > h.time && rise < next.time, cal.isDate(rise, inSameDayAs: h.time) {
                    let midTemp = (h.temperature + next.temperature) / 2.0
                    result.append(Slot(
                        id: "rise-\(Int(rise.timeIntervalSince1970))",
                        kind: .sunEvent(label: astronomy?.sunrise ?? "", isSunrise: true, approxTemp: midTemp, time: rise)
                    ))
                }
                if let set = setDate, set > h.time && set < next.time, cal.isDate(set, inSameDayAs: h.time) {
                    let midTemp = (h.temperature + next.temperature) / 2.0
                    result.append(Slot(
                        id: "set-\(Int(set.timeIntervalSince1970))",
                        kind: .sunEvent(label: astronomy?.sunset ?? "", isSunrise: false, approxTemp: midTemp, time: set)
                    ))
                }
            }
        }
        return result
    }

    var body: some View {
        let items = slots
        let values: [Double] = items.map { slot in
            switch slot.kind {
            case .hour(let p): metric.value(for: p)
            case .sunEvent(_, _, let approxTemp, _):
                (metric == .temperature || metric == .feelsLike) ? approxTemp : 0
            }
        }
        let minV = values.min() ?? 0
        let maxV = values.max() ?? 1
        let span = max(1.0, maxV - minV)

        VStack(alignment: .leading, spacing: 12) {
            WeatherStyle.cardHeader("Saatlik tahmin", icon: "clock", trailing: metric.unit)

            if items.isEmpty {
                Text("Saatlik veri bekleniyor…")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 12)
            } else {
                ScrollViewReader { reader in
                    ScrollView(.horizontal, showsIndicators: false) {
                        ZStack(alignment: .topLeading) {
                            // Connected color-coded curve behind numeric labels
                            Canvas { context, size in
                                guard items.count >= 2 else { return }
                                let topOffset: CGFloat = 60
                                var coords: [(CGPoint, Double)] = []
                                for idx in items.indices {
                                    let x = CGFloat(idx) * colWidth + colWidth / 2
                                    let norm = (values[idx] - minV) / span
                                    let y = topOffset + curveHeight - CGFloat(norm) * (curveHeight - 18) - 9
                                    coords.append((CGPoint(x: x, y: y), values[idx]))
                                }
                                for idx in 0..<(coords.count - 1) {
                                    let (p1, v1) = coords[idx]
                                    let (p2, v2) = coords[idx + 1]
                                    var seg = Path()
                                    seg.move(to: p1)
                                    seg.addLine(to: p2)
                                    let segColor = metric.color(for: (v1 + v2) / 2.0)
                                    context.stroke(seg, with: .color(segColor), style: StrokeStyle(lineWidth: 3.2, lineCap: .round))
                                }
                            }
                            .frame(width: CGFloat(items.count) * colWidth, height: 122)
                            .allowsHitTesting(false)

                            // Interactive hour & sun-event columns
                            HStack(spacing: 0) {
                                ForEach(Array(items.enumerated()), id: \.element.id) { idx, slot in
                                    let norm = (values[idx] - minV) / span
                                    let yOffset = curveHeight - CGFloat(norm) * (curveHeight - 18) - 9

                                    switch slot.kind {
                                    case .hour(let point):
                                        let isSelected = selectedTime.map { abs($0.timeIntervalSince(point.time)) < 1800 } ?? false
                                        Button {
                                            onSelect(point.time)
                                        } label: {
                                            VStack(spacing: 0) {
                                                Text(ForecastFormatter.string(from: point.time, format: "HH"))
                                                    .font(.caption.weight(isSelected ? .bold : .medium))
                                                    .foregroundStyle(isSelected ? WeatherStyle.accent : .secondary)
                                                    .frame(height: 18)

                                                WeatherSymbolView(condition: point.condition, daylight: point.isDaylight)
                                                    .font(.body)
                                                    .frame(height: 30)
                                                    .padding(.top, 4)

                                                ZStack(alignment: .top) {
                                                    Color.clear.frame(height: curveHeight + 14)
                                                    Text(metric.label(for: point))
                                                        .font(.subheadline.weight(.bold))
                                                        .monospacedDigit()
                                                        .foregroundStyle(isSelected ? .white : WeatherStyle.ink)
                                                        .padding(.horizontal, 5)
                                                        .padding(.vertical, 1.5)
                                                        .background(
                                                            isSelected ? WeatherStyle.accent : WeatherStyle.cardSurface,
                                                            in: Capsule()
                                                        )
                                                        .offset(y: max(0, yOffset - 10))
                                                }
                                            }
                                            .frame(width: colWidth)
                                            .padding(.vertical, 4)
                                            .background(
                                                isSelected ? WeatherStyle.accent.opacity(0.09) : .clear,
                                                in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            )
                                        }
                                        .buttonStyle(.plain)
                                        .id(point.time)

                                    case .sunEvent(let label, let isSunrise, let approxTemp, _):
                                        VStack(spacing: 0) {
                                            Text(label)
                                                .font(.caption2.weight(.semibold))
                                                .monospacedDigit()
                                                .foregroundStyle(.secondary)
                                                .frame(height: 18)

                                            Image(systemName: isSunrise ? "sunrise.fill" : "sunset.fill")
                                                .symbolRenderingMode(.hierarchical)
                                                .foregroundStyle(Color(red: 0.90, green: 0.25, blue: 0.28))
                                                .font(.body)
                                                .frame(height: 30)
                                                .padding(.top, 4)

                                            ZStack(alignment: .top) {
                                                Color.clear.frame(height: curveHeight + 14)
                                                if metric == .temperature || metric == .feelsLike {
                                                    Text(WeatherStyle.formatNumber(approxTemp, digits: 0))
                                                        .font(.subheadline.weight(.bold))
                                                        .monospacedDigit()
                                                        .foregroundStyle(WeatherStyle.ink)
                                                        .padding(.horizontal, 4)
                                                        .padding(.vertical, 1)
                                                        .background(WeatherStyle.cardSurface, in: Capsule())
                                                        .offset(y: max(0, yOffset - 10))
                                                }
                                            }
                                        }
                                        .frame(width: colWidth)
                                        .padding(.vertical, 4)
                                    }
                                }
                            }
                        }
                    }
                    .onChange(of: selectedTime) { _, time in
                        if let time {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                reader.scrollTo(time, anchor: .center)
                            }
                        }
                    }
                }
            }

            // Carrot-style scrollable capsule metric toggles
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(HourlyMetric.allCases) { item in
                        let active = item == metric
                        Button {
                            withAnimation(.easeInOut(duration: 0.18)) { metric = item }
                        } label: {
                            Text(item.rawValue)
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 13)
                                .padding(.vertical, 7)
                                .foregroundStyle(active ? .white : WeatherStyle.accent)
                                .background(
                                    active ? WeatherStyle.accent : Color.clear,
                                    in: Capsule()
                                )
                                .overlay {
                                    Capsule()
                                        .strokeBorder(WeatherStyle.accent.opacity(active ? 0 : 0.75), lineWidth: 1.2)
                                }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 2)
            }
        }
        .bentoCard()
    }

    private func sunEventDate(_ hhmm: String?, matchingDayOf reference: Date) -> Date? {
        guard let parts = hhmm?.split(separator: ":"), parts.count == 2,
              let h = Int(parts[0]), let m = Int(parts[1]) else { return nil }
        return ForecastPoint.calendar.date(bySettingHour: h, minute: m, second: 0, of: reference)
    }
}
