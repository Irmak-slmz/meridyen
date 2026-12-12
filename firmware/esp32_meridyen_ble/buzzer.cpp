#include "buzzer.h"
#include "config.h"

void Buzzer::begin(uint8_t pin) {
  _pin = pin;
  pinMode(_pin, OUTPUT);
  out(false);
}

void Buzzer::out(bool on) {
  if ((int8_t)on == _state) return;
  _state = on;
  digitalWrite(_pin, on ? BUZZER_ON_LEVEL : BUZZER_OFF_LEVEL);
}

void Buzzer::beep(uint16_t ms, uint32_t nowMs) {
  if (ms > 5000) ms = 5000;
  _oneShotUntil = nowMs + ms;
}

void Buzzer::alarm(uint8_t count, uint32_t nowMs) {
  _alarmLeft = count * 2;      // ac/kapa adimlari
  _alarmNext = nowMs;
}

void Buzzer::update(uint32_t nowMs, uint16_t distMm, uint16_t warnCm, uint16_t dangerCm) {
  // 1) Alarm dizisi her seyden once gelir
  if (_alarmLeft > 0) {
    if ((int32_t)(nowMs - _alarmNext) >= 0) {
      _alarmLeft--;
      out(_alarmLeft % 2 == 1);
      _alarmNext = nowMs + 120;
    }
    return;
  }
  // 2) Uygulamadan gelen tek seferlik bip
  if ((int32_t)(_oneShotUntil - nowMs) > 0) { out(true); return; }

  // 3) Moda gore
  if (_mode == BUZ_MUTE) { out(false); return; }
  if (_mode == BUZ_ON)   { out(true);  return; }

  // AUTO: demo ile ayni basamaklar. Varsayilan esiklerle (100/15 cm):
  //   >100 sessiz | 60-100: 800 ms | 30-60: 400 ms | 15-30: 180 ms | <=15 surekli
  // Esikler uygulamadan degisirse ara basamaklar ayni oranda kayar.
  int period;
  float cm = distMm / 10.0f;
  float t1 = dangerCm + (warnCm - dangerCm) * 0.1765f;   // varsayilanda 30 cm
  float t2 = dangerCm + (warnCm - dangerCm) * 0.5294f;   // varsayilanda 60 cm
  if (distMm == DIST_NONE || cm > warnCm) period = 0;
  else if (cm <= dangerCm) period = 1;
  else if (cm <= t1) period = 180;
  else if (cm <= t2) period = 400;
  else period = 800;

  if (period != _lastPeriod) { _lastPeriod = period; _patternStart = nowMs; }
  if (period == 0)      out(false);
  else if (period == 1) out(true);
  else                  out((nowMs - _patternStart) % period < BUZZER_BEEP_MS);
}
