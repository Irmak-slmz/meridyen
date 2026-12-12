// HC-SR04 ultrasonik sensor - kesme (interrupt) tabanli.
// Demo koddaki pulseIn() 30 ms'ye kadar beklerdi; bu surum loop'u hic bekletmez.
#pragma once
#include <Arduino.h>

class Sonar {
public:
  void begin(uint8_t trigPin, uint8_t echoPin);
  void update(uint32_t nowMs);          // loop() icinden her turda cagirin
  uint16_t distanceMm() const { return _distance; }  // DIST_NONE = yok
  bool ok() const { return _ok; }       // ECHO hic yukseliyor mu (kablo/sensor var mi)
private:
  uint8_t  _trig = 0;
  uint32_t _lastTrigMs = 0;
  bool     _waiting = false;
  uint16_t _buf[8] = {0};
  uint8_t  _bufCount = 0, _bufIdx = 0;
  uint8_t  _missCount = 0;
  uint8_t  _deadCount = 0;
  uint16_t _distance = 0xFFFF;
  bool     _ok = true;
  void push(uint16_t mm);
  void clear();
};
