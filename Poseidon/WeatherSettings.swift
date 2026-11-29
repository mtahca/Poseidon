import SwiftUI
import UserNotifications

@MainActor
final class ClaudeCredential: ObservableObject {
    @Published private(set) var hasClaudeKey = false
    @Published private(set) var hasGeminiKey = false
    @Published private(set) var readError: String?

    var hasKey: Bool { hasClaudeKey || hasGeminiKey }

    func reload() {
        do {
            hasClaudeKey = try ClaudeKey.read() != nil
            hasGeminiKey = try GeminiKey.read() != nil
            readError = nil
        } catch {
            readError = error.localizedDescription
        }
    }

    func saveClaude(_ key: String) throws {
        try ClaudeKey.save(key)
        hasClaudeKey = true
        readError = nil
    }

    func removeClaude() throws {
        try ClaudeKey.remove()
        hasClaudeKey = false
        readError = nil
    }

    func saveGemini(_ key: String) throws {
        try GeminiKey.save(key)
        hasGeminiKey = true
        readError = nil
    }

    func removeGemini() throws {
        try GeminiKey.remove()
        hasGeminiKey = false
        readError = nil
    }

    func hasKey(for provider: AIProviderChoice) -> Bool {
        switch provider {
        case .cloud, .onDevice: true
        case .gemini: hasGeminiKey
        case .claude: hasClaudeKey
        }
    }
}

struct WeatherSettings: View {
    @ObservedObject var credential: ClaudeCredential
    @ObservedObject var inbox: SummaryInbox

    @AppStorage("mentese.app.theme.v1") private var themeRaw = AppThemePreference.system.rawValue
    @AppStorage(AIProviderChoice.storageKey) private var providerRaw = AIProviderChoice.current.rawValue
    @AppStorage(GeminiModelOption.storageKey) private var geminiModelRaw = GeminiModelOption.flash38.rawValue
    @AppStorage(ClaudeModelOption.storageKey) private var claudeModelRaw = ClaudeModelOption.haiku.rawValue

    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase

    @State private var editingClaude = false
    @State private var confirmingClaudeRemoval = false
    @State private var claudeDraft = ""

    @State private var editingGemini = false
    @State private var confirmingGeminiRemoval = false
    @State private var geminiDraft = ""

    @State private var error: String?
    @State private var authorization: UNAuthorizationStatus = .notDetermined
    @State private var requestingPermission = false

