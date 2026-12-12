// =====================================================================
//  protocol.h  -  Mobil uygulama ile BLE veri sozlesmesi
//  Ayrintilar: docs/BLE_PROTOKOL.md   (degistirirseniz dokumani da guncelleyin)
//  Tum cok baytli sayilar LITTLE-ENDIAN'dir.
// =====================================================================
#pragma once
#include <stdint.h>

#define PROTO_VERSION        1

#define UUID_SERVICE         "7a1e0001-3c5b-4f8e-9a2d-1b6c0e4f5a70"
#define UUID_CHR_DISTANCE    "7a1e0002-3c5b-4f8e-9a2d-1b6c0e4f5a70"  // READ | NOTIFY
#define UUID_CHR_IMU         "7a1e0003-3c5b-4f8e-9a2d-1b6c0e4f5a70"  // READ | NOTIFY
#define UUID_CHR_STATUS      "7a1e0004-3c5b-4f8e-9a2d-1b6c0e4f5a70"  // READ | NOTIFY
#define UUID_CHR_COMMAND     "7a1e0005-3c5b-4f8e-9a2d-1b6c0e4f5a70"  // WRITE | WRITE_NR

#define DIST_NONE            0xFFFF   // Olcum yok / menzil disi

enum Zone : uint8_t { ZONE_CLEAR = 0, ZONE_WARN = 1, ZONE_DANGER = 2 };

enum BuzzerMode : uint8_t { BUZ_AUTO = 0, BUZ_MUTE = 1, BUZ_ON = 2 };

// Status.flags bitleri
enum StatusFlag : uint8_t {
  ST_SONAR_OK = 1 << 0,
  ST_IMU_OK   = 1 << 1,
  ST_OLED_OK  = 1 << 2,
  ST_FALL     = 1 << 3,
  ST_BLE_CONN = 1 << 4,
};

// Komut kodlari (Command karakteristigine yazilan ilk bayt)
enum Opcode : uint8_t {
  CMD_SET_BUZZER_MODE = 0x01,  // [u8 mode]
  CMD_SET_THRESHOLDS  = 0x02,  // [u16 warn_cm][u16 danger_cm]
  CMD_BEEP            = 0x03,  // [u16 duration_ms]
  CMD_SET_TEXT        = 0x04,  // [ASCII metin, en fazla 21 bayt] (bos = sil)
  CMD_SET_NOTIFY_HZ   = 0x05,  // [u8 hz 1..20]
  CMD_CLEAR_FALL      = 0x06,  // []
  CMD_CALIBRATE_IMU   = 0x07,  // [] cihaz hareketsizken jiroskop sifirlama
  CMD_REQUEST_STATUS  = 0x08,  // [] status hemen gonderilsin
};

#pragma pack(push, 1)
struct DistancePacket {   // 4 bayt
  uint16_t distance_mm;   // milimetre, DIST_NONE = olcum yok
  uint8_t  zone;          // Zone
  uint8_t  seq;           // Her pakette 1 artar (kayip paket tespiti)
};
struct ImuPacket {        // 16 bayt
  int16_t ax_mg, ay_mg, az_mg;     // ivme, mili-g
  int16_t gx_dps10, gy_dps10, gz_dps10;  // acisal hiz, 0.1 derece/sn
  int16_t pitch_cdeg, roll_cdeg;   // egim, 0.01 derece
};
struct StatusPacket {     // 12 bayt
  uint8_t  proto_version; // PROTO_VERSION
  uint8_t  flags;         // StatusFlag bitleri
  uint8_t  buzzer_mode;   // BuzzerMode
  uint8_t  notify_hz;
  uint16_t warn_cm;
  uint16_t danger_cm;
  uint32_t uptime_s;
};
#pragma pack(pop)

static_assert(sizeof(DistancePacket) == 4,  "DistancePacket boyutu");
static_assert(sizeof(ImuPacket)      == 16, "ImuPacket boyutu");
static_assert(sizeof(StatusPacket)   == 12, "StatusPacket boyutu");
