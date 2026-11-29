import SwiftUI

struct AstronomyDay: Decodable, Sendable {
    struct Event: Decodable, Sendable {
        let phen: String
        let time: String?
    }

    let sundata: [Event]
    let moondata: [Event]
    let curphase: String?
    let fracillum: String?

    private struct Response: Decodable {
        struct Properties: Decodable { let data: AstronomyDay }
        let properties: Properties
    }

    /// Instant deterministic astronomical calculation for Menteşe (37.2153°N, 28.3636°E, Europe/Istanbul).
    /// Always available offline with ~1–3 minute accuracy; USNO can optionally refine in background.
    static func local(for date: Date) -> AstronomyDay {
        LocalAstronomy.compute(for: date, latitude: 37.2153, longitude: 28.3636)
    }

    static func load(for date: Date) async throws -> Self {
        let calendar = ForecastPoint.calendar
        let offsetHours = calendar.timeZone.secondsFromGMT(for: date) / 3600
        var requestURL = URLComponents(string: "https://aa.usno.navy.mil/api/rstt/oneday")!
        requestURL.queryItems = [
            URLQueryItem(name: "date", value: ForecastFormatter.string(from: date, format: "yyyy-MM-dd", english: true)),
            URLQueryItem(name: "coords", value: "37.2153,28.3636"),
            URLQueryItem(name: "tz", value: String(offsetHours))
        ]
        let request = URLRequest(url: requestURL.url!, timeoutInterval: 8)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(Response.self, from: data).properties.data
    }

    var sunrise: String? { time("Rise", in: sundata) }
    var sunset: String? { time("Set", in: sundata) }
    var moonrise: String? { time("Rise", in: moondata) }
    var moonset: String? { time("Set", in: moondata) }

    func isDaylight(at date: Date) -> Bool? {
        func minutes(_ time: String?) -> Int? {
            guard let parts = time?.split(separator: ":"), parts.count == 2,
                  let hour = Int(parts[0]), let minute = Int(parts[1]),
                  (0..<24).contains(hour), (0..<60).contains(minute) else { return nil }
            return hour * 60 + minute
        }
        guard let rise = minutes(sunrise), let set = minutes(sunset), rise < set else { return nil }
        let time = ForecastPoint.calendar.dateComponents([.hour, .minute], from: date)
        guard let hour = time.hour, let minute = time.minute else { return nil }
        return (rise..<set).contains(hour * 60 + minute)
    }

    var phase: (name: String, icon: String)? {
        switch curphase {
        case "New Moon": ("Yeni ay", "moonphase.new.moon")
        case "Waxing Crescent": ("Büyüyen hilal", "moonphase.waxing.crescent")
        case "First Quarter": ("İlk dördün", "moonphase.first.quarter")
        case "Waxing Gibbous": ("Büyüyen şişkin ay", "moonphase.waxing.gibbous")
        case "Full Moon": ("Dolunay", "moonphase.full.moon")
        case "Waning Gibbous": ("Küçülen şişkin ay", "moonphase.waning.gibbous")
        case "Last Quarter", "Third Quarter": ("Son dördün", "moonphase.last.quarter")
        case "Waning Crescent": ("Küçülen hilal", "moonphase.waning.crescent")
        default: nil
        }
    }

    private func time(_ event: String, in events: [Event]) -> String? {
        events.first { $0.phen == event }?.time
    }
}

/// Pure Swift NOAA Solar + Jean Meeus Lunar ephemeris calculator.
enum LocalAstronomy {
    private static let deg2rad = Double.pi / 180.0
    private static let rad2deg = 180.0 / Double.pi

