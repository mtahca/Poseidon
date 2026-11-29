import SwiftUI

enum AppThemePreference: String, CaseIterable, Identifiable {
    case system = "system"
    case light = "light"
    case dark = "dark"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .system: "Sistem"
        case .light: "Açık"
        case .dark: "Koyu"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

enum WeatherStyle {
    static let accent = Color(red: 0.10, green: 0.45, blue: 0.92)
    static let teal = Color(red: 0.04, green: 0.56, blue: 0.54)
    static let background = Color(uiColor: .systemGroupedBackground)
    static let cardSurface = Color(uiColor: .secondarySystemGroupedBackground)
    static let ink = Color.primary
    static let muted = Color.secondary

    static func heading(_ title: String, icon: String) -> some View {
        Label {
            Text(title).foregroundStyle(ink)
        } icon: {
            Image(systemName: icon).foregroundStyle(accent)
        }
        .font(.headline)
        .accessibilityAddTraits(.isHeader)
    }

    /// Carrot-inspired compact uppercase card header with a hairline divider.
    static func cardHeader(_ title: String, icon: String, trailing: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                Text(title.uppercased(with: Locale(identifier: "tr_TR")))
                    .font(.caption.weight(.bold))
                    .tracking(0.4)
                    .foregroundStyle(.secondary)
                Spacer(minLength: 4)
                if let trailing {
                    Text(trailing)
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.tertiary)
                }
            }
            Divider().opacity(0.45)
        }
        .accessibilityAddTraits(.isHeader)
    }

    static func skyGradient(for condition: ForecastCondition, daylight: Bool) -> [Color] {
        if !daylight {
            switch condition {
            case .clear, .partlyCloudy:
                return [Color(red: 0.07, green: 0.13, blue: 0.34), Color(red: 0.12, green: 0.22, blue: 0.52), Color(red: 0.17, green: 0.28, blue: 0.58)]
            case .rain, .thunderstorm:
                return [Color(red: 0.09, green: 0.13, blue: 0.24), Color(red: 0.14, green: 0.21, blue: 0.34), Color(red: 0.18, green: 0.26, blue: 0.38)]
            default:
                return [Color(red: 0.11, green: 0.16, blue: 0.30), Color(red: 0.17, green: 0.24, blue: 0.42)]
            }
        }
        switch condition {
        case .clear:
            return [Color(red: 0.11, green: 0.44, blue: 0.94), Color(red: 0.18, green: 0.54, blue: 0.97), Color(red: 0.27, green: 0.65, blue: 0.98)]
        case .partlyCloudy:
            return [Color(red: 0.14, green: 0.47, blue: 0.90), Color(red: 0.25, green: 0.58, blue: 0.93), Color(red: 0.38, green: 0.69, blue: 0.94)]
        case .cloudy, .overcast:
            return [Color(red: 0.29, green: 0.41, blue: 0.57), Color(red: 0.38, green: 0.50, blue: 0.65), Color(red: 0.47, green: 0.58, blue: 0.72)]
        case .fog:
            return [Color(red: 0.36, green: 0.45, blue: 0.54), Color(red: 0.48, green: 0.56, blue: 0.64)]
        case .rain:
            return [Color(red: 0.16, green: 0.31, blue: 0.53), Color(red: 0.22, green: 0.40, blue: 0.62), Color(red: 0.28, green: 0.48, blue: 0.67)]
        case .thunderstorm:
            return [Color(red: 0.14, green: 0.19, blue: 0.36), Color(red: 0.22, green: 0.27, blue: 0.46), Color(red: 0.28, green: 0.33, blue: 0.52)]
        case .snow, .mixed:
            return [Color(red: 0.25, green: 0.48, blue: 0.72), Color(red: 0.42, green: 0.64, blue: 0.84)]
        }
    }

    /// Maps temperature in °C to Carrot-style spectrum color.
    static func temperatureColor(_ celsius: Double) -> Color {
        switch celsius {
        case ..<0: return Color(red: 0.20, green: 0.48, blue: 0.96)
        case 0..<6: return Color(red: 0.18, green: 0.68, blue: 0.92)
        case 6..<11: return Color(red: 0.17, green: 0.77, blue: 0.68)
        case 11..<16: return Color(red: 0.34, green: 0.82, blue: 0.42)
        case 16..<21: return Color(red: 0.76, green: 0.84, blue: 0.22)
        case 21..<27: return Color(red: 0.96, green: 0.70, blue: 0.16)
        case 27..<33: return Color(red: 0.96, green: 0.44, blue: 0.18)
        default: return Color(red: 0.90, green: 0.22, blue: 0.24)
        }
    }

    static func temperatureGradient(low: Double, high: Double) -> LinearGradient {
        let mid = (low + high) / 2.0
        return LinearGradient(
            colors: [temperatureColor(low), temperatureColor(mid), temperatureColor(high)],
            startPoint: .leading,
            endPoint: .trailing
        )
    }

    static func iconColor(for condition: ForecastCondition, daylight: Bool, onDark: Bool = false) -> Color {
        switch condition {
        case .clear:
            return daylight ? Color(red: 1.0, green: 0.78, blue: 0.12) : (onDark ? Color(red: 0.88, green: 0.82, blue: 1.0) : Color(red: 0.68, green: 0.22, blue: 0.92))
        case .partlyCloudy:
            return daylight ? Color(red: 0.95, green: 0.66, blue: 0.14) : (onDark ? Color(red: 0.85, green: 0.78, blue: 1.0) : Color(red: 0.62, green: 0.26, blue: 0.88))
        case .rain, .thunderstorm:
            return onDark ? Color(red: 0.58, green: 0.86, blue: 1.0) : Color(red: 0.14, green: 0.52, blue: 0.95)
        case .snow, .mixed:
            return .cyan
        case .cloudy, .overcast, .fog:
            return onDark ? .white.opacity(0.92) : .secondary
        }
    }

    static func formatNumber(_ value: Double, digits: Int = 1) -> String {
        value.formatted(.number.locale(Locale(identifier: "tr_TR")).precision(.fractionLength(0...digits)).grouping(.never))
    }
}

struct WeatherSymbolView: View {
    let condition: ForecastCondition
    var daylight: Bool = true
    var onDark: Bool = false

    var body: some View {
        Image(systemName: condition.symbol(daylight: daylight))
            .symbolRenderingMode(.hierarchical)
            .foregroundStyle(WeatherStyle.iconColor(for: condition, daylight: daylight, onDark: onDark))
            .accessibilityLabel(condition.rawValue)
    }
}

extension View {
    func bentoCard(padding: CGFloat = 16) -> some View {
        self.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(WeatherStyle.cardSurface, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: 22, style: .continuous)
                    .strokeBorder(Color.primary.opacity(0.06), lineWidth: 0.75)
                    .allowsHitTesting(false)
            }
    }

    func weatherCard() -> some View {
        bentoCard(padding: 16)
    }
}
