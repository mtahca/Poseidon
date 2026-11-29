import SwiftUI
import MapKit
import WebKit

struct RainMap: View {
    let forecastTime: Date?

    private enum Mode: String, CaseIterable, Identifiable {
        case radar = "Radar"
        case poseidon = "Poseidon"
        var id: String { rawValue }
    }

    private enum PoseidonLayer: String, CaseIterable, Identifiable {
        case rain = "rain"
        case wind = "wind"
        case temp = "t2m"
        case clouds = "clouds"

        var id: String { rawValue }
        var label: String {
            switch self {
            case .rain: "Yağış"
            case .wind: "Rüzgâr"
            case .temp: "Sıcaklık"
            case .clouds: "Bulut"
            }
        }
    }

    @State private var mode: Mode = .radar
    @State private var poseidonLayer: PoseidonLayer = .rain
    @State private var status = MapStatus.loading
    @State private var attempt = 0

    // Radar state (RainViewer + Muğla live regional pins)
    @State private var radarHost = "https://tilecache.rainviewer.com"
    @State private var radarFrames: [RadarFrame] = []
    @State private var frameIndex = 0
    @State private var isPlaying = false
    @State private var radarError = false
    @State private var loadingRadar = false
    @State private var districtPins: [DistrictWeatherPin] = DistrictWeatherPin.defaults

    private var poseidonURL: URL {
        var parts = URLComponents(string: "https://poseidon.hcmr.gr/map")!
        var items = [
            URLQueryItem(name: "model", value: "meteo"),
            URLQueryItem(name: "param", value: poseidonLayer.rawValue),
            URLQueryItem(name: "coords", value: "37.359,27.675,8"),
            URLQueryItem(name: "app", value: "pwa")
        ]
        if let forecastTime {
            items.append(URLQueryItem(name: "date", value: ISO8601DateFormatter().string(from: forecastTime)))
        }
        parts.queryItems = items
        return parts.url!
    }

