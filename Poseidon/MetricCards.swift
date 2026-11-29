import SwiftUI
import Charts

// MARK: - 1. Sun Arc Card

struct SunArcCard: View {
    let astronomy: AstronomyDay?
    let referenceDate: Date

    private var resolved: AstronomyDay {
        astronomy ?? AstronomyDay.local(for: referenceDate)
    }

    private var currentMinutes: Int {
        let comps = ForecastPoint.calendar.dateComponents([.hour, .minute], from: referenceDate)
        return (comps.hour ?? 12) * 60 + (comps.minute ?? 0)
    }

    private var progress: Double {
        guard let rise = minutes(resolved.sunrise),
              let set = minutes(resolved.sunset),
              set > rise else { return 0.5 }
        return max(0, min(1, Double(currentMinutes - rise) / Double(set - rise)))
    }

    private var isAfterSunset: Bool {
        guard let set = minutes(resolved.sunset) else { return false }
        return currentMinutes >= set
    }

    private var isBeforeSunrise: Bool {
        guard let rise = minutes(resolved.sunrise) else { return false }
        return currentMinutes < rise
    }

    var body: some View {
        let showSunrisePrimary = isAfterSunset || isBeforeSunrise
        let title = showSunrisePrimary ? "Gün doğumu" : "Gün batımı"
        let mainTime = showSunrisePrimary ? (resolved.sunrise ?? "—") : (resolved.sunset ?? "—")
        let subLabel = showSunrisePrimary ? "Gün batımı" : "Gün doğumu"
        let subTime = showSunrisePrimary ? (resolved.sunset ?? "—") : (resolved.sunrise ?? "—")
        let isDay = resolved.isDaylight(at: referenceDate) ?? !showSunrisePrimary

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader(title, icon: showSunrisePrimary ? "sunrise" : "sunset")

            Spacer(minLength: 0)

            SunArcGraphic(progress: progress, daylight: isDay, isAfterSunset: isAfterSunset)
                .frame(height: 54)

            VStack(spacing: 3) {
                Text(mainTime)
                    .font(.system(size: 28, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .frame(maxWidth: .infinity)
                Text("\(subLabel): \(subTime)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }

            Spacer(minLength: 0)
        }
        .frame(minHeight: 168)
        .bentoCard(padding: 14)
    }

    private func minutes(_ hhmm: String?) -> Int? {
        guard let parts = hhmm?.split(separator: ":"), parts.count == 2,
              let h = Int(parts[0]), let m = Int(parts[1]) else { return nil }
        return h * 60 + m
    }
}

private struct SunArcGraphic: View {
    let progress: Double
    let daylight: Bool
    let isAfterSunset: Bool

    var body: some View {
        Canvas { context, size in
            let w = size.width
            let h = size.height
            let horizonY = h - 10
            let radius = min(w * 0.38, h - 16)
            let center = CGPoint(x: w / 2, y: horizonY)

            // Horizon line
            var horizon = Path()
            horizon.move(to: CGPoint(x: w * 0.08, y: horizonY))
            horizon.addLine(to: CGPoint(x: w * 0.92, y: horizonY))
            context.stroke(horizon, with: .color(.secondary.opacity(0.28)), lineWidth: 1.5)

            // Full dotted track (180° to 0°)
            var fullArc = Path()
            fullArc.addArc(center: center, radius: radius, startAngle: .degrees(180), endAngle: .degrees(0), clockwise: false)
            context.stroke(fullArc, with: .color(.secondary.opacity(0.32)),
                           style: StrokeStyle(lineWidth: 3.2, lineCap: .round, dash: [2, 6]))

            if daylight {
                // Elapsed solid orange arc during daytime
                let clamped = max(0.03, min(0.97, progress))
                let endDeg = 180.0 - 180.0 * clamped
                var elapsed = Path()
                elapsed.addArc(center: center, radius: radius, startAngle: .degrees(180), endAngle: .degrees(endDeg), clockwise: false)
                context.stroke(elapsed, with: .color(Color(red: 0.96, green: 0.56, blue: 0.16)),
                               style: StrokeStyle(lineWidth: 4.0, lineCap: .round))

                // Sun dot above horizon
                let rad = endDeg * .pi / 180.0
                let sunX = center.x + radius * cos(rad)
                let sunY = center.y + radius * sin(rad)
                let dotRect = CGRect(x: sunX - 5.5, y: sunY - 5.5, width: 11, height: 11)
                context.fill(Path(ellipseIn: dotRect), with: .color(Color(red: 0.96, green: 0.56, blue: 0.16)))
            } else {
                // Nighttime: subtle resting dot just below horizon on sunrise (left) or sunset (right) side
                let dotX = isAfterSunset ? (center.x + radius) : (center.x - radius)
                let dotY = horizonY + 3.5
                let dotRect = CGRect(x: dotX - 4.5, y: dotY - 4.5, width: 9, height: 9)
                context.fill(Path(ellipseIn: dotRect), with: .color(Color(red: 0.96, green: 0.56, blue: 0.16).opacity(0.75)))
            }
        }
    }
}

// MARK: - 2. Moon Phase Card

struct MoonPhaseCard: View {
    let astronomy: AstronomyDay?
    let referenceDate: Date

    private var resolved: AstronomyDay {
        astronomy ?? AstronomyDay.local(for: referenceDate)
    }

    private var illuminationFraction: Double {
        guard let raw = resolved.fracillum else { return 0.5 }
        let digits = raw.filter { $0.isNumber || $0 == "." }
        return max(0, min(1, (Double(digits) ?? 50) / 100.0))
    }

    private var isWaxing: Bool {
        let p = (resolved.curphase ?? "").lowercased()
        return p.contains("waxing") || p.contains("first") || p.contains("full")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Ay", icon: "moon.stars", trailing: resolved.fracillum)

            Spacer(minLength: 0)

            MoonDiscCanvas(illumination: illuminationFraction, isWaxing: isWaxing)
                .frame(width: 58, height: 58)
                .frame(maxWidth: .infinity)

            VStack(spacing: 3) {
                Text(resolved.phase?.name ?? "Ay evresi")
                    .font(.subheadline.weight(.bold))
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity)

                if let rise = resolved.moonrise {
                    Text("Doğuş: \(rise)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                } else if let set = resolved.moonset {
                    Text("Batış: \(set)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }
            }

            Spacer(minLength: 0)
        }
        .frame(minHeight: 168)
        .bentoCard(padding: 14)
    }
}

private struct MoonDiscCanvas: View {
    let illumination: Double
    let isWaxing: Bool

    var body: some View {
        Canvas { context, size in
            let r = min(size.width, size.height) / 2 - 2
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let circleRect = CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)

            // Shadow disc
            context.fill(Path(ellipseIn: circleRect), with: .color(Color(red: 0.30, green: 0.14, blue: 0.56).opacity(0.85)))

            // Illuminated portion using limb + terminator ellipse
            let litColor = Color(red: 0.84, green: 0.28, blue: 0.96)
            var litPath = Path()
            if illumination <= 0.02 {
                // New moon
            } else if illumination >= 0.98 {
                litPath.addEllipse(in: circleRect)
            } else {
                // Build terminator curve: x(t) = r * k * sin(t), y(t) = -r * cos(t)
                let k = (2.0 * illumination - 1.0) // -1..1
                let steps = 48
                if isWaxing {
                    // Right half illuminated
                    litPath.addArc(center: center, radius: r, startAngle: .degrees(-90), endAngle: .degrees(90), clockwise: false)
                    for step in 0...steps {
                        let t = Double(step) / Double(steps) * .pi // 0 (bottom) -> pi (top)
                        let y = center.y + r * cos(t)
                        let x = center.x - r * k * sin(t)
                        litPath.addLine(to: CGPoint(x: x, y: y))
                    }
                    litPath.closeSubpath()
                } else {
                    // Left half illuminated
                    litPath.addArc(center: center, radius: r, startAngle: .degrees(90), endAngle: .degrees(270), clockwise: false)
                    for step in 0...steps {
                        let t = Double(step) / Double(steps) * .pi
                        let y = center.y - r * cos(t)
                        let x = center.x + r * k * sin(t)
                        litPath.addLine(to: CGPoint(x: x, y: y))
                    }
                    litPath.closeSubpath()
                }
            }
            context.fill(litPath, with: .color(litColor))
            context.stroke(Path(ellipseIn: circleRect), with: .color(litColor.opacity(0.45)), lineWidth: 1)
        }
    }
}

// MARK: - 3. Wind Speed & Direction Chart Card

struct WindChartCard: View {
    let hours: [RichHourlyPoint]
    let currentSpeed: Double
    let currentGusts: Double
    let compass: String

    private var samples: [RichHourlyPoint] {
        Array(hours.prefix(24))
    }

    var body: some View {
        let maxPoint = samples.max(by: { $0.windSpeed < $1.windSpeed })
        let minPoint = samples.min(by: { $0.windSpeed < $1.windSpeed })
        let maxVal = max(1.0, (maxPoint?.windSpeed ?? currentSpeed) * 1.15)
        let green = Color(red: 0.22, green: 0.72, blue: 0.34)

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Rüzgâr hızı", icon: "wind", trailing: "\(WeatherStyle.formatNumber(currentSpeed, digits: 1)) m/s · \(compass)")

            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("MİN")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(green)
                    Text("\(WeatherStyle.formatNumber(minPoint?.windSpeed ?? 0, digits: 1)) m/s")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(green)
                        .monospacedDigit()
                }
                Spacer()
                if currentGusts > currentSpeed + 1.0 {
                    Text("Hamle \(WeatherStyle.formatNumber(currentGusts, digits: 1)) m/s")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 1) {
                    Text("MAKS")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(green)
                    Text("\(WeatherStyle.formatNumber(maxPoint?.windSpeed ?? currentSpeed, digits: 1)) m/s")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(green)
                        .monospacedDigit()
                }
            }

            if samples.count >= 2 {
                // Carrot-inspired line chart with wind-direction arrows at data points
                Canvas { context, size in
                    let padX: CGFloat = 10
                    let padY: CGFloat = 12
                    let plotW = size.width - padX * 2
                    let plotH = size.height - padY * 2

                    let coords: [CGPoint] = samples.enumerated().map { idx, pt in
                        let x = padX + plotW * CGFloat(idx) / CGFloat(max(1, samples.count - 1))
                        let y = padY + plotH * (1.0 - CGFloat(pt.windSpeed / maxVal))
                        return CGPoint(x: x, y: y)
                    }

                    var line = Path()
                    for (i, c) in coords.enumerated() {
                        if i == 0 { line.move(to: c) } else { line.addLine(to: c) }
                    }
                    context.stroke(line, with: .color(green), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

                    // Draw directional arrows every 2nd hour so they stay crisp
                    for i in stride(from: 0, to: coords.count, by: 2) {
                        let pt = coords[i]
                        let deg = samples[i].windDirection
                        let rad = (deg + 180) * .pi / 180.0 // Arrow points where wind blows to
                        let arrowLen: CGFloat = 5.5
                        let tip = CGPoint(x: pt.x + sin(rad) * arrowLen, y: pt.y - cos(rad) * arrowLen)
                        let left = CGPoint(x: pt.x + sin(rad + 2.4) * (arrowLen * 0.85), y: pt.y - cos(rad + 2.4) * (arrowLen * 0.85))
                        let right = CGPoint(x: pt.x + sin(rad - 2.4) * (arrowLen * 0.85), y: pt.y - cos(rad - 2.4) * (arrowLen * 0.85))

                        var arrow = Path()
                        arrow.move(to: tip)
                        arrow.addLine(to: left)
                        arrow.addLine(to: pt)
                        arrow.addLine(to: right)
                        arrow.closeSubpath()

                        // Tiny halo so arrow pops cleanly off the line
                        let halo = CGRect(x: pt.x - 5.5, y: pt.y - 5.5, width: 11, height: 11)
                        context.fill(Path(ellipseIn: halo), with: .color(WeatherStyle.cardSurface))
                        context.fill(arrow, with: .color(green))
                    }
                }
                .frame(height: 82)

                HourAxisLabels(hours: samples)
            }
        }
        .bentoCard()
    }
}

// MARK: - 4. UV Index Card

struct UVIndexCard: View {
    let hours: [RichHourlyPoint]

