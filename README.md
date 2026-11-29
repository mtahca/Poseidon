# Poseidon — Menteşe Hava Durumu (Android, Widget & Wear OS)

Muğla / Menteşe için çoklu kaynak (Poseidon HCMR, ECMWF IFS, DWD ICON, MGM, MET Norway, Météo-France ARPEGE, NOAA GFS, Foreca) konsensüs hava durumu uygulamasının **Android (Jetpack Compose)**, **Ana Ekran Widget (Jetpack Glance)** ve **Wear OS (Compose + Tile)** sürümüdür.

> iOS, iOS Widget ve Apple Watch sürümleri `main` branch'inde yer alır.

## Modüller

- **`:core`** — Paylaşılan veri modelleri, 8 kaynaklı eşzamanlı veri çekme (`MultiSourceFeed`), 30 günlük doğruluk puanlamalı ağırlıklı sentez motoru (`ConsensusEngine`), çevrimdışı NOAA/Meeus astronomi hesaplayıcısı (`LocalAstronomy`), Cloudflare Worker bulut servisi (`CloudWeatherService`), Cihaz İçi / Bulut AI / Gemini / Claude sentez motoru (`AIWeatherEngine`) ve Android Keystore AES-GCM güvenli anahtar deposu.
- **`:app`** — Material 3 + Jetpack Compose Android telefon/tablet/katlanabilir uygulama:
  - **Tahmin**: Menteşe silüetli dinamik Hero kartı, saatlik renkli eğri + gün doğumu/batımı işaretleri, 10 günlük model dağılımlı tahmin, güneş yayı, ay evresi, rüzgâr yön okları, UV, nem/çiy noktası, yağış, 36 çizgili basınç göstergesi, bulutluluk, hissedilen sıcaklık, görüş ve Avrupa AQI.
  - **Harita**: API anahtarı gerektirmeyen native OSM + RainViewer canlı yağış radarı (9 Muğla ilçesi canlı sıcaklık pinleri + oynatma çubuğu) ve Poseidon HCMR harita katmanları.
  - **AI Sentez**: Ücretsiz Bulut AI, çevrimdışı Cihaz İçi Sentez, kendi anahtarınızla Google Gemini veya Anthropic Claude desteği.
  - **Bildirimler & WorkManager**: Günlük/haftalık özetler, Cloudflare Worker yağış/ayaz/rüzgâr uyarıları ve sessiz saatler (23.00–07.00 TSİ).
  - **Ana Ekran Widget'ı (Jetpack Glance)**: Küçük (2×2), Orta (4×2 — 6 saatlik şerit) ve Büyük (4×4 — özet + saatlik + 4 günlük görünüm).
  - **Wear OS Senkronizasyonu**: Wearable Data Layer (`/poseidon/consensus`) üzerinden saate anlık konsensüs ve AI başlık aktarımı.
- **`:wear`** — Wear OS uygulaması (3 sayfalı dikey `VerticalPager`: Hero, Saatlik, 7 Gün + Detaylar), bağımsız Poseidon/Open-Meteo yenileme, telefon senkronizasyonu (`WearDataListenerService`) ve **Wear OS Tile** (`PoseidonTileService`).
- **`CloudflareWorker/`** — Paylaşımlı Bulut AI sentezi ve saatlik akıllı uyarı Worker kodu.

## Derleme ve Test

JDK 17 ve Android SDK 36 kurulu ortamda:

```bash
# Birim testleri (Core)
./gradlew :core:testDebugUnitTest

# Android Telefon + Widget APK
./gradlew :app:assembleDebug

# Wear OS + Tile APK
./gradlew :wear:assembleDebug
```
