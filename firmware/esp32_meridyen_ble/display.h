// SSD1306 128x64 OLED, kendi I2C hattinda (TwoWire(1))
#pragma once
#include <Arduino.h>
#include <Wire.h>

struct DisplayState {
  bool bleConnected;
  uint16_t distanceMm;    // DIST_NONE = yok
  bool sonarOk;
  bool imuOk;
  float ax, ay, az, gx, gy, gz;
  uint8_t buzzerMode;
  bool fall;
  const char *appText;    // uygulamadan gelen metin (bos olabilir)
};

class Display {
public:
  bool begin(TwoWire &bus);
  bool ok() const { return _ok; }
  void splash(const char *line1, const char *line2);
  void render(const DisplayState &s);
private:
  bool _ok = false;
};