    private var samples: [RichHourlyPoint] { Array(hours.prefix(24)) }

    var body: some View {
        let maxUV = samples.map(\.uvIndex).max() ?? 0
        let levelColor = uvColor(maxUV)
        let cat = uvLabel(maxUV)

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("UV indeksi", icon: "sun.max")

            VStack(alignment: .leading, spacing: 2) {
                Text("MAKS")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(levelColor)
                Text("\(Int(maxUV.rounded())) (\(cat))")
                    .font(.title3.weight(.bold))
                    .foregroundStyle(levelColor)
            }

            if !samples.isEmpty {
                let ceiling = max(6.0, maxUV + 1)
                HStack(alignment: .bottom, spacing: 4) {
                    ForEach(samples) { pt in
                        let ratio = max(0.08, pt.uvIndex / ceiling)
                        RoundedRectangle(cornerRadius: 3, style: .continuous)
                            .fill(uvColor(pt.uvIndex))
                            .frame(height: max(5, 44 * ratio))
                    }
                }
                .frame(height: 46, alignment: .bottom)

                HourAxisLabels(hours: samples)
            }
        }
        .bentoCard()
    }

    private func uvColor(_ uv: Double) -> Color {
        switch uv {
        case ..<3: Color(red: 0.28, green: 0.80, blue: 0.34)
        case 3..<6: Color(red: 0.96, green: 0.74, blue: 0.14)
        case 6..<8: Color(red: 0.96, green: 0.48, blue: 0.14)
        case 8..<11: Color(red: 0.90, green: 0.22, blue: 0.24)
        default: Color.purple
        }
    }

