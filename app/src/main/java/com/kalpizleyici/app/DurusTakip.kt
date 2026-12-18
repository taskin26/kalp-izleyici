package com.kalpizleyici.app

import kotlin.math.sqrt

/**
 * İvmeölçerden (mg) duruş ve hareket düzeyi çıkarır.
 * Her özet çağrısında o ana kadar biriken örnekler kullanılır ve sıfırlanır.
 */
class DurusTakip {
    private var sx = 0.0
    private var sy = 0.0
    private var sz = 0.0
    private var sb = 0.0
    private var sb2 = 0.0
    private var adet = 0
    var sonDurus: Durus? = null
        private set
    var sonAktivite = Aktivite.BILINMIYOR
        private set
    var sonVeriZamani = 0L
        private set

    @Synchronized
    fun ekle(x: Double, y: Double, z: Double, zaman: Long) {
        sx += x; sy += y; sz += z
        val b = sqrt(x * x + y * y + z * z)
        sb += b; sb2 += b * b
        adet++
        sonVeriZamani = zaman
    }

    /** Son özetten bu yana biriken veriden duruş ve aktivite. */
    @Synchronized
    fun ozet(simdi: Long): Pair<Durus?, Aktivite> {
        if (adet >= 5) {
            sonDurus = Durus.normalize(sx / adet, sy / adet, sz / adet)
            val ort = sb / adet
            val std = sqrt(maxOf(0.0, sb2 / adet - ort * ort))
            sonAktivite = when {
                std < 25 -> Aktivite.DINLENME
                std < 120 -> Aktivite.HAFIF
                else -> Aktivite.YOGUN
            }
        } else if (simdi - sonVeriZamani > 30_000) {
            sonDurus = null
            sonAktivite = Aktivite.BILINMIYOR
        }
        sx = 0.0; sy = 0.0; sz = 0.0; sb = 0.0; sb2 = 0.0; adet = 0
        return sonDurus to sonAktivite
    }
}
