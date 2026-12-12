# Meridyen Android devir dokümanı

**Devir tarihi** 12 Aralık 2026  
**Güncel kaynak** `C:\dev\Meridyen`  
**Uygulama** `com.smartcane.app` · `0.1.0-stage1` · debug · `arm64-v8a` / `x86_64`

Bu devir, Android uygulamasının kaynak dizinini, doğrulanmış debug APK'yı, test kanıtını ve fiziksel telefon kabul işlerini kapsar. Masaüstündeki OneDrive kopyası daha eski Stage 1 durumunu yansıtır. Bu dizinde bir Git deposu tespit edilmedi. Kaynak devri için `C:\dev\Meridyen` esas alınmalı. README ve ARCHITECTURE içindeki Stage 1 açıklamaları tarihsel bağlam sağlar.

## Teslim edilen durum

| Alan | Uygulamadaki davranış ve doğrulama |
| --- | --- |
| Kamera | İzin verildiğinde CameraX arka kamerayı açar. Ana Sayfa önizlemeyi gösterir. ImageAnalysis son kareyi işler ve sekmeler arasında sürer. Uygulama arka plana geçince kamera serbest bırakılır. API 35 emülatöründe doğrulandı. |
| Görüntü işleme | Paketli YOLOv8n ONNX modeli (`best.pt`, 416×416) Android CPU üzerinde çalışır ve çöp kutusu, masa, sandalye tanır. Etiketler eğitim `data.yaml` dosyasından doğrulandı; nesne ve yön duyurusu açıktır, metre cinsinden kamera mesafesi üretilmez. Duyuru için nesne art arda iki karede görülmelidir. Çıktı emülatörde Python referansıyla eşleşti. Redmi Note 11 Pro'da gerçek kamerayla denendi: kare başına medyan 180–300 ms (XNNPACK, 4 iş parçacığı), saniyede en çok 2,5 analiz. Aynı tür nesne 20 saniyeden, herhangi bir nesne duyurusu 10 saniyeden sık yinelenmez. |
| Sesli asistan | İzin verildiğinde ön planda Türkçe tanıma oturumları otomatik başlar. Uygulama yerel Türkçeyi önce dener. Çevrimiçi tanıma, Ayarlar'daki açık izinle devreye girer ve internet gerektirir. Emülatörde komut metninden yanıta giden yol doğrulandı. Gerçek mikrofondan Türkçe tanıma fiziksel kabul çalışmasıdır. Yer adından sonra “git” demek rotayı başlatır; GPS zayıfsa konum gelince başlar. “Kayıtlı rotalarımı oku”, “birinciyi başlat”, “rotayı kaydet” ve “… rotasını başlat” desteklenir. Aynı adlı yerler uzaklıklarıyla sorulur. Redmi Note 11 Pro'da gerçek sesle hedef seçme ve rota oluşturma doğrulandı. |
| Altyazı ve TTS | Alt menünün üstündeki ortak alan son açıklamayı sekmeler arasında korur. Görünürlük, otomatik ses, hız ve ayrıntı tercihleri kalıcıdır. Tek Android TTS motoru ve ortak öncelik kuyruğu kullanılır. Mikrofona giden duraklatma ve yeniden başlatma bağlantısı emülatörde bir oynatma sinyaliyle sınandı. |
| Harita | Paketli Erzurum v4 yaya ağı, yer arama, GPS destekli rota, kayıtlı rotalar ve tarihî yer anlatımları mevcut. Çevrimdışı harita araması, rota motoru ve rota kaydının kalıcılığı emülatörde doğrulandı. Rota ve çevre yanıtları güncel GPS konumu ile paket kapsamına bağlıdır. |
| Donanım | ESP32-S3 baston BLE istemcisi bağlandı: mesafe, IMU, durum, düşme uyarısı, baston sesi, OLED dönüş bilgisi, otomatik yeniden bağlanma ve sesli komutlar. Uyarılar ortak öncelik kuyruğunu kullanır. Uygulama arka plana geçince bağlantı bırakılır; baston buzzer'ı telefondan bağımsız çalışır. Gerçek modülün BLE sözleşmesi Windows'tan doğrulandı: 10 saniyede 100 mesafe ve 100 IMU paketi, kayıpsız; bip, OLED, sessize alma ve eşik komutları kabul edildi. Redmi Note 11 Pro (2201116TG, Android 13) ile gerçek modülde doğrulandı: bağlantı, canlı mesafe, yakın engel ve düşme uyarısı metinleri, düşme sıfırlama, sessize alma komutu, arka plandan dönünce ve kart yeniden başlayınca otomatik bağlanma. Testte kart gerçekten düştü ve düşme uyarısı doğru çalıştı (kullanıcı onayı). Açık işler: normal yürüyüşte düşme yanlış alarmı olup olmadığı, uzun süreli kullanım, ekran kilidi, navigasyon sırasında OLED metni. Windows'ta ilk oturumdan sonra GATT'ın yanıt vermediği durum telefonda görülmedi. Android prototipi, bastonun kritik engel işlevi için kabul edilmiş bir güvenlik bileşeni değildir. |

