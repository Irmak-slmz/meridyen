// Bloklamayan buzzer (aktif, LOW ile oten modul).
// AUTO modunda demo koddaki park sensoru davranisi: yaklastikca bipler siklasir.
#pragma once
#include <Arduino.h>
#include "protocol.h"

class Buzzer {
public:
  void begin(uint8_t pin);
  void setMode(BuzzerMode m) { _mode = m; }
  BuzzerMode mode() const { return _mode; }
  void beep(uint16_t ms, uint32_t nowMs);          // tek seferlik (sessiz modda da calar)
  void alarm(uint8_t count, uint32_t nowMs);       // kisa bip dizisi (dusme vb.)
  // distMm: DIST_NONE = olcum yok. Esikler cm.
  void update(uint32_t nowMs, uint16_t distMm, uint16_t warnCm, uint16_t dangerCm);
private:
  uint8_t _pin = 0;
  BuzzerMode _mode = BUZ_AUTO;
  int8_t _state = -1;
  uint32_t _oneShotUntil = 0;
  uint8_t _alarmLeft = 0;
  uint32_t _alarmNext = 0;
  uint32_t _patternStart = 0;
  int _lastPeriod = -1;
  void out(bool on);
};
