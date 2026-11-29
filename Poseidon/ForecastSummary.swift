import Foundation

private let turkish = Locale(identifier: "tr_TR")

enum ForecastSummary {
    static func daily(_ day: ForecastDay, now: Date) -> String {
        let today = ForecastPoint.calendar.isDate(day.id, inSameDayAs: now)
        let samples = today ? day.points.filter { $0.time >= now } : day.points
        guard let first = samples.first else {
            return "Bugünün son tahmin dilimi \(day.points.last!.label("HH.mm"))."
        }
        let subject = today ? "Bugün" : first.label("EEEE") + " günü"
        if let wet = samples.first(where: { $0.precipitation != nil }), let precipitation = wet.precipitation {
            return "\(subject) \(wet.label("HH.mm")) tahmininde \(precipitation.rawValue) görünüyor."
        }
        let skies = samples.compactMap(\.condition)
        if skies.count == samples.count, let dominant = skies.first(where: { sky in
            skies.filter { $0 == sky }.count * 3 >= samples.count * 2
        }) {
            let qualifier = skies.allSatisfy { $0 == dominant } ? "" : "çoğunlukla "
            if samples.count == 1 { return "\(subject) \(first.label("HH.mm")) tahmininde hava \(dominant.rawValue)." }
            let period = today ? "Bugün kalan tahmin saatlerinde" : subject
            return "\(period) hava \(qualifier)\(dominant.rawValue). Yağış beklenmiyor."
        }
        if samples.count == 1 { return "\(subject) \(first.label("HH.mm")) tahmininde yağış görünmüyor." }
        return "\(subject) \(first.label("HH.mm"))–\(samples.last!.label("HH.mm")) arasındaki tahminlerde yağış görünmüyor."
    }

    static func outlook(_ days: [ForecastDay], now: Date) -> String {
        let remaining = days.flatMap(\.points).filter { $0.time >= now }
        guard !remaining.isEmpty else { return "Bu dönem için ileriye dönük tahmin saati kalmadı." }
        let wetDays = days.compactMap { day -> String? in
            guard let wet = day.points.first(where: { $0.time >= now && $0.precipitation != nil }) else { return nil }
            return wet.label("EEEE").lowercased(with: turkish)
        }
        var summary: String
        if let last = wetDays.last {
            let others = wetDays.dropLast()
            let list = others.isEmpty ? last : others.joined(separator: ", ") + " ve " + last
            let noun = Set(remaining.compactMap(\.precipitation))
            let kind = noun.count == 1 ? noun.first!.rawValue : "yağış"
            summary = list.prefix(1).uppercased(with: turkish) + list.dropFirst() +
                (wetDays.count == 1 ? " günü " : " günleri ") + kind + " bekleniyor."
        } else {
            summary = "Yayımlanan tahmin saatlerinde yağış beklenmiyor."
        }

        // Comparing full local days avoids treating a truncated day as cooling.
        let full = days.filter { $0.points.count == 8 }
        var change: (from: ForecastDay, to: ForecastDay, delta: Double)?
        for (index, earlier) in full.enumerated() {
            for later in full.dropFirst(index + 1) {
                let delta = later.high - earlier.high
                if abs(delta) >= 2 && abs(delta) > abs(change?.delta ?? 0) {
                    change = (earlier, later, delta)
                }
            }
        }
        if let change {
            let earlier = change.from.points[0].label("EEEE").lowercased(with: turkish)
            let later = change.to.points[0].label("EEEE")
            let direction = change.delta < 0 ? "düşük" : "yüksek"
            summary += " \(later) günü en yüksek sıcaklığın \(earlier) gününe göre yaklaşık \(Int(abs(change.delta).rounded())) °C daha \(direction) olması bekleniyor."
        }
        return summary
    }

    static func consensusHero(_ day: ConsensusDay, isToday: Bool, now: Date) -> String {
        let subject = isToday ? "Bugün" : ForecastFormatter.string(from: day.id, format: "EEEE")
        let futureHours = isToday ? day.hourly.filter { $0.time >= now.addingTimeInterval(-1800) } : day.hourly
        if let firstRain = futureHours.first(where: { $0.rainMM >= 0.3 || $0.precipProbability >= 55 }) {
            let hourText = ForecastFormatter.string(from: firstRain.time, format: "HH.mm")
            if day.rainMM >= 5 {
                return "\(subject) \(hourText) civarında başlayacak kuvvetli yağış (\(day.rainMM.formatted(.number.locale(turkish).precision(.fractionLength(0...1)))) mm) bekleniyor."
            }
            return "\(subject) \(hourText) sonrası yağış olasılığı %\(max(day.precipProbability, firstRain.precipProbability)). En yüksek \(Int(day.high.rounded()))°."
        }
        if day.precipProbability >= 40 || day.rainMM >= 0.5 {
            return "\(subject) yer yer yağış ihtimali (%\(day.precipProbability)) var. Sıcaklık \(Int(day.low.rounded()))° – \(Int(day.high.rounded()))°."
        }
        return "\(subject) hava \(day.condition.rawValue), yağış beklenmiyor. Sıcaklık \(Int(day.low.rounded()))° ile \(Int(day.high.rounded()))° arasında."
    }

    static func consensusOutlook(_ days: [ConsensusDay]) -> String {
        let upcoming = Array(days.prefix(7))
        guard let first = upcoming.first else { return "Çoklu kaynak tahmini bekleniyor." }
        let wetDays = upcoming.filter { $0.rainMM >= 0.8 || $0.precipProbability >= 45 }
            .map { ForecastFormatter.string(from: $0.id, format: "EEEE").lowercased(with: turkish) }
        var parts: [String] = []
        if !wetDays.isEmpty {
            let listed = wetDays.count == 1
                ? wetDays[0]
                : wetDays.dropLast().joined(separator: ", ") + " ve " + wetDays.last!
            let cap = listed.prefix(1).uppercased(with: turkish) + listed.dropFirst()
            parts.append("\(cap) \(wetDays.count == 1 ? "günü" : "günleri") yağış bekleniyor.")
        } else {
            parts.append("Önümüzdeki 7 günde belirgin yağış beklenmiyor.")
        }
        if let coolest = upcoming.min(by: { $0.high < $1.high }),
           let warmest = upcoming.max(by: { $0.high < $1.high }),
           warmest.high - coolest.high >= 3 {
            let coolName = ForecastFormatter.string(from: coolest.id, format: "EEEE")
            let warmName = ForecastFormatter.string(from: warmest.id, format: "EEEE")
            if coolest.id > first.id {
                parts.append("\(coolName) günü en yüksek sıcaklık \(Int(coolest.high.rounded()))°’ye geriliyor.")
            } else {
                parts.append("\(warmName) günü sıcaklık \(Int(warmest.high.rounded()))°’ye çıkıyor.")
            }
        }
        return parts.joined(separator: " ")
    }
}