    private func uvLabel(_ uv: Double) -> String {
        switch uv {
        case ..<3: "Düşük"
        case 3..<6: "Orta"
        case 6..<8: "Yüksek"
        case 8..<11: "Çok Yüksek"
        default: "Aşırı"
        }
    }
}

// MARK: - 5. Humidity & Dew Point Card

struct HumidityCard: View {
    let humidity: Double
    let dewPoint: Double
    let comfort: String

    private var comfortColor: Color {
        switch humidity {
        case ..<35: Color(red: 0.18, green: 0.54, blue: 0.96)
        case 35..<60: Color(red: 0.22, green: 0.76, blue: 0.42)
        case 60..<75: Color(red: 0.95, green: 0.65, blue: 0.14)
        default: Color(red: 0.90, green: 0.26, blue: 0.26)
        }
    }

    var body: some View {
        let fraction = max(0, min(1, humidity / 100.0))

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Nem", icon: "humidity")

            VStack(alignment: .leading, spacing: 2) {
                Text("%\(Int(humidity.rounded()))")
                    .font(.system(size: 30, weight: .bold, design: .rounded))
                    .monospacedDigit()
                Text(comfort)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(comfortColor)
            }

            // Carrot-style rainbow comfort spectrum slider
            GeometryReader { geo in
                let width = geo.size.width
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(LinearGradient(
                            colors: [.blue, .cyan, .green, .yellow, .orange, .red],
                            startPoint: .leading,
                            endPoint: .trailing
                        ))
                        .frame(height: 6)

                    Circle()
                        .fill(comfortColor)
                        .frame(width: 12, height: 12)
                        .overlay { Circle().stroke(.white, lineWidth: 2) }
                        .shadow(color: .black.opacity(0.18), radius: 2)
                        .offset(x: max(0, min(width - 12, (width - 12) * fraction)))
                }
            }
            .frame(height: 14)

