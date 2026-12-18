package com.kalpizleyici.app

import android.os.Handler
import android.os.Looper

/**
 * Servisin anlık durumu. Servis yazar, ekranlar okur.
 * Değişiklikler ana iş parçacığında dinleyicilere bildirilir (en fazla saniyede 4 kez).
 */
object Durum {
    enum class Baglanti(val ad: String) {
        KAPALI("İzleme kapalı"),
        ARANIYOR("Sensör aranıyor…"),
        BAGLANIYOR("Bağlanıyor…"),
        BAGLI("Bağlı"),
    }

    @Volatile var izleniyor = false
    @Volatile var baglanti = Baglanti.KAPALI
    @Volatile var baglantiMesaji = ""
    @Volatile var sensorAdi = ""
    @Volatile var pil: Int? = null
    @Volatile var temas: Boolean? = null
    @Volatile var nabiz: Double? = null
    @Volatile var stSapma: Double? = null
    @Volatile var stDurum: Degerlendirici.StDurum = Degerlendirici.StDurum.OLCULEMIYOR
    @Volatile var referansAdi: String? = null
    @Volatile var durus: Durus? = null
    @Volatile var aktivite = Aktivite.BILINMIYOR
    @Volatile var duzensizlik: Double? = null
    @Volatile var medyanAtim: FloatArray? = null
    @Volatile var referansAtim: FloatArray? = null
    @Volatile var fs = 130.0
    @Volatile var sonOzetZamani = 0L

    /** Kırmızı alarm sürüyorsa */
    @Volatile var aktifAlarm: Uyari? = null
    @Volatile var geriSayimBitis = 0L
    @Volatile var smsGonderildi = false

    /** Referans kaydı: null değilse sürüyor (0..1) */
    @Volatile var referansIlerleme: Double? = null
    @Volatile var referansMesaji = ""

    // ---- Canlı EKG (1. kanal, son 6 saniye) ----
    private val kilit = Any()
    private var canli = FloatArray(6 * 250)
    private var canliIndeks = 0L

    fun canliBoyutAyarla(fs: Double) = synchronized(kilit) {
        val n = (6 * fs).toInt()
        if (canli.size != n) { canli = FloatArray(n); canliIndeks = 0 }
        this.fs = fs
    }

    fun canliEkle(ornekler: FloatArray) = synchronized(kilit) {
        for (v in ornekler) {
            canli[(canliIndeks % canli.size).toInt()] = v
            canliIndeks++
        }
    }

    /** Son örnekleri (eskiden yeniye) verir. */
    fun canliKopya(): FloatArray = synchronized(kilit) {
        val n = canli.size
        val out = FloatArray(n)
        val bas = canliIndeks - n
        for (i in 0 until n) {
            val k = bas + i
            out[i] = if (k < 0) Float.NaN else canli[(k % n).toInt()]
        }
        out
    }

    // ---- Dinleyiciler ----
    private val ana = Handler(Looper.getMainLooper())
    private val dinleyiciler = ArrayList<() -> Unit>()
    @Volatile private var bekliyor = false

    fun dinle(f: () -> Unit) { dinleyiciler.add(f) }
    fun birak(f: () -> Unit) { dinleyiciler.remove(f) }

    fun bildir() {
        if (bekliyor) return
        bekliyor = true
        ana.postDelayed({
            bekliyor = false
            ArrayList(dinleyiciler).forEach { it() }
        }, 250)
    }

    fun sifirla() {
        nabiz = null; stSapma = null; stDurum = Degerlendirici.StDurum.OLCULEMIYOR
        referansAdi = null; durus = null; aktivite = Aktivite.BILINMIYOR; duzensizlik = null
        medyanAtim = null; temas = null; pil = null
    }
}