    var body: some View {
        NavigationStack {
            ZStack {
                if mode == .radar {
                    nativeRadarView
                } else {
                    poseidonWebView
                }
            }
            .navigationTitle("Harita")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Picker("Harita modu", selection: $mode) {
                        ForEach(Mode.allCases) { item in
                            Text(item.rawValue).tag(item)
                        }
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 200)
                }
                if mode == .radar {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            Task {
                                async let r: Void = loadRadarFrames()
                                async let p: Void = loadRegionalTemperatures()
                                _ = await (r, p)
                            }
                        } label: {
                            Image(systemName: "arrow.clockwise")
                        }
                        .disabled(loadingRadar)
                        .accessibilityLabel("Radarı yenile")
                    }
                }
            }
            .task {
                if radarFrames.isEmpty {
                    async let r: Void = loadRadarFrames()
                    async let p: Void = loadRegionalTemperatures()
                    _ = await (r, p)
                }
            }
            .task(id: isPlaying) {
                guard isPlaying, radarFrames.count > 1 else { return }
                while !Task.isCancelled && isPlaying {
                    try? await Task.sleep(for: .milliseconds(750))
                    guard !Task.isCancelled, isPlaying, !radarFrames.isEmpty else { break }
                    frameIndex = (frameIndex + 1) % radarFrames.count
                }
            }
            .onDisappear { isPlaying = false }
        }
    }

    // MARK: - Native Carrot-Style MapKit Radar

    private var nativeRadarView: some View {
        let activeFrame = radarFrames.indices.contains(frameIndex) ? radarFrames[frameIndex] : nil
        let tileTemplate = activeFrame.map { "\(radarHost)\($0.path)/256/{z}/{x}/{y}/2/1_1.png" }

        return ZStack {
            NativeRadarMap(tileURLTemplate: tileTemplate, pins: districtPins)
                .ignoresSafeArea(edges: .bottom)

            VStack {
                // Carrot-style top radar intensity legend
                HStack(spacing: 8) {
                    Text("Hafif")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                    Capsule()
                        .fill(LinearGradient(
                            colors: [.teal, .green, .yellow, .orange, .red, .purple],
                            startPoint: .leading,
                            endPoint: .trailing
                        ))
                        .frame(width: 150, height: 7)
                    Text("Şiddetli")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(.ultraThinMaterial, in: Capsule())
                .shadow(color: .black.opacity(0.10), radius: 6, y: 2)
                .padding(.top, 10)

                Spacer()

                // Carrot-style floating bottom time scrubber
                VStack(spacing: 8) {
                    if !radarFrames.isEmpty {
                        HStack(spacing: 12) {
                            Button {
                                isPlaying.toggle()
                            } label: {
                                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                                    .font(.subheadline.bold())
                                    .frame(width: 34, height: 34)
                                    .background(WeatherStyle.accent, in: Circle())
                                    .foregroundStyle(.white)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(isPlaying ? "Duraklat" : "Oynat")

                            VStack(alignment: .leading, spacing: 2) {
                                HStack {
                                    Text(activeFrame?.isForecast == true ? "Yağış Öngörüsü" : "Canlı Radar · Muğla")
                                        .font(.subheadline.weight(.bold))
                                    Spacer()
                                    if let activeFrame {
                                        Text(ForecastFormatter.string(from: activeFrame.date, format: "EEE HH.mm") + " TSİ")
                                            .font(.caption.weight(.semibold).monospacedDigit())
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                Slider(
                                    value: Binding(
                                        get: { Double(frameIndex) },
                                        set: {
                                            isPlaying = false
                                            frameIndex = max(0, min(radarFrames.count - 1, Int($0.rounded())))
                                        }
                                    ),
                                    in: 0...Double(max(1, radarFrames.count - 1)),
                                    step: 1
                                )
                                .tint(WeatherStyle.accent)
                            }
                        }
                    } else if loadingRadar {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("Radar katmanı yükleniyor…")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    } else if radarError {
                        HStack {
                            Text("Radar verisi alınamadı.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Button("Tekrar dene") { Task { await loadRadarFrames() } }
                                .font(.caption.bold())
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay {
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .strokeBorder(.white.opacity(0.25), lineWidth: 0.75)
                }
                .shadow(color: .black.opacity(0.14), radius: 12, y: 4)
                .frame(maxWidth: 460)
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
            }
        }
    }

    // MARK: - Poseidon Model WebView

    private var poseidonWebView: some View {
        ZStack(alignment: .top) {
            InteractiveMap(url: poseidonURL, status: $status)
                .id("\(attempt)-\(poseidonLayer.rawValue)-\(forecastTime?.timeIntervalSince1970 ?? 0)")

            // Floating layer switcher
            HStack(spacing: 6) {
                ForEach(PoseidonLayer.allCases) { layer in
                    let active = layer == poseidonLayer
                    Button {
                        status = .loading
                        poseidonLayer = layer
                    } label: {
                        Text(layer.label)
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 11)
                            .padding(.vertical, 6)
                            .background(active ? WeatherStyle.accent : .clear, in: Capsule())
                            .foregroundStyle(active ? .white : .primary)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(4)
            .background(.ultraThinMaterial, in: Capsule())
            .shadow(color: .black.opacity(0.12), radius: 6, y: 2)
            .padding(.top, 10)

            if status == .loading {
                ProgressView("Poseidon haritası yükleniyor…")
                    .padding()
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
                    .allowsHitTesting(false)
                    .frame(maxHeight: .infinity, alignment: .center)
            } else if status == .failed {
                ContentUnavailableView {
                    Label("Harita açılamadı", systemImage: "map")
                } description: {
                    Text("İnternet bağlantınızı kontrol edip tekrar deneyin.")
                } actions: {
                    Button("Tekrar dene") {
                        status = .loading
                        attempt += 1
                    }
                    .buttonStyle(.borderedProminent)
                }
                .background(Color(uiColor: .systemBackground))
            }
        }
        .onAppear { status = .loading }
    }

    // MARK: - RainViewer & Muğla District Temperatures

    private struct RadarFrame: Identifiable, Equatable {
        let time: Int
        let path: String
        let isForecast: Bool
        var id: String { "\(time)-\(path)" }
        var date: Date { Date(timeIntervalSince1970: TimeInterval(time)) }
    }

    private struct RainViewerResponse: Decodable {
        struct Radar: Decodable {
            struct Item: Decodable { let time: Int; let path: String }
            let past: [Item]?
            let nowcast: [Item]?
        }
        let host: String?
        let radar: Radar?
    }

    @MainActor
    private func loadRadarFrames() async {
        guard !loadingRadar else { return }
        loadingRadar = true
        radarError = false
        defer { loadingRadar = false }
        guard let url = URL(string: "https://api.rainviewer.com/public/weather-maps.json") else { return }
        do {
            let (data, resp) = try await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 12))
            guard (resp as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            let decoded = try JSONDecoder().decode(RainViewerResponse.self, from: data)
            if let host = decoded.host, !host.isEmpty { radarHost = host }
            let past = (decoded.radar?.past ?? []).map { RadarFrame(time: $0.time, path: $0.path, isForecast: false) }
            let nowcast = (decoded.radar?.nowcast ?? []).map { RadarFrame(time: $0.time, path: $0.path, isForecast: true) }
            let combined = past + nowcast
            guard !combined.isEmpty else { throw URLError(.cannotParseResponse) }
            radarFrames = combined
            frameIndex = max(0, past.count - 1)
        } catch {
            if !Task.isCancelled { radarError = true }
        }
    }

    private struct BatchCurrentResponse: Decodable {
        struct Current: Decodable {
            let temperature_2m: Double?
            let precipitation: Double?
            let weather_code: Int?
        }
        let current: Current?
    }

    @MainActor
    private func loadRegionalTemperatures() async {
        let base = DistrictWeatherPin.defaults
        let lats = base.map { String($0.latitude) }.joined(separator: ",")
        let lons = base.map { String($0.longitude) }.joined(separator: ",")
        var comps = URLComponents(string: "https://api.open-meteo.com/v1/forecast")!
        comps.queryItems = [
            URLQueryItem(name: "latitude", value: lats),
            URLQueryItem(name: "longitude", value: lons),
            URLQueryItem(name: "current", value: "temperature_2m,precipitation,weather_code"),
            URLQueryItem(name: "timezone", value: "Europe/Istanbul")
        ]
        guard let url = comps.url,
              let (bytes, resp) = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 10)),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let list = try? JSONDecoder().decode([BatchCurrentResponse].self, from: bytes),
              list.count == base.count else { return }

        districtPins = base.indices.map { i in
            var pin = base[i]
            pin.temperature = list[i].current?.temperature_2m
            pin.rainMM = list[i].current?.precipitation ?? 0
            pin.condition = list[i].current?.weather_code.map(ForecastCondition.fromWMO)
            return pin
        }
    }
}

// MARK: - Regional Muğla District Weather Pins

private struct DistrictWeatherPin: Identifiable, Equatable {
    let id: String
    let name: String
    let latitude: Double
    let longitude: Double
    let isPrimary: Bool
    var temperature: Double?
    var rainMM: Double
    var condition: ForecastCondition?

    static let defaults: [DistrictWeatherPin] = [
        .init(id: "mentese", name: "Menteşe", latitude: 37.2153, longitude: 28.3636, isPrimary: true, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "bodrum", name: "Bodrum", latitude: 37.0344, longitude: 27.4305, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "marmaris", name: "Marmaris", latitude: 36.8550, longitude: 28.2742, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "fethiye", name: "Fethiye", latitude: 36.6220, longitude: 29.1164, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "milas", name: "Milas", latitude: 37.3164, longitude: 27.7839, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "yatagan", name: "Yatağan", latitude: 37.3396, longitude: 28.1400, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "koycegiz", name: "Köyceğiz", latitude: 36.9689, longitude: 28.6914, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "datca", name: "Datça", latitude: 36.7278, longitude: 27.6869, isPrimary: false, temperature: nil, rainMM: 0, condition: nil),
        .init(id: "ortaca", name: "Ortaca", latitude: 36.8392, longitude: 28.7650, isPrimary: false, temperature: nil, rainMM: 0, condition: nil)
    ]
}

private final class DistrictAnnotation: NSObject, MKAnnotation {
    let pin: DistrictWeatherPin
    var coordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: pin.latitude, longitude: pin.longitude)
    }
    var title: String? { pin.name }
    var subtitle: String? {
        guard let t = pin.temperature else { return nil }
        let tempStr = "\(Int(t.rounded()))°C"
        if pin.rainMM >= 0.1 {
            return "\(tempStr) · \(WeatherStyle.formatNumber(pin.rainMM, digits: 1)) mm"
        }
        return pin.condition.map { "\(tempStr) · \($0.rawValue.capitalized(with: Locale(identifier: "tr_TR")))" } ?? tempStr
    }
    init(pin: DistrictWeatherPin) { self.pin = pin }
}

// MARK: - Native MKMapView with z<=7 Radar Tile Overlay & Regional Pins

private struct NativeRadarMap: UIViewRepresentable {
    let tileURLTemplate: String?
    let pins: [DistrictWeatherPin]

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> MKMapView {
        let map = MKMapView()
        map.delegate = context.coordinator
        map.showsCompass = true
        map.showsScale = true
        map.pointOfInterestFilter = .excludingAll

        let center = CLLocationCoordinate2D(latitude: 37.05, longitude: 28.30)
        let region = MKCoordinateRegion(
            center: center,
            span: MKCoordinateSpan(latitudeDelta: 1.55, longitudeDelta: 2.05)
        )
        map.setRegion(region, animated: false)
        return map
    }

    func updateUIView(_ map: MKMapView, context: Context) {
        if context.coordinator.currentTemplate != tileURLTemplate {
            context.coordinator.currentTemplate = tileURLTemplate
            let oldOverlays = map.overlays.compactMap { $0 as? MKTileOverlay }
            if let template = tileURLTemplate {
                let overlay = MKTileOverlay(urlTemplate: template)
                overlay.canReplaceMapContent = false
                // RainViewer public free API caps tile zoom at z=7; MapKit smoothly over-zooms z=7 tiles!
                overlay.maximumZ = 7
                overlay.minimumZ = 2
                overlay.tileSize = CGSize(width: 256, height: 256)
                map.addOverlay(overlay, level: .aboveRoads)
            }
            if !oldOverlays.isEmpty {
                map.removeOverlays(oldOverlays)
            }
        }

        if context.coordinator.currentPins != pins {
            context.coordinator.currentPins = pins
            map.removeAnnotations(map.annotations)
            map.addAnnotations(pins.map(DistrictAnnotation.init(pin:)))
        }
    }

    final class Coordinator: NSObject, MKMapViewDelegate {
        var currentTemplate: String?
        var currentPins: [DistrictWeatherPin] = []

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let tileOverlay = overlay as? MKTileOverlay {
                let renderer = MKTileOverlayRenderer(tileOverlay: tileOverlay)
                renderer.alpha = 0.72
                return renderer
            }
            return MKOverlayRenderer(overlay: overlay)
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            guard let item = annotation as? DistrictAnnotation else { return nil }
            let id = "district.weather.pill"
            let view = mapView.dequeueReusableAnnotationView(withIdentifier: id)
                ?? MKAnnotationView(annotation: item, reuseIdentifier: id)
            view.annotation = item
            view.canShowCallout = true
            view.displayPriority = item.pin.isPrimary ? .required : .defaultHigh
            view.image = badgeImage(for: item.pin)
            return view
        }

        private func badgeImage(for pin: DistrictWeatherPin) -> UIImage {
            let tempText = pin.temperature.map { "\(Int($0.rounded()))°" } ?? "•"
            let text = pin.isPrimary ? "\(pin.name) \(tempText)" : tempText
            let font = UIFont.systemFont(ofSize: pin.isPrimary ? 13 : 12, weight: .bold)
            let textSize = (text as NSString).size(withAttributes: [.font: font])
            let padH: CGFloat = pin.isPrimary ? 10 : 8
            let padV: CGFloat = 5
            let size = CGSize(width: max(30, textSize.width + padH * 2), height: textSize.height + padV * 2)

            let bgColor: UIColor = {
                if pin.rainMM >= 0.2 { return UIColor(red: 0.12, green: 0.48, blue: 0.94, alpha: 0.95) }
                if pin.isPrimary { return UIColor(red: 0.10, green: 0.44, blue: 0.92, alpha: 0.96) }
                if let t = pin.temperature {
                    if t < 8 { return UIColor(red: 0.16, green: 0.54, blue: 0.78, alpha: 0.92) }
                    if t < 16 { return UIColor(red: 0.16, green: 0.64, blue: 0.48, alpha: 0.92) }
                    if t < 24 { return UIColor(red: 0.85, green: 0.56, blue: 0.12, alpha: 0.92) }
                    return UIColor(red: 0.88, green: 0.30, blue: 0.20, alpha: 0.92)
                }
                return UIColor.systemBlue.withAlphaComponent(0.9)
            }()

            let renderer = UIGraphicsImageRenderer(size: size)
            return renderer.image { ctx in
                let rect = CGRect(origin: .zero, size: size)
                let path = UIBezierPath(roundedRect: rect.insetBy(dx: 1, dy: 1), cornerRadius: size.height / 2)
                bgColor.setFill()
                path.fill()
                UIColor.white.withAlphaComponent(0.85).setStroke()
                path.lineWidth = pin.isPrimary ? 1.8 : 1.2
                path.stroke()

                let attrs: [NSAttributedString.Key: Any] = [
                    .font: font,
                    .foregroundColor: UIColor.white
                ]
                let drawRect = CGRect(
                    x: (size.width - textSize.width) / 2,
                    y: (size.height - textSize.height) / 2,
                    width: textSize.width,
                    height: textSize.height
                )
                (text as NSString).draw(in: drawRect, withAttributes: attrs)
            }
        }
    }
}

// MARK: - Clean Poseidon WKWebView (No destructive root CSS!)

private enum MapStatus { case loading, ready, failed }

private struct InteractiveMap: UIViewRepresentable {
    let url: URL
    @Binding var status: MapStatus

    func makeCoordinator() -> Coordinator { Coordinator(status: $status) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        // Safely dismiss ONLY small bottom cookie bars without ever hiding html/body/app-root!
        let safeDismissJS = """
        setTimeout(function() {
            document.querySelectorAll('.cc-window, .cc-banner, #cookie-notice').forEach(function(el) {
                if (el && el.tagName !== 'HTML' && el.tagName !== 'BODY' && el.offsetHeight > 0 && el.offsetHeight < 140) {
                    el.style.display = 'none';
                }
            });
        }, 1800);
        """
        config.userContentController.addUserScript(
            WKUserScript(source: safeDismissJS, injectionTime: .atDocumentEnd, forMainFrameOnly: true)
        )

        let view = WKWebView(frame: .zero, configuration: config)
        view.isOpaque = false
        view.backgroundColor = .systemBackground
        view.navigationDelegate = context.coordinator
        view.load(URLRequest(url: url, timeoutInterval: 45))
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {}

    static func dismantleUIView(_ view: WKWebView, coordinator: Coordinator) {
        view.navigationDelegate = nil
        view.stopLoading()
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        @Binding var status: MapStatus
        init(status: Binding<MapStatus>) { _status = status }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            status = .ready
        }

        func webView(_ webView: WKWebView, decidePolicyFor response: WKNavigationResponse,
                     decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
            if response.isForMainFrame, let http = response.response as? HTTPURLResponse, http.statusCode >= 400 {
                status = .failed
                decisionHandler(.cancel)
            } else {
                decisionHandler(.allow)
            }
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            if (error as NSError).code != NSURLErrorCancelled { status = .failed }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            if (error as NSError).code != NSURLErrorCancelled { status = .failed }
        }

        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { status = .failed }
    }
}
