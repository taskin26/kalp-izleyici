# Kalp Sensörü (ESP32 + ADS1292R) yapımı

> **Güvenlik kuralı:** Elektrotlar vücudunuza bağlıyken cihaz **asla** USB'ye (şarj aleti, bilgisayar, powerbank)
> takılı olmamalı. Şarj ederken ve yazılım yüklerken elektrot kablosunu cihazdan çıkarın.

## Parçalar
| Parça | Not |
|---|---|
| ADS1292R EKG modülü | 3.5 mm EKG kablo girişli olanlar en kolayı |
| ESP32-C3 Super Mini | Klasik ESP32 DevKit de olur (pinler aşağıda) |
| MPU6050 ivmeölçer | İsteğe bağlı ama önerilir (yatma/oturma ayrımı) |
| 3.7 V LiPo pil, ~2000 mAh | Yaklaşık 35-40 saat çalışır |
| TP4056 şarj kartı, **korumalı** (DW01A), Type-C | |
| DPDT (6 bacaklı) kayar anahtar | ŞARJ / ÇALIŞ |
| 2 × 100 kΩ direnç | Pil ölçümü için (isteğe bağlı) |
| 3 uçlu EKG kablosu (3.5 mm jak, çıtçıt) + tek kullanımlık EKG elektrodu | |

## Bağlantılar

### ADS1292R → ESP32
| ADS1292R pini | ESP32-C3 Super Mini | Klasik ESP32 |
|---|---|---|
| VCC / 3V3 | 3V3 | 3V3 |
| GND | GND | GND |
| SCLK | GPIO 4 | GPIO 18 |
| DOUT (MISO) | GPIO 5 | GPIO 19 |
| DIN (MOSI) | GPIO 6 | GPIO 23 |
| CS | GPIO 7 | GPIO 5 |
| DRDY | GPIO 3 | GPIO 4 |
| START | GPIO 10 | GPIO 16 |
| PWDN / RESET | GPIO 1 | GPIO 17 |
| CLKSEL (varsa) | 3V3 | 3V3 |

Modülde 5 V girişi varsa kullanmayın, 3V3'e bağlayın.

### MPU6050 → ESP32 (isteğe bağlı)
| MPU6050 | ESP32-C3 Super Mini | Klasik ESP32 |
|---|---|---|
| VCC | 3V3 | 3V3 |
| GND | GND | GND |
| SDA | GPIO 20 | GPIO 21 |
| SCL | GPIO 21 | GPIO 22 |

MPU6050'yi kutunun içine sabitleyin (oynamasın). Yönü önemli değil.

### Güç (pil, şarj, anahtar)
```
LiPo (+) ──── TP4056 B+          TP4056 OUT+ ──── anahtar 1. kutup ──(ÇALIŞ)── ESP32 "5V" pini
LiPo (−) ──── TP4056 B−          TP4056 OUT− ──── anahtar 2. kutup ──(ÇALIŞ)── ESP32 GND
```
- Anahtar **ŞARJ** konumundayken devre, pil ve şarj kartından **tamamen** (artı ve eksi) ayrılır.
- Şarj: anahtarı ŞARJ'a alın, EKG kablosunu çıkarın, TP4056'nın USB girişine takın (kırmızı ışık: şarj oluyor, mavi/yeşil: doldu).
- Pil ölçümü (isteğe bağlı): ESP32'nin 5V pini ── 100 kΩ ── **GPIO 0** (klasikte GPIO 34) ── 100 kΩ ── GND.
  Bağlamazsanız uygulama pil yüzdesini göstermez, başka bir şey değişmez.

## Yazılımı yükleme
1. [Releases](../../releases/latest) sayfasından kartınıza uygun dosyayı indirin:
   `KalpSensor-ESP32C3.bin` (C3 Super Mini) veya `KalpSensor-ESP32.bin` (klasik ESP32).
2. **Elektrot kablosunu çıkarın**, ESP32'yi USB ile bilgisayara takın.
3. Bilgisayarda Chrome veya Edge ile **https://espressif.github.io/esptool-js/** adresini açın.
4. **Connect** → kartın portunu seçin. (C3 görünmezse: BOOT düğmesine basılı tutarak USB'yi takın.)
5. Flash Address: **0x0**, dosya olarak indirdiğiniz `.bin`'i seçin → **Program**.
6. Bitince kartı USB'den çıkarın.

Arduino IDE ile kaynak koddan yüklemek isterseniz: `firmware/kalp-sensor/kalp-sensor.ino`, kart paketi
"esp32 by Espressif", kütüphane **NimBLE-Arduino**. C3 için "USB CDC On Boot: Enabled" seçin.

### Kontrol
- Seri monitörde (115200) `ADS1292 kimlik: 0x73` görmelisiniz (0x53 de olur). `0x00` / `0xFF` ise ADS bağlantılarını kontrol edin.
- Kart üstü LED: 3 sn'de bir kısa yanıp sönüyorsa telefon bekleniyor; sürekli hızlı yanıp sönüyorsa ADS1292R bulunamadı.
- Uygulamada **Sensör → Kalp Sensörü → Sensörü ara** listesinde **KalpSensor** görünür.

## Elektrot yerleşimi (CM5)
ST değişikliklerini yakalamak için Holter cihazlarında en çok kullanılan tek derivasyon:

| Elektrot | Yer |
|---|---|
| **(−)** (genelde RA / beyaz / kırmızı) | Göğüs kemiğinin en üst ucu (boyun çukurunun hemen altı) |
| **(+)** (genelde LA / siyah / sarı) | Sol meme altı hizası: 5. kaburga aralığı, koltuk altının ön çizgisi (V5) |
| **Toprak** (RL / yeşil) | Sağ alt kaburgaların üstü |

- Cildi temizleyin (alkollü pamuk), gerekiyorsa kılları tıraş edin, elektrotları her gün değiştirin.
- Canlı EKG'de R dalgaları aşağı bakıyorsa (+) ve (−) yer değiştirmiş demektir; uygulama yine çalışır ama
  alışılmış görünüm için iki kabloyu değiştirebilirsiniz.
- **Elektrotları her değiştirdiğinizde uygulamada referansları yenileyin.**
- Uygulama, iki kanaldan hangisi daha temiz sinyal veriyorsa onu ana kanal olarak kullanır; kartınızın 3.5 mm
  girişinin hangi kanala gittiğini bilmeniz gerekmez.
