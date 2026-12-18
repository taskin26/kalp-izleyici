package com.kalpizleyici.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Gerçek zamanlı, tek kanallı EKG analizcisi.
 *
 * bilgisayar/kalp_analiz.py ile aynı algoritmadır (orada test edilir).
 * - Atım tespiti: sadeleştirilmiş Pan-Tompkins
 * - Her atım, kendisinden sonraki atımla birlikte PR noktaları arasından
 *   geçen doğru çıkarılarak taban kaymasından temizlenir
 * - Her 10 saniyede son 30 saniyenin temiz atımlarından medyan atım çıkarılır,
 *   üzerinde izoelektrik hat, J noktası ve ST seviyesi ölçülür
 *
 * Birim: mikrovolt (µV). 1 mm EKG kağıdı = 100 µV.
 */
class EkgAnaliz(val fs: Double) {

    data class AtimOlcumu(
        val izo: Double,
        val j: Int,
        val stIndeks: Int,
        val st: Double,
        val rGenlik: Double,
    )

    class Ozet(
        val ornek: Long,
        val nabiz: Double?,
        val atimSayisi: Int,
        val kabulEdilen: Int,
        val olcum: AtimOlcumu?,
        val duzensizlik: Double?,
        val medyanAtim: FloatArray?,
    )

    private class Atim(val r: Long, val rr: Int, val kabul: Boolean, val pencere: FloatArray)

    /** Yeni özet üretildiğinde çağrılır. */
    var ozetGeldi: ((Ozet) -> Unit)? = null
    /** Bir atım algılandığında çağrılır (R örnek numarası, RR örnek sayısı; ilk atımda 0). */
    var atimGeldi: ((Long, Int) -> Unit)? = null
    /** 3 saniyeden uzun duraklama: (R örnek numarası, saniye) */
    var duraklamaGeldi: ((Long, Double) -> Unit)? = null

    val ONCE = ms(200.0)
    val SONRA = ms(400.0)
    private val MA_HP = ms(300.0)
    private val LP = ms(23.0)
    private val TUREV = ms(15.0)
    private val MWI = ms(150.0)
    private val REFRAKTER = ms(250.0)
    private val OGRENME = ms(2000.0)
    private val OZET_ARALIK = ms(10_000.0)
    private val OZET_PENCERE = ms(30_000.0)
    private val TAMPON = ms(12_000.0)

    private val ham = DoubleArray(TAMPON)
    private val hp = DoubleArray(TAMPON)
    private val lp = DoubleArray(TAMPON)
    private val kare = DoubleArray(TAMPON)
    private val mwi = DoubleArray(TAMPON)

    var n = 0L
        private set
    private var maToplam = 0.0
    private var lpToplam = 0.0
    private var mwiToplam = 0.0
    private var ogrenmeBas = 0L
    private var ogreniyor = true
    private var ogrMax = 0.0
    private var ogrToplam = 0.0
    private var ogrHpMax = 0.0
    private var ogrHpMin = 0.0
    private var kutup = 1.0
    private var spk = 0.0
    private var npk = 0.0
    private var qrsIcinde = false
    private var adayMax = 0.0
    private var adayI = 0L
    var sonR = -1_000_000_000L
        private set
    private val bekleyen = ArrayDeque<LongArray>()   // [r, rr]
    private val atimlar = ArrayDeque<Atim>()
    private val rrListesi = ArrayDeque<LongArray>()  // [r, rr]
    private var sablon: FloatArray? = null
    private var sonrakiOzet = OZET_ARALIK.toLong()

    fun ms(milisaniye: Double): Int = max(1, (milisaniye * fs / 1000.0).roundToInt())

    private fun al(dizi: DoubleArray, i: Long): Double = dizi[Math.floorMod(i, TAMPON.toLong()).toInt()]

    fun rrOrtalama(): Double? {
        if (rrListesi.size < 3) return null
        var t = 0.0
        var adet = 0
        for (k in max(0, rrListesi.size - 8) until rrListesi.size) {
            t += rrListesi[k][1]; adet++
        }
        return t / adet
    }

