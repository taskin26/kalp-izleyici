/*
  Kalp Sensörü - ESP32 + ADS1292R (+ isteğe bağlı MPU6050)
  ---------------------------------------------------------
  ADS1292R'den 250 Hz, 2 kanal EKG okur ve Bluetooth LE ile Kalp İzleyici
  uygulamasına gönderir. Bütün analiz telefonda yapılır.

  Desteklenen kartlar: ESP32-C3 Super Mini ve klasik ESP32 (DevKit).
  Bağlantı şeması: DONANIM.md

  GÜVENLİK: Cihaz vücuda bağlıyken asla USB'ye (bilgisayar/şarj aleti) takılı olmasın.
  Yazılım yüklerken elektrotları çıkarın.

  Gerekli kütüphane: NimBLE-Arduino (h2zero) 2.x
*/

#include <Arduino.h>
#include <SPI.h>
#include <Wire.h>
#include <NimBLEDevice.h>

// ------------------------- Pinler -------------------------
#if CONFIG_IDF_TARGET_ESP32C3
  // ESP32-C3 Super Mini
  #define PIN_SCK    4
  #define PIN_MISO   5
  #define PIN_MOSI   6
  #define PIN_CS     7
  #define PIN_DRDY   3
  #define PIN_START  10
  #define PIN_PWDN   1
  #define PIN_PIL    0    // pil gerilimi, 2 x 100k bölücü ile (yoksa boş bırakın)
  #define PIN_SDA    20
  #define PIN_SCL    21
  #define PIN_LED    8    // kart üstü LED (ters mantık)
  #define LED_TERS   1
#else
  // Klasik ESP32 DevKit
  #define PIN_SCK    18
  #define PIN_MISO   19
  #define PIN_MOSI   23
  #define PIN_CS     5
  #define PIN_DRDY   4
  #define PIN_START  16
  #define PIN_PWDN   17
  #define PIN_PIL    34
  #define PIN_SDA    21
  #define PIN_SCL    22
  #define PIN_LED    2
  #define LED_TERS   0
#endif

#define SURUM 1
#define ORNEKLEME 250

// Uygulamadaki KalpSensoru sınıfı ile aynı olmalı
#define SERVIS_UUID "7a1e0001-5f3c-4c2e-9b1a-6b616c703031"
#define VERI_UUID   "7a1e0002-5f3c-4c2e-9b1a-6b616c703031"
#define DURUM_UUID  "7a1e0003-5f3c-4c2e-9b1a-6b616c703031"
#define IVME_UUID   "7a1e0004-5f3c-4c2e-9b1a-6b616c703031"

// ------------------------- ADS1292R -------------------------
// Komutlar
#define ADS_RESET  0x06
#define ADS_START  0x08
#define ADS_STOP   0x0A
#define ADS_RDATAC 0x10
#define ADS_SDATAC 0x11
// Yazmaçlar
#define R_ID        0x00
#define R_CONFIG1   0x01
#define R_CONFIG2   0x02
#define R_LOFF      0x03
#define R_CH1SET    0x04
#define R_CH2SET    0x05
#define R_RLD_SENS  0x06
#define R_LOFF_SENS 0x07
#define R_RESP1     0x09
#define R_RESP2     0x0A
#define R_GPIO      0x0B

// 24 bit, kazanç 6, Vref 2.42 V: 1 LSB = 2.42 / (6 * 8388607) V = 0.048083 µV
static const float LSB_UV = 2.42f / (6.0f * 8388607.0f) * 1e6f;

static SPISettings spiAyar(1000000, MSBFIRST, SPI_MODE1);

struct Ornek { int32_t k1; int32_t k2; uint8_t loff; };
static QueueHandle_t kuyruk;
static TaskHandle_t okuyucuGorev;
static bool adsVar = false;

static void adsKomut(uint8_t k) {
  SPI.beginTransaction(spiAyar);
  digitalWrite(PIN_CS, LOW); delayMicroseconds(5);
  SPI.transfer(k);
  delayMicroseconds(10); digitalWrite(PIN_CS, HIGH);
  SPI.endTransaction();
  delayMicroseconds(20);
}

static void adsYaz(uint8_t r, uint8_t v) {
  SPI.beginTransaction(spiAyar);
  digitalWrite(PIN_CS, LOW); delayMicroseconds(5);
  SPI.transfer(0x40 | r); delayMicroseconds(10);
  SPI.transfer(0x00);     delayMicroseconds(10);
  SPI.transfer(v);        delayMicroseconds(10);
  digitalWrite(PIN_CS, HIGH);
  SPI.endTransaction();
  delayMicroseconds(20);
}

