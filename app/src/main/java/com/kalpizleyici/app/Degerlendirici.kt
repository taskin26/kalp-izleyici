package com.kalpizleyici.app

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Analiz sonuçlarını eşiklerle karşılaştırıp uyarı üretir.
 * Android'den bağımsızdır; birim testlerle denenir.
 */
class Degerlendirici(var esikler: Esikler = Esikler()) {

    class KanalOlcum(val st: Double, val rGenlik: Double)

    class Girdi(
        val zaman: Long,                 // ms
        val nabiz: Double?,
        val kanallar: List<KanalOlcum?>, // ölçülemeyen kanal null
        val durus: Durus?,
        val aktivite: Aktivite,
        val duzensizlik: Double?,
        val sensor: String,
    )

    enum class StDurum(val ad: String) {
        NORMAL("Normal"),
        HAFIF("Sınırda"),
        YUKSEK("Yüksek"),
        OLCULEMIYOR("Ölçülemiyor"),
        REFERANS_YOK("Referans yok"),
        ELEKTROT("Elektrot yeri değişmiş olabilir"),
    }

    class Sonuc(
        val stSapma: Double?,        // µV, işaretli (eksi = çökme)
        val stDurum: StDurum,
        val referans: Referans?,
        val uyarilar: List<Uyari>,
    )

    private val baslangic = HashMap<String, Long>()   // koşul -> ilk görüldüğü an
    private val sonGorulme = HashMap<String, Long>()
    private val sonUyari = HashMap<UyariTuru, Pair<Long, Seviye>>()
    private val susturma = HashMap<UyariTuru, Pair<Long, Seviye>>()

    /** Kişi "iyiyim" dediğinde bu tür, bu seviyede bir süre tekrar çalmasın (daha ağır seviye yine çalar). */
    fun sustur(tur: UyariTuru, seviye: Seviye, simdi: Long, dakika: Int = 30) {
        susturma[tur] = (simdi + dakika * 60_000L) to seviye
    }

    fun sifirla() {
        baslangic.clear(); sonGorulme.clear()
    }

    /** Koşul ne kadar süredir (ms) kesintisiz doğru? tolerans: kısa ölçüm boşluklarını yok say. */
    private fun sure(anahtar: String, dogru: Boolean?, simdi: Long, toleransMs: Long = 0): Long {
        when (dogru) {
            true -> {
                baslangic.putIfAbsent(anahtar, simdi)
                sonGorulme[anahtar] = simdi
            }
            false -> { baslangic.remove(anahtar); sonGorulme.remove(anahtar) }
            null -> {   // bilinmiyor: tolerans süresi içinde koşulu koru
                val s = sonGorulme[anahtar]
                if (s == null || simdi - s > toleransMs) { baslangic.remove(anahtar); sonGorulme.remove(anahtar) }
            }
        }
        val b = baslangic[anahtar] ?: return 0
        return simdi - b
    }

    /** Uyarı tekrar gösterilmeli mi? Aynı tür aynı seviyede yakın zamanda verildiyse hayır. */
    fun izinVer(u: Uyari): Boolean {
        val sus = susturma[u.tur]
        val her = u.tur == UyariTuru.ATIM_YOK || u.tur == UyariTuru.DURAKLAMA || u.tur == UyariTuru.SOS
        if (!her && sus != null && u.zaman < sus.first && u.seviye.oncelik <= sus.second.oncelik) return false
        val onceki = sonUyari[u.tur]
        val bekleme = when {
            u.tur == UyariTuru.SOS || u.tur == UyariTuru.AGRI -> 0L
            u.seviye == Seviye.KIRMIZI -> 5 * 60_000L
            else -> 15 * 60_000L
        }
        if (onceki != null && u.zaman - onceki.first < bekleme && u.seviye.oncelik <= onceki.second.oncelik) return false
        sonUyari[u.tur] = u.zaman to u.seviye
        return true
    }

    fun referansBul(referanslar: List<Referans>, sensor: String, durus: Durus?): Referans? {
        val uygun = referanslar.filter { it.sensor == sensor }
        if (uygun.isEmpty()) return null
        if (durus == null) {
            // ivmeölçer yok: duruşsuz referans varsa onu, yoksa en yenisini kullan
            return uygun.firstOrNull { it.durus == null } ?: uygun.maxByOrNull { it.zaman }
        }
        val adaylar = uygun.filter { it.durus != null }
        if (adaylar.isEmpty()) return uygun.firstOrNull { it.durus == null }
        val en = adaylar.minByOrNull { it.durus!!.aci(durus) }!!
        return if (en.durus!!.aci(durus) <= 35.0) en else null
    }

