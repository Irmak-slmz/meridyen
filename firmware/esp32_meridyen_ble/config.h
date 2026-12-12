// =====================================================================
//  config.h  -  Pinler ve varsayilan ayarlar (tek yerden degistirin)
// =====================================================================
#pragma once
#include <Arduino.h>

// ---------------- Cihaz ----------------
#define DEVICE_NAME          "ESP32S3-Hackathon"   // BLE'de gorunen isim
#define FW_VERSION_STR       "1.0.0"

// ---------------- Pin plani (kartta su an calisan demo kodundan) -------
// IMU ve OLED iki ayri I2C hattinda:
#define PIN_IMU_SDA          9      // IMU  -> Wire (I2C0)
#define PIN_IMU_SCL          8
#define PIN_OLED_SDA         4      // OLED -> TwoWire(1) (I2C1)
#define PIN_OLED_SCL         5
#define PIN_SONAR_TRIG       10     // HC-SR04 TRIG
#define PIN_SONAR_ECHO       11     // HC-SR04 ECHO (5V ile besleniyorsa bolucu onerilir)
#define PIN_BUZZER           12     // Ortak artili modul, LOW ile oter

#define IMU_I2C_HZ           400000 // Sorun cikarsa 100000 yapin
#define OLED_I2C_HZ          400000 // 100 kHz'de ekran yenilemesi ~90 ms loop'u durdurur

// ---------------- OLED ----------------
#define OLED_ADDR            0x3C   // Bulunamazsa 0x3D otomatik denenir
#define OLED_ADDR_ALT        0x3D
#define OLED_WIDTH           128
#define OLED_HEIGHT          64

// ---------------- IMU (MPU6050 / MPU6500 / MPU9250) ----------------
#define IMU_ADDR             0x68   // Bulunamazsa 0x69 otomatik denenir
#define IMU_ADDR_ALT         0x69
#define IMU_SAMPLE_MS        10     // 100 Hz okuma
#define IMU_RETRY_MS         5000   // IMU yoksa bu aralikla tekrar dene

// ---------------- Ultrasonik (HC-SR04) ----------------
#define SONAR_PERIOD_MS      60     // Olcum araligi (demo: 120 ms; 60 ms de guvenli)
#define SONAR_TIMEOUT_MS     40     // Bu surede yanki bitmezse "olcum yok"
#define SONAR_MIN_MM         20
#define SONAR_MAX_MM         4000
#define SONAR_MEDIAN_N       3      // Medyan filtre boyu (gurultuyu azaltir)

// ---------------- Buzzer (demo kodundaki park sensoru davranisi) --------
#define BUZZER_ON_LEVEL      LOW
#define BUZZER_OFF_LEVEL     HIGH
#define BUZZER_BEEP_MS       90     // Her bipin suresi

// Varsayilan esikler (uygulamadan degistirilebilir, NVS'de saklanir)
// Demo ile ayni: >100 cm sessiz, 60-100: 800 ms, 30-60: 400 ms, 15-30: 180 ms, <=15 surekli
#define DEFAULT_WARN_CM      100
#define DEFAULT_DANGER_CM    15
#define DEFAULT_NOTIFY_HZ    10     // BLE veri gonderme hizi (1-20)

// ---------------- Dusme algilama ----------------
#define FALL_DETECT_ENABLED  1
#define FALL_FREEFALL_G      0.40f  // Serbest dusus: toplam ivme bunun altinda
#define FALL_IMPACT_G        2.50f  // Ardindan carpma: toplam ivme bunun ustunde
#define FALL_WINDOW_MS       1000   // Serbest dusus sonrasi carpma icin sure

// ---------------- Ekran ----------------
#define DISPLAY_PERIOD_MS    150