            Text("Çiy noktası şu an \(WeatherStyle.formatNumber(dewPoint, digits: 0))°.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .bentoCard()
    }
}

// MARK: - 6. Precipitation Bar Card

struct PrecipitationCard: View {
    let hours: [RichHourlyPoint]
    let totalMM: Double
    let precipProbability: Int
    let openMap: () -> Void

    private var samples: [RichHourlyPoint] { Array(hours.prefix(24)) }

    var body: some View {
        let maxRain = max(1.0, samples.map { $0.rainMM + $0.snowMM }.max() ?? 1.0)
        let blue = Color(red: 0.14, green: 0.54, blue: 0.96)

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Yağış", icon: "umbrella", trailing: "Olasılık %\(precipProbability)")

            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("TOPLAM")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(blue)
                    Text("\(WeatherStyle.formatNumber(totalMM, digits: 2)) mm")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(blue)
                        .monospacedDigit()
                }
                Spacer()
                Button(action: openMap) {
                    Label("Haritada aç", systemImage: "map")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(blue.opacity(0.12), in: Capsule())
                        .foregroundStyle(blue)
                }
                .buttonStyle(.plain)
            }

            if !samples.isEmpty {
                HStack(alignment: .bottom, spacing: 4) {
                    ForEach(samples) { pt in
                        let amt = pt.rainMM + pt.snowMM
                        let ratio = amt > 0 ? max(0.14, amt / maxRain) : 0.08
                        RoundedRectangle(cornerRadius: 3, style: .continuous)
                            .fill(amt > 0.02 ? blue : blue.opacity(0.22))
                            .frame(height: max(5, 44 * ratio))
                    }
                }
                .frame(height: 46, alignment: .bottom)

                HourAxisLabels(hours: samples)
            }
        }
        .bentoCard()
    }
}

