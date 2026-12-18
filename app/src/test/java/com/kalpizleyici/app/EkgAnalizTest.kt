package com.kalpizleyici.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EkgAnalizTest {

    private fun calistir(fs: Double, s: DoubleArray): Pair<List<EkgAnaliz.Ozet>, List<Double>> {
        val a = EkgAnaliz(fs)
        val ozetler = ArrayList<EkgAnaliz.Ozet>()
        val duraklamalar = ArrayList<Double>()
        a.ozetGeldi = { ozetler.add(it) }
        a.duraklamaGeldi = { _, sn -> duraklamalar.add(sn) }
        for (v in s) a.ornekEkle(v)
        return ozetler to duraklamalar
    }

    private fun nabizVeSt(fs: Double) {
        val s = Sentetik.uret(fs, 360.0, nabiz = 75.0, st = { if (it > 180) -150.0 else 0.0 })
        val (oz, dur) = calistir(fs, s)
        val once = oz.filter { it.olcum != null && it.ornek / fs in 60.0..180.0 }.map { it.olcum!!.st }
        val sonra = oz.filter { it.olcum != null && it.ornek / fs > 220 }.map { it.olcum!!.st }
        val nabiz = oz.filter { it.nabiz != null && it.ornek / fs > 30 }.map { it.nabiz!! }
        val fark = sonra.average() - once.average()
        println("[$fs Hz] nabız ${nabiz.average()}, ST farkı $fark, dalgalanma ${once.max() - once.min()}")
        assertEquals(75.0, nabiz.average(), 5.0)
        assertEquals(-150.0, fark, 35.0)
        assertTrue(once.max() - once.min() < 40)
        assertTrue(dur.isEmpty())
    }

    private fun duzensizRitim(fs: Double) {
        val normal = calistir(fs, Sentetik.uret(fs, 150.0, nabiz = 70.0, tohum = 2)).first.last().duzensizlik!!
        val af = calistir(fs, Sentetik.uret(fs, 150.0, rr = { _, g -> 0.45 + 0.65 * g.nextDouble() }, tohum = 3))
            .first.last().duzensizlik!!
        println("[$fs Hz] düzensizlik normal $normal, AF $af")
        assertTrue(normal < 0.06)
        assertTrue(af > 0.10)
    }

    private fun duraklama(fs: Double) {
        val s = Sentetik.uret(fs, 60.0, rr = { i, _ -> if (i == 40) 3.6 else 0.8 }, tohum = 4)
        val (_, dur) = calistir(fs, s)
        println("[$fs Hz] duraklamalar $dur")
        assertEquals(1, dur.size)
        assertEquals(3.6, dur[0], 0.2)
    }

    @Test fun polar130() { nabizVeSt(130.0); duzensizRitim(130.0); duraklama(130.0) }
    @Test fun esp250() { nabizVeSt(250.0); duzensizRitim(250.0); duraklama(250.0) }
}