    /** Analizci sıfırdan başlasın (ör. bağlantı koptu, sinyal kesildi). */
    fun sifirla() {
        n = 0; maToplam = 0.0; lpToplam = 0.0; mwiToplam = 0.0
        ham.fill(0.0); hp.fill(0.0); lp.fill(0.0); kare.fill(0.0); mwi.fill(0.0)
        ogrenmeBas = 0; ogreniyor = true; ogrMax = 0.0; ogrToplam = 0.0
        ogrHpMax = 0.0; ogrHpMin = 0.0; kutup = 1.0; spk = 0.0; npk = 0.0
        qrsIcinde = false; adayMax = 0.0; adayI = 0; sonR = -1_000_000_000L
        bekleyen.clear(); atimlar.clear(); rrListesi.clear()
        sonrakiOzet = OZET_ARALIK.toLong()
        // şablon korunur: aynı kişi, aynı elektrotlar
    }

    fun ornekEkle(uv: Double) {
        val n = this.n
        val i = Math.floorMod(n, TAMPON.toLong()).toInt()
        ham[i] = uv
        maToplam += uv
        if (n >= MA_HP) maToplam -= al(ham, n - MA_HP)
        val h = uv - maToplam / min(n + 1, MA_HP.toLong())
        hp[i] = h
        lpToplam += h
        if (n >= LP) lpToplam -= al(hp, n - LP)
        val l = lpToplam / LP
        lp[i] = l
        val d = if (n >= TUREV) l - al(lp, n - TUREV) else 0.0
        val k = d * d
        kare[i] = k
        mwiToplam += k
        if (n >= MWI) mwiToplam -= al(kare, n - MWI)
        val m = max(mwiToplam, 0.0) / MWI
        mwi[i] = m
        this.n = n + 1

        if (ogreniyor) {
            ogren(n, m, h)
        } else {
            algila(n, m)
            if (n - sonR > 5 * fs && n - ogrenmeBas > 5 * fs) ogrenmeyeBasla(n)
        }

        bekleyenleriIsle()
        if (this.n >= sonrakiOzet) {
            sonrakiOzet += OZET_ARALIK
            ozetUret()
        }
    }

    private fun ogrenmeyeBasla(n: Long) {
        ogreniyor = true
        ogrenmeBas = n
        ogrMax = 0.0; ogrToplam = 0.0; ogrHpMax = 0.0; ogrHpMin = 0.0
        qrsIcinde = false
    }

    private fun ogren(n: Long, m: Double, h: Double) {
        if (n - ogrenmeBas < MA_HP) return
        ogrMax = max(ogrMax, m)
        ogrToplam += m
        ogrHpMax = max(ogrHpMax, h)
        ogrHpMin = min(ogrHpMin, h)
        if (n - ogrenmeBas >= OGRENME) {
            val adet = OGRENME - MA_HP
            spk = 0.5 * ogrMax
            npk = 0.5 * ogrToplam / adet
            kutup = if (ogrHpMax >= -ogrHpMin) 1.0 else -1.0
            ogreniyor = false
        }
    }

    private fun esik(n: Long): Double {
        var e = npk + 0.25 * (spk - npk)
        val rr = rrOrtalama()
        if (rr != null && n - sonR > 1.66 * rr) e *= 0.5
        return e
    }