// MARK: - 7. Pressure Circular Gauge Card

struct PressureGaugeCard: View {
    let pressure: Double
    let trend: PressureTrend

    private var fraction: Double {
        // Typical Muğla sea-level range: 990...1035 hPa
        max(0, min(1, (pressure - 990.0) / 45.0))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            WeatherStyle.cardHeader("Basınç", icon: "gauge.with.dots.needle.67percent")

            ZStack {
                PressureDialCanvas(fraction: fraction)
                    .frame(height: 106)

                VStack(spacing: 1) {
                    Text(trend.symbol)
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.secondary)
                    Text(WeatherStyle.formatNumber(pressure, digits: 0))
                        .font(.title3.weight(.bold))
                        .monospacedDigit()
                    Text("hPa")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                .offset(y: 4)
            }

            HStack {
                Text("Düşük")
                Spacer()
                Text("Yüksek")
            }
            .font(.caption2.weight(.medium))
            .foregroundStyle(.secondary)
            .padding(.horizontal, 8)
        }
        .frame(minHeight: 168)
        .bentoCard(padding: 14)
    }
}

private struct PressureDialCanvas: View {
    let fraction: Double

    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height * 0.56)
            let radius = min(size.width, size.height) * 0.44
            let tickCount = 36
            let startDeg = 135.0
            let sweepDeg = 270.0
            let activeIndex = Int((fraction * Double(tickCount - 1)).rounded())

            for i in 0..<tickCount {
                let deg = startDeg + sweepDeg * Double(i) / Double(tickCount - 1)
                let rad = deg * .pi / 180.0
                let isPointer = (i == activeIndex)
                let innerR = radius - (isPointer ? 12 : 8)
                let outerR = radius + (isPointer ? 2 : 0)

                var tick = Path()
                tick.move(to: CGPoint(x: center.x + innerR * cos(rad), y: center.y + innerR * sin(rad)))
                tick.addLine(to: CGPoint(x: center.x + outerR * cos(rad), y: center.y + outerR * sin(rad)))

                let color: Color
                if isPointer {
                    color = Color(red: 0.90, green: 0.24, blue: 0.22)
                } else if abs(i - activeIndex) <= 3 {
                    color = Color(red: 0.90, green: 0.24, blue: 0.22).opacity(0.45)
                } else {
                    color = Color.secondary.opacity(0.28)
                }
                context.stroke(tick, with: .color(color),
                               style: StrokeStyle(lineWidth: isPointer ? 3.5 : 1.6, lineCap: .round))
            }
        }
    }
}

