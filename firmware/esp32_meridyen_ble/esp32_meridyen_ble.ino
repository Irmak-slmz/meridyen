// =====================================================================
//  ESP32-S3 Hackathon ara yazilimi
//  Donanim: ESP32-S3, MPU6050 IMU, HC-SR04, aktif buzzer (LOW), SSD1306 OLED
//  Pinler config.h icinde; kartta calisan demo kodundaki pinlerle ayni.
//  Gorev:   Sensorleri okur, yerel guvenlik uyarisini (buzzer) kendisi verir,
//           verileri BLE ile mobil uygulamaya gonderir, uygulamadan komut alir.
//  loop() hicbir yerde beklemez (delay yok); her modul kendi zamanlamasini tutar.
// =====================================================================
#include <Arduino.h>
#include <Wire.h>
#include <Preferences.h>
#include "config.h"
#include "protocol.h"
#include "sonar.h"
#include "imu.h"
#include "buzzer.h"
#include "display.h"
#include "ble_link.h"

static Sonar   sonar;
static TwoWire OLED_I2C(1);         // OLED ikinci I2C hattinda (demo ile ayni)
static Mpu6050 mpu(IMU_ADDR, IMU_ADDR_ALT);  // Baska IMU icin: kendi ImuDriver sinifinizi yazin
static Imu     imu(mpu);
static Buzzer  buzzer;
static Display display;
static BleLink ble;
static Preferences prefs;

// Uygulamadan degistirilebilen ayarlar (NVS'de saklanir, yeniden baslatmada korunur)
static uint16_t warnCm   = DEFAULT_WARN_CM;
static uint16_t dangerCm = DEFAULT_DANGER_CM;
static uint8_t  notifyHz = DEFAULT_NOTIFY_HZ;
static char     appText[22] = "";

static bool     fallFlag = false;
static uint32_t freeFallAt = 0;
static uint8_t  distSeq = 0;
static bool     statusDirty = true;

static uint8_t zoneFor(uint16_t mm) {
  if (mm == DIST_NONE || mm > warnCm * 10) return ZONE_CLEAR;
  return mm <= dangerCm * 10 ? ZONE_DANGER : ZONE_WARN;
}

static void loadSettings() {
  prefs.begin("hkt", false);
  warnCm   = prefs.getUShort("warn", DEFAULT_WARN_CM);
  dangerCm = prefs.getUShort("danger", DEFAULT_DANGER_CM);
  notifyHz = prefs.getUChar("hz", DEFAULT_NOTIFY_HZ);
  buzzer.setMode((BuzzerMode)prefs.getUChar("bmode", BUZ_AUTO));
  if (warnCm <= dangerCm || warnCm > SONAR_MAX_MM / 10) { warnCm = DEFAULT_WARN_CM; dangerCm = DEFAULT_DANGER_CM; }
  if (notifyHz < 1 || notifyHz > 20) notifyHz = DEFAULT_NOTIFY_HZ;
}

static StatusPacket makeStatus() {
  StatusPacket s{};
  s.proto_version = PROTO_VERSION;
  s.flags = (sonar.ok() ? ST_SONAR_OK : 0) | (imu.ok() ? ST_IMU_OK : 0) |
            (display.ok() ? ST_OLED_OK : 0) | (fallFlag ? ST_FALL : 0) |
            (ble.connected() ? ST_BLE_CONN : 0);
  s.buzzer_mode = buzzer.mode();
  s.notify_hz = notifyHz;
  s.warn_cm = warnCm;
  s.danger_cm = dangerCm;
  s.uptime_s = millis() / 1000;
  return s;
}

static uint16_t rdU16(const uint8_t *p) { return (uint16_t)(p[0] | (p[1] << 8)); }

static void handleCommand(const Command &c, uint32_t now) {
  const uint8_t *a = c.data + 1;           // argumanlar
  uint8_t n = c.len - 1;
  switch (c.data[0]) {
    case CMD_SET_BUZZER_MODE:
      if (n >= 1 && a[0] <= BUZ_ON) { buzzer.setMode((BuzzerMode)a[0]); prefs.putUChar("bmode", a[0]); }
      break;
    case CMD_SET_THRESHOLDS:
      if (n >= 4) {
        uint16_t w = rdU16(a), d = rdU16(a + 2);
        if (w > d && w <= SONAR_MAX_MM / 10 && d >= SONAR_MIN_MM / 10) {
          warnCm = w; dangerCm = d;
          prefs.putUShort("warn", w); prefs.putUShort("danger", d);
        } else Serial.println("[CMD] gecersiz esik (warn > danger olmali)");
      }
      break;
    case CMD_BEEP:
      buzzer.beep(n >= 2 ? rdU16(a) : 200, now);
      break;
    case CMD_SET_TEXT: {
      uint8_t k = min<uint8_t>(n, sizeof(appText) - 1);
      for (uint8_t i = 0; i < k; i++) appText[i] = (a[i] >= 32 && a[i] < 127) ? (char)a[i] : '?';
      appText[k] = 0;
      break;
    }
    case CMD_SET_NOTIFY_HZ:
      if (n >= 1 && a[0] >= 1 && a[0] <= 20) { notifyHz = a[0]; prefs.putUChar("hz", a[0]); }
      break;
    case CMD_CLEAR_FALL:
      fallFlag = false;
      break;
    case CMD_CALIBRATE_IMU:
      imu.calibrateGyro();                  // ~0.5 sn surer
      break;
    case CMD_REQUEST_STATUS:
      break;
    default:
      Serial.printf("[CMD] bilinmeyen komut 0x%02X\n", c.data[0]);
      return;
  }
  Serial.printf("[CMD] 0x%02X islendi\n", c.data[0]);
  statusDirty = true;                       // her komuttan sonra guncel durum gonder
}