    fun degerlendir(g: Girdi, referanslar: List<Referans>): Sonuc {
        val e = esikler
        val t = g.zaman
        val uyarilar = ArrayList<Uyari>()
        fun ekle(tur: UyariTuru, sev: Seviye, mesaj: String) {
            val u = Uyari(tur, sev, mesaj, t)
            if (izinVer(u)) uyarilar.add(u)
        }

        // ---- ST ----
        val ref = referansBul(referanslar, g.sensor, g.durus)
        var sapma: Double? = null
        var stDurum: StDurum
        var elektrot = false
        if (g.kanallar.all { it == null }) {
            stDurum = StDurum.OLCULEMIYOR
        } else if (ref == null) {
            stDurum = StDurum.REFERANS_YOK
        } else {
            for ((k, o) in g.kanallar.withIndex()) {
                if (o == null || k >= ref.st.size) continue
                val oran = if (ref.rGenlik[k] != 0.0) o.rGenlik / ref.rGenlik[k] else 1.0
                if (oran < 0.6 || oran > 1.6) { elektrot = true; continue }
                val s = o.st - ref.st[k]
                if (sapma == null || abs(s) > abs(sapma)) sapma = s
            }
            stDurum = when {
                sapma == null && elektrot -> StDurum.ELEKTROT
                sapma == null -> StDurum.OLCULEMIYOR
                abs(sapma) >= e.stTuruncu -> StDurum.YUKSEK
                abs(sapma) >= 0.6 * e.stTuruncu -> StDurum.HAFIF
                else -> StDurum.NORMAL
            }
        }
        val olculdu: Boolean? = if (sapma == null) null else true
        val turuncuSure = sure("st1", if (olculdu == null) null else abs(sapma!!) >= e.stTuruncu, t, 60_000)
        val kirmiziSure = sure("st2", if (olculdu == null) null else abs(sapma!!) >= e.stKirmizi, t, 60_000)
        val mm = if (sapma != null) "%.1f".format(sapma / 100.0) else "?"
        val yon = if ((sapma ?: 0.0) < 0) "çökme" else "yükselme"
        if (kirmiziSure >= e.stSureSn * 1000L || turuncuSure >= e.stUzunSureDk * 60_000L) {
            ekle(UyariTuru.ST, Seviye.KIRMIZI,
                "ST'de $mm mm $yon (${(maxOf(kirmiziSure, turuncuSure) / 60_000.0).roundToInt()} dakikadır). " +
                    "Göğüs ağrısı, nefes darlığı veya terleme varsa hemen 112'yi arayın.")
        } else if (turuncuSure >= e.stSureSn * 1000L) {
            ekle(UyariTuru.ST, Seviye.TURUNCU,
                "ST'de $mm mm $yon. Dinlenin. Ağrı varsa ya da geçmiyorsa doktorunuza veya 112'ye başvurun.")
        }
        if (elektrot && sure("elektrot", true, t) >= 60_000L) {
            ekle(UyariTuru.ELEKTROT, Seviye.SARI,
                "EKG şekli referanstan çok farklı. Elektrotları değiştirdiyseniz yeni referans kaydedin.")
        } else if (!elektrot) sure("elektrot", false, t)

        // ---- Nabız ----
        val nb = g.nabiz
        val hareketli = g.aktivite == Aktivite.YOGUN
        val cokYuksek = sure("hr3", nb?.let { it > e.nabizCokYuksek }, t, 30_000)
        val yuksek = sure("hr2", nb?.let { it > e.nabizYuksek && !hareketli }, t, 30_000)
        val cokDusuk = sure("hr1", nb?.let { it < e.nabizCokDusuk }, t, 30_000)
        val dusuk = sure("hr0", nb?.let { it < e.nabizDusuk }, t, 30_000)
        val nbYazi = nb?.roundToInt()?.toString() ?: "?"
        when {
            cokYuksek >= 60_000 -> ekle(UyariTuru.NABIZ_YUKSEK, Seviye.KIRMIZI, "Nabız çok yüksek: $nbYazi/dk (1 dakikadır).")
            yuksek >= 120_000 -> ekle(UyariTuru.NABIZ_YUKSEK, Seviye.TURUNCU, "Dinlenirken nabız yüksek: $nbYazi/dk (2 dakikadır).")
        }
        when {
            cokDusuk >= 30_000 -> ekle(UyariTuru.NABIZ_DUSUK, Seviye.KIRMIZI, "Nabız çok düşük: $nbYazi/dk.")
            dusuk >= 60_000 -> ekle(UyariTuru.NABIZ_DUSUK, Seviye.TURUNCU, "Nabız düşük: $nbYazi/dk (1 dakikadır).")
        }

        // ---- Ritim ----
        if (e.duzensizlikUyar) {
            val d = sure("duz", g.duzensizlik?.let { it > 0.10 }, t, 60_000)
            if (d >= 5 * 60_000L) ekle(UyariTuru.DUZENSIZ, Seviye.SARI,
                "Kalp ritmi 5 dakikadır düzensiz görünüyor (atriyal fibrilasyon olabilir). Doktorunuza danışın.")
        }
        return Sonuc(sapma, stDurum, ref, uyarilar)
    }

    fun duraklama(sn: Double, zaman: Long): Uyari? {
        val e = esikler
        if (sn < e.duraklamaSn) return null
        val sev = if (sn >= e.duraklamaKirmiziSn) Seviye.KIRMIZI else Seviye.TURUNCU
        val u = Uyari(UyariTuru.DURAKLAMA, sev, "Kalp atımları arasında %.1f saniyelik duraklama.".format(sn), zaman)
        return if (izinVer(u)) u else null
    }

    fun atimYok(sn: Double, zaman: Long): Uyari? {
        val u = Uyari(UyariTuru.ATIM_YOK, Seviye.KIRMIZI,
            "${sn.roundToInt()} saniyedir kalp atımı algılanamıyor. Sensör yerinden çıkmış olabilir; " +
                "çıkmadıysa ve kendinizi kötü hissediyorsanız hemen yardım isteyin.", zaman)
        return if (izinVer(u)) u else null
    }

    fun basit(tur: UyariTuru, sev: Seviye, mesaj: String, zaman: Long): Uyari? {
        val u = Uyari(tur, sev, mesaj, zaman)
        return if (izinVer(u)) u else null
    }
}