## İlk derleme ve çalıştırma

JDK 17, Android SDK Platform 35, Build Tools 35.0.0 ve ADB kullanın. Emülatör testi için API 35 x86_64 sistem görüntüsü uygundur. Android Studio'nun `local.properties` içinde bu bilgisayara ait `sdk.dir` değerini oluşturmasına izin verin. Windows'ta ASCII bir proje yolu tercih edin. Gradle 8.11.1 wrapper, AGP 8.7.3, Kotlin 2.0.21, Hilt 2.52, CameraX 1.5.3 ve ONNX Runtime 1.32.0 sürümleri proje tarafından tanımlanıyor.

```powershell
Set-Location -LiteralPath 'C:\dev\Meridyen'
java -version
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
adb devices
.\gradlew.bat connectedDebugAndroidTest
```

İlk derleme bağımlılıkları indirmek için ağ erişimi isteyebilir. Son doğrulama, bağımlılıklar önbellekteyken aşağıdaki komutla yapıldı. Gradle/Windows dosya kilidi veya artımlı KSP/Kotlin derleme sorunu görülürse aynı komutla yeniden deneyin.

```powershell
.\gradlew.bat --offline --no-daemon --max-workers=1 '-Pkotlin.incremental=false' '-Pksp.incremental=false' testDebugUnitTest assembleDebug connectedDebugAndroidTest
```

Debug APK, `app\build\outputs\apk\debug\app-debug.apk` yolunda. Bir test telefonunda kurmak için aşağıdaki komutu proje kökünden çalıştırın. Android, kamera ve mikrofon izinlerini ilk açılışta ister. GPS izni konum veya rota gerektiğinde istenir.