// MARK: - 8. Cloud Cover Card

struct CloudCoverCard: View {
    let cloudCover: Double
    let description: String

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Bulutluluk", icon: "cloud")

            Text("%\(Int(cloudCover.rounded()))")
                .font(.system(size: 32, weight: .bold, design: .rounded))
                .monospacedDigit()

            Spacer(minLength: 4)

            Text(description)
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(minHeight: 168)
        .bentoCard(padding: 14)
    }
}

// MARK: - 9. Feels Like Chart Card

struct FeelsLikeChartCard: View {
    let hours: [RichHourlyPoint]

    private var samples: [RichHourlyPoint] { Array(hours.prefix(24)) }

    var body: some View {
        let minVal = samples.map(\.feelsLike).min() ?? 0
        let maxVal = samples.map(\.feelsLike).max() ?? 1
        let span = max(1.0, maxVal - minVal)

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Hissedilen sıcaklık", icon: "thermometer.medium")

            HStack {
                VStack(alignment: .leading, spacing: 1) {
                    Text("MAKS")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(WeatherStyle.temperatureColor(maxVal))
                    Text("\(WeatherStyle.formatNumber(maxVal, digits: 0))°")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(WeatherStyle.temperatureColor(maxVal))
                        .monospacedDigit()
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 1) {
                    Text("MİN")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(WeatherStyle.temperatureColor(minVal))
                    Text("\(WeatherStyle.formatNumber(minVal, digits: 0))°")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(WeatherStyle.temperatureColor(minVal))
                        .monospacedDigit()
                }
            }

            if samples.count >= 2 {
                Canvas { context, size in
                    let padX: CGFloat = 10
                    let padY: CGFloat = 10
                    let plotW = size.width - padX * 2
                    let plotH = size.height - padY * 2

                    let coords: [(CGPoint, Double)] = samples.enumerated().map { i, pt in
                        let x = padX + plotW * CGFloat(i) / CGFloat(max(1, samples.count - 1))
                        let norm = (pt.feelsLike - minVal) / span
                        let y = padY + plotH * (1.0 - CGFloat(norm))
                        return (CGPoint(x: x, y: y), pt.feelsLike)
                    }

                    for i in 0..<(coords.count - 1) {
                        var seg = Path()
                        seg.move(to: coords[i].0)
                        seg.addLine(to: coords[i + 1].0)
                        let color = WeatherStyle.temperatureColor((coords[i].1 + coords[i + 1].1) / 2.0)
                        context.stroke(seg, with: .color(color), style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
                    }

                    for (pt, val) in coords {
                        let dot = CGRect(x: pt.x - 3.2, y: pt.y - 3.2, width: 6.4, height: 6.4)
                        context.fill(Path(ellipseIn: dot), with: .color(WeatherStyle.cardSurface))
                        context.stroke(Path(ellipseIn: dot), with: .color(WeatherStyle.temperatureColor(val)), lineWidth: 1.8)
                    }
                }
                .frame(height: 68)

                HourAxisLabels(hours: samples)
            }
        }
        .bentoCard()
    }
}

// MARK: - 10. Visibility & Air Quality Cards

