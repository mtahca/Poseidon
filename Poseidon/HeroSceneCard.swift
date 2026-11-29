import SwiftUI

struct HeroSceneCard: View {
    let temperature: Double
    let feelsLike: Double
    let condition: ForecastCondition
    let daylight: Bool
    let timestampLabel: String
    let headline: String
    let isFromAI: Bool
    let sourceCount: Int
    let confidence: ConfidenceLevel
    let isLiveStation: Bool
    let isToday: Bool
    let low: Double
    let high: Double
    var humidity: Double? = nil
    var windSpeed: Double? = nil
    var precipProbability: Int? = nil
    var pressure: Double? = nil

    var body: some View {
        VStack(spacing: 10) {
            // Top location + timestamp
            VStack(spacing: 2) {
                HStack(spacing: 5) {
                    Image(systemName: "location.fill")
                        .font(.caption.weight(.semibold))
                    Text("Menteşe, Muğla")
                        .font(.subheadline.weight(.bold))
                }
                Text("\(condition.rawValue.capitalized(with: Locale(identifier: "tr_TR"))) · \(timestampLabel)")
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(.white.opacity(0.84))
            }
            .accessibilityAddTraits(.isHeader)

            // Center weather symbol + temperature + feels like
            HStack(alignment: .center, spacing: 16) {
                WeatherSymbolView(condition: condition, daylight: daylight, onDark: true)
                    .font(.system(size: 52, weight: .medium))
                    .shadow(color: .black.opacity(0.16), radius: 6, y: 2)

                VStack(alignment: .leading, spacing: 2) {
                    Text(WeatherStyle.formatNumber(temperature, digits: 0) + "°")
                        .font(.system(size: 60, weight: .semibold, design: .rounded))
                        .monospacedDigit()
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .accessibilityLabel("Sıcaklık \(WeatherStyle.formatNumber(temperature, digits: 1)) derece")

                    HStack(spacing: 7) {
                        Text("Hissedilen \(WeatherStyle.formatNumber(feelsLike, digits: 0))°")
                        Text("·")
                        Text("\(WeatherStyle.formatNumber(low, digits: 0))° / \(WeatherStyle.formatNumber(high, digits: 0))°")
                    }
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white.opacity(0.9))
                    .monospacedDigit()
                }
            }

            // Concise AI or Consensus briefing
            Text(headline)
                .font(.subheadline.weight(.medium))
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundStyle(.white.opacity(0.96))
                .padding(.horizontal, 4)

            // Status pills
            HStack(spacing: 6) {
                if isLiveStation && isToday {
                    statusPill(icon: "dot.radiowaves.left.and.right", text: "MGM Canlı")
                }
                if isFromAI && isToday {
                    statusPill(icon: "sparkles", text: "AI Sentez")
                }
                statusPill(
                    icon: confidenceIcon,
                    text: "\(sourceCount) kaynak · \(confidence.rawValue) uyum"
                )
            }

            // Compact quick-glance telemetry row inside Hero
            if humidity != nil || windSpeed != nil || precipProbability != nil || pressure != nil {
                HStack(spacing: 0) {
                    if let precipProbability {
                        quickStat(icon: "drop.fill", value: "%\(precipProbability)", label: "Yağış")
                    }
                    if let humidity {
                        quickStat(icon: "humidity.fill", value: "%\(Int(humidity.rounded()))", label: "Nem")
                    }
                    if let windSpeed {
                        quickStat(icon: "wind", value: "\(WeatherStyle.formatNumber(windSpeed, digits: 1)) m/s", label: "Rüzgâr")
                    }
                    if let pressure {
                        quickStat(icon: "gauge.medium", value: "\(Int(pressure.rounded()))", label: "hPa")
                    }
                }
                .padding(.vertical, 8)
                .padding(.horizontal, 6)
                .background(.black.opacity(0.14), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .padding(.horizontal, 18)
        .padding(.top, 16)
        .padding(.bottom, 44)
        .frame(maxWidth: .infinity)
        .foregroundStyle(.white)
        .background {
            ZStack(alignment: .bottom) {
                LinearGradient(
                    colors: WeatherStyle.skyGradient(for: condition, daylight: daylight),
                    startPoint: .top,
                    endPoint: .bottom
                )
                SkyAtmosphereLayer(condition: condition, daylight: daylight)
                    .allowsHitTesting(false)
                MenteseLandscapeCanvas(condition: condition, daylight: daylight)
                    .frame(height: 64)
                    .allowsHitTesting(false)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .shadow(color: Color.black.opacity(0.08), radius: 10, y: 4)
    }

    private var confidenceIcon: String {
        switch confidence {
        case .high: "checkmark.seal.fill"
        case .medium: "chart.bar.fill"
        case .low: "exclamationmark.triangle.fill"
        }
    }

    private func statusPill(icon: String, text: String) -> some View {
        HStack(spacing: 4) {
            Image(systemName: icon)
                .font(.caption2)
            Text(text)
                .font(.caption2.weight(.semibold))
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(.white.opacity(0.18), in: Capsule())
        .foregroundStyle(.white)
    }

    private func quickStat(icon: String, value: String, label: String) -> some View {
        VStack(spacing: 2) {
            HStack(spacing: 3) {
                Image(systemName: icon)
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.82))
                Text(value)
                    .font(.caption.weight(.bold))
                    .monospacedDigit()
            }
            Text(label)
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(.white.opacity(0.76))
        }
        .frame(maxWidth: .infinity)
    }
}

/// Subtle clouds, stars, or rain streaks in the upper hero sky.
private struct SkyAtmosphereLayer: View {
    let condition: ForecastCondition
    let daylight: Bool

    var body: some View {
        Canvas { context, size in
            if !daylight && (condition == .clear || condition == .partlyCloudy) {
                let stars: [(CGFloat, CGFloat, CGFloat)] = [
                    (0.09, 0.14, 2.0), (0.20, 0.24, 1.5), (0.28, 0.11, 2.2),
                    (0.71, 0.13, 1.8), (0.83, 0.21, 2.4), (0.91, 0.12, 1.5),
                    (0.14, 0.36, 1.3), (0.78, 0.33, 1.7), (0.88, 0.38, 1.4)
                ]
                for (rx, ry, r) in stars {
                    let rect = CGRect(x: size.width * rx, y: size.height * ry, width: r, height: r)
                    context.fill(Path(ellipseIn: rect), with: .color(.white.opacity(0.65)))
                }
            }

            let cloudOpacity: Double = {
                switch condition {
                case .clear: return daylight ? 0.10 : 0.04
                case .partlyCloudy: return 0.16
                case .cloudy, .overcast, .fog: return 0.22
                case .rain, .thunderstorm, .snow, .mixed: return 0.20
                }
            }()
            let cloudSpecs: [(CGFloat, CGFloat, CGFloat, CGFloat)] = [
                (0.08, 0.14, 68, 16), (0.74, 0.12, 78, 18), (0.36, 0.26, 52, 13)
            ]
            for (rx, ry, w, h) in cloudSpecs {
                let rect = CGRect(x: size.width * rx, y: size.height * ry, width: w, height: h)
                context.fill(Path(roundedRect: rect, cornerRadius: h / 2), with: .color(.white.opacity(cloudOpacity)))
            }

            if condition == .rain || condition == .thunderstorm {
                for i in 0..<18 {
                    let x = size.width * (CGFloat(i) / 18.0) + 12
                    let y = CGFloat((i * 37) % Int(max(40, size.height * 0.6)))
                    var drop = Path()
                    drop.move(to: CGPoint(x: x, y: y))
                    drop.addLine(to: CGPoint(x: x - 6, y: y + 18))
                    context.stroke(drop, with: .color(.white.opacity(0.22)), lineWidth: 1.2)
                }
            } else if condition == .snow || condition == .mixed {
                for i in 0..<22 {
                    let x = size.width * (CGFloat((i * 53) % 100) / 100.0)
                    let y = size.height * (CGFloat((i * 29) % 75) / 100.0)
                    let dot = CGRect(x: x, y: y, width: 3.5, height: 3.5)
                    context.fill(Path(ellipseIn: dot), with: .color(.white.opacity(0.45)))
                }
            }
        }
    }
}

/// Stylized Menteşe rolling hills and pine trees along the Hero bottom.
private struct MenteseLandscapeCanvas: View {
    let condition: ForecastCondition
    let daylight: Bool

    var body: some View {
        Canvas { context, size in
            let w = size.width
            let h = size.height

            let backHillColor: Color = daylight
                ? (condition.isWet ? Color(red: 0.20, green: 0.44, blue: 0.56) : Color(red: 0.24, green: 0.58, blue: 0.78))
                : Color(red: 0.11, green: 0.22, blue: 0.40)

            let midHillColor: Color = daylight
                ? (condition.isWet ? Color(red: 0.22, green: 0.56, blue: 0.54) : Color(red: 0.25, green: 0.73, blue: 0.64))
                : Color(red: 0.12, green: 0.30, blue: 0.44)

            let frontHillColor: Color = daylight
                ? (condition.isWet ? Color(red: 0.26, green: 0.64, blue: 0.56) : Color(red: 0.34, green: 0.83, blue: 0.66))
                : Color(red: 0.14, green: 0.37, blue: 0.46)

            let pineLight: Color = daylight
                ? Color(red: 0.42, green: 0.89, blue: 0.66)
                : Color(red: 0.18, green: 0.48, blue: 0.54)

            let pineDark: Color = daylight
                ? Color(red: 0.20, green: 0.68, blue: 0.54)
                : Color(red: 0.11, green: 0.33, blue: 0.42)

            var back = Path()
            back.move(to: CGPoint(x: 0, y: h))
            back.addLine(to: CGPoint(x: 0, y: h * 0.52))
            back.addCurve(to: CGPoint(x: w * 0.48, y: h * 0.34),
                          control1: CGPoint(x: w * 0.16, y: h * 0.26),
                          control2: CGPoint(x: w * 0.32, y: h * 0.48))
            back.addCurve(to: CGPoint(x: w, y: h * 0.44),
                          control1: CGPoint(x: w * 0.68, y: h * 0.18),
                          control2: CGPoint(x: w * 0.86, y: h * 0.50))
            back.addLine(to: CGPoint(x: w, y: h))
            back.closeSubpath()
            context.fill(back, with: .color(backHillColor.opacity(0.68)))

            var mid = Path()
            mid.move(to: CGPoint(x: 0, y: h))
            mid.addLine(to: CGPoint(x: 0, y: h * 0.64))
            mid.addCurve(to: CGPoint(x: w * 0.56, y: h * 0.54),
                         control1: CGPoint(x: w * 0.22, y: h * 0.48),
                         control2: CGPoint(x: w * 0.38, y: h * 0.72))
            mid.addCurve(to: CGPoint(x: w, y: h * 0.58),
                         control1: CGPoint(x: w * 0.75, y: h * 0.38),
                         control2: CGPoint(x: w * 0.88, y: h * 0.64))
            mid.addLine(to: CGPoint(x: w, y: h))
            mid.closeSubpath()
            context.fill(mid, with: .color(midHillColor.opacity(0.85)))

            let trees: [(CGFloat, CGFloat, CGFloat)] = [
                (0.06, 0.74, 24), (0.12, 0.78, 32), (0.19, 0.80, 20),
                (0.79, 0.76, 22), (0.86, 0.74, 34), (0.93, 0.78, 24)
            ]
            for (rx, ry, treeH) in trees {
                let cx = w * rx
                let baseY = h * ry
                let treeW = treeH * 0.55

                var trunk = Path()
                trunk.addRect(CGRect(x: cx - 1.5, y: baseY - 4, width: 3, height: 8))
                context.fill(trunk, with: .color(pineDark.opacity(0.9)))

                var foliage = Path()
                foliage.move(to: CGPoint(x: cx, y: baseY - treeH))
                foliage.addLine(to: CGPoint(x: cx - treeW / 2, y: baseY - 2))
                foliage.addLine(to: CGPoint(x: cx + treeW / 2, y: baseY - 2))
                foliage.closeSubpath()
                context.fill(foliage, with: .color(pineLight))

                var rightShade = Path()
                rightShade.move(to: CGPoint(x: cx, y: baseY - treeH))
                rightShade.addLine(to: CGPoint(x: cx, y: baseY - 2))
                rightShade.addLine(to: CGPoint(x: cx + treeW / 2, y: baseY - 2))
                rightShade.closeSubpath()
                context.fill(rightShade, with: .color(pineDark.opacity(0.45)))
            }

            var front = Path()
            front.move(to: CGPoint(x: 0, y: h))
            front.addLine(to: CGPoint(x: 0, y: h * 0.78))
            front.addCurve(to: CGPoint(x: w, y: h * 0.76),
                           control1: CGPoint(x: w * 0.34, y: h * 0.66),
                           control2: CGPoint(x: w * 0.68, y: h * 0.88))
            front.addLine(to: CGPoint(x: w, y: h))
            front.closeSubpath()
            context.fill(front, with: .color(frontHillColor))
        }
    }
}
