import Foundation

struct SourceDay: Codable, Sendable {
    let day: Date
    let low, high: Double
    let rain: Bool?
    let detail: String
    let precipitationMM: Double?

    init(day: Date, low: Double, high: Double, rain: Bool?, detail: String, precipitationMM: Double? = nil) {
        self.day = day
        self.low = low
        self.high = high
        self.rain = rain
        self.detail = detail
        self.precipitationMM = precipitationMM
    }
}

struct ComparedDay: Codable, Identifiable {
    let day: Date
    let poseidon: SourceDay?
    let slots: Int
    let mgm, foreca: SourceDay?
    var id: Date { day }
}

enum ComparisonFeed {
    static let mgmURL = URL(string: "https://antalya.mgm.gov.tr/tahmin-tum-merkezler.aspx?i=MUGLA")!
    static let forecaURL = URL(string: "https://www.foreca.com/100304184/Mu%C4%9Fla-Turkey/10-day-forecast")!
    static let stationURL = URL(string: "https://www.wunderground.com/dashboard/pws/IMULA18")!
    static let calendar = ForecastPoint.calendar
    static let locale = Locale(identifier: "tr_TR")

    static func pointForecast() async throws -> [ForecastPoint] {
        try ForecastFeed.points(from: await ForecastFeed.download())
    }

    static func html(_ url: URL) async throws -> String {
        let request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200, let body = String(data: data, encoding: .utf8) else {
            throw URLError(.badServerResponse)
        }
        return body
    }

    static func format(_ date: Date, _ pattern: String, english: Bool = false) -> String {
        let f = DateFormatter()
        f.locale = english ? Locale(identifier: "en_US_POSIX") : locale
        f.timeZone = calendar.timeZone
        f.dateFormat = pattern
        return f.string(from: date)
    }

    private static func captures(_ pattern: String, _ input: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.dotMatchesLineSeparators, .caseInsensitive]) else { return [] }
        return regex.matches(in: input, range: NSRange(input.startIndex..., in: input)).compactMap {
            Range($0.range(at: 1), in: input).map { String(input[$0]) }
        }
    }

    private static func number(_ string: String) -> Double? {
        Double(string.replacingOccurrences(of: ",", with: "."))
    }

    static func mgm(_ html: String, dates: [Date]) -> [SourceDay] {
        guard let table = captures(#"<table[^>]*>(?:(?!<table).)*?(<th class="th">Merkez</th>.*?)</table>"#, html).first,
              let city = captures(#"<th[^>]*rowspan="3"[^>]*>\s*Muğla\s*</th>(.*?</tr>\s*<tr>.*?</tr>\s*<tr>.*?</tr>)"#, table).first else { return [] }
        let headings = captures(#"<th[^>]*>\s*(\d+\s+[^<>]+<br\s*/?>[^<>]+)</th>"#, table)
        let lows = captures(#"class="renkMin">(-?\d+)</strong>"#, city)
        let highs = captures(#"class="renkMax">(-?\d+)</strong>"#, city)
        let events = captures(#"alt="([^"]+)""#, city)
        guard headings.count == lows.count, highs.count == lows.count, events.count == lows.count else { return [] }
        return headings.indices.compactMap { i in
            let heading = headings[i].replacingOccurrences(of: #"<br\s*/?>"#, with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let day = dates.first(where: { format($0, "d MMMM EEEE") == heading }),
                  let low = number(lows[i]), let high = number(highs[i]), low <= high else { return nil }
            let phrase = events[i].lowercased(with: locale)
            let wet = ["sağanak", "yağmur", "yağışlı"].contains { phrase.contains($0) } && !phrase.contains("kar yağışlı")
            let dry = ["açık", "güneşli", "bulutlu", "sisli", "puslu"].contains { phrase.contains($0) }
            return SourceDay(day: day, low: low, high: high, rain: wet ? true : (dry ? false : nil), detail: phrase)
        }
    }

    static func foreca(_ html: String, dates: [Date]) -> [SourceDay] {
        guard html.contains("Muğla 10 day forecast") else { return [] }
        return html.components(separatedBy: #"class="day-container""#).dropFirst().compactMap { block in
            guard let label = captures(#"class="value time time_24h">([^<]+)"#, block).first,
                  let day = dates.first(where: { format($0, "EEE d", english: true) == label }),
                  let lo = captures(#"class="value temp temp_c">(?:&nbsp;)?(-?\d+)"#, block).first.flatMap(number),
                  let hi = captures(#"class="value temp temp_c max">(?:&nbsp;)?(-?\d+)"#, block).first.flatMap(number),
                  let mm = captures(#"class="value rain rain_mm">([\d.]+)"#, block).first.flatMap(number),
                  mm >= 0, lo <= hi else { return nil }
            let amount = mm.formatted(.number.locale(locale))
            return SourceDay(day: day, low: lo, high: hi, rain: mm > 0, detail: "\(amount) mm", precipitationMM: mm)
        }
    }

    static func station(_ html: String) -> String? {
        guard let widget = captures(#"(<temp-widget-view[^>]*>)"#, html).first,
              widget.contains(#"data-pws-id="IMULA18""#), widget.contains(#"data-unit="m""#),
              let temp = captures(#"data-temp="(-?[\d.]+)""#, widget).first.flatMap(number),
              let stamp = captures(#"data-obs-time-utc="([^"]+) \("#, html).first else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "EEE MMM dd yyyy HH:mm:ss 'GMT'Z"
        guard let time = f.date(from: stamp) else { return nil }
        return "\(format(time, "d MMM yyyy HH.mm")) TSİ · \(temp.formatted(.number.locale(locale))) °C"
    }

    static func rows(points: [ForecastPoint], mgm: [SourceDay], foreca: [SourceDay], dates: [Date]) -> [ComparedDay] {
        dates.compactMap { date in
            let slots = points.filter { calendar.isDate($0.time, inSameDayAs: date) }
            let mg = mgm.first { $0.day == date }, fc = foreca.first { $0.day == date }
            guard !slots.isEmpty || mg != nil || fc != nil else { return nil }
            var pos: SourceDay?
            if let low = slots.map(\.temperature).min(), let high = slots.map(\.temperature).max() {
                let mm = slots.reduce(0) { $0 + $1.rain }
                pos = SourceDay(day: date, low: low, high: high, rain: mm > 0 ? true : (slots.count == 8 ? false : nil),
                                detail: "\(mm.formatted(.number.precision(.fractionLength(0...2)).locale(locale))) mm",
                                precipitationMM: mm)
            }
            return ComparedDay(day: date, poseidon: pos, slots: slots.count, mgm: mg, foreca: fc)
        }
    }
}