static void detectFall(uint32_t now) {
#if FALL_DETECT_ENABLED
  if (!imu.ok() || fallFlag) return;
  float g = imu.accelMagnitude();
  if (g < FALL_FREEFALL_G) freeFallAt = now;
  if (freeFallAt && now - freeFallAt > FALL_WINDOW_MS) freeFallAt = 0;
  if (freeFallAt && g > FALL_IMPACT_G) {
    fallFlag = true; freeFallAt = 0;
    buzzer.alarm(5, now);
    statusDirty = true;
    Serial.println("[IMU] DUSME ALGILANDI");
  }
#endif
}

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.printf("\n=== %s v%s ===\n", DEVICE_NAME, FW_VERSION_STR);

  Wire.begin(PIN_IMU_SDA, PIN_IMU_SCL, IMU_I2C_HZ);
  Wire.setTimeOut(20);
  OLED_I2C.begin(PIN_OLED_SDA, PIN_OLED_SCL, OLED_I2C_HZ);
  OLED_I2C.setTimeOut(20);

  buzzer.begin(PIN_BUZZER);
  loadSettings();

  Serial.printf("OLED: %s\n", display.begin(OLED_I2C) ? "tamam" : "BULUNAMADI");
  display.splash(DEVICE_NAME, "Baslatiliyor...");

  Serial.printf("IMU : %s\n", imu.begin(Wire) ? imu.name() : "BULUNAMADI (5 sn'de bir tekrar denenecek)");
  sonar.begin(PIN_SONAR_TRIG, PIN_SONAR_ECHO);
  ble.begin(DEVICE_NAME);

  buzzer.beep(80, millis());               // acilis bipi
}

void loop() {
  static uint32_t lastTelemetry = 0, lastStatus = 0, lastDisplay = 0, lastLog = 0;
  static bool lastConn = false, lastSonarOk = false, lastImuOk = false;
  uint32_t now = millis();

  // 1) Sensorler
  sonar.update(now);
  imu.update(now);
  detectFall(now);

  // 2) Uygulamadan gelen komutlar
  Command cmd;
  while (ble.popCommand(cmd)) handleCommand(cmd, now);

  // 3) Yerel guvenlik uyarisi - telefon bagli olmasa da calisir
  uint16_t dist = sonar.ok() ? sonar.distanceMm() : DIST_NONE;   // mm
  uint8_t zone = zoneFor(dist);
  buzzer.update(now, dist, warnCm, dangerCm);

  // 4) BLE telemetri
  bool conn = ble.connected();
  if (conn != lastConn || sonar.ok() != lastSonarOk || imu.ok() != lastImuOk) {
    lastConn = conn; lastSonarOk = sonar.ok(); lastImuOk = imu.ok();
    statusDirty = true;
  }
  if (now - lastTelemetry >= 1000u / notifyHz) {
    lastTelemetry = now;
    DistancePacket dp{dist, zone, distSeq++};
    ble.sendDistance(dp);
    if (imu.ok()) {
      const ImuSample &s = imu.sample();
      ImuPacket ip{
        (int16_t)(s.ax * 1000), (int16_t)(s.ay * 1000), (int16_t)(s.az * 1000),
        (int16_t)constrain(s.gx * 10, -32767, 32767),
        (int16_t)constrain(s.gy * 10, -32767, 32767),
        (int16_t)constrain(s.gz * 10, -32767, 32767),
        (int16_t)(imu.pitch() * 100), (int16_t)(imu.roll() * 100)};
      ble.sendImu(ip);
    }
  }
  if (statusDirty || now - lastStatus >= 2000) {
    statusDirty = false; lastStatus = now;
    ble.sendStatus(makeStatus());
  }

  // 5) Ekran
  if (now - lastDisplay >= DISPLAY_PERIOD_MS) {
    lastDisplay = now;
    const ImuSample &s = imu.sample();
    DisplayState ds{conn, dist, sonar.ok(), imu.ok(),
                    s.ax, s.ay, s.az, s.gx, s.gy, s.gz,
                    (uint8_t)buzzer.mode(), fallFlag, appText};
    display.render(ds);
  }

  // 6) Seri ekrana ozet (hata ayiklama)
  if (now - lastLog >= 1000) {
    lastLog = now;
    if (dist == DIST_NONE) Serial.print("US: -- cm");
    else                   Serial.printf("US: %.1f cm", dist / 10.0f);
    Serial.printf(" | bolge=%u | IMU: %s P=%.1f R=%.1f | BLE: %s\n", zone,
                  imu.ok() ? "OK" : "HATA", imu.pitch(), imu.roll(), conn ? "bagli" : "yok");
  }
}