    static func compute(for date: Date, latitude: Double, longitude: Double) -> AstronomyDay {
        let cal = ForecastPoint.calendar
        let dayStart = cal.startOfDay(for: date)
        let tzHours = Double(cal.timeZone.secondsFromGMT(for: dayStart)) / 3600.0
        let noon = cal.date(bySettingHour: 12, minute: 0, second: 0, of: dayStart) ?? date

        // 1. NOAA Sunrise & Sunset
        let (riseMin, setMin) = solarRiseSetMinutes(date: noon, lat: latitude, lon: longitude, tzHours: tzHours)
        var sunEvents: [AstronomyDay.Event] = []
        if let r = riseMin { sunEvents.append(.init(phen: "Rise", time: formatHHMM(r))) }
        if let s = setMin { sunEvents.append(.init(phen: "Set", time: formatHHMM(s))) }

        // 2. Lunar Phase & Illumination (Meeus synodic cycle + phase angle)
        let (phaseName, illumPct) = lunarPhase(at: noon)

        // 3. Moonrise & Moonset (hourly altitude scan + linear interpolation)
        let (mRise, mSet) = lunarRiseSetMinutes(dayStart: dayStart, lat: latitude, lon: longitude)
        var moonEvents: [AstronomyDay.Event] = []
        if let mr = mRise { moonEvents.append(.init(phen: "Rise", time: formatHHMM(mr))) }
        if let ms = mSet { moonEvents.append(.init(phen: "Set", time: formatHHMM(ms))) }

        return AstronomyDay(
            sundata: sunEvents,
            moondata: moonEvents,
            curphase: phaseName,
            fracillum: "\(illumPct)%"
        )
    }

    private static func julianDay(_ date: Date) -> Double {
        date.timeIntervalSince1970 / 86_400.0 + 2_440_587.5
    }

    private static func solarRiseSetMinutes(date: Date, lat: Double, lon: Double, tzHours: Double) -> (Double?, Double?) {
        let jd = julianDay(date)
        let t = (jd - 2_451_545.0) / 36_525.0

        let l0 = fmod(280.46646 + t * (36_000.76983 + 0.0003032 * t), 360.0)
        let m = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        let e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)

        let mRad = m * deg2rad
        let c = (1.914602 - t * (0.004817 + 0.000014 * t)) * sin(mRad)
            + (0.019993 - 0.000101 * t) * sin(2 * mRad)
            + 0.000289 * sin(3 * mRad)

        let trueLong = l0 + c
        let omega = 125.04 - 1934.136 * t
        let lambda = trueLong - 0.00569 - 0.00478 * sin(omega * deg2rad)

        let obliq0 = 23.0 + (26.0 + ((21.448 - t * (46.815 + t * (0.00059 - t * 0.001813)))) / 60.0) / 60.0
        let obliq = obliq0 + 0.00256 * cos(omega * deg2rad)

        let decl = asin(sin(obliq * deg2rad) * sin(lambda * deg2rad))
        let y = pow(tan((obliq / 2.0) * deg2rad), 2)
        let l0Rad = l0 * deg2rad
        let eqTimeMin = 4.0 * rad2deg * (
            y * sin(2 * l0Rad)
            - 2 * e * sin(mRad)
            + 4 * e * y * sin(mRad) * cos(2 * l0Rad)
            - 0.5 * y * y * sin(4 * l0Rad)
            - 1.25 * e * e * sin(2 * mRad)
        )

        let latRad = lat * deg2rad
        let zenith = 90.833 * deg2rad
        let cosHA = (cos(zenith) / (cos(latRad) * cos(decl))) - tan(latRad) * tan(decl)
        guard (-1.0...1.0).contains(cosHA) else { return (nil, nil) }