static uint8_t adsOku(uint8_t r) {
  SPI.beginTransaction(spiAyar);
  digitalWrite(PIN_CS, LOW); delayMicroseconds(5);
  SPI.transfer(0x20 | r); delayMicroseconds(10);
  SPI.transfer(0x00);     delayMicroseconds(10);
  uint8_t v = SPI.transfer(0x00);
  delayMicroseconds(10);
  digitalWrite(PIN_CS, HIGH);
  SPI.endTransaction();
  return v;
}

static void IRAM_ATTR drdyKesme() {
  BaseType_t uyandir = pdFALSE;
  vTaskNotifyGiveFromISR(okuyucuGorev, &uyandir);
  if (uyandir) portYIELD_FROM_ISR();
}

static int32_t isaretli24(uint8_t a, uint8_t b, uint8_t c) {
  int32_t v = ((int32_t)a << 16) | ((int32_t)b << 8) | c;
  if (v & 0x800000) v |= 0xFF000000;
  return v;
}

static void okuyucu(void*) {
  uint8_t d[9];
  for (;;) {
    ulTaskNotifyTake(pdTRUE, pdMS_TO_TICKS(100));
    if (digitalRead(PIN_DRDY) != LOW) continue;
    SPI.beginTransaction(spiAyar);
    digitalWrite(PIN_CS, LOW);
    for (int i = 0; i < 9; i++) d[i] = SPI.transfer(0x00);
    digitalWrite(PIN_CS, HIGH);
    SPI.endTransaction();
    uint32_t durum = ((uint32_t)d[0] << 16) | ((uint32_t)d[1] << 8) | d[2];
    Ornek o;
    o.loff = (durum >> 15) & 0x1F;    // RLD, IN2N, IN2P, IN1N, IN1P (1 = kopuk)
    o.k1 = (int32_t)lroundf(isaretli24(d[3], d[4], d[5]) * LSB_UV);
    o.k2 = (int32_t)lroundf(isaretli24(d[6], d[7], d[8]) * LSB_UV);
    xQueueSend(kuyruk, &o, 0);
  }
}

static bool adsBaslat() {
  pinMode(PIN_CS, OUTPUT);    digitalWrite(PIN_CS, HIGH);
  pinMode(PIN_START, OUTPUT); digitalWrite(PIN_START, LOW);
  pinMode(PIN_PWDN, OUTPUT);
  pinMode(PIN_DRDY, INPUT_PULLUP);
  SPI.begin(PIN_SCK, PIN_MISO, PIN_MOSI, PIN_CS);

  digitalWrite(PIN_PWDN, LOW);  delay(20);
  digitalWrite(PIN_PWDN, HIGH); delay(200);
  adsKomut(ADS_RESET); delay(20);
  adsKomut(ADS_SDATAC); delay(20);

  uint8_t id = adsOku(R_ID);
  Serial.printf("ADS1292 kimlik: 0x%02X\n", id);
  if (id == 0x00 || id == 0xFF) return false;   // çip yanıt vermiyor

  adsYaz(R_CONFIG1, 0x01);   // sürekli, 250 SPS
  adsYaz(R_CONFIG2, 0xE0);   // kopukluk karşılaştırıcıları açık, dahili referans 2.42 V
  adsYaz(R_LOFF, 0x10);      // %95 eşik, 6 nA, DC kopukluk algılama
  adsYaz(R_CH1SET, 0x00);    // kazanç 6, normal giriş
  adsYaz(R_CH2SET, 0x00);    // kazanç 6, normal giriş
  adsYaz(R_RLD_SENS, 0x2C);  // sağ bacak sürücüsü açık (kanal 2'den)
  adsYaz(R_LOFF_SENS, 0x0F); // tüm girişlerde kopukluk algılama
  adsYaz(R_RESP1, 0x02);     // solunum ölçümü kapalı
  adsYaz(R_RESP2, 0x03);     // dahili RLD referansı
  adsYaz(R_GPIO, 0x0C);
  delay(10);
  adsKomut(ADS_RDATAC); delay(10);
  digitalWrite(PIN_START, HIGH);
  return true;
}

// ------------------------- MPU6050 (isteğe bağlı) -------------------------
static bool ivmeVar = false;
static const uint8_t MPU = 0x68;

static void mpuYaz(uint8_t r, uint8_t v) {
  Wire.beginTransmission(MPU); Wire.write(r); Wire.write(v); Wire.endTransmission();
}

