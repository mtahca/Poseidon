# Muğla Poseidon

Muğla'nın Menteşe ilçesi için hava durumu uygulaması. `main` dalında iPhone uygulaması, iOS widget'ı, Apple Watch uygulaması ve Cloudflare Worker bulunur. Android, Glance widget ve Wear OS kodu [`android` dalında](https://github.com/mtahca/Poseidon/tree/android) yer alır.

## Yeni Mac'te başlama

```bash
git clone https://github.com/mtahca/Poseidon.git
cd Poseidon
open Poseidon.xcodeproj
```

Son TestFlight arşivi Xcode 27.3 ile derlendi. Xcode'da `Poseidon` şemasını ve bir iPhone simülatörünü seçip çalıştır. Projenin alt sürüm sınırları iOS 17 ve watchOS 10. Apple Watch için `PoseidonWatch`, widget için `PoseidonWidget` şemaları da bulunur.

Cihaza veya TestFlight'a derleme göndermek için Xcode'da mevcut Apple Developer ekibiyle oturum aç. Uygulamanın bundle kimliği `dev.mugla.poseidon`. İmzalama sırasında widget'ın App Group ayarını ve iOS uygulamasının push yetkisini koru. App Store Connect'teki uygulama **Muğla Poseidon**, dahili test grubu **Menteşe**. Bir sonraki yüklemede iOS, widget ve Watch hedeflerindeki derleme numaralarını birlikte artır.

## Uygulamanın bölümleri

| Bölüm | İlgili kod ve davranış |
| --- | --- |
| Tahmin | `Dashboard`, `Forecast`, `MultiSourceFeed` ve `ConsensusEngine`. Seçilen gün, saatlik şerit, haftalık tahmin, güneş ve ay kartları. |
| Harita | `RainMap`. Poseidon yağış katmanı, tahminde seçilen zamana açılabilir. |
| Kaynaklar ve arşiv | `ComparisonFeed`, `ComparisonView` ve `WeatherArchive`. MGM ve diğer modellerle karşılaştırma, 30 günlük cihaz içi arşiv ve kaydedilen tahminler. Açık kişisel istasyon verisi ayrı değerlendirilir. |
| AI Sentez | `ClaudeBriefView`, `WeatherBrief` ve `WeatherSettings`. Bulut AI, cihaz içi sentez ve kişisel anahtarla Claude veya Gemini. Kişisel anahtarlar cihazın Keychain'inde tutulur. Gerekirse Ayarlar'dan yeniden girilir. |
| Bildirimler | `SummaryInbox` ve `InboxView`. Tek tek silme, onayla tümünü silme ve cihaz içi geçmiş. Yerel üretimin saati iOS'un arka plan çalıştırma kararına bağlı. |
| Widget ve Apple Watch | `PoseidonWidget`, `PoseidonWatch` ve `WatchSyncManager`. |

Cloudflare Worker, bulut özetini ve APNs uyarılarını işletir. Yapılandırması `CloudflareWorker/wrangler.jsonc` dosyasında. Türkiye saatiyle günlük özet 09.00, haftalık özet pazar 20.00 için tanımlı. Worker üzerinde çalışmak için mevcut Cloudflare hesabına erişim gerekir. API anahtarları ve APNs özel anahtarı Cloudflare Secrets'ta yönetilir. Yerel Apple imzalama sertifikaları da Git deposunun dışında tutulur.

## TestFlight 1.0 (8)

TestFlight'a gönderilen kaynak için `testflight-1.0-8` etiketine bak. Bu derleme Bildirimler'e **Tümünü Sil** seçeneğini ekledi, eski bildirim arşivlerinin okunmasını ve ilgili Bildirim Merkezi kayıtlarının silinmesini düzeltti. Silme onayı, vazgeçme ve yeniden açılışta boş listenin korunması iPhone simülatöründe test edildi.
