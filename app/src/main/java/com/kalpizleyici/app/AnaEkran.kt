package com.kalpizleyici.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs

class AnaEkran : Activity() {
    private lateinit var ayarlar: Ayarlar
    private lateinit var uyariKap: LinearLayout
    private lateinit var baglantiYazi: TextView
    private lateinit var nabizYazi: TextView
    private lateinit var stKart: LinearLayout
    private lateinit var stYazi: TextView
    private lateinit var stAlt: TextView
    private lateinit var digerYazi: TextView
    private lateinit var atimGorunum: AtimGorunum
    private lateinit var refKart: LinearLayout
    private lateinit var refYazi: TextView
    private lateinit var refCubuk: ProgressBar
    private lateinit var baslatDugme: Button
    private val dinleyici: () -> Unit = { guncelle() }
    private var sonAcilanAlarm = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ayarlar = Ayarlar(this)
        UyariYonetici.kanallariKur(this)
        kur()
        if (ayarlar.ilkAcilis) {
            ayarlar.ilkAcilis = false
            AlertDialog.Builder(this)
                .setTitle("Hoş geldiniz")
                .setMessage("Kalp İzleyici, göğsünüze takılan bir sensörle EKG'nizi sürekli izler; nabız, ritim ve ST " +
                    "değişikliklerinde sizi ve seçtiğiniz yakınlarınızı uyarır.\n\n" +
                    "ÖNEMLİ: Bu uygulama kişisel kullanım için yapılmış bir yardımcıdır, tıbbi cihaz değildir ve her " +
                    "sorunu yakalayamaz. Göğüs ağrınız 5 dakikadan uzun sürerse, dinlenirken gelirse ya da nefes darlığı, " +
                    "terleme, bulantı eşlik ederse cihaz ne gösterirse göstersin 112'yi arayın.\n\n" +
                    "Şimdi gerekli izinleri isteyeceğim.")
                .setPositiveButton("Anladım") { _, _ -> Izinler.iste(this) }
                .setCancelable(false)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        Durum.dinle(dinleyici)
        uyarilariYenile()
        guncelle()
    }

    override fun onPause() {
        Durum.birak(dinleyici)
        super.onPause()
    }

