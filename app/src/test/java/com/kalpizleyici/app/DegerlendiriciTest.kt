package com.kalpizleyici.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DegerlendiriciTest {
    private val dik = Durus(0.0, -1.0, 0.0)
    private val yatik = Durus(0.0, 0.0, 1.0)
    private val ref = Referans("Oturur", "H10", dik, doubleArrayOf(20.0), doubleArrayOf(1200.0), 70.0, 0, 130.0, null)

    private fun girdi(t: Long, st: Double, nabiz: Double = 70.0, durus: Durus = dik, r: Double = 1200.0) =
        Degerlendirici.Girdi(t, nabiz, listOf(Degerlendirici.KanalOlcum(st, r)), durus, Aktivite.DINLENME, 0.02, "H10")

    @Test fun stUyarilari() {
        val d = Degerlendirici()
        val tum = ArrayList<Uyari>()
        // 2 dk normal, sonra ST 130 µV çöküyor (referans 20 -> -110)
        for (s in 0..600 step 10) {
            val st = if (s < 120) 25.0 else -110.0
            val sonuc = d.degerlendir(girdi(s * 1000L, st), listOf(ref))
            tum.addAll(sonuc.uyarilar)
            if (s == 100) assertEquals(Degerlendirici.StDurum.NORMAL, sonuc.stDurum)
            if (s == 200) assertEquals(Degerlendirici.StDurum.YUKSEK, sonuc.stDurum)
        }
        println(tum)
        val st = tum.filter { it.tur == UyariTuru.ST }
        assertEquals(Seviye.TURUNCU, st[0].seviye)
        assertTrue(st[0].zaman in 175_000L..195_000L)
        // 5 dakika sonra kırmızıya yükselir
        assertEquals(Seviye.KIRMIZI, st[1].seviye)
        assertTrue(st[1].zaman in 415_000L..435_000L)
    }

    @Test fun durusFarkliysaReferansYok() {
        val d = Degerlendirici()
        val s = d.degerlendir(girdi(0, -300.0, durus = yatik), listOf(ref))
        assertEquals(Degerlendirici.StDurum.REFERANS_YOK, s.stDurum)
        assertNull(s.stSapma)
    }

    @Test fun elektrotDegisti() {
        val d = Degerlendirici()
        val s = d.degerlendir(girdi(0, -300.0, r = 500.0), listOf(ref))
        assertEquals(Degerlendirici.StDurum.ELEKTROT, s.stDurum)
    }

    @Test fun nabizVeSusturma() {
        val d = Degerlendirici()
        val tum = ArrayList<Uyari>()
        for (s in 0..200 step 10) tum.addAll(d.degerlendir(girdi(s * 1000L, 20.0, nabiz = 25.0), listOf(ref)).uyarilar)
        assertEquals(1, tum.size)
        assertEquals(Seviye.KIRMIZI, tum[0].seviye)
        d.sustur(UyariTuru.NABIZ_DUSUK, Seviye.KIRMIZI, 200_000)
        for (s in 210..1500 step 10) tum.addAll(d.degerlendir(girdi(s * 1000L, 20.0, nabiz = 25.0), listOf(ref)).uyarilar)
        assertEquals(1, tum.size)
        assertTrue(d.duraklama(3.5, 1_000_000)!!.seviye == Seviye.TURUNCU)
        assertNull(d.duraklama(2.0, 1_000_000))
    }
}