        let haDeg = acos(cosHA) * rad2deg
        let solarNoonMin = 720.0 - 4.0 * lon - eqTimeMin + tzHours * 60.0
        return (solarNoonMin - 4.0 * haDeg, solarNoonMin + 4.0 * haDeg)
    }

    private static func lunarPhase(at date: Date) -> (String, Int) {
        // Jean Meeus lunar elongation D (in degrees) from J2000.0
        let d = julianDay(date) - 2_451_545.0
        let t = d / 36_525.0
        let elong = norm360(297.8501921 + 445_267.1114034 * t - 0.0018819 * t * t)
        let mSun = norm360(357.5291092 + 35_999.0502909 * t) * deg2rad
        let mMoon = norm360(134.9633964 + 477_198.8675055 * t) * deg2rad

        // Phase angle i (0° = Full Moon, 180° = New Moon)
        let iDeg = 180.0 - elong
            - 6.289 * sin(mMoon)
            + 2.100 * sin(mSun)
            - 1.274 * sin(2 * elong * deg2rad - mMoon)
            - 0.658 * sin(2 * elong * deg2rad)
            - 0.214 * sin(2 * mMoon)
            - 0.110 * sin(elong * deg2rad)

        let illum = max(0, min(100, Int((((1.0 + cos(iDeg * deg2rad)) / 2.0) * 100.0).rounded())))

        // 8 standard USNO phase buckets by elongation (0° = New, 90° = First Quarter, 180° = Full, 270° = Last Quarter)
        let name: String
        switch elong {
        case 0..<11.25, 348.75...360: name = "New Moon"
        case 11.25..<78.75: name = "Waxing Crescent"
        case 78.75..<101.25: name = "First Quarter"
        case 101.25..<168.75: name = "Waxing Gibbous"
        case 168.75..<191.25: name = "Full Moon"
        case 191.25..<258.75: name = "Waning Gibbous"
        case 258.75..<281.25: name = "Last Quarter"
        default: name = "Waning Crescent"
        }
        return (name, illum)
    }

    private static func moonAltitudeDeg(at date: Date, lat: Double, lon: Double) -> Double {
        let d = julianDay(date) - 2_451_545.0
        let l = norm360(218.316 + 13.176396 * d) * deg2rad
        let m = norm360(134.963 + 13.064993 * d) * deg2rad
        let f = norm360(93.272 + 13.229350 * d) * deg2rad

        let eclLon = l + 6.289 * deg2rad * sin(m)
        let eclLat = 5.128 * deg2rad * sin(f)
        let eps = 23.4397 * deg2rad

        let ra = atan2(sin(eclLon) * cos(eps) - tan(eclLat) * sin(eps), cos(eclLon))
        let dec = asin(sin(eclLat) * cos(eps) + cos(eclLat) * sin(eps) * sin(eclLon))

        // Local sidereal time
        let gmst = norm360(280.46061837 + 360.98564736629 * d)
        let lst = (gmst + lon) * deg2rad
        let ha = lst - ra

        let latRad = lat * deg2rad
        let sinAlt = sin(latRad) * sin(dec) + cos(latRad) * cos(dec) * cos(ha)
        return asin(max(-1, min(1, sinAlt))) * rad2deg
    }

    private static func lunarRiseSetMinutes(dayStart: Date, lat: Double, lon: Double) -> (Double?, Double?) {
        let horizon = 0.125 // accounts for moon parallax & refraction
        var riseMin: Double?
        var setMin: Double?
        var prevAlt = moonAltitudeDeg(at: dayStart, lat: lat, lon: lon) - horizon

        // 30-minute step scan across 24 hours
        for step in 1...48 {
            let mins = Double(step * 30)
            let t = dayStart.addingTimeInterval(mins * 60)
            let alt = moonAltitudeDeg(at: t, lat: lat, lon: lon) - horizon
            if prevAlt < 0 && alt >= 0 && riseMin == nil {
                let frac = -prevAlt / max(0.0001, alt - prevAlt)
                riseMin = Double((step - 1) * 30) + frac * 30.0
            } else if prevAlt >= 0 && alt < 0 && setMin == nil {
                let frac = prevAlt / max(0.0001, prevAlt - alt)
                setMin = Double((step - 1) * 30) + frac * 30.0
            }
            prevAlt = alt
        }
        return (riseMin, setMin)
    }

    private static func norm360(_ angle: Double) -> Double {
        let r = fmod(angle, 360.0)
        return r < 0 ? r + 360.0 : r
    }

    private static func formatHHMM(_ totalMinutes: Double) -> String {
        let wrapped = Int(totalMinutes.rounded()) % 1440
        let positive = wrapped < 0 ? wrapped + 1440 : wrapped
        return String(format: "%02d:%02d", positive / 60, positive % 60)
    }
}
