# Meridyen – Mimari

## 1. Sistem sınırları

```mermaid
flowchart LR
    subgraph Cane["Baston – ESP32-S3"]
        US[HC-SR04] --> F[Filtre + yerel engel algılama]
        IMU[MPU6050] --> F
        F --> VIB[Titreşim motorları]
    end
    subgraph Phone["Android – Meridyen"]
        BLE[BLE GATT Client]
        CAM[CameraX + LiteRT]
        FUS[Sensor Fusion] --> DEC[Decision Engine] --> OUT[TTS / UI]
        BLE --> FUS
        CAM --> FUS
    end
    F -- BLE bildirim --> BLE
```

**Temel ilke:** Kritik engel algılama ve titreşim ESP32 üzerinde, telefondan bağımsız çalışır.
Uygulamanın kapanması, BLE kopması veya internet kesintisi bu işlevi etkilemez.

## 2. Katmanlar (Clean Architecture + MVVM)

```mermaid
flowchart TB
    P["presentation (Compose, ViewModel, UiState)"] --> D["domain (model, repository arayüzleri, usecase)"]
    DA["data (repository uygulamaları, BLE/kamera/konum kaynakları)"] --> D
    DI["di (Hilt modülleri)"] --> DA
    E["engine (fusion, decision, tracking) – Aşama 5"] --> D
```

| Katman | Paket | Kural |
|---|---|---|
| Domain | `domain/` | Saf Kotlin. Android API'si **yok**. |
| Data | `data/` | Domain arayüzlerini uygular; donanım API'leri yalnızca burada. |
| Presentation | `presentation/` | UI yalnızca `UiState` okur, `Action` gönderir. Donanım API'si çağırmaz. |
| DI | `di/` | Uygulama seçimi tek noktada (`AppBindingsModule`). |
| Core | `core/` | Ortak soyutlamalar (`TimeProvider`, `IdGenerator`). |

Paketler ihtiyaç doğdukça oluşturulur; boş yer tutucu dosya üretilmez.

## 3. Aşama 1 bileşenleri

| Bileşen | Sorumluluk |
|---|---|
| `ModuleState` | Modül durumu: `NotImplemented(stage)`, `Inactive`, `InProgress`, `Active`, `Error`. |
| `AppStatus`, `WalkSessionState`, `WalkSession` | Uygulama durum özeti ve oturum modeli. |
| `CoreModels.kt` | `DetectedObject`, `CaneSensorData`, `LocationData`, `Warning` (sonraki aşamalar için). |
| `SystemStatusRepository` / `StageOneSystemStatusRepository` | Aşama 1'de tüm modülleri dürüstçe *henüz geliştirilmedi* olarak yayınlar. |
| `WalkSessionRepository` / `PrototypeWalkSessionRepository` | Bellek içi **prototip** oturum; `isPrototype = true`. Donanım başlatmaz. |
| `ObserveAppStatusUseCase`, `Start/StopWalkSessionUseCase` | Durum birleştirme; idempotent başlat/durdur. |
| `HomeViewModel` + `HomeUiState` + `HomeAction` | Tek yönlü veri akışı (UDF). |
| `HomeScreen`, `StatusCard`, `LargeActionButton` | Erişilebilir ana ekran bileşenleri. |
| `SmartCaneNavHost` | Rotalar; geliştirilmemiş ekranlar `NotYetAvailableScreen`'e gider. |

## 4. Veri akışı

```text
Repository (StateFlow) ─► UseCase (combine) ─► ViewModel.stateIn(WhileSubscribed 5s)
      ▲                                                │
      └──────── UseCase ◄── onAction(HomeAction) ◄── Compose UI (collectAsStateWithLifecycle)
```

`WhileSubscribed(5_000)`: ekran arka plandayken upstream akışlar durur (pil), konfigürasyon
değişikliklerinde yeniden başlamaz.

## 5. Dürüstlük kuralları (kodda zorunlu)

- `ModuleState.Active` yalnızca doğrulanmış gerçek bağlantıda yayınlanır. Aşama 1'de hiç yayınlanmaz
  (birim testi: `stage one never reports hardware as connected`).
- Model dosyası yoksa sahte algılama üretilmez; BLE UUID'leri kesinleşmeden placeholder kalır.
- Prototip oturum UI'da açıkça "Prototip" olarak etiketlenir ve uyarı bandı gösterilir.

## 6. Sonraki aşamalarda genişleme noktaları

| Aşama | Değişecek bağlama | Yeni paketler |
|---|---|---|
| 2 | `SystemStatusRepository.caneState` → `BleRepository` | `data/bluetooth`, `presentation/cane`, `BLE_PROTOCOL.md` |
| 3 | `cameraState` → `CameraRepository` | `data/camera`, `presentation/detection` |
| 4 | `aiState` → `ModelManager` | `data/ai` (`ObjectDetectionEngine` soyutlaması) |
| 5 | — | `engine/fusion`, `engine/decision` |
| 6 | `gpsState`, `speechState` | `data/location`, `data/speech` |
| 7 | `WalkSessionRepository` → servis tabanlı | `service/WalkSessionService` |

## 7. İzin politikası

Aşama 1 hiçbir tehlikeli izin istemez. İzinler ilgili aşamada, **ihtiyaç anında** eklenir
(BLE: `BLUETOOTH_SCAN/CONNECT`, kamera, konum, mikrofon, foreground service türleri).
`allowBackup=false` — kişisel veri yedeklenmez.

## 8. Harita ve navigasyon prototipi (kısmi)

- `SavedRoute` platform bağımsız rota kaydını; `GeoPoint` ve `RouteWaypoint` koordinat/ara noktaları taşır. Mesafe ve süre alanları yoktur; motor hesaplamadığı değerleri UI göstermez.
- `SavedRouteRepository` arayüzü `JsonSavedRouteRepository` ile uygulamanın özel alanındaki `AtomicFile` kullanılarak saklanır. Yazma/okuma `Dispatchers.IO` ve `Mutex` ile yürütülür. Bozuk kayıt sessizce boş listeye çevrilmez ve üzerine yazılmaz.
- `LocationTrackingManager`, kullanıcı izninden sonra GPS sağlayıcısını 5 saniye / 5 metre aralığında dinler. Son bilinen konum güncel fix olarak sunulmaz; harita ekranı ayrılınca güncellemeler durdurulur.
- `NavigationVoiceCommandParser`, Türkçe tanıma metnini bir komut niyetine dönüştürür. Ses tanıma yalnızca kullanıcı eylemiyle sistem `RecognizerIntent` üzerinden başlar; sürekli dinleme yoktur. `NavigationVoiceManager` Türkçe TTS kullanılabilirliğini bildirir ve kapatılabilir.
- Bu projede çevrimdışı harita paketi, yol ağı, rota motoru, geocoder veya POI veri kümesi bulunmuyor. Bu nedenle rota başlatma, yön/mesafe/ETA, yeniden rota hesaplama, tarihî yapı tetikleme, harita paketi yükleme/güncelleme ve çevrimdışı harita gösterimi henüz desteklenmiyor.
- Bu eklemeler ESP32-S3 sensör/engel güvenlik döngüsüne bağlanmaz ve ona müdahale etmez.
