# Muğla Poseidon geliştirme notları

## Bu Mac’te devam

1 Ocak 2027 tarihinde devir tamamlandı. Çalışma klasörü `~/Documents/Codex/Poseidon`, depo [mtahca/Poseidon](https://github.com/mtahca/Poseidon), iOS dalı `main`. Mevcut klasörde `open Poseidon.xcodeproj` komutuyla projeyi aç.

Xcode 27.3 ile iPhone 18 Pro (iOS 27.3) simülatör derlemesi, imzalı arşiv ve TestFlight yüklemesi başarılı oldu. **1.0 (9)** Menteşe dahili test grubunda Testing durumuna geçti. Kullanıcı iPhone’da güncellemeyi doğruladı. Arşiv ve dSYM dosyaları bu Mac’te `~/Library/Developer/Xcode/Archives/2027-01-01/Poseidon 1.0 (9).xcarchive` içinde.

## Kaldığımız yer

- Muğla'nın Menteşe ilçesini temel alan iOS uygulaması, widget, Apple Watch ve Cloudflare Worker `main` dalında. Android, Glance ve Wear OS `android` dalında. Sıcaklık ve yağış, kaynak karşılaştırmasındaki ana ölçütler.
- [testflight-1.0-9](https://github.com/mtahca/Poseidon/tree/testflight-1.0-9) sürümünde 1.0 (8) üzerine yalnızca iOS, widget ve Watch derleme numaraları artırıldı. Bildirimlerde Tümünü Sil ve eski arşiv düzeltmeleri 1.0 (8) ile geldi.
- Tahmin, harita, AI Sentez, bildirimler ve 30 günlük arşivin kod haritası [README.md](README.md#uygulamanın-bölümleri) dosyasında.
- Yedi uygulama önizlemesi `Onizlemeler/` klasöründe. On ek tasarım referansı, aynı Apple hesabının iCloud Drive kökündeki `Poseidon-tasarim-referanslari.zip` dosyasında. ZIP'in yüklenmesi doğrulandı.

## TestFlight'a yeni derleme gönderme

1. Xcode → Settings → Apple Accounts üzerinden mevcut Apple Developer hesabının oturumunu kontrol et. Kullanılan Xcode sürümü 27.3, ekip `WR23Z8D3R9` ve iOS bundle kimliği `dev.mugla.poseidon`.
2. Signing & Capabilities altında `Poseidon`, `PoseidonWidget` ve `PoseidonWatch` için aynı ekibi ve otomatik imzalamayı kontrol et. Bu projede dağıtım için Apple'ın bulut imzalama akışı kullanılabilir.
3. App Store Connect'te mevcut derleme numaralarını kontrol et. iOS, widget ve Watch hedefleri için kullanılmamış aynı numarayı seç. Sıradaki aday 10.
4. `Poseidon` şemasını seçip **Product → Archive** ile arşiv al. Organizer'da **Distribute App → App Store Connect** ile mevcut **Muğla Poseidon** kaydına yükle. Apple'ın işlemesi tamamlanınca Menteşe grubunda derlemenin **Testing** durumuna geçtiğini kontrol et.

Apple `.p8` anahtarı ayrı olarak yedeklendi. Cloudflare Worker'ın sunucu anahtarları Cloudflare Secrets'ta, kullanıcının Claude ve Gemini anahtarları ise iPhone'un Keychain'inde yönetilir. Yeni Mac'te Worker'ı değiştirmek gerekirse mevcut Cloudflare hesabıyla çalış.
