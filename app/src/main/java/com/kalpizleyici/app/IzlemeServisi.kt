package com.kalpizleyici.app

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import org.json.JSONObject
import kotlin.math.abs

/**
 * 7/24 çalışan ön plan servisi: sensöre bağlanır, EKG'yi analiz eder, uyarı verir, kayıt tutar.
 */
class IzlemeServisi : Service(), SensorDinleyici {

    companion object {
        const val BASLAT = "baslat"
        const val DURDUR = "durdur"
        const val IYIYIM = "iyiyim"
        const val YARDIM = "yardim"
        const val SOS = "sos"
        const val AGRI = "agri"
        const val REFERANS = "referans"
        const val REFERANS_IPTAL = "referans_iptal"
        const val YENILE = "yenile"
        const val TEST_ALARM = "test_alarm"
        const val EK_REFERANS_ADI = "referansAdi"
        const val TAG = "KalpServis"

        fun gonder(ctx: Context, eylem: String, ek: Intent.() -> Unit = {}) {
            val i = Intent(ctx, IzlemeServisi::class.java).setAction(eylem).apply(ek)
            if (eylem == BASLAT) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private lateinit var ayarlar: Ayarlar
    private lateinit var uyari: UyariYonetici
    private lateinit var kayit: Kayit
    private val degerlendirici = Degerlendirici()
    private val durusTakip = DurusTakip()
    private val ana = Handler(Looper.getMainLooper())
    private val analizIs = HandlerThread("analiz").apply { start() }
    private val h = Handler(analizIs.looper)

    private var sensor: Sensor? = null
    private var fs = 130.0
    private var kanalSayisi = 1
    /** Nabız, canlı EKG ve duraklama için kullanılan kanal (en temiz sinyal) */
    @Volatile private var anaKanal = 0
    private var analizler: List<EkgAnaliz> = emptyList()
    private var sonOzetler = arrayOfNulls<EkgAnaliz.Ozet>(2)
    private var referanslar: List<Referans> = emptyList()
    private var wakeLock: PowerManager.WakeLock? = null

    // zamanlar (ms)
    private var sonAtim = 0L
    private var sonVeri = 0L
    private var temasYokBas = 0L
    private var baglantiYokBas = 0L
    private var izlemeBas = 0L

    // referans kaydı
    private var refAdi: String? = null
    private var refBas = 0L
    private val refOlcumler = ArrayList<Pair<List<EkgAnaliz.AtimOlcumu?>, Durus?>>()
    private var refAtim: FloatArray? = null
    private var refNabiz = ArrayList<Double>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ayarlar = Ayarlar(this)
        uyari = UyariYonetici(this, ayarlar)
        kayit = Kayit(this)
        uyari.olayKaydet = { tur, mesaj -> h.post { kayit.olay(tur, null, mesaj, System.currentTimeMillis(), ekgKaydet = false) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: BASLAT) {
            BASLAT -> baslat()
            DURDUR -> { durdur(); return START_NOT_STICKY }
            IYIYIM -> {
                Durum.aktifAlarm?.let { degerlendirici.sustur(it.tur, it.seviye, System.currentTimeMillis()) }
                uyari.iyiyim()
            }
            YARDIM -> uyari.yardimCagir(Durum.nabiz)
            SOS -> {
                uyari.sos(Durum.nabiz)
                h.post { kayit.olay("sos", "KIRMIZI", "SOS düğmesine basıldı", System.currentTimeMillis(), anlik()) }
            }
            AGRI -> h.post {
                val t = System.currentTimeMillis()
                kayit.olay("agri", null, "Göğüs ağrısı bildirildi", t, anlik())
            }
            REFERANS -> h.post { referansBaslat(intent?.getStringExtra(EK_REFERANS_ADI) ?: "Referans") }
            REFERANS_IPTAL -> h.post { refAdi = null; Durum.referansIlerleme = null; Durum.referansMesaji = ""; Durum.bildir() }
            TEST_ALARM -> uyari.testAlarm()
            YENILE -> h.post { referanslar = ayarlar.referanslar; degerlendirici.esikler = ayarlar.esikler }
        }
        if (!Durum.izleniyor && intent?.action != BASLAT) {
            // izleme kapalıyken yalnızca bir düğme için çalıştırıldı: SMS/konum işi bitsin diye biraz bekle
            ana.removeCallbacks(bosIseDurdur)
            ana.postDelayed(bosIseDurdur, 30_000)
        }
        return START_STICKY
    }

    private val bosIseDurdur: Runnable = object : Runnable {
        override fun run() {
            if (Durum.izleniyor) return
            if (Durum.aktifAlarm != null) { ana.postDelayed(this, 30_000); return }
            stopSelf()
        }
    }

    private fun anlik(): JSONObject = JSONObject()
        .put("nabiz", Durum.nabiz ?: JSONObject.NULL)
        .put("st_sapma_uv", Durum.stSapma ?: JSONObject.NULL)
        .put("st_durum", Durum.stDurum.ad)
        .put("referans", Durum.referansAdi ?: JSONObject.NULL)

    private fun baslat() {
        val tur = ayarlar.sensorTuru
        val bildirim = izlemeBildirimi("Başlatılıyor…")
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                var tip = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                if (Build.VERSION.SDK_INT >= 30 && konumIzni()) tip = tip or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                try {
                    startForeground(UyariYonetici.BILDIRIM_IZLEME, bildirim, tip)
                } catch (e: Exception) {
                    // ör. arka planda konum tipiyle başlatılamaz
                    startForeground(UyariYonetici.BILDIRIM_IZLEME, bildirim, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                }
            } else startForeground(UyariYonetici.BILDIRIM_IZLEME, bildirim)
        } catch (e: Exception) {
            Log.e(TAG, "ön plan servisi başlatılamadı", e)
            Durum.baglantiMesaji = "Başlatılamadı: ${e.message}"
            Durum.bildir()
            stopSelf()
            return
        }
        if (Durum.izleniyor) return
        if (tur == null || (tur != Ayarlar.SensorTuru.DENEME && ayarlar.sensorAdres == null)) {
            Durum.baglantiMesaji = "Önce sensör seçin"
            Durum.bildir()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        Durum.izleniyor = true
        ayarlar.izlemeAcik = true
        izlemeBas = System.currentTimeMillis()
        Durum.sifirla()
        referanslar = ayarlar.referanslar
        degerlendirici.esikler = ayarlar.esikler
        degerlendirici.sifirla()
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KalpIzleyici:izleme").apply { acquire() }
        val s = when (tur) {
            Ayarlar.SensorTuru.POLAR_H10 -> PolarH10(this, ayarlar.sensorAdres!!, this)
            Ayarlar.SensorTuru.KALP_SENSORU -> KalpSensoru(this, ayarlar.sensorAdres!!, this)
            Ayarlar.SensorTuru.DENEME -> DenemeSensoru(this) { ayarlar.denemeStCokmesi }
        }
        Durum.sensorAdi = if (tur == Ayarlar.SensorTuru.DENEME) "Deneme modu" else (ayarlar.sensorAdi ?: tur.ad)
        sensor = s
        h.post { bicimKur(if (tur == Ayarlar.SensorTuru.POLAR_H10) 130.0 else 250.0, 1) }
        s.baslat()
        h.post(bekci)
        h.post { kayit.temizle(ayarlar.kayitGun) }
        Durum.bildir()
    }

    private fun durdur() {
        Durum.izleniyor = false
        ayarlar.izlemeAcik = false
        sensor?.durdur()
        sensor = null
        h.removeCallbacksAndMessages(null)
        h.post { kayit.kapat() }
        uyari.alarmiBitir()
        try { wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        Durum.baglanti = Durum.Baglanti.KAPALI
        Durum.baglantiMesaji = ""
        Durum.referansIlerleme = null
        Durum.bildir()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ana.removeCallbacksAndMessages(null)
        uyari.alarmiBitir()
        if (Durum.izleniyor) {
            sensor?.durdur()
            Durum.izleniyor = false
            Durum.baglanti = Durum.Baglanti.KAPALI
        }
        try { wakeLock?.release() } catch (_: Exception) {}
        h.post { kayit.kapat() }
        analizIs.quitSafely()
        super.onDestroy()
    }

    private fun konumIzni() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun izlemeBildirimi(metin: String): Notification {
        val ac = PendingIntent.getActivity(this, 0, Intent(this, AnaEkran::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, UyariYonetici.KANAL_IZLEME)
            .setSmallIcon(R.drawable.ic_kalp)
            .setContentTitle("Kalp İzleyici")
            .setContentText(metin)
            .setOngoing(true)
            .setContentIntent(ac)
            .build()
    }

    private var sonBildirimMetni = ""
    private fun bildirimGuncelle() {
        val nb = Durum.nabiz?.let { "Nabız ${it.toInt()}" } ?: "Nabız —"
        val st = Durum.stSapma?.let { "ST %+.1f mm".format(it / 100.0) } ?: "ST ${Durum.stDurum.ad.lowercase()}"
        val metin = if (Durum.baglanti == Durum.Baglanti.BAGLI) "$nb · $st" else Durum.baglanti.ad
        if (metin == sonBildirimMetni) return
        sonBildirimMetni = metin
        try { getSystemService(android.app.NotificationManager::class.java).notify(UyariYonetici.BILDIRIM_IZLEME, izlemeBildirimi(metin)) }
        catch (_: SecurityException) {}
    }

    // ================= Sensör verileri (sensörün iş parçacığından) =================

    override fun bicim(fs: Double, kanal: Int) { h.post { bicimKur(fs, kanal) } }

    private fun bicimKur(fs: Double, kanal: Int) {
        if (fs == this.fs && kanal == kanalSayisi && analizler.isNotEmpty()) return
        this.fs = fs
        kanalSayisi = kanal
        analizler = (0 until kanal).map { k ->
            EkgAnaliz(fs).also { a ->
                a.ozetGeldi = { o -> ozetGeldi(k, o) }
                a.atimGeldi = { _, _ -> if (k == anaKanal) sonAtim = System.currentTimeMillis() }
                a.duraklamaGeldi = { _, sn -> if (k == anaKanal) duraklama(sn) }
            }
        }
        sonOzetler = arrayOfNulls(kanal)
        anaKanal = 0
        kayit.bicim(fs, kanal)
        Durum.canliBoyutAyarla(fs)
    }

    override fun ekg(kanallar: Array<FloatArray>) {
        h.post {
            val simdi = System.currentTimeMillis()
            if (kanallar.size != kanalSayisi) bicimKur(fs, kanallar.size)
            // veri bir süre kesildiyse (bağlantı koptu) atım sayacı baştan başlasın: yanlış "atım yok" alarmı olmasın
            if (simdi - sonVeri > 3000) sonAtim = simdi
            sonVeri = simdi
            for ((k, a) in analizler.withIndex()) {
                val dizi = kanallar.getOrNull(k) ?: continue
                for (v in dizi) a.ornekEkle(v.toDouble())
            }
            val ak = anaKanal.coerceIn(0, kanallar.size - 1)
            Durum.canliEkle(kanallar[ak])
            kayit.ekg(kanallar, simdi, ak)
        }
    }

    override fun ivme(x: FloatArray, y: FloatArray, z: FloatArray) {
        val t = System.currentTimeMillis()
        for (i in x.indices) durusTakip.ekle(x[i].toDouble(), y[i].toDouble(), z[i].toDouble(), t)
    }

    override fun baglanti(durum: Durum.Baglanti, mesaj: String) {
        h.post {
            val onceki = Durum.baglanti
            if (!Durum.izleniyor && durum != Durum.Baglanti.KAPALI) return@post
            Durum.baglanti = durum
            Durum.baglantiMesaji = mesaj
            if (durum == Durum.Baglanti.BAGLI) baglantiYokBas = 0
            else if (onceki == Durum.Baglanti.BAGLI || baglantiYokBas == 0L) {
                baglantiYokBas = System.currentTimeMillis()
                analizler.forEach { it.sifirla() }
                if (onceki == Durum.Baglanti.BAGLI) kayit.olay("baglanti", null, "Sensör bağlantısı koptu", baglantiYokBas, ekgKaydet = false)
            }
            Durum.bildir()
            ana.post { bildirimGuncelle() }
        }
    }

    override fun temas(var_: Boolean?) {
        h.post {
            if (Durum.temas != var_) {
                Durum.temas = var_
                temasYokBas = if (var_ == false) System.currentTimeMillis() else 0
                if (var_ == true) sonAtim = System.currentTimeMillis()
                Durum.bildir()
            }
        }
    }

    override fun pil(yuzde: Int) {
        h.post {
            val onceki = Durum.pil
            Durum.pil = yuzde
            if (yuzde <= 15 && (onceki == null || onceki > 15)) {
                degerlendirici.basit(UyariTuru.PIL_DUSUK, Seviye.SARI, "Sensör pili %$yuzde. Yakında şarj edin.", System.currentTimeMillis())
                    ?.let { uyar(it) }
            }
            Durum.bildir()
        }
    }

    // ================= Analiz =================

    private fun duraklama(sn: Double) {
        if (Durum.temas == false) return
        degerlendirici.duraklama(sn, System.currentTimeMillis())?.let { uyar(it) }
    }

    /** Her saniye: atım yok / temas yok / bağlantı yok kontrolleri */
    private val bekci = object : Runnable {
        override fun run() {
            val t = System.currentTimeMillis()
            val e = degerlendirici.esikler
            val bagli = Durum.baglanti == Durum.Baglanti.BAGLI
            val veriAkiyor = t - sonVeri < 3000
            // Atım yok: veri geliyor, temas var (ya da bilinmiyor), ama atım yok
            if (bagli && veriAkiyor && Durum.temas != false && sonAtim > 0 && t - izlemeBas > 30_000) {
                val sn = (t - sonAtim) / 1000.0
                if (sn >= e.atimYokSn) degerlendirici.atimYok(sn, t)?.let { uyar(it) }
            }
            if (Durum.temas == false && temasYokBas > 0 && t - temasYokBas > 60_000) {
                degerlendirici.basit(UyariTuru.TEMAS_YOK, Seviye.SARI,
                    "1 dakikadır sensör cilde temas etmiyor. Bandı/elektrotları kontrol edin. Şu an izleme yapılamıyor.", t)?.let { uyar(it) }
            }
            if (!bagli && baglantiYokBas > 0 && t - baglantiYokBas > 60_000) {
                degerlendirici.basit(UyariTuru.BAGLANTI_YOK, Seviye.SARI,
                    "1 dakikadır sensöre bağlanılamıyor. Şu an izleme yapılamıyor. Sensörün açık ve yakında olduğundan emin olun.", t)
                    ?.let { uyar(it) }
            }
            if (bagli && !veriAkiyor && sonVeri > 0 && t - sonVeri > 15_000) {
                Durum.baglantiMesaji = "Veri gelmiyor"
            }
            h.postDelayed(this, 1000)
        }
    }

    private fun ozetGeldi(kanal: Int, o: EkgAnaliz.Ozet) {
        if (kanal < sonOzetler.size) sonOzetler[kanal] = o
        // tüm kanalların özeti aynı anda üretilir; sonuncusu gelince değerlendir
        if (kanal != sonOzetler.size - 1) return
        val enIyi = sonOzetler.indices.maxByOrNull { i ->
            val x = sonOzetler[i]
            if (x == null) -1 else x.kabulEdilen * 1000 + x.atimSayisi
        } ?: 0
        val mevcut = sonOzetler.getOrNull(anaKanal)
        val aday = sonOzetler[enIyi]
        if (enIyi != anaKanal && aday != null && (mevcut == null || aday.kabulEdilen > mevcut.kabulEdilen + 3)) anaKanal = enIyi
        @Suppress("NAME_SHADOWING")
        val o = sonOzetler[anaKanal] ?: o
        val t = System.currentTimeMillis()
        val (durus, aktivite) = durusTakip.ozet(t)
        // ölçüm, temas yokken anlamsız
        val temasVar = Durum.temas != false
        val olcumler = sonOzetler.map { if (temasVar) it?.olcum else null }
        val girdi = Degerlendirici.Girdi(
            zaman = t,
            nabiz = if (temasVar) o.nabiz else null,
            kanallar = olcumler.map { it?.let { m -> Degerlendirici.KanalOlcum(m.st, m.rGenlik) } },
            durus = durus,
            aktivite = aktivite,
            duzensizlik = if (temasVar) o.duzensizlik else null,
            sensor = sensor?.kimlik ?: "",
        )
        val s = degerlendirici.degerlendir(girdi, referanslar)
        Durum.nabiz = girdi.nabiz
        Durum.stSapma = s.stSapma
        Durum.stDurum = s.stDurum
        Durum.referansAdi = s.referans?.ad
        Durum.referansAtim = s.referans?.atim
        Durum.durus = durus
        Durum.aktivite = aktivite
        Durum.duzensizlik = girdi.duzensizlik
        Durum.medyanAtim = o.medyanAtim
        Durum.sonOzetZamani = t
        Durum.bildir()
        ana.post { bildirimGuncelle() }

        kayit.ozet(t, girdi.nabiz, olcumler.map { it?.st }, s.stSapma, s.stDurum.name, s.referans?.ad,
            durus, aktivite, girdi.duzensizlik, Durum.temas, Durum.pil)
        s.uyarilar.forEach { uyar(it) }
        if (refAdi != null) referansAdimi(olcumler, durus, aktivite, o)
    }

    private fun uyar(u: Uyari) {
        Log.i(TAG, "UYARI ${u.seviye} ${u.tur}: ${u.mesaj}")
        kayit.olay("uyari", u.seviye.name, "${u.tur.ad}: ${u.mesaj}", u.zaman, anlik())
        val nb = Durum.nabiz
        ana.post { uyari.goster(u, nb) }
    }

    // ================= Referans kaydı =================

    private fun referansBaslat(ad: String) {
        refAdi = ad
        refBas = System.currentTimeMillis()
        refOlcumler.clear(); refNabiz.clear(); refAtim = null
        Durum.referansIlerleme = 0.0
        Durum.referansMesaji = "Sakin durun, kıpırdamayın…"
        Durum.bildir()
    }

    private fun mesajiTemizle() {
        val m = Durum.referansMesaji
        ana.postDelayed({ if (Durum.referansMesaji == m && Durum.referansIlerleme == null) { Durum.referansMesaji = ""; Durum.bildir() } }, 20_000)
    }

    private fun referansAdimi(olcumler: List<EkgAnaliz.AtimOlcumu?>, durus: Durus?, aktivite: Aktivite, o: EkgAnaliz.Ozet) {
        val t = System.currentTimeMillis()
        if (t - refBas > 4 * 60_000L) {
            refAdi = null
            Durum.referansIlerleme = null
            Durum.referansMesaji = "Referans kaydedilemedi: sinyal yeterince temiz değil. Elektrotları/bandı kontrol edip tekrar deneyin."
            mesajiTemizle()
            Durum.bildir()
            return
        }
        val uygun = olcumler.isNotEmpty() && olcumler[0] != null && aktivite != Aktivite.YOGUN &&
            (refOlcumler.isEmpty() || durus == null || refOlcumler[0].second == null || refOlcumler[0].second!!.aci(durus) < 20)
        if (!uygun) {
            Durum.referansMesaji = if (aktivite == Aktivite.YOGUN) "Çok hareket var, sakin durun…" else "Sinyal bekleniyor…"
            if (refOlcumler.isNotEmpty() && durus != null && refOlcumler[0].second?.let { it.aci(durus) >= 20 } == true) {
                refOlcumler.clear(); refNabiz.clear()
                Durum.referansMesaji = "Duruşunuz değişti, baştan alınıyor…"
            }
            Durum.referansIlerleme = refOlcumler.size / 6.0
            Durum.bildir()
            return
        }
        refOlcumler.add(olcumler to durus)
        o.nabiz?.let { refNabiz.add(it) }
        refAtim = o.medyanAtim
        Durum.referansIlerleme = refOlcumler.size / 6.0
        Durum.referansMesaji = "Kaydediliyor… (${refOlcumler.size * 10}/60 sn)"
        if (refOlcumler.size >= 6) {
            val k = kanalSayisi
            val st = DoubleArray(k) { c -> EkgAnaliz.medyan(refOlcumler.mapNotNull { it.first.getOrNull(c)?.st }.ifEmpty { listOf(0.0) }) }
            val r = DoubleArray(k) { c -> EkgAnaliz.medyan(refOlcumler.mapNotNull { it.first.getOrNull(c)?.rGenlik }.ifEmpty { listOf(1.0) }) }
            val ref = Referans(
                ad = refAdi!!, sensor = sensor?.kimlik ?: "", durus = refOlcumler[0].second,
                st = st, rGenlik = r, nabiz = if (refNabiz.isEmpty()) 0.0 else refNabiz.average(),
                zaman = t, fs = fs, atim = refAtim,
            )
            // aynı sensör + aynı duruş (ya da aynı ad) için eskisini değiştir
            val eski = ayarlar.referanslar.filterNot {
                it.sensor == ref.sensor && (it.ad == ref.ad ||
                    (it.durus != null && ref.durus != null && it.durus.aci(ref.durus) < 30) ||
                    (it.durus == null && ref.durus == null))
            }
            ayarlar.referanslar = eski + ref
            referanslar = ayarlar.referanslar
            kayit.olay("referans", null, "Referans kaydedildi: ${ref.ad} (ST %.0f µV, nabız %.0f)".format(st[0], ref.nabiz), t, ekgKaydet = true)
            refAdi = null
            Durum.referansIlerleme = null
            Durum.referansMesaji = "Referans kaydedildi: ${ref.ad}"
            mesajiTemizle()
        }
        Durum.bildir()
    }
}