static void ivmeBaslat() {
  Wire.begin(PIN_SDA, PIN_SCL, 400000);
  Wire.beginTransmission(MPU);
  if (Wire.endTransmission() != 0) { Serial.println("MPU6050 yok"); return; }
  mpuYaz(0x6B, 0x00);  // uyandır
  mpuYaz(0x1C, 0x00);  // ±2 g
  mpuYaz(0x1A, 0x03);  // 44 Hz alçak geçiren
  mpuYaz(0x6C, 0x07);  // jiroskopu kapat (güç tasarrufu)
  ivmeVar = true;
  Serial.println("MPU6050 bulundu");
}

static bool ivmeOku(int16_t& x, int16_t& y, int16_t& z) {
  Wire.beginTransmission(MPU); Wire.write(0x3B);
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom((int)MPU, 6) != 6) return false;
  int16_t ax = (Wire.read() << 8) | Wire.read();
  int16_t ay = (Wire.read() << 8) | Wire.read();
  int16_t az = (Wire.read() << 8) | Wire.read();
  // 16384 LSB/g -> mg
  x = (int16_t)(ax / 16.384f); y = (int16_t)(ay / 16.384f); z = (int16_t)(az / 16.384f);
  return true;
}

// ------------------------- Pil -------------------------
static uint8_t pilYuzde() {
  uint32_t mv = 0;
  for (int i = 0; i < 8; i++) mv += analogReadMilliVolts(PIN_PIL);
  mv = mv / 8 * 2;                 // 1:1 bölücü
  if (mv < 2500) return 255;       // bölücü bağlı değil: bilinmiyor
  // basit LiPo eğrisi
  const uint16_t v[] = {3300, 3500, 3600, 3700, 3750, 3800, 3900, 4000, 4100, 4200};
  const uint8_t  p[] = {0,    5,    10,   25,   40,   55,   70,   82,   92,   100};
  if (mv <= v[0]) return 0;
  for (int i = 1; i < 10; i++) {
    if (mv <= v[i]) return p[i - 1] + (uint32_t)(p[i] - p[i - 1]) * (mv - v[i - 1]) / (v[i] - v[i - 1]);
  }
  return 100;
}

// ------------------------- Bluetooth -------------------------
static NimBLECharacteristic* kVeri;
static NimBLECharacteristic* kDurum;
static NimBLECharacteristic* kIvme;
static volatile bool bagli = false;
static volatile uint16_t yukMax = 20;   // bağlantı MTU'su - 3

class SunucuCB : public NimBLEServerCallbacks {
  void onConnect(NimBLEServer* s, NimBLEConnInfo& ci) override {
    bagli = true;
    s->updateConnParams(ci.getConnHandle(), 12, 24, 0, 400);   // 15-30 ms aralık
  }
  void onDisconnect(NimBLEServer* s, NimBLEConnInfo& ci, int sebep) override {
    bagli = false;
    yukMax = 20;
    NimBLEDevice::startAdvertising();
  }
  void onMTUChange(uint16_t mtu, NimBLEConnInfo& ci) override {
    yukMax = mtu > 3 ? mtu - 3 : 20;
  }
};

static void durumGuncelle(bool bildir) {
  uint8_t d[5];
  d[0] = pilYuzde();
  d[1] = ORNEKLEME & 0xFF; d[2] = ORNEKLEME >> 8;
  d[3] = 2;               // kanal sayısı
  d[4] = SURUM;
  kDurum->setValue(d, 5);
  if (bildir && bagli) kDurum->notify();
}

