#include "ble_link.h"
#include <NimBLEDevice.h>
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>

static NimBLEServer *gServer = nullptr;
static NimBLECharacteristic *gDist = nullptr, *gImu = nullptr, *gStatus = nullptr, *gCmd = nullptr;
static QueueHandle_t gCmdQueue = nullptr;

class ServerCB : public NimBLEServerCallbacks {
  void onConnect(NimBLEServer *s, NimBLEConnInfo &info) override {
    Serial.printf("[BLE] baglandi: %s\n", info.getAddress().toString().c_str());
    // Daha sik veri icin baglanti araligini 15-30 ms'ye cek
    s->updateConnParams(info.getConnHandle(), 12, 24, 0, 400);
  }
  void onDisconnect(NimBLEServer *s, NimBLEConnInfo &info, int reason) override {
    Serial.printf("[BLE] koptu (sebep %d), yeniden yayin\n", reason);
    // advertiseOnDisconnect(true) sayesinde yayin kendiliginden yeniden baslar
  }
  void onMTUChange(uint16_t mtu, NimBLEConnInfo &info) override {
    Serial.printf("[BLE] MTU=%u\n", mtu);
  }
};

class CommandCB : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &info) override {
    // BLE gorevinden cagrilir: burada is yapma, kuyruga at, loop() islesin
    NimBLEAttValue v = c->getValue();
    if (v.size() == 0) return;
    Command cmd;
    cmd.len = (uint8_t)min((size_t)sizeof(cmd.data), (size_t)v.size());
    memcpy(cmd.data, v.data(), cmd.len);
    xQueueSend(gCmdQueue, &cmd, 0);
  }
};

void BleLink::begin(const char *deviceName) {
  gCmdQueue = xQueueCreate(8, sizeof(Command));
  NimBLEDevice::init(deviceName);
  NimBLEDevice::setPower(9);             // dBm (S3 icin max)
  NimBLEDevice::setMTU(64);

  gServer = NimBLEDevice::createServer();
  gServer->setCallbacks(new ServerCB());
  gServer->advertiseOnDisconnect(true);

  NimBLEService *svc = gServer->createService(UUID_SERVICE);
  gDist   = svc->createCharacteristic(UUID_CHR_DISTANCE, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  gImu    = svc->createCharacteristic(UUID_CHR_IMU,      NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  gStatus = svc->createCharacteristic(UUID_CHR_STATUS,   NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  gCmd    = svc->createCharacteristic(UUID_CHR_COMMAND,  NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
  gCmd->setCallbacks(new CommandCB());

  svc->start();

  NimBLEAdvertising *adv = NimBLEDevice::getAdvertising();
  adv->setName(deviceName);
  adv->addServiceUUID(svc->getUUID());
  adv->enableScanResponse(true);
  adv->start();
  Serial.printf("[BLE] yayin basladi: %s\n", deviceName);
}

bool BleLink::connected() const {
  return gServer && gServer->getConnectedCount() > 0;
}

bool BleLink::popCommand(Command &cmd) {
  return gCmdQueue && xQueueReceive(gCmdQueue, &cmd, 0) == pdTRUE;
}

static void sendRaw(NimBLECharacteristic *c, const void *p, size_t n, bool notify) {
  if (!c) return;
  c->setValue((const uint8_t *)p, n);    // READ ile de son deger okunabilir
  if (notify && gServer && gServer->getConnectedCount() > 0) c->notify();
}

void BleLink::sendDistance(const DistancePacket &p) { sendRaw(gDist, &p, sizeof(p), true); }
void BleLink::sendImu(const ImuPacket &p)           { sendRaw(gImu, &p, sizeof(p), true); }
void BleLink::sendStatus(const StatusPacket &p)     { sendRaw(gStatus, &p, sizeof(p), true); }