```powershell
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

## Kaynak haritası

Aksi belirtilmedikçe kaynak yolu `app/src/main/java/com/smartcane/app/` altında.

| Akış | Başlangıç noktası |
| --- | --- |
| Uygulama yaşam döngüsü ve izinler | `MainActivity.kt` kamera, mikrofon, konum isteği ve komut yürütmeyi bağlar. Arka plana geçişte kamera ve mikrofon oturumları kapanır. |
| Kamera ve YOLOv8n | `data/camera/CameraXSession.kt` → `presentation/detection/DetectionViewModel.kt` → `data/detection/YoloOnnxRuntime.kt`. Eşikler ve etiketler `DemoModelConfig.kt` içinde. Önizleme ayrıldığında CameraX analiz oturumu korunur. |
| Tanıma ve komutlar | `data/speech/ForegroundSpeechRecognizer.kt` ve `ListeningPolicy.kt` oturumları yönetir. `domain/usecase/VoiceCommandRouter.kt` niyetleri, `DetectionVoiceResponse.kt` kamera yanıtlarını oluşturur. |
| Altyazı, ses ve öncelik | `data/caption/GlobalCaptionManager.kt`, `CaptionSpeech.kt`, `presentation/components/GlobalCaptionBar.kt` ve `data/navigation/NavigationVoiceManager.kt`. Öncelik sırası ve kuyruk, `app/src/main/java/com/akillibaston/domain/nav/FeedbackArbiter.kt` içinde. |
| Baston (BLE) | `data/ble/SmartCaneBleClient.kt` bağlantıyı, `SmartCaneProtocol.kt` paketleri yönetir. `domain/ble/SmartCaneAlertPolicy.kt` uyarı sıklığını, `di/SmartCaneBleModule.kt` öncelik eşlemesini belirler. Arayüz `presentation/ble/SmartCaneStatusCard.kt`, kart yazılımı `firmware/esp32_meridyen_ble/` altında. |
| GPS, rota ve tarihî yerler | `data/location/LocationTrackingManager.kt`, `data/navigation/OfflineCityRepository.kt`, `presentation/navigation/MapViewModel.kt`. Rota oturumunun çekirdeği `app/src/main/java/com/akillibaston/feature/navigation/NavigationSessionController.kt` altında. |

Paketlenen varlıklar `app/src/main/assets/models/meridyen_yolov8n.onnx` ve `app/src/main/assets/city-packs/erzurum-v4.zip`. ONNX dışa aktarma notları `model_export/yolov8n/export_report.md` içinde. Kayıtlı rotalar uygulamanın özel depolamasındaki `saved-routes-v1.json` dosyasında tutulur. Asistan ve altyazı tercihleri sırasıyla `voice-assistant` ve `caption-settings` adlı SharedPreferences kayıtlarında tutulur. Uygulama ses kaydı saklamaz. Çevrimiçi tanımaya izin verilirse Android tanıma sağlayıcısı sesi işleyebilir.

## Doğrulama kanıtı

| Görev | Sonuç |
| --- | --- |
| `testDebugUnitTest` | 60 geçti, 0 hata, 0 atlama. |
| `connectedDebugAndroidTest` | `SmartCane_Pixel_API35` üzerinde 19 test, son çökme düzeltmesinden önceki sürümde geçti. Son sürümde koşu yarıda kaldı; tamamlanan testlerde hata yok. |
| `assembleDebug` | Başarılı. APK boyutu 121.089.711 bayt. |

- [Birim test raporu](app/build/reports/tests/testDebugUnitTest/index.html)
- [Emülatör test raporu](app/build/reports/androidTests/connected/debug/index.html)
- [Doğrulanmış debug APK](app/build/outputs/apk/debug/app-debug.apk)
- APK SHA-256 `7A5CDFF0992F435E098289E40CA914978F67B7DA873244AD3E60AF15E13A9CFD`
- Paketli ONNX SHA-256 `B25D263E8031C7E92EF0EF994CD8E5836389F99FD1FC076E71CF00950D3717E8`


## Fiziksel telefon kabulü

1. Temiz kurulumda kamera ve mikrofon izinlerini ayrı ayrı reddedin, sonra Android Ayarlar'dan verin. Uygulamanın açık kalmasını, doğru durum metnini, arka kamera görüntüsünü ve yeniden açılış davranışını kontrol edin.
2. Yüklü Türkçe tanıma ve TTS paketleriyle uçak modunda “Yardım et”, “Önümde ne var?” ve “Açıklamayı tekrar et” deyin. Altyazıyı, gerçek ses yanıtını, TTS sırasında mikrofonun durmasını ve yanıt sonrasında tekrar dinlemeyi kaydedin. Yerel Türkçe olmayan bir cihazda çevrimiçi tanıma seçeneğini ayrı doğrulayın.
3. Kamera ve mikrofon birlikte çalışırken sekme geçişi, ekran kilidi, arka plan ve geri dönüşü sınayın. Hoparlör açıkken uygulama yanıtının komut olarak algılanmadığını ve TalkBack açıkken aynı içeriğin iki kez okunmadığını dinleyerek doğrulayın.
4. Kontrollü bir Erzurum v4 rotasında GPS, dönüş, kalan mesafe ve tarihî yer anlatımını test edin. Yeni modelin duyurularını farklı mekânlarda masa, sandalye ve çöp kutusuyla sınayın; yanlış ve kaçan tespitleri kaydedin. 
5. Gerçek telefonda “Bastona bağlan” deyin. Mesafeyi, 15 cm altı engel uyarısını, düşme uyarısını ve sıfırlamayı, sessize almayı, OLED metnini, kartın gücünü kesip geri verince yeniden bağlanmayı ve ekran kilidinden dönüşü sınayın.

Fiziksel kabul kaydına telefon modeli, Android sürümü, tanıma sağlayıcısı, Türkçe paket durumu ve her adımın sonucunu ekleyin. Bu devir kaydı debug derlemesini kapsar.
