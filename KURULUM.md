# Kurulum ve kullanım

## 1. Uygulamayı kurun
1. Telefondan [Releases](../../releases/latest) sayfasını açın, `KalpIzleyici.apk` dosyasına dokunun.
2. "Bilinmeyen kaynaklardan yükleme" izni isterse verin ve kurun.
3. Uygulamayı açın. İstenen izinlerin hepsine **İzin ver** deyin.
4. **Ayarlar** ekranının en üstündeki "Telefon ayarları" listesinde **her satır ✅ olmalı**. Özellikle:
   - **Pil kısıtlaması kapalı** — yoksa telefon gece izlemeyi durdurabilir.
   - **Tam ekran alarm** (Android 14 ve üstü) — telefon kilitliyken alarm ekranı açılabilsin.
5. Xiaomi / Huawei / Oppo / Vivo / Samsung: Telefonun ayarlarında uygulama için **Otomatik başlatma**'yı açın ve pil
   ayarını **Kısıtlama yok** yapın.

## 2. Önce deneme modunda deneyin
Donanım gelmeden her şeyi deneyebilirsiniz:
1. **Sensör** → "Deneme modu" → **Deneme modunu seç**.
2. Ana ekranda **İzlemeyi başlat**. Yapay bir EKG akmaya başlar.
3. **Referans** → **Yeni referans kaydet** → "Oturur / ayakta" → **Başla**. 1 dakika bekleyin.
4. **Kişiler** → kendi numaranızı ekleyin → **Deneme SMS'i** ile SMS'in gittiğini görün.
5. **Sensör** ekranında "ST çökmesini başlat"ı açın. Yaklaşık 1 dakikada **Dikkat**, 2 dakikada **ACİL** alarm çalar.
   Geri sayım bitince kişilerinize gerçek SMS gider. Denemeden önce kişilerinize haber verin ya da yalnızca kendi
   numaranızı ekleyin. "İyiyim" ile kapatın, sonra ST çökmesini tekrar kapatın.
6. **Ayarlar → Alarmı dene** düğmesi SMS göndermeden yalnızca alarm ekranını ve sesini dener.

## 3. Gerçek sensörle kullanım
1. **Sensör** → türü seçin (Polar H10 veya Kalp Sensörü) → **Sensörü ara** → listede çıkana dokunun.
   - Polar H10: Bandın elektrot kısmını ıslatın ve takın. Takılınca kendiliğinden uyanır.
   - Kalp Sensörü: Elektrotları takın, anahtarı **ÇALIŞ** konumuna alın.
2. **İzlemeyi başlat**. Bağlantı kurulunca canlı EKG görünür. İlk ölçüm yaklaşık 30 saniye sürer.
3. **Referans kaydedin** (çok önemli): Kendinizi iyi hissettiğiniz bir anda, en çok bulunduğunuz duruşlar için.
   En azından **Oturur / ayakta** ve **Sırtüstü yatar**.
4. **Kişiler**: Kimin hangi durumda SMS alacağını seçin.
5. **Ayarlar → Uyarı eşikleri**: Varsayılanlar genel değerlerdir. Mümkünse kardiyoloğunuzla birlikte belirleyin.

## Ekrandaki değerler
- **ST seviyesi:** Referansınıza göre fark, mm cinsinden (1 mm = 0,1 mV). Eksi = çökme, artı = yükselme.
  - Yeşil: normal · Sarı: sınırda · Kırmızı: eşiğin üstünde
  - "Referans yok": Bu duruş için referans kaydetmediniz.
  - "Elektrot yeri değişmiş olabilir": EKG şekli referanstan çok farklı. Elektrotları değiştirdiyseniz referansı yenileyin.
- **Ortalama atım:** Siyah = şimdi, mavi kesikli = referans, turuncu çizgi = ST'nin ölçüldüğü nokta.

## Uyarılar ne zaman çalar? (varsayılan)
| Durum | Seviye |
|---|---|
| ST ≥ 1 mm, 1 dakika | Dikkat |
| ST ≥ 2 mm, 1 dakika · veya ST ≥ 1 mm, 5 dakika | **ACİL** |
| Dinlenirken nabız > 120, 2 dk | Dikkat |
| Nabız > 150, 1 dk | **ACİL** |
| Nabız < 40, 1 dk | Dikkat |
| Nabız < 30, 30 sn | **ACİL** |
| Atımlar arasında 3 sn duraklama | Dikkat |
| 5 sn duraklama · 10 sn atım algılanamaması (temas varken) | **ACİL** |
| 5 dk düzensiz ritim | Bilgi |
| Temas yok / bağlantı yok 1 dk · pil %15 | Bilgi |

ACİL alarmda **geri sayım** (varsayılan 60 sn) başlar. **İyiyim** demezseniz "ACİL alarmlar" seçili kişilere
konumunuzla SMS gider. **İyiyim** derseniz aynı uyarı 30 dakika tekrar çalmaz (daha ağırı yine çalar).

## Doktor raporu
**Kayıtlar → Doktor raporu oluştur (PDF)**: Son 24 saatin nabız ve ST grafikleri, olay listesi ve ağrı/alarm
anlarındaki EKG şeritleri. WhatsApp, e-posta veya Drive ile paylaşabilir ya da yazdırabilirsiniz.

## İmzalı sürüm için (bir kez)
GitHub'da depo → **Settings → Secrets and variables → Actions → New repository secret**:
- Ad: `KEYSTORE_PASSWORD`
- Değer: size verilen şifre

Bu eklenene kadar APK yalnızca Actions sayfasında "apk" adıyla (GitHub'a giriş yaparak) indirilebilir.
Eklendikten sonra her sürüm **Releases** sayfasına gelir ve güncellemeler eskisinin üzerine kurulur.
