// NimBLE GATT sunucusu: telemetri bildirimleri + uygulamadan komutlar
#pragma once
#include <Arduino.h>
#include "protocol.h"

struct Command {
  uint8_t len;
  uint8_t data[24];       // data[0] = opcode
};

class BleLink {
public:
  void begin(const char *deviceName);
  bool connected() const;
  bool popCommand(Command &cmd);         // loop() icinden; komut yoksa false
  void sendDistance(const DistancePacket &p);
  void sendImu(const ImuPacket &p);
  void sendStatus(const StatusPacket &p);
};
