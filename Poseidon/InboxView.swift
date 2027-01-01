import SwiftUI

struct InboxView: View {
    @ObservedObject var inbox: SummaryInbox
    @Binding var openedSummary: SummaryMessage?
    let openSettings: () -> Void
    @State private var showingClearConfirmation = false

    var body: some View {
        NavigationStack {
            Group {
                if inbox.messages.isEmpty {
                    ContentUnavailableView {
                        Label("Henüz bildirim yok", systemImage: "bell")
                    } description: {
                        Text("Günlük ve haftalık hava özetleri hazırlandığında burada görünür.")
                    } actions: {
                        Button("Bildirim ayarları", action: openSettings).buttonStyle(.bordered)
                    }
                } else {
                    List(inbox.messages) { message in
                        Button { openedSummary = message } label: {
                            Label {
                                VStack(alignment: .leading, spacing: 5) {
                                    Text(message.displayTitle).font(.headline)
                                    Text(stamp(message.created)).font(.caption).foregroundStyle(.secondary)
                                    Text(message.text).font(.subheadline).lineLimit(2)
                                }
                            } icon: {
                                Image(systemName: message.displayIcon).foregroundStyle(WeatherStyle.accent)
                            }
                            .foregroundStyle(WeatherStyle.ink)
                        }
                        .swipeActions {
                            Button("Sil", systemImage: "trash", role: .destructive) { inbox.remove(message) }
                        }
                        .accessibilityAction(named: Text("Sil")) { inbox.remove(message) }
                    }
                }
            }
            .navigationTitle("Bildirimler")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !inbox.messages.isEmpty {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Tümünü Sil", systemImage: "trash") {
                            showingClearConfirmation = true
                        }
                    }
                }
            }
            .alert("Tüm bildirimler silinsin mi?", isPresented: $showingClearConfirmation) {
                Button("Tümünü Sil", role: .destructive) {
                    openedSummary = nil
                    inbox.removeAll()
                }
                Button("Vazgeç", role: .cancel) {}
            } message: {
                Text("Bildirim geçmişi bu cihazdan silinecek.")
            }
            .navigationDestination(item: $openedSummary) { message in
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        WeatherStyle.heading(message.displayTitle, icon: message.displayIcon)
                        Text(stamp(message.created)).font(.caption).foregroundStyle(.secondary)
                        Text(message.text)
                        Text(message.sources.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    .weatherCard()
                    .padding(16)
                    .frame(maxWidth: 700)
                    .frame(maxWidth: .infinity)
                }
                .background(WeatherStyle.background)
                .navigationTitle(message.displayTitle)
                .navigationBarTitleDisplayMode(.inline)
            }
        }
    }

    private func stamp(_ date: Date) -> String {
        ComparisonFeed.format(date, "d MMMM EEEE · HH.mm") + " TSİ"
    }
}