struct VisibilityCard: View {
    let visibilityKm: Double
    let description: String

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Görüş", icon: "eye")

            Text("\(WeatherStyle.formatNumber(visibilityKm, digits: 0)) km")
                .font(.system(size: 30, weight: .bold, design: .rounded))
                .monospacedDigit()

            Spacer(minLength: 4)

            Text(description)
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(minHeight: 146)
        .bentoCard(padding: 14)
    }
}

struct AirQualityCard: View {
    let aqi: AirQualitySnapshot?

    private var color: Color {
        guard let v = aqi?.europeanAQI else { return .secondary }
        switch v {
        case ..<20: return Color(red: 0.20, green: 0.78, blue: 0.45)
        case 20..<40: return Color(red: 0.42, green: 0.82, blue: 0.32)
        case 40..<60: return Color(red: 0.96, green: 0.72, blue: 0.14)
        case 60..<80: return Color(red: 0.96, green: 0.46, blue: 0.16)
        default: return Color(red: 0.90, green: 0.22, blue: 0.24)
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Hava kalitesi", icon: "aqi.medium")

            if let aqi {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text("\(aqi.europeanAQI)")
                        .font(.system(size: 30, weight: .bold, design: .rounded))
                        .monospacedDigit()
                    Text(aqi.categoryLabel)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(color)
                }

                Spacer(minLength: 4)

                Text("PM2.5: \(WeatherStyle.formatNumber(aqi.pm25, digits: 1)) · PM10: \(WeatherStyle.formatNumber(aqi.pm10, digits: 1)) µg/m³")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            } else {
                Text("—")
                    .font(.title.bold())
                Spacer(minLength: 4)
                Text("Hava kalitesi verisi alınıyor.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(minHeight: 146)
        .bentoCard(padding: 14)
    }
}

// MARK: - 11. Carrot-Style Daily Forecast Card (10 Days + Expandable Model Votes)

struct DailyForecastCard: View {
    let days: [ConsensusDay]
    let selectedDayID: Date?
    let currentTemp: Double
    let onSelectDay: (Date) -> Void

    @State private var expandedDayID: Date?

    var body: some View {
        let globalLow = days.map(\.low).min() ?? 0
        let globalHigh = days.map(\.high).max() ?? 1
        let span = max(1.0, globalHigh - globalLow)
        let cal = ForecastPoint.calendar

        VStack(alignment: .leading, spacing: 10) {
            WeatherStyle.cardHeader("Günlük tahmin", icon: "calendar", trailing: "\(days.count) gün")

            Text(ForecastSummary.consensusOutlook(days))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.bottom, 2)

            VStack(spacing: 2) {
                ForEach(days) { day in
                    let isSelected = (day.id == selectedDayID)
                    let isToday = cal.isDateInToday(day.id)
                    let isExpanded = (expandedDayID == day.id)

                    VStack(spacing: 0) {
                        HStack(spacing: 8) {
                            Button {
                                withAnimation(.easeInOut(duration: 0.2)) { onSelectDay(day.id) }
                            } label: {
                                HStack(spacing: 8) {
                                    Text(isToday ? "Bugün" : ForecastFormatter.string(from: day.id, format: "EEE d"))
                                        .font(.subheadline.weight(isSelected ? .bold : .medium))
                                        .frame(width: 62, alignment: .leading)
                                        .lineLimit(1)

                                    VStack(spacing: 1) {
                                        WeatherSymbolView(condition: day.condition, daylight: true)
                                            .font(.body)
                                        if day.precipProbability >= 25 {
                                            Text("%\(day.precipProbability)")
                                                .font(.system(size: 10, weight: .bold))
                                                .foregroundStyle(Color(red: 0.14, green: 0.54, blue: 0.96))
                                                .monospacedDigit()
                                        }
                                    }
                                    .frame(width: 30)

                                    Text(WeatherStyle.formatNumber(day.low, digits: 0) + "°")
                                        .font(.subheadline.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                        .frame(width: 30, alignment: .trailing)

                                    // Temperature range bar with optional current-temp dot on Today
                                    GeometryReader { geo in
                                        let w = geo.size.width
                                        let barX = w * CGFloat((day.low - globalLow) / span)
                                        let barW = max(8, w * CGFloat((day.high - day.low) / span))
                                        ZStack(alignment: .leading) {
                                            Capsule()
                                                .fill(Color.secondary.opacity(0.16))
                                                .frame(height: 5.5)

                                            Capsule()
                                                .fill(WeatherStyle.temperatureGradient(low: day.low, high: day.high))
                                                .frame(width: barW, height: 5.5)
                                                .offset(x: barX)

                                            if isToday {
                                                let clampedCurrent = max(day.low, min(day.high, currentTemp))
                                                let dotX = w * CGFloat((clampedCurrent - globalLow) / span)
                                                Circle()
                                                    .fill(WeatherStyle.temperatureColor(currentTemp))
                                                    .frame(width: 8, height: 8)
                                                    .overlay { Circle().stroke(WeatherStyle.cardSurface, lineWidth: 1.5) }
                                                    .offset(x: max(0, min(w - 8, dotX - 4)))
                                            }
                                        }
                                        .frame(maxHeight: .infinity, alignment: .center)
                                    }
                                    .frame(height: 20)

                                    Text(WeatherStyle.formatNumber(day.high, digits: 0) + "°")
                                        .font(.subheadline.weight(.semibold).monospacedDigit())
                                        .frame(width: 32, alignment: .trailing)
                                }
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)

                            Button {
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    expandedDayID = isExpanded ? nil : day.id
                                }
                            } label: {
                                Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(.tertiary)
                                    .frame(width: 24, height: 36)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Kaynak dağılımını göster")
                        }
                        .padding(.horizontal, 8)
                        .frame(minHeight: 42)
                        .background(
                            isSelected ? WeatherStyle.accent.opacity(0.09) : .clear,
                            in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                        )

                        if isExpanded {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text("Model dağılımı · \(day.confidence.rawValue) uyum")
                                        .font(.caption2.weight(.bold))
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    if day.rainMM > 0.05 {
                                        Text("Ort. \(WeatherStyle.formatNumber(day.rainMM, digits: 1)) mm")
                                            .font(.caption2.weight(.semibold))
                                            .foregroundStyle(Color(red: 0.14, green: 0.54, blue: 0.96))
                                    }
                                }
                                ForEach(WeatherSourceID.allCases) { src in
                                    if let item = day.sources[src] {
                                        HStack {
                                            Text(src.shortName)
                                                .font(.caption.weight(.medium))
                                                .frame(width: 68, alignment: .leading)
                                            Text(item.detail)
                                                .font(.caption2)
                                                .foregroundStyle(.secondary)
                                                .lineLimit(1)
                                            Spacer()
                                            Text("\(WeatherStyle.formatNumber(item.low, digits: 0))° / \(WeatherStyle.formatNumber(item.high, digits: 0))°")
                                                .font(.caption.weight(.semibold).monospacedDigit())
                                        }
                                    }
                                }
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(Color.primary.opacity(0.03), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .padding(.horizontal, 6)
                            .padding(.bottom, 6)
                            .transition(.opacity)
                        }
                    }
                }
            }
        }
        .bentoCard()
    }
}

// MARK: - Shared 24-Hour Axis Labels

private struct HourAxisLabels: View {
    let hours: [RichHourlyPoint]

    var body: some View {
        let count = hours.count
        let indices = count >= 5 ? [0, count / 4, count / 2, (count * 3) / 4, count - 1] : Array(hours.indices)
        HStack {
            ForEach(Array(indices.enumerated()), id: \.offset) { pos, idx in
                Text(ForecastFormatter.string(from: hours[idx].time, format: "HH"))
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.tertiary)
                if pos < indices.count - 1 { Spacer() }
            }
        }
    }
}
