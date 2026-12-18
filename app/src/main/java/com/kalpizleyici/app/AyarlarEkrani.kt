package com.kalpizleyici.app

import android.app.Activity
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

class AyarlarEkrani : Activity() {
    private lateinit var ayarlar: Ayarlar
    private lateinit var izinKap: LinearLayout
    private lateinit var ad: EditText
    private lateinit var alanlar: Map<String, EditText>

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ayarlar = Ayarlar(this)
        val k = sayfa("Ayarlar")

        k.metin("Telefon ayarları", 18f, kalin = true)
        k.metin("Hepsi ✅ olmalı. Kırmızı olanlara dokunup düzeltin.", 14f, renk = Renk.SOLUK)
        izinKap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(izinKap)
        k.satir("Uygulama izin sayfası" to { Izinler.uygulamaAyarlari(this) }, renk = Renk.GRI, yukseklik = 44)
        k.metin("Xiaomi, Huawei, Oppo, Vivo, Samsung gibi telefonlarda ayrıca uygulama ayarlarından " +
            "\"Otomatik başlatma\" iznini açın ve pil ayarını \"Kısıtlama yok\" yapın. Aksi halde telefon " +
            "izlemeyi kapatabilir.", 13f, renk = Renk.SOLUK)
        k.bosluk(16)

        k.metin("Genel", 18f, kalin = true)
        val g = k.kart()
        ad = g.alan("Adınız (SMS'te görünür)", ayarlar.kullaniciAdi)
        g.onay("Dikkat uyarılarında da ses çal", ayarlar.turuncuSesli) { ayarlar.turuncuSesli = it }
        val e = ayarlar.esikler
        g.onay("Düzensiz ritimde (AF şüphesi) uyar", e.duzensizlikUyar) {
            ayarlar.esikler = ayarlar.esikler.copy(duzensizlikUyar = it); yenile()
        }
        val kayitGun = g.alan("Ham EKG kaç gün saklansın", ayarlar.kayitGun.toString(), sayi = true)

        k.metin("Uyarı eşikleri", 18f, kalin = true)
        k.metin("Bu değerleri mümkünse kardiyoloğunuzla birlikte belirleyin. 1 mm = 0,1 mV = 100 µV.", 14f, renk = Renk.SOLUK)
        val st = k.kart()
        st.metin("ST değişimi", 16f, kalin = true)
        val stT = st.alan("Dikkat eşiği (mm)", mm(e.stTuruncu), ondalik = true)
        val stK = st.alan("ACİL eşiği (mm)", mm(e.stKirmizi), ondalik = true)
        val stS = st.alan("Kaç saniye sürerse uyarsın", e.stSureSn.toString(), sayi = true)
        val stU = st.alan("Dikkat eşiği kaç dakika sürerse ACİL olsun", e.stUzunSureDk.toString(), sayi = true)
        val nb = k.kart()
        nb.metin("Nabız (atım/dk)", 16f, kalin = true)
        val nY = nb.alan("Dinlenirken yüksek (2 dk sürerse dikkat)", e.nabizYuksek.toString(), sayi = true)
        val nCY = nb.alan("Çok yüksek (1 dk sürerse ACİL)", e.nabizCokYuksek.toString(), sayi = true)
        val nD = nb.alan("Düşük (1 dk sürerse dikkat)", e.nabizDusuk.toString(), sayi = true)
        val nCD = nb.alan("Çok düşük (30 sn sürerse ACİL)", e.nabizCokDusuk.toString(), sayi = true)
        val dr = k.kart()
        dr.metin("Duraklama ve alarm", 16f, kalin = true)
        val dS = dr.alan("Atımlar arası duraklama: dikkat (sn)", e.duraklamaSn.toString(), ondalik = true)
        val dK = dr.alan("Atımlar arası duraklama: ACİL (sn)", e.duraklamaKirmiziSn.toString(), ondalik = true)
        val ay = dr.alan("Atım algılanamazsa ACİL (sn)", e.atimYokSn.toString(), sayi = true)
        val gs = dr.alan("ACİL alarmda SMS'ten önce bekleme (sn)", e.geriSayimSn.toString(), sayi = true)
        alanlar = mapOf("kayitGun" to kayitGun, "stT" to stT, "stK" to stK, "stS" to stS, "stU" to stU,
            "nY" to nY, "nCY" to nCY, "nD" to nD, "nCD" to nCD, "dS" to dS, "dK" to dK, "ay" to ay, "gs" to gs)

