#include "imu.h"
#include "config.h"
#include <math.h>

// ---------------- MPU6050 ----------------
bool Mpu6050::writeReg(uint8_t reg, uint8_t val) {
  _w->beginTransmission(_addr);
  _w->write(reg); _w->write(val);
  return _w->endTransmission() == 0;
}

bool Mpu6050::probe(uint8_t a) {
  _w->beginTransmission(a);
  return _w->endTransmission() == 0;
}

bool Mpu6050::begin(TwoWire &wire) {
  _w = &wire;
  if (!probe(_addr)) {                      // 0x68 yoksa 0x69'u dene
    if (!probe(_alt)) return false;
    uint8_t t = _addr; _addr = _alt; _alt = t;
  }
  _w->beginTransmission(_addr);
  _w->write(0x75);                          // WHO_AM_I
  if (_w->endTransmission(false) != 0) return false;
  if (_w->requestFrom((int)_addr, 1) != 1) return false;
  uint8_t who = _w->read();
  switch (who) {
    case 0x68: _name = "MPU6050"; break;
    case 0x70: _name = "MPU6500"; break;
    case 0x71: case 0x73: _name = "MPU9250"; break;
    default:   _name = "MPU-uyumlu"; break;
  }
  bool ok = writeReg(0x6B, 0x01);           // uyandir, saat = PLL (jiro X)
  delay(10);
  ok &= writeReg(0x1A, 0x03);               // DLPF ~44 Hz
  ok &= writeReg(0x19, 0x09);               // 1 kHz / (1+9) = 100 Hz
  ok &= writeReg(0x1B, 0x08);               // jiro +/-500 dps  (65.5 LSB/dps)
  ok &= writeReg(0x1C, 0x08);               // ivme +/-4 g      (8192 LSB/g)
  return ok;
}

bool Mpu6050::read(ImuSample &o) {
  _w->beginTransmission(_addr);
  _w->write(0x3B);
  if (_w->endTransmission(false) != 0) return false;
  if (_w->requestFrom((int)_addr, 14) != 14) return false;
  int16_t r[7];
  for (int i = 0; i < 7; i++) r[i] = (int16_t)((_w->read() << 8) | _w->read());
  o.ax = r[0] / 8192.0f; o.ay = r[1] / 8192.0f; o.az = r[2] / 8192.0f;
  // r[3] sicaklik (kullanilmiyor)
  o.gx = r[4] / 65.5f;   o.gy = r[5] / 65.5f;   o.gz = r[6] / 65.5f;
  return true;
}

// ---------------- Imu (filtre katmani) ----------------
bool Imu::begin(TwoWire &wire) {
  _wire = &wire;
  _ok = _drv.begin(wire);
  _errCount = 0; _first = true;
  if (_ok) calibrateGyro();
  return _ok;
}

void Imu::calibrateGyro() {
  if (!_ok) return;
  float sx = 0, sy = 0, sz = 0; int n = 0;
  ImuSample s;
  for (int i = 0; i < 100; i++) {
    if (_drv.read(s)) { sx += s.gx; sy += s.gy; sz += s.gz; n++; }
    delay(5);
  }
  if (n > 0) { _gbx = sx / n; _gby = sy / n; _gbz = sz / n; }
}

void Imu::update(uint32_t nowMs) {
  if (!_ok) {                                  // IMU sonradan takilirsa yakala
    if (_wire && nowMs - _lastRetryMs >= IMU_RETRY_MS) {
      _lastRetryMs = nowMs;
      begin(*_wire);
    }
    return;
  }
  if (nowMs - _lastMs < IMU_SAMPLE_MS) return;
  float dt = (_lastMs == 0) ? IMU_SAMPLE_MS / 1000.0f : (nowMs - _lastMs) / 1000.0f;
  _lastMs = nowMs;

  ImuSample s;
  if (!_drv.read(s)) {
    if (++_errCount >= 20) { _ok = false; _lastRetryMs = nowMs; }
    return;
  }
  _errCount = 0;
  s.gx -= _gbx; s.gy -= _gby; s.gz -= _gbz;
  _s = s;
  _amag = sqrtf(s.ax * s.ax + s.ay * s.ay + s.az * s.az);

  // Tamamlayici (complementary) filtre: jiroskop + ivmeolcer
  float accPitch = atan2f(-s.ax, sqrtf(s.ay * s.ay + s.az * s.az)) * RAD_TO_DEG;
  float accRoll  = atan2f(s.ay, s.az) * RAD_TO_DEG;
  if (_first) { _pitch = accPitch; _roll = accRoll; _first = false; return; }
  const float k = 0.98f;
  _pitch = k * (_pitch + s.gy * dt) + (1 - k) * accPitch;
  _roll  = k * (_roll  + s.gx * dt) + (1 - k) * accRoll;
}
