# Kalp İzleyici

Göğse takılan bir EKG sensöründen (Polar H10 veya kendi yaptığımız ESP32 + ADS1292R sensörü) sürekli EKG alan,
**bütün analizi telefonda yapan** ve gerektiğinde sizi ve yakınlarınızı uyaran kişisel Android uygulaması.

> **Bu uygulama tıbbi cihaz değildir.** Kişisel kullanım için yapılmış bir yardımcıdır ve her sorunu yakalayamaz.
> Göğüs ağrınız 5 dakikadan uzun sürerse, dinlenirken gelirse ya da nefes darlığı, terleme, bulantı eşlik ederse
> cihaz ne gösterirse göstersin **112'yi arayın.**

**İndir:** [Releases](../../releases/latest) → `KalpIzleyici.apk`

## Ne yapar?
- **Nabız** ve **ritim** takibi (düzensiz ritim / AF şüphesi, uzun duraklamalar, atım algılanamaması)
- **ST takibi:** Kendinizi iyi hissettiğiniz anda kaydedilen "referans" EKG'ye göre ST segmentindeki çökme/yükselme.
  Her 10 saniyede, son 30 saniyenin temiz atımlarından ortalama atım çıkarılıp ölçülür. Yatma/oturma gibi duruş
  değişiklikleri ivmeölçerle ayırt edilir, her duruş için ayrı referans tutulur.
- **3 seviyeli uyarı:**
  - *Bilgi* (sarı): bildirim — düzensiz ritim, temas yok, bağlantı koptu, pil azaldı
  - *Dikkat* (turuncu): ses + titreşim + isteğe bağlı SMS — ör. ST ≥ 1 mm, 1 dakika
  - *ACİL* (kırmızı): kilit ekranında alarm, geri sayım; yanıt vermezseniz seçtiğiniz kişilere konumlu SMS
- **Göğsümde ağrı var** ve **SOS** düğmeleri
- **Kayıt:** ham EKG (saatlik), 10 saniyelik özetler, olaylar; **doktor raporu (PDF)**
- **Deneme modu:** Donanım olmadan yapay EKG ile her şeyi (alarm, SMS) denemek için

## Klasörler
| Klasör | İçerik |
|---|---|
| `app/` | Android uygulaması (Kotlin, ek kütüphane yok) |
| `firmware/kalp-sensor/` | ESP32 + ADS1292R sensör yazılımı (Arduino) |
| `bilgisayar/` | Analiz algoritmasının Python eşi ve testleri (isteğe bağlı) |

Kurulum ve kullanım: [KURULUM.md](KURULUM.md) · Sensörü yapmak: [DONANIM.md](DONANIM.md)

## Geliştirici notları
- Her `main` gönderiminde GitHub Actions testleri çalıştırır, APK'yı ve ESP32 yazılımını derler.
- İmzalı sürüm için depo gizli değeri `KEYSTORE_PASSWORD` gerekir (anahtar `keystore/kalp-izleyici.jks`, takma ad `kalp`).
  Yoksa yalnızca deneme (debug) APK'sı derlenir ve Actions sayfasında "apk" olarak indirilebilir.
- Analiz: `EkgAnaliz.kt` (Pan-Tompkins atım tespiti, PR noktalarıyla taban düzeltme, medyan atım, J+60 ms ST ölçümü).
  `bilgisayar/kalp_analiz.py` aynı algoritmanın Python sürümüdür; `python bilgisayar/test_analiz.py` ile yapay EKG üzerinde test edilir.
- Ham EKG dosya biçimi (`.kek`, büyük-endian): başlık `KEKG` + sürüm(u8) + fs(float32) + kanal(u8);
  kayıtlar: zaman_ms(int64) + adet(int16) + kanal(u8) + adet×kanal örnek(int32 µV).
