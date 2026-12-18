package com.kalpizleyici.app

import kotlin.math.acos
import kotlin.math.sqrt

enum class Seviye(val ad: String, val oncelik: Int) {
    SARI("Bilgi", 1),
    TURUNCU("Dikkat", 2),
    KIRMIZI("ACİL", 3),
}

enum class UyariTuru(val ad: String) {
    ST("ST değişimi"),
    NABIZ_YUKSEK("Yüksek nabız"),
    NABIZ_DUSUK("Düşük nabız"),
    DURAKLAMA("Kalp atımında duraklama"),
    ATIM_YOK("Kalp atımı algılanamıyor"),
    DUZENSIZ("Düzensiz ritim"),
    TEMAS_YOK("Sensör teması yok"),
    BAGLANTI_YOK("Sensör bağlantısı koptu"),
    PIL_DUSUK("Sensör pili azaldı"),
    ELEKTROT("Elektrot yeri değişmiş olabilir"),
    SOS("Yardım çağrısı"),
    AGRI("Göğüs ağrısı bildirildi"),
}

data class Uyari(
    val tur: UyariTuru,
    val seviye: Seviye,
    val mesaj: String,
    val zaman: Long,
)

enum class Aktivite(val ad: String) {
    DINLENME("Dinlenme"),
    HAFIF("Hafif hareket"),
    YOGUN("Yoğun hareket"),
    BILINMIYOR("—"),
}

/** Yerçekimi yönü (birim vektör). Duruşu ayırt etmek için. */
data class Durus(val x: Double, val y: Double, val z: Double) {
    fun aci(o: Durus): Double {
        val c = (x * o.x + y * o.y + z * o.z).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(c))
    }

    companion object {
        fun normalize(x: Double, y: Double, z: Double): Durus? {
            val b = sqrt(x * x + y * y + z * z)
            if (b < 100) return null   // mg cinsinden; anlamsız ölçüm
            return Durus(x / b, y / b, z / b)
        }
    }
}

data class Kisi(
    val ad: String,
    val telefon: String,
    val turuncu: Boolean,
    val kirmizi: Boolean,
    val sos: Boolean,
)

/**
 * Kişinin kendini iyi hissettiği bir anda kaydedilen "normal" EKG.
 * ST değişimi buna göre hesaplanır. Her duruş için ayrı referans olabilir.
 */
data class Referans(
    val ad: String,                // "Oturur / ayakta", "Sırtüstü" ...
    val sensor: String,            // hangi sensörle kaydedildi
    val durus: Durus?,             // ivmeölçer yoksa null
    val st: DoubleArray,           // kanal başına ST (µV)
    val rGenlik: DoubleArray,      // kanal başına R yüksekliği (µV)
    val nabiz: Double,
    val zaman: Long,
    val fs: Double,
    val atim: FloatArray?,         // 1. kanalın medyan atımı (ekranda karşılaştırma için)
)

data class Esikler(
    val stTuruncu: Double = 100.0,       // µV (1 mm)
    val stKirmizi: Double = 200.0,       // µV (2 mm)
    val stSureSn: Int = 60,              // bu kadar sürerse uyar
    val stUzunSureDk: Int = 5,           // turuncu eşik bu kadar dakika sürerse kırmızı
    val nabizYuksek: Int = 120,
    val nabizCokYuksek: Int = 150,
    val nabizDusuk: Int = 40,
    val nabizCokDusuk: Int = 30,
    val duraklamaSn: Double = 3.0,
    val duraklamaKirmiziSn: Double = 5.0,
    val atimYokSn: Int = 10,
    val duzensizlikUyar: Boolean = true,
    val geriSayimSn: Int = 60,
)
