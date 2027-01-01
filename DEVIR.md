# Muğla Poseidon proje devri

## Yeni Mac'te depoyu aç

Terminal'de aşağıdaki komutu çalıştır. Ardından Codex'te `~/Documents/Codex/Poseidon` klasörünü yeni proje olarak aç.

```bash
mkdir -p "$HOME/Documents/Codex" && git clone https://github.com/mtahca/Poseidon.git "$HOME/Documents/Codex/Poseidon" && open "$HOME/Documents/Codex/Poseidon/Poseidon.xcodeproj"
```

Depoyu daha önce klonladıysan Codex'te mevcut klasörü seç.

## Yeni Codex sohbetine yapıştır

```text
Muğla Poseidon projesine bu Mac'ten devam ediyoruz. Depo https://github.com/mtahca/Poseidon, iOS dalı main. Önce DEVIR.md ve README.md dosyalarını oku. Çalışma klasörünü, Git durumunu ve Xcode erişimini kontrol et. Son doğrulanan TestFlight derlemesi 1.0 (8), kaynak etiketi testflight-1.0-8. Simülatörde Poseidon şemasının derlenebildiğini doğrula ve geliştirmeye nereden devam edeceğimizi kısaca özetle.
```

## Kaldığımız yer

- Muğla'nın Menteşe ilçesini temel alan iOS uygulaması, widget, Apple Watch ve Cloudflare Worker `main` dalında. Android, Glance ve Wear OS `android` dalında. Sıcaklık ve yağış, kaynak karşılaştırmasındaki ana ölçütler.
- TestFlight 1.0 (8) kaynakları [`testflight-1.0-8`](https://github.com/mtahca/Poseidon/tree/testflight-1.0-8) etiketiyle sabit. Bu derlemede Bildirimler → Tümünü Sil eklendi ve eski bildirim arşivlerinin okunması düzeltildi. Son kontrolde yapı Menteşe dahili test grubundaydı.
- Tahmin, harita, AI Sentez, bildirimler ve 30 günlük arşivin kod haritası [README.md](README.md#uygulamanın-bölümleri) dosyasında.
- Yedi uygulama önizlemesi `Onizlemeler/` klasöründe. On ek tasarım referansı, aynı Apple hesabının iCloud Drive kökündeki `Poseidon-tasarim-referanslari.zip` dosyasında. ZIP'in yüklenmesi doğrulandı.

## TestFlight'a yeni derleme gönderme

1. Xcode → Settings → Apple Accounts üzerinden mevcut Apple Developer hesabına giriş yap. Kullanılan Xcode sürümü 27.3, ekip `WR23Z8D3R9` ve iOS bundle kimliği `dev.mugla.poseidon`.
2. Signing & Capabilities altında `Poseidon`, `PoseidonWidget` ve `PoseidonWatch` için aynı ekibi ve otomatik imzalamayı kontrol et. Bu projede dağıtım için Apple'ın bulut imzalama akışı kullanılabilir. Yeni Mac'teki ilk imzalı arşiv, hesap erişimini doğrulayacak.
3. App Store Connect'te mevcut derleme numaralarını kontrol et. iOS, widget ve Watch hedefleri için kullanılmamış aynı numarayı seç.
4. `Poseidon` şemasını seçip **Product → Archive** ile arşiv al. Organizer'da **Distribute App → App Store Connect** ile mevcut **Muğla Poseidon** kaydına yükle. Apple'ın işlemesi tamamlanınca Menteşe grubunda derlemenin **Testing** durumuna geçtiğini kontrol et.

Apple `.p8` anahtarı ayrı olarak yedeklendi. Cloudflare Worker'ın sunucu anahtarları Cloudflare Secrets'ta, kullanıcının Claude ve Gemini anahtarları ise iPhone'un Keychain'inde yönetilir. Yeni Mac'te Worker'ı değiştirmek gerekirse mevcut Cloudflare hesabıyla çalış.
