<p align="center"><img src="docs/logo.svg" width="160" alt="Meridyen logosu"></p>

<h1 align="center">Meridyen</h1>
<p align="center">Görme engelli bireyler için akıllı baston ve Türkçe sesli yardımcı</p>

Meridyen, ESP32-S3 tabanlı bir baston modülü ile bir Android uygulamasından oluşan prototiptir. Baston yakın engelleri ve düşmeleri algılar; uygulama kamerayla nesne tanır, sesli komutları yürütür ve çevrimdışı yaya navigasyonu sunar.

> [!WARNING]
> Bu bir prototiptir ve beyaz bastonun yerine geçmez. Görme engelli kullanıcılarla saha testi yapılmamıştır. Uygulama arka plandayken veya ekran kilitliyken telefon uyarı vermez; bastonun kendi buzzer'ı çalışmayı sürdürür.

## Özellikler

- **Akıllı baston:** BLE ile canlı mesafe, hareket ve düşme verisi; otomatik yeniden bağlanma
- **Nesne tanıma:** Cihaz üzerinde YOLOv8n ile çöp kutusu, masa ve sandalye
- **Sesli komutlar:** “Önümde ne var?”, “Çifte Minareli Medrese'ye git”, “Rotayı kaydet”, “Kayıtlı rotalarımı oku”, “Birinciyi başlat”, “Bastona bağlan”
- **Çevrimdışı harita:** Erzurum yaya ağı, yer arama, GPS destekli rota ve tarihî yer anlatımları
- **Erişilebilirlik:** Öncelik sıralı Türkçe seslendirme, ortak altyazı alanı ve TalkBack desteği

## Depo yapısı

| Klasör | İçerik |
|---|---|
| `app/` | Android uygulaması (Kotlin, Jetpack Compose, Hilt, CameraX, ONNX Runtime) |
| `firmware/esp32_meridyen_ble/` | ESP32-S3 yazılımı (Arduino, NimBLE) |
| `model_export/yolov8n/` | Eğitilmiş model, dönüştürme betikleri ve ölçüm raporu |
| `ARCHITECTURE.md` | İlk aşamanın mimari notları (tarihsel) |
| `HANDOVER.md` | Ayrıntılı durum, kaynak haritası ve fiziksel kabul listesi |

## Derleme

JDK 17 ve Android SDK Platform 35 gerekir. Android Studio ile açın veya:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

APK `app/build/outputs/apk/debug/app-debug.apk` yolunda oluşur. En az Android 8.0 gerekir.

## Donanım

| Parça | Bağlantı (GPIO) |
|---|---|
| MPU6050/6500 IMU | SDA 9, SCL 8 |
| SSD1306 OLED | SDA 4, SCL 5 |
| HC-SR04 | TRIG 10, ECHO 11 |
| Buzzer (LOW aktif) | 12 |

Arduino kütüphaneleri: NimBLE-Arduino 2.x, Adafruit GFX, Adafruit SSD1306.

## Bilinen sınırlar

- Model 189 görüntüyle eğitildi ve yalnızca üç nesneyi tanır; yeni ortamlarda başarı düşebilir.
- Yürüyüş sırasında adım adım yönlendirme, uzun süreli kullanım ve pil tüketimi kapsamlı sınanmadı.
- BLE bağlantısında eşleştirme yoktur.

## Geliştiriciler

- **Irmak Solmaz** · [@Irmak-slmz](https://github.com/Irmak-slmz)
- **İlayda Altun** · [@ilaydaaltun0712-prog](https://github.com/ilaydaaltun0712-prog)

## Lisans

Projenin kodu ve eğitilmiş modeli [GNU AGPL-3.0](LICENSE) ile lisanslanmıştır. Harita verisi ve tarihî yer özetleri aşağıda belirtilen kendi lisanslarına tabidir.

## Üçüncü taraf bileşenler

Nesne tanıma modeli [Ultralytics YOLOv8](https://github.com/ultralytics/ultralytics) (AGPL-3.0) ile eğitildi. Harita verisi © [OpenStreetMap](https://www.openstreetmap.org/copyright) katkıcıları (ODbL). Tarihî yer özetleri Türkçe Vikipedi kaynaklıdır (CC BY-SA 4.0). Kullanırken bu lisansların koşullarına uyun.
