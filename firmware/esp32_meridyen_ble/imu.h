// IMU soyutlamasi: farkli bir IMU (BNO055, ICM-20948, LSM6DS3...) icin
// ImuDriver'dan yeni bir sinif turetip main.cpp'de onu kullanmaniz yeterli.
#pragma once
#include <Arduino.h>
#include <Wire.h>

struct ImuSample {
  float ax, ay, az;   // g
  float gx, gy, gz;   // derece/sn
};

class ImuDriver {
public:
  virtual ~ImuDriver() {}
  virtual bool begin(TwoWire &wire) = 0;
  virtual bool read(ImuSample &out) = 0;
  virtual const char *name() const = 0;
};

// MPU6050 (MPU6500/MPU9250 de ayni registerlarla calisir), kutuphane gerektirmez
class Mpu6050 : public ImuDriver {
public:
  Mpu6050(uint8_t addr = 0x68, uint8_t altAddr = 0x69) : _addr(addr), _alt(altAddr) {}
  bool begin(TwoWire &wire) override;
  bool read(ImuSample &out) override;
  const char *name() const override { return _name; }
private:
  TwoWire *_w = nullptr;
  uint8_t _addr, _alt;
  bool probe(uint8_t a);
  const char *_name = "MPU6050";
  bool writeReg(uint8_t reg, uint8_t val);
};

// Ham okumalari filtreleyip egim (pitch/roll) hesaplayan katman
class Imu {
public:
  explicit Imu(ImuDriver &drv) : _drv(drv) {}
  bool begin(TwoWire &wire);
  void update(uint32_t nowMs);         // IMU_SAMPLE_MS araliklarla okur
  void calibrateGyro();                // cihaz hareketsizken cagirin (~0.5 sn)
  bool ok() const { return _ok; }
  const ImuSample &sample() const { return _s; }
  float pitch() const { return _pitch; }
  float roll() const { return _roll; }
  float accelMagnitude() const { return _amag; }
  const char *name() const { return _drv.name(); }
private:
  ImuDriver &_drv;
  TwoWire *_wire = nullptr;
  bool _ok = false;
  uint8_t _errCount = 0;
  uint32_t _lastMs = 0, _lastRetryMs = 0;
  ImuSample _s{};
  float _gbx = 0, _gby = 0, _gbz = 0;  // jiroskop sapmasi
  float _pitch = 0, _roll = 0, _amag = 1;
  bool _first = true;
};