    private var trimmedClaude: String { claudeDraft.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var trimmedGemini: String { geminiDraft.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        NavigationStack {
            Form {
                Section("Görünüm") {
                    Picker("Tema", selection: $themeRaw) {
                        ForEach(AppThemePreference.allCases) { pref in
                            Text(pref.title).tag(pref.rawValue)
                        }
                    }
                    .pickerStyle(.segmented)
                }

                Section {
                    Picker("Aktif motor", selection: $providerRaw) {
                        ForEach(AIProviderChoice.allCases) { item in
                            Text(item.title).tag(item.rawValue)
                        }
                    }
                    if let error {
                        Text(error).foregroundStyle(.red).font(.caption)
                    }
                } header: {
                    Text("Yapay Zeka Sentez Motoru")
                } footer: {
                    Text("“Bulut AI (Ücretsiz)” modu Cloudflare Worker üzerinden her 3 saatte bir güncellenen paylaşımlı Gemini sentezini API anahtarı olmadan sunar. Çevrimdışıyken “Cihaz İçi” sentezi otomatik devreye girer.")
                }

                // Google Gemini Section
                Section {
                    if !credential.hasGeminiKey || editingGemini {
                        SecureField("Gemini API anahtarınızı girin", text: $geminiDraft)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .privacySensitive()
                            .onSubmit(saveGemini)
                        Button("Gemini anahtarını kaydet", action: saveGemini)
                            .disabled(trimmedGemini.isEmpty)
                        if editingGemini && credential.hasGeminiKey {
                            Button("Vazgeç") { resetEditors() }
                        }
                    } else {
                        Label("Gemini anahtarı kayıtlı", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(WeatherStyle.teal)
                        Button("Anahtarı değiştir") { editingGemini = true }
                        Button("Anahtarı sil", role: .destructive) { confirmingGeminiRemoval = true }
                    }
                    Picker("Gemini modeli", selection: $geminiModelRaw) {
                        ForEach(GeminiModelOption.allCases) { opt in
                            Text(opt.title).tag(opt.rawValue)
                        }
                    }
                } header: {
                    Text("Google Gemini")
                } footer: {
                    Text("Google AI Studio anahtarınız yalnızca bu iPhone’un Anahtar Zinciri’nde saklanır.")
                }

                // Anthropic Claude Section
                Section {
                    if let readError = credential.readError {
                        Text(readError).foregroundStyle(.red)
                        Button("Tekrar dene") { credential.reload() }
                    } else if !credential.hasClaudeKey || editingClaude {
                        SecureField("Anthropic API anahtarınızı girin", text: $claudeDraft)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .privacySensitive()
                            .onSubmit(saveClaude)
                        Button("Claude anahtarını kaydet", action: saveClaude)
                            .disabled(trimmedClaude.isEmpty)
                        if editingClaude && credential.hasClaudeKey {
                            Button("Vazgeç") { resetEditors() }
                        }
                    } else {
                        Label("Claude anahtarı kayıtlı", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(WeatherStyle.teal)
                        Button("Anahtarı değiştir") { editingClaude = true }
                        Button("Anahtarı sil", role: .destructive) { confirmingClaudeRemoval = true }
                    }
                    Picker("Claude modeli", selection: $claudeModelRaw) {
                        ForEach(ClaudeModelOption.allCases) { opt in
                            Text(opt.title).tag(opt.rawValue)
                        }
                    }
                } header: {
                    Text("Anthropic Claude")
                } footer: {
                    Text("Anthropic anahtarınız yalnızca bu iPhone’un Anahtar Zinciri’nde saklanır.")
                }

                Section {
                    ForEach(SummarySchedule.allCases, id: \.self) { period in
                        Toggle(isOn: Binding(
                            get: { inbox.enabled.contains(period) },
                            set: { toggle(period, enabled: $0) }
                        )) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(period.title)
                                Text(period.label + " TSİ")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .disabled(requestingPermission)
                    }
                    if authorization == .denied {
                        Button("iPhone bildirim ayarlarını aç") {
                            if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                        }
                    }
                } header: {
                    Text("Otomatik hava özetleri")
                } footer: {
                    Text(notificationNote)
                }

                Section {
                    Toggle("Yağış yaklaşıyor uyarısı", isOn: Binding(
                        get: { inbox.alertPrefs.rainAlert },
                        set: { value in toggleAlert { $0.rainAlert = value } }
                    ))
                    Toggle("Gece ayazı ve ani soğuma", isOn: Binding(
                        get: { inbox.alertPrefs.coldAlert },
                        set: { value in toggleAlert { $0.coldAlert = value } }
                    ))
                    Toggle("Kuvvetli rüzgâr uyarısı", isOn: Binding(
                        get: { inbox.alertPrefs.windAlert },
                        set: { value in toggleAlert { $0.windAlert = value } }
                    ))
                    Toggle("Sessiz saatler (23.00 – 07.00)", isOn: Binding(
                        get: { inbox.alertPrefs.quietHours },
                        set: { value in inbox.updateAlertPrefs { $0.quietHours = value } }
                    ))
                } header: {
                    Text("Akıllı Menteşe Uyarıları")
                } footer: {
                    Text("Cloudflare Worker her saat başı Menteşe için yaklaşan yağış, kırağı (≤ 2 °C), ani soğuma ve sert rüzgâr koşullarını izler. Yalnızca şiddetli uyarılar sessiz saatlerde iletilir.")
                }

                Section("Tahmin Motoru") {
                    LabeledContent("Konum", value: "Menteşe, Muğla")
                    LabeledContent("Koordinat", value: "37.2153°K, 28.3636°D")
                    LabeledContent("Kaynaklar", value: "Poseidon, ECMWF, ICON, MGM, MET No, ARPEGE, GFS, Foreca")
                }
            }
            .navigationTitle("Ayarlar")
            .navigationBarTitleDisplayMode(.inline)
            .confirmationDialog("Claude API anahtarı silinsin mi?", isPresented: $confirmingClaudeRemoval, titleVisibility: .visible) {
                Button("Anahtarı sil", role: .destructive) {
                    do {
                        try credential.removeClaude()
                        resetEditors()
                    } catch {
                        self.error = error.localizedDescription
                    }
                }
            }
            .confirmationDialog("Gemini API anahtarı silinsin mi?", isPresented: $confirmingGeminiRemoval, titleVisibility: .visible) {
                Button("Anahtarı sil", role: .destructive) {
                    do {
                        try credential.removeGemini()
                        resetEditors()
                    } catch {
                        self.error = error.localizedDescription
                    }
                }
            }
            .onDisappear { resetEditors() }
            .task(id: scenePhase) {
                if scenePhase == .active {
                    authorization = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
                }
            }
        }
    }

    private var notificationNote: String {
        if authorization == .denied {
            return "iPhone’da bildirim izni kapalı. Hazırlanan özetleri Bildirimler sekmesinde görebilirsiniz."
        }
        return "Aktif seçili motorla (veya anahtar yoksa ücretsiz Cihaz İçi Sentez ile) belirtilen saatten sonra hazırlanır."
    }

    private func toggle(_ period: SummarySchedule, enabled: Bool) {
        guard enabled, authorization == .notDetermined else {
            inbox.set(period, enabled: enabled)
            return
        }
        requestingPermission = true
        Task {
            defer { requestingPermission = false }
            let center = UNUserNotificationCenter.current()
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
            authorization = await center.notificationSettings().authorizationStatus
            inbox.set(period, enabled: true)
        }
    }

    private func toggleAlert(_ mutate: @escaping (inout CloudNotificationPrefs) -> Void) {
        guard authorization == .notDetermined else {
            inbox.updateAlertPrefs(mutate)
            return
        }
        requestingPermission = true
        Task {
            defer { requestingPermission = false }
            let center = UNUserNotificationCenter.current()
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
            authorization = await center.notificationSettings().authorizationStatus
            inbox.updateAlertPrefs(mutate)
        }
    }

    private func saveClaude() {
        guard !trimmedClaude.isEmpty else { return }
        do {
            try credential.saveClaude(trimmedClaude)
            providerRaw = AIProviderChoice.claude.rawValue
            resetEditors()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func saveGemini() {
        guard !trimmedGemini.isEmpty else { return }
        do {
            try credential.saveGemini(trimmedGemini)
            providerRaw = AIProviderChoice.gemini.rawValue
            resetEditors()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func resetEditors() {
        claudeDraft = ""
        geminiDraft = ""
        editingClaude = false
        editingGemini = false
        error = nil
    }
}