    private fun kur() {
        val k = sayfa()
        val ust = k.yatay()
        ust.addView(TextView(this).apply {
            text = "Kalp İzleyici"; textSize = 24f; setTextColor(Renk.METIN)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        k.bosluk(8)

        uyariKap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(uyariKap)

        val durumKart = k.kart()
        baglantiYazi = durumKart.metin("", 15f, renk = Renk.SOLUK)
        val nb = durumKart.yatay()
        nabizYazi = TextView(this).apply { textSize = 64f; setTextColor(Renk.METIN); text = "—" }
        nb.addView(nabizYazi)
        nb.addView(TextView(this).apply { text = "  atım/dk"; textSize = 18f; setTextColor(Renk.SOLUK) })
        digerYazi = durumKart.metin("", 15f, renk = Renk.SOLUK)

        stKart = k.kart()
        stKart.metin("ST seviyesi (referansa göre)", 14f, renk = Renk.SOLUK)
        stYazi = stKart.metin("—", 30f, kalin = true)
        stAlt = stKart.metin("", 14f, renk = Renk.SOLUK)

        val ekgKart = k.kart()
        ekgKart.metin("Canlı EKG", 14f, renk = Renk.SOLUK)
        ekgKart.addView(EkgGorunum(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(170)))
        ekgKart.bosluk(10)
        ekgKart.metin("Ortalama atım (son 30 sn)", 14f, renk = Renk.SOLUK)
        atimGorunum = AtimGorunum(this)
        ekgKart.addView(atimGorunum, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))

        refKart = k.kart(kenar = Renk.MAVI)
        refYazi = refKart.metin("", 16f)
        refCubuk = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        refKart.addView(refCubuk)
        refKart.dugme("Vazgeç", Renk.GRI, 44, 15f) { IzlemeServisi.gonder(this, IzlemeServisi.REFERANS_IPTAL) }

        k.dugme("GÖĞSÜMDE AĞRI VAR", Renk.TURUNCU, 68, 20f) { agri() }
        k.dugme("YARDIM İSTE (SOS)", Renk.KIRMIZI, 68, 20f) { sos() }
        baslatDugme = k.dugme("İzlemeyi başlat", Renk.YESIL) { baslatDurdur() }
        k.bosluk(4)
        k.satir("Sensör" to { ac(SensorEkrani::class.java) }, "Referans" to { ac(ReferansEkrani::class.java) })
        k.satir("Kişiler" to { ac(KisilerEkrani::class.java) }, "Ayarlar" to { ac(AyarlarEkrani::class.java) })
        k.satir("Kayıtlar ve doktor raporu" to { ac(KayitlarEkrani::class.java) })
        k.bosluk(8)
        k.metin("Bu uygulama tıbbi cihaz değildir. Ağrınız 5 dakikadan uzun sürerse veya dinlenirken gelirse cihaz ne " +
            "gösterirse göstersin 112'yi arayın.", 13f, renk = Renk.SOLUK)
    }

    private fun ac(c: Class<*>) = startActivity(Intent(this, c))

    private fun uyarilariYenile() {
        uyariKap.removeAllViews()
        if (ayarlar.sensorTuru == null) {
            val c = uyariKap.kart(Renk.KART, Renk.TURUNCU)
            c.metin("Sensör seçilmedi", 17f, kalin = true)
            c.metin("Önce sensörünüzü seçin. Donanımınız yoksa \"Deneme modu\" ile uygulamayı deneyebilirsiniz.", 14f, renk = Renk.SOLUK)
            c.setOnClickListener { ac(SensorEkrani::class.java) }
        }
        if (Izinler.eksikZorunluVar(this)) {
            val c = uyariKap.kart(Renk.KART, Renk.KIRMIZI)
            c.metin("Telefon ayarları eksik", 17f, kalin = true)
            c.metin("İzlemenin kesintisiz çalışması için bazı izinler gerekli. Dokunun.", 14f, renk = Renk.SOLUK)
            c.setOnClickListener { ac(AyarlarEkrani::class.java) }
        }
        if (ayarlar.kisiler.isEmpty()) {
            val c = uyariKap.kart(Renk.KART, Renk.SARI)
            c.metin("Acil durum kişisi yok", 17f, kalin = true)
            c.metin("Alarmda haber verilecek bir yakınınızı ekleyin.", 14f, renk = Renk.SOLUK)
            c.setOnClickListener { ac(KisilerEkrani::class.java) }
        }
    }

    private fun guncelle() {
        val izl = Durum.izleniyor
        baslatDugme.text = if (izl) "İzlemeyi durdur" else "İzlemeyi başlat"
        baslatDugme.background = arkaPlan(this, if (izl) Renk.GRI else Renk.YESIL)

        val bag = Durum.baglanti
        val parcalar = ArrayList<String>()
        parcalar += (if (bag == Durum.Baglanti.BAGLI) "● " else "○ ") + bag.ad
        if (Durum.sensorAdi.isNotBlank() && izl) parcalar += Durum.sensorAdi
        Durum.pil?.let { parcalar += "Pil %$it" }
        when (Durum.temas) { true -> parcalar += "Temas ✓"; false -> parcalar += "TEMAS YOK"; null -> {} }
        if (Durum.baglantiMesaji.isNotBlank()) parcalar += Durum.baglantiMesaji
        baglantiYazi.text = parcalar.joinToString("  ·  ")
        baglantiYazi.setTextColor(if (Durum.temas == false || (izl && bag != Durum.Baglanti.BAGLI)) Renk.TURUNCU else Renk.SOLUK)

        nabizYazi.text = Durum.nabiz?.let { "${it.toInt()}" } ?: "—"
        val ritim = Durum.duzensizlik?.let { if (it > 0.10) "Ritim: DÜZENSİZ" else "Ritim: düzenli" } ?: "Ritim: —"
        val durus = Durum.aktivite.let { if (it == Aktivite.BILINMIYOR) "" else "  ·  ${it.ad}" }
        digerYazi.text = ritim + durus

        val sap = Durum.stSapma
        val renk = when (Durum.stDurum) {
            Degerlendirici.StDurum.NORMAL -> Renk.YESIL
            Degerlendirici.StDurum.HAFIF -> Renk.SARI
            Degerlendirici.StDurum.YUKSEK -> Renk.KIRMIZI
            else -> Renk.GRI
        }
        stYazi.text = if (sap != null) "%+.1f mm".format(sap / 100.0) + "  " + Durum.stDurum.ad else Durum.stDurum.ad
        stYazi.setTextColor(renk)
        stKart.background = arkaPlan(this, Renk.KART, renk)
        stAlt.text = when (Durum.stDurum) {
            Degerlendirici.StDurum.REFERANS_YOK -> "Bu duruş için referans yok. Kendinizi iyi hissettiğiniz bir anda \"Referans\"tan kaydedin."
            Degerlendirici.StDurum.ELEKTROT -> "EKG şekli referanstan çok farklı. Elektrotları değiştirdiyseniz yeni referans kaydedin."
            Degerlendirici.StDurum.OLCULEMIYOR -> if (izl) "Temiz sinyal bekleniyor (ilk ölçüm yaklaşık 30 sn sürer)." else ""
            else -> "Referans: ${Durum.referansAdi ?: "—"}   (eksi = çökme, artı = yükselme)"
        }

        atimGorunum.fs = Durum.fs
        atimGorunum.atim = Durum.medyanAtim
        atimGorunum.ref = Durum.referansAtim
        atimGorunum.invalidate()

        val ri = Durum.referansIlerleme
        refKart.visibility = if (ri != null || Durum.referansMesaji.isNotBlank()) android.view.View.VISIBLE else android.view.View.GONE
        refYazi.text = Durum.referansMesaji
        refCubuk.progress = ((ri ?: 1.0) * 100).toInt()
        refCubuk.visibility = if (ri != null) android.view.View.VISIBLE else android.view.View.GONE

        val alarm = Durum.aktifAlarm
        if (alarm != null && alarm.zaman != sonAcilanAlarm && !isFinishing) {
            // alarm sürüyorsa alarm ekranını (bu alarm için bir kez) öne getir
            sonAcilanAlarm = alarm.zaman
            if (!AlarmEkrani.acik) ac(AlarmEkrani::class.java)
        }
    }

    private fun baslatDurdur() {
        if (Durum.izleniyor) {
            AlertDialog.Builder(this)
                .setMessage("İzleme durdurulsun mu? Durdurulursa uyarı alamazsınız.")
                .setPositiveButton("Durdur") { _, _ -> IzlemeServisi.gonder(this, IzlemeServisi.DURDUR) }
                .setNegativeButton("Vazgeç", null).show()
            return
        }
        if (ayarlar.sensorTuru == null) { ac(SensorEkrani::class.java); return }
        if (Build_31() && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            Izinler.iste(this); return
        }
        IzlemeServisi.gonder(this, IzlemeServisi.BASLAT)
    }

    private fun Build_31() = android.os.Build.VERSION.SDK_INT >= 31

    private fun agri() {
        IzlemeServisi.gonder(this, IzlemeServisi.AGRI)
        val sap = Durum.stSapma
        val stMetin = when {
            !Durum.izleniyor -> "İzleme kapalı olduğu için EKG değerlendirilemedi."
            sap == null -> "ST şu an ölçülemiyor (${Durum.stDurum.ad.lowercase()})."
            abs(sap) >= ayarlar.esikler.stTuruncu -> "DİKKAT: ST'de %+.1f mm değişiklik var.".format(sap / 100.0)
            else -> "ST şu an referansa yakın (%+.1f mm). Bu, sorun olmadığı anlamına GELMEZ.".format(sap / 100.0)
        }
        AlertDialog.Builder(this)
            .setTitle("Ağrı kaydedildi")
            .setMessage("$stMetin\n\nNabız: ${Durum.nabiz?.toInt() ?: "—"}\n\n" +
                "• Oturun ve dinlenin. Doktorunuz dil altı ilaç verdiyse talimata göre kullanın.\n" +
                "• Ağrı 5 dakikada geçmezse, dinlenirken geldiyse, ya da nefes darlığı, terleme, bulantı varsa HEMEN 112'yi arayın.")
            .setPositiveButton("112'yi ara") { _, _ -> ara112() }
            .setNeutralButton("Yakınlarıma haber ver") { _, _ -> sos() }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun sos() {
        val kisiler = ayarlar.kisiler.filter { it.sos }
        if (kisiler.isEmpty()) {
            AlertDialog.Builder(this).setMessage("SOS mesajı gidecek kişi yok. Kişiler bölümünden ekleyin.")
                .setPositiveButton("Kişi ekle") { _, _ -> ac(KisilerEkrani::class.java) }
                .setNegativeButton("112'yi ara") { _, _ -> ara112() }.show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Yardım iste")
            .setMessage("${kisiler.joinToString { it.ad }} kişisine konumunuzla birlikte SMS gönderilecek.")
            .setPositiveButton("Gönder") { _, _ -> IzlemeServisi.gonder(this, IzlemeServisi.SOS) }
            .setNeutralButton("112'yi ara") { _, _ -> ara112() }
            .setNegativeButton("Vazgeç", null).show()
    }

    private fun ara112() = ara112(this)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        uyarilariYenile()
    }

    companion object {
        fun ara112(a: Activity) {
            val i = if (a.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED)
                Intent(Intent.ACTION_CALL, Uri.parse("tel:112")) else Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
            try { a.startActivity(i) } catch (_: Exception) { a.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }
        }
    }
}