        k.dugme("Kaydet", Renk.YESIL) { kaydet() }
        k.dugme("Varsayılan eşiklere dön", Renk.GRI, 48, 15f) {
            ayarlar.esikler = Esikler(); yenile(); recreate()
        }
        k.bosluk(12)
        k.metin("Deneme", 18f, kalin = true)
        k.dugme("Alarmı dene (SMS gitmez)", Renk.TURUNCU) { IzlemeServisi.gonder(this, IzlemeServisi.TEST_ALARM) }
        k.bosluk(12)
        k.metin("Kalp İzleyici ${surum()} · Kişisel kullanım içindir, tıbbi cihaz değildir.", 13f, renk = Renk.SOLUK)
    }

    private fun surum(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    private fun mm(uv: Double) = "%.1f".format(uv / 100.0)

    override fun onResume() {
        super.onResume()
        izinKap.removeAllViews()
        for (m in Izinler.liste(this)) {
            val c = izinKap.kart(kenar = if (m.tamam) null else if (m.zorunlu) Renk.KIRMIZI else Renk.SARI)
            c.metin((if (m.tamam) "✅ " else "❌ ") + m.ad, 16f, kalin = true)
            c.metin(m.aciklama + if (!m.tamam && !m.zorunlu) " (isteğe bağlı)" else "", 13f, renk = Renk.SOLUK)
            if (!m.tamam) c.setOnClickListener { m.duzelt(this) }
        }
    }

    private fun sayi(a: String): Double? = alanlar[a]?.text?.toString()?.replace(',', '.')?.toDoubleOrNull()

    private fun kaydet() {
        ayarlar.kullaniciAdi = ad.text.toString().trim()
        val e = ayarlar.esikler
        fun d(a: String, varsayilan: Double, min: Double, max: Double) = (sayi(a) ?: varsayilan).coerceIn(min, max)
        val yeni = e.copy(
            stTuruncu = d("stT", e.stTuruncu / 100, 0.3, 5.0) * 100,
            stKirmizi = d("stK", e.stKirmizi / 100, 0.5, 8.0) * 100,
            stSureSn = d("stS", e.stSureSn.toDouble(), 20.0, 600.0).toInt(),
            stUzunSureDk = d("stU", e.stUzunSureDk.toDouble(), 1.0, 60.0).toInt(),
            nabizYuksek = d("nY", e.nabizYuksek.toDouble(), 80.0, 200.0).toInt(),
            nabizCokYuksek = d("nCY", e.nabizCokYuksek.toDouble(), 90.0, 250.0).toInt(),
            nabizDusuk = d("nD", e.nabizDusuk.toDouble(), 25.0, 70.0).toInt(),
            nabizCokDusuk = d("nCD", e.nabizCokDusuk.toDouble(), 20.0, 60.0).toInt(),
            duraklamaSn = d("dS", e.duraklamaSn, 2.0, 10.0),
            duraklamaKirmiziSn = d("dK", e.duraklamaKirmiziSn, 2.5, 15.0),
            atimYokSn = d("ay", e.atimYokSn.toDouble(), 5.0, 60.0).toInt(),
            geriSayimSn = d("gs", e.geriSayimSn.toDouble(), 10.0, 600.0).toInt(),
        )
        if (yeni.stKirmizi < yeni.stTuruncu) {
            Toast.makeText(this, "ACİL eşiği, dikkat eşiğinden küçük olamaz", Toast.LENGTH_LONG).show(); return
        }
        ayarlar.esikler = yeni
        ayarlar.kayitGun = d("kayitGun", ayarlar.kayitGun.toDouble(), 1.0, 60.0).toInt()
        yenile()
        Toast.makeText(this, "Kaydedildi", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun yenile() { if (Durum.izleniyor) IzlemeServisi.gonder(this, IzlemeServisi.YENILE) }
}
