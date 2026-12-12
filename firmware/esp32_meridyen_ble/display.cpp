#include "display.h"
#include "config.h"
#include "protocol.h"
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>

static Adafruit_SSD1306 *oled = nullptr;

static bool present(TwoWire &bus, uint8_t a) {
  bus.beginTransmission(a);
  return bus.endTransmission() == 0;
}

bool Display::begin(TwoWire &bus) {
  uint8_t addr = OLED_ADDR;
  if (!present(bus, addr)) addr = OLED_ADDR_ALT;
  if (!present(bus, addr)) { _ok = false; return false; }
  if (!oled) oled = new Adafruit_SSD1306(OLED_WIDTH, OLED_HEIGHT, &bus, -1);
  // periphBegin=false: I2C hattini main.cpp kendi pinleriyle baslatti
  _ok = oled->begin(SSD1306_SWITCHCAPVCC, addr, true, false);
  if (_ok) {
    oled->setTextSize(1);
    oled->setTextColor(SSD1306_WHITE);
    oled->setTextWrap(false);
    oled->clearDisplay();
    oled->display();
  }
  return _ok;
}

void Display::splash(const char *line1, const char *line2) {
  if (!_ok) return;
  oled->clearDisplay();
  oled->setCursor(0, 0);  oled->println(line1);
  oled->setCursor(0, 16); oled->println(line2);
  oled->display();
}

// Demo ekranin aynisi + ust satirda BLE/ses durumu, altta uygulama mesaji.
// Not: Varsayilan font Turkce karakter icermez; ASCII yazin.
void Display::render(const DisplayState &s) {
  if (!_ok) return;
  static const char *modeTxt[] = {"SES:OTO", "SES:KAPALI", "SES:ACIK"};
  oled->clearDisplay();
  oled->setCursor(0, 0);
  oled->print(s.bleConnected ? "BLE:BAGLI " : "BLE:BEKLE ");
  oled->println(s.buzzerMode <= 2 ? modeTxt[s.buzzerMode] : "");

  oled->print("US : ");
  if (!s.sonarOk)                     oled->println("SENSOR YOK");
  else if (s.distanceMm == DIST_NONE) oled->println("--");
  else                                oled->printf("%.1f cm\n", s.distanceMm / 10.0f);

  if (s.imuOk) {
    oled->println("IVME(g) X/Y/Z");
    oled->printf("%+.2f %+.2f %+.2f\n", s.ax, s.ay, s.az);
    oled->println("GYRO(deg/s) X/Y/Z");
    oled->printf("%+.1f %+.1f %+.1f\n", s.gx, s.gy, s.gz);
  } else {
    oled->println("IMU HATASI!");
  }

  oled->setCursor(0, 56);
  if (s.fall)                          oled->print("!! DUSME ALGILANDI !!");
  else if (s.appText && s.appText[0])  oled->print(s.appText);
  oled->display();
}