    private fun algila(n: Long, m: Double) {
        if (!qrsIcinde) {
            if (m > esik(n) && n - sonR > REFRAKTER) {
                qrsIcinde = true
                adayMax = m; adayI = n
            } else {
                val m1 = al(mwi, n - 1)
                val m2 = al(mwi, n - 2)
                if (m1 > m2 && m1 >= m) npk = 0.125 * m1 + 0.875 * npk
            }
            return
        }
        if (m > adayMax) { adayMax = m; adayI = n }
        if (m < 0.5 * adayMax || n - adayI > ms(300.0)) {
            qrsIcinde = false
            val bas = maxOf(adayI - ms(190.0), n - TAMPON + 1, 0L)
            var r = bas
            var en = Double.NEGATIVE_INFINITY
            var k = bas
            while (k <= adayI) {
                val v = kutup * al(hp, k)
                if (v > en) { en = v; r = k }
                k++
            }
            if (r - sonR <= REFRAKTER) return
            spk = 0.125 * adayMax + 0.875 * spk
            val rr = if (sonR >= 0) (r - sonR).toInt() else 0
            if (rr > 3.0 * fs) duraklamaGeldi?.invoke(r, rr / fs)
            sonR = r
            bekleyen.addLast(longArrayOf(r, rr.toLong()))
            if (rr > 0) {
                rrListesi.addLast(longArrayOf(r, rr.toLong()))
                val sinir = r - (120 * fs).toLong()
                while (rrListesi.isNotEmpty() && rrListesi.first()[0] < sinir) rrListesi.removeFirst()
            }
            atimGeldi?.invoke(r, rr)
        }
    }

    private fun prSeviyesi(r: Long): Double {
        val m = r - ms(70.0)
        val y = ms(15.0)
        var t = 0.0
        for (k in m - y..m + y) t += al(ham, k)
        return t / (2 * y + 1)
    }

    private fun bekleyenleriIsle() {
        while (bekleyen.size >= 2 && n - 1 >= bekleyen.first()[0] + SONRA) {
            val ilk = bekleyen.removeFirst()
            val r = ilk[0]
            val rr = ilk[1].toInt()
            val r2 = bekleyen.first()[0]
            if (r - ONCE - ms(100.0) < n - TAMPON) continue
            val p1 = prSeviyesi(r)
            val p2 = prSeviyesi(r2)
            val egim = (p2 - p1) / (r2 - r)
            val pencere = FloatArray(ONCE + SONRA + 1)
            for (j in pencere.indices) {
                val k = r - ONCE + j
                pencere[j] = (al(ham, k) - (p1 + egim * (k - r))).toFloat()
            }
            atimlar.addLast(Atim(r, rr, kabulMu(rr, pencere), pencere))
            val sinir = n - OZET_PENCERE
            while (atimlar.isNotEmpty() && atimlar.first().r < sinir) atimlar.removeFirst()
        }
    }

    private fun kabulMu(rr: Int, pencere: FloatArray): Boolean {
        if (rr <= 0 || rr < 0.3 * fs || rr > 2.0 * fs) return false
        // erken (ekstra) atım mı? son 8 RR'nin medyanının %80'inden kısa
        val son = ArrayList<Double>()
        val bitis = rrListesi.size - 1
        for (k in max(0, bitis - 8) until bitis) son.add(rrListesi[k][1].toDouble())
        if (son.size >= 4 && rr < 0.8 * medyan(son)) return false
        val s = sablon ?: return true
        val a0 = ONCE - ms(75.0)
        val a1 = ONCE + ms(315.0)
        return korelasyon(pencere, s, a0, a1) >= 0.9
    }

    private fun ozetUret() {
        val sinir = n - OZET_PENCERE
        val son = atimlar.filter { it.r >= sinir }
        val rrOrt = rrOrtalama()
        val nabiz = if (rrOrt != null) 60.0 * fs / rrOrt else null
        var kabul = son.filter { it.kabul }.map { it.pencere }
        if (kabul.size < 8 && (sablon == null || (son.size >= 8 && kabul.size < 0.3 * son.size))) {
            // şablon yok ya da artık uymuyor (ör. elektrot yeri değişti): yeniden kur
            kabul = son.filter { it.rr >= 0.3 * fs && it.rr <= 2.0 * fs }.map { it.pencere }
        }
        var olcum: AtimOlcumu? = null
        var medyanAtim: FloatArray? = null
        if (kabul.size >= 8) {
            val uz = kabul[0].size
            val m = FloatArray(uz)
            val sutun = DoubleArray(kabul.size)
            for (j in 0 until uz) {
                for (b in kabul.indices) sutun[b] = kabul[b][j].toDouble()
                sutun.sort()
                val h = sutun.size / 2
                m[j] = (if (sutun.size % 2 == 1) sutun[h] else (sutun[h - 1] + sutun[h]) / 2).toFloat()
            }
            medyanAtim = m
            sablon = m
            olcum = atimiOlc(m, fs, nabiz)
        }
        ozetGeldi?.invoke(
            Ozet(n, nabiz, son.size, if (olcum != null) kabul.size else 0, olcum, duzensizlik(), medyanAtim)
        )
    }

