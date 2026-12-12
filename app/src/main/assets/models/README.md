# Meridyen nesne algılama modeli

`meridyen_yolov8n.onnx`, `Meridyen_Training/runs/meridyen_yolov8n_v1/weights/best.pt` dosyasından üretildi.

- Giriş `images`: float32 `[1,3,416,416]`, RGB, NCHW, 0..1. Kare, eğitim verisindeki gibi esnetilir (letterbox yok).
- Çıkış `output0`: float32 `[1,7,3549]`; piksel `cxcywh` ve üç sınıf puanı. NMS uygulamada yapılır.

| ID | Eğitim etiketi | Seslendirilen ad |
|---:|---|---|
| 0 | Cop Kutusu | çöp kutusu |
| 1 | Masa | masa |
| 2 | Sandalye | sandalye |

Sınıf sırası `DemoModelConfig.kt` ile eğitim `data.yaml` dosyasında aynı olmalıdır.
