#include "sonar.h"
#include "config.h"
#include "protocol.h"
#include <esp_timer.h>
#include <soc/gpio_reg.h>

// ISR, flash erisimi kapaliyken de calisabilsin diye yalnizca IRAM-guvenli
// cagrilar kullaniyor (dogrudan register okuma + esp_timer_get_time).
static_assert(PIN_SONAR_ECHO < 32, "ECHO pini GPIO0-31 araliginda olmali (GPIO_IN_REG)");

static volatile int64_t sRiseUs = 0;
static volatile int64_t sFallUs = 0;
static volatile bool    sRose = false;
static volatile bool    sDone = false;

static void IRAM_ATTR echoIsr() {
  int64_t t = esp_timer_get_time();
  if ((REG_READ(GPIO_IN_REG) >> PIN_SONAR_ECHO) & 1) {
    sRiseUs = t; sRose = true;
  } else if (sRose) {
    sFallUs = t; sDone = true;
  }
}

void Sonar::begin(uint8_t trigPin, uint8_t echoPin) {
  _trig = trigPin;
  pinMode(_trig, OUTPUT);
  digitalWrite(_trig, LOW);
  pinMode(echoPin, INPUT);
  attachInterrupt(digitalPinToInterrupt(echoPin), echoIsr, CHANGE);
}

void Sonar::clear() { _bufCount = 0; _bufIdx = 0; _distance = DIST_NONE; }

void Sonar::push(uint16_t mm) {
  _buf[_bufIdx] = mm;
  _bufIdx = (_bufIdx + 1) % SONAR_MEDIAN_N;
  if (_bufCount < SONAR_MEDIAN_N) _bufCount++;
  uint16_t tmp[8];                              // medyan: kucuk dizi, ekleme siralamasi
  for (uint8_t i = 0; i < _bufCount; i++) tmp[i] = _buf[i];
  for (uint8_t i = 1; i < _bufCount; i++) {
    uint16_t v = tmp[i]; int8_t j = i - 1;
    while (j >= 0 && tmp[j] > v) { tmp[j + 1] = tmp[j]; j--; }
    tmp[j + 1] = v;
  }
  _distance = tmp[_bufCount / 2];
}

void Sonar::update(uint32_t nowMs) {
  if (_waiting) {
    if (sDone) {
      _waiting = false;
      int64_t dur = sFallUs - sRiseUs;          // mikro saniye
      uint32_t mm = (uint32_t)(dur * 343 / 2000); // 0.343 mm/us, gidis-donus
      _deadCount = 0; _ok = true;
      if (mm >= SONAR_MIN_MM && mm <= SONAR_MAX_MM) { _missCount = 0; push((uint16_t)mm); }
      else if (++_missCount >= 2) clear();      // menzil disi
    } else if (nowMs - _lastTrigMs >= SONAR_TIMEOUT_MS) {
      _waiting = false;
      if (!sRose) {                             // ECHO hic yukselmedi: sensor/kablo sorunu
        if (++_deadCount >= 10) { _ok = false; clear(); }
      } else if (++_missCount >= 2) clear();    // yanki gelmedi: onu acik
    }
  }

  if (!_waiting && nowMs - _lastTrigMs >= SONAR_PERIOD_MS) {
    _lastTrigMs = nowMs;
    sRose = false; sDone = false;
    digitalWrite(_trig, HIGH);
    delayMicroseconds(10);
    digitalWrite(_trig, LOW);
    _waiting = true;
  }
}