    /** Ardışık RR farklarının medyanı / ortalama RR. Normal ritimde ~0.02-0.05, AF'de genelde > 0.1. */
    private fun duzensizlik(): Double? {
        if (rrListesi.size < 40) return null
        val farklar = ArrayList<Double>(rrListesi.size)
        var toplam = 0.0
        for (k in rrListesi.indices) {
            toplam += rrListesi[k][1]
            if (k > 0) farklar.add(abs(rrListesi[k][1] - rrListesi[k - 1][1]).toDouble())
        }
        return medyan(farklar) / (toplam / rrListesi.size)
    }

    companion object {
        fun medyan(l: List<Double>): Double {
            val s = l.sorted()
            val h = s.size / 2
            return if (s.size % 2 == 1) s[h] else (s[h - 1] + s[h]) / 2
        }

        fun korelasyon(a: FloatArray, b: FloatArray, bas: Int, son: Int): Double {
            val adet = son - bas
            var ma = 0.0; var mb = 0.0
            for (i in bas until son) { ma += a[i]; mb += b[i] }
            ma /= adet; mb /= adet
            var sab = 0.0; var saa = 0.0; var sbb = 0.0
            for (i in bas until son) {
                val dx = a[i] - ma; val dy = b[i] - mb
                sab += dx * dy; saa += dx * dx; sbb += dy * dy
            }
            if (saa <= 0 || sbb <= 0) return 0.0
            return sab / sqrt(saa * sbb)
        }

        /** Medyan atımda izoelektrik hat, J noktası ve ST seviyesi. R, ms(200) indeksindedir. */
        fun atimiOlc(b: FloatArray, fs: Double, nabiz: Double?): AtimOlcumu {
            fun ms(x: Double) = max(1, (x * fs / 1000.0).roundToInt())
            val r = ms(200.0)
            val w = ms(23.0)
            var enK = r - ms(120.0)
            var en = Double.POSITIVE_INFINITY
            for (k in r - ms(120.0)..(r - ms(40.0) - w)) {
                var duzluk = 0.0
                for (i in 0 until w) duzluk += abs(b[k + i + 1] - b[k + i])
                if (duzluk < en) { en = duzluk; enK = k }
            }
            var izo = 0.0
            for (k in enK..enK + w) izo += b[k]
            izo /= (w + 1)

            val olcek = fs / 1000.0
            var enEgim = 0.0
            for (i in r - ms(45.0) until r + ms(45.0)) enEgim = max(enEgim, abs(b[i + 1] - b[i]) * olcek)
            val esik = max(0.08 * enEgim, 1.0)

            var j = r + ms(60.0)
            for (i in r + ms(30.0) until r + ms(100.0)) {
                if (abs(b[i + 1] - b[i]) * olcek < esik) { j = i; break }
            }
            val ekle = if (nabiz != null && nabiz > 100) ms(40.0) else ms(60.0)
            val y = ms(8.0)
            val stI = min(j + ekle, b.size - 1 - y)
            var st = 0.0
            for (k in stI - y..stI + y) st += b[k]
            st = st / (2 * y + 1) - izo
            return AtimOlcumu(izo, j, stI, st, b[r] - izo)
        }
    }
}
