# YOLOv8n dışa aktarma raporu

- Kaynak: `C:\dev\Meridyen_Training\runs\meridyen_yolov8n_v1\weights\best.pt` (SHA-256 `317F20102797739DA3A1E8E095386A85DEF68CA7C8E8637FAC9CE5A86B665BF7`). `last.pt` test kümesinde aynı sonucu verdi.
- Çıktı: `meridyen_yolov8n.onnx`, FP32, opset 17, SHA-256 `B25D263E8031C7E92EF0EF994CD8E5836389F99FD1FC076E71CF00950D3717E8`. 416×416; PyTorch karşılaştırması 640×640 sürümle yapıldı (en büyük fark 0,0024).
- Giriş `images` `[1,3,416,416]` RGB 0..1; kare esnetilir, çünkü Roboflow veri kümesi 512×512'ye esnetilmiştir. Çıkış `output0` `[1,7,3549]`.
- Sınıflar: 0 çöp kutusu, 1 masa, 2 sandalye.
- 640 girişte test (19 görüntü): mAP50 0,952; mAP50-95 0,821.
- Uygulama eşikleriyle (güven 0,55, IoU 0,45) doğrulama+test 57 görüntü, kesinlik/duyarlılık: 640 → 0,92/0,79; 512 → 0,94/0,78; **416 → 0,94/0,76 (seçilen)**; 320 → 0,93/0,69.
- Redmi Note 11 Pro, kare başına medyan: 640 varsayılan CPU ≈ 700 ms; 416 varsayılan CPU ≈ 450–480 ms; 416 XNNPACK (4 iş parçacığı) ≈ 180–300 ms.
- Sınır: veri kümesi 189 görüntü ve aynı videoların kareleri hem eğitimde hem testte var. Bu nedenle sonuçlar yeni mekânlardaki başarıyı olduğundan yüksek gösterebilir.
- Lisans: Ultralytics YOLOv8 AGPL-3.0 veya ticari lisansla dağıtılır; uygulama yayımlanmadan önce değerlendirilmelidir.