static void bleBaslat() {
  NimBLEDevice::init("KalpSensor");
  NimBLEDevice::setMTU(247);
  NimBLEServer* srv = NimBLEDevice::createServer();
  srv->setCallbacks(new SunucuCB());
  NimBLEService* svc = srv->createService(SERVIS_UUID);
  kVeri  = svc->createCharacteristic(VERI_UUID, NIMBLE_PROPERTY::NOTIFY);
  kDurum = svc->createCharacteristic(DURUM_UUID, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  kIvme  = svc->createCharacteristic(IVME_UUID, NIMBLE_PROPERTY::NOTIFY);
  svc->start();
  durumGuncelle(false);
  NimBLEAdvertising* adv = NimBLEDevice::getAdvertising();
  adv->setName("KalpSensor");
  adv->start();
}

// ------------------------- Ana döngü -------------------------
static uint16_t sira = 0;
static uint8_t paket[247];
static Ornek bekleyen[64];
static int bekleyenSayi = 0;
static uint8_t sonLoff = 0;

static void led(bool acik) {
#if LED_TERS
  digitalWrite(PIN_LED, acik ? LOW : HIGH);
#else
  digitalWrite(PIN_LED, acik ? HIGH : LOW);
#endif
}

void setup() {
  setCpuFrequencyMhz(80);   // güç tasarrufu
  Serial.begin(115200);
  pinMode(PIN_LED, OUTPUT);
  led(true);
  analogReadResolution(12);

  kuyruk = xQueueCreate(512, sizeof(Ornek));
  xTaskCreate(okuyucu, "ads", 4096, nullptr, configMAX_PRIORITIES - 2, &okuyucuGorev);

  bleBaslat();
  ivmeBaslat();
  adsVar = adsBaslat();
  if (adsVar) attachInterrupt(digitalPinToInterrupt(PIN_DRDY), drdyKesme, FALLING);
  else Serial.println("HATA: ADS1292R bulunamadi. Kablolari kontrol edin.");
  delay(300);
  led(false);
}

static void veriGonder() {
  Ornek o;
  while (bekleyenSayi < 64 && xQueueReceive(kuyruk, &o, 0) == pdTRUE) {
    bekleyen[bekleyenSayi++] = o;
    sonLoff = o.loff;
  }
  if (!bagli) { bekleyenSayi = 0; return; }
  // paket başına en fazla kaç örnek sığar (2 kanal x 3 bayt)
  int sigan = ((int)yukMax - 5) / 6;
  if (sigan < 1) return;
  if (sigan > 40) sigan = 40;
  // en az 80 ms veri biriksin (ya da paket dolsun)
  int esik = sigan < 20 ? sigan : 20;
  while (bekleyenSayi >= esik) {
    int adet = bekleyenSayi < sigan ? bekleyenSayi : sigan;
    uint8_t loff = 0;
    for (int i = 0; i < adet; i++) loff |= bekleyen[i].loff;
    paket[0] = sira & 0xFF; paket[1] = sira >> 8; sira++;
    paket[2] = loff;
    paket[3] = 2;
    paket[4] = adet;
    int p = 5;
    for (int i = 0; i < adet; i++) {
      int32_t a = bekleyen[i].k1, b = bekleyen[i].k2;
      paket[p++] = a & 0xFF; paket[p++] = (a >> 8) & 0xFF; paket[p++] = (a >> 16) & 0xFF;
      paket[p++] = b & 0xFF; paket[p++] = (b >> 8) & 0xFF; paket[p++] = (b >> 16) & 0xFF;
    }
    kVeri->setValue(paket, p);
    kVeri->notify();
    memmove(bekleyen, bekleyen + adet, (bekleyenSayi - adet) * sizeof(Ornek));
    bekleyenSayi -= adet;
  }
}

void loop() {
  static uint32_t sonIvme = 0, sonDurum = 0, sonLed = 0;
  static int16_t ix[5], iy[5], iz[5];
  static int ivmeSayi = 0;
  uint32_t t = millis();

  veriGonder();

  if (ivmeVar && t - sonIvme >= 40) {   // 25 Hz
    sonIvme = t;
    int16_t x, y, z;
    if (ivmeOku(x, y, z) && ivmeSayi < 5) { ix[ivmeSayi] = x; iy[ivmeSayi] = y; iz[ivmeSayi] = z; ivmeSayi++; }
    if (ivmeSayi == 5) {
      if (bagli) {
        uint8_t b[31]; b[0] = 5;
        for (int i = 0; i < 5; i++) {
          b[1 + 6 * i] = ix[i] & 0xFF; b[2 + 6 * i] = ix[i] >> 8;
          b[3 + 6 * i] = iy[i] & 0xFF; b[4 + 6 * i] = iy[i] >> 8;
          b[5 + 6 * i] = iz[i] & 0xFF; b[6 + 6 * i] = iz[i] >> 8;
        }
        kIvme->setValue(b, 31);
        kIvme->notify();
      }
      ivmeSayi = 0;
    }
  }

  if (t - sonDurum >= 5000) {
    sonDurum = t;
    durumGuncelle(true);
    if (!adsVar) Serial.println("HATA: ADS1292R bulunamadi");
  }

  // LED: bağlı değilken 3 sn'de bir kısa yanıp söner; ADS yoksa hızlı yanıp söner
  uint32_t aralik = !adsVar ? 300 : (bagli ? 0 : 3000);
  if (aralik && t - sonLed >= aralik) { sonLed = t; led(true); delay(15); led(false); }

  delay(5);
}
