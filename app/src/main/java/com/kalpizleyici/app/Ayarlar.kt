package com.kalpizleyici.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Kalıcı ayarlar: sensör, eşikler, kişiler, referanslar. */
class Ayarlar(ctx: Context) {
    private val p: SharedPreferences = ctx.applicationContext.getSharedPreferences("ayarlar", Context.MODE_PRIVATE)

    enum class SensorTuru(val ad: String) {
        POLAR_H10("Polar H10 göğüs bandı"),
        KALP_SENSORU("Kalp Sensörü (ESP32 + ADS1292R)"),
        DENEME("Deneme modu (yapay EKG)"),
    }

    var sensorTuru: SensorTuru?
        get() = p.getString("sensorTuru", null)?.let { runCatching { SensorTuru.valueOf(it) }.getOrNull() }
        set(v) = p.edit().putString("sensorTuru", v?.name).apply()

    var sensorAdres: String?
        get() = p.getString("sensorAdres", null)
        set(v) = p.edit().putString("sensorAdres", v).apply()

    var sensorAdi: String?
        get() = p.getString("sensorAdi", null)
        set(v) = p.edit().putString("sensorAdi", v).apply()

    /** Deneme modunda ST çökmesi senaryosu (alarmları denemek için). */
    var denemeStCokmesi: Boolean
        get() = p.getBoolean("denemeSt", false)
        set(v) = p.edit().putBoolean("denemeSt", v).apply()

    /** Kullanıcı izlemeyi açık bıraktı mı (telefon yeniden başlarsa devam etmek için). */
    var izlemeAcik: Boolean
        get() = p.getBoolean("izlemeAcik", false)
        set(v) = p.edit().putBoolean("izlemeAcik", v).apply()

    var kullaniciAdi: String
        get() = p.getString("kullaniciAdi", "") ?: ""
        set(v) = p.edit().putString("kullaniciAdi", v).apply()

    var smsAcik: Boolean
        get() = p.getBoolean("smsAcik", true)
        set(v) = p.edit().putBoolean("smsAcik", v).apply()

    var konumEkle: Boolean
        get() = p.getBoolean("konumEkle", true)
        set(v) = p.edit().putBoolean("konumEkle", v).apply()

    var turuncuSesli: Boolean
        get() = p.getBoolean("turuncuSesli", true)
        set(v) = p.edit().putBoolean("turuncuSesli", v).apply()

    var kayitGun: Int
        get() = p.getInt("kayitGun", 7)
        set(v) = p.edit().putInt("kayitGun", v).apply()

    var ilkAcilis: Boolean
        get() = p.getBoolean("ilkAcilis", true)
        set(v) = p.edit().putBoolean("ilkAcilis", v).apply()

    var esikler: Esikler
        get() {
            val d = Esikler()
            return Esikler(
                stTuruncu = p.getFloat("stTuruncu", d.stTuruncu.toFloat()).toDouble(),
                stKirmizi = p.getFloat("stKirmizi", d.stKirmizi.toFloat()).toDouble(),
                stSureSn = p.getInt("stSureSn", d.stSureSn),
                stUzunSureDk = p.getInt("stUzunSureDk", d.stUzunSureDk),
                nabizYuksek = p.getInt("nabizYuksek", d.nabizYuksek),
                nabizCokYuksek = p.getInt("nabizCokYuksek", d.nabizCokYuksek),
                nabizDusuk = p.getInt("nabizDusuk", d.nabizDusuk),
                nabizCokDusuk = p.getInt("nabizCokDusuk", d.nabizCokDusuk),
                duraklamaSn = p.getFloat("duraklamaSn", d.duraklamaSn.toFloat()).toDouble(),
                duraklamaKirmiziSn = p.getFloat("duraklamaKirmiziSn", d.duraklamaKirmiziSn.toFloat()).toDouble(),
                atimYokSn = p.getInt("atimYokSn", d.atimYokSn),
                duzensizlikUyar = p.getBoolean("duzensizlikUyar", d.duzensizlikUyar),
                geriSayimSn = p.getInt("geriSayimSn", d.geriSayimSn),
            )
        }
        set(e) {
            p.edit()
                .putFloat("stTuruncu", e.stTuruncu.toFloat())
                .putFloat("stKirmizi", e.stKirmizi.toFloat())
                .putInt("stSureSn", e.stSureSn)
                .putInt("stUzunSureDk", e.stUzunSureDk)
                .putInt("nabizYuksek", e.nabizYuksek)
                .putInt("nabizCokYuksek", e.nabizCokYuksek)
                .putInt("nabizDusuk", e.nabizDusuk)
                .putInt("nabizCokDusuk", e.nabizCokDusuk)
                .putFloat("duraklamaSn", e.duraklamaSn.toFloat())
                .putFloat("duraklamaKirmiziSn", e.duraklamaKirmiziSn.toFloat())
                .putInt("atimYokSn", e.atimYokSn)
                .putBoolean("duzensizlikUyar", e.duzensizlikUyar)
                .putInt("geriSayimSn", e.geriSayimSn)
                .apply()
        }

    var kisiler: List<Kisi>
        get() {
            val a = JSONArray(p.getString("kisiler", "[]"))
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Kisi(o.getString("ad"), o.getString("tel"), o.optBoolean("turuncu", false),
                    o.optBoolean("kirmizi", true), o.optBoolean("sos", true))
            }
        }
        set(l) {
            val a = JSONArray()
            l.forEach {
                a.put(JSONObject().put("ad", it.ad).put("tel", it.telefon).put("turuncu", it.turuncu)
                    .put("kirmizi", it.kirmizi).put("sos", it.sos))
            }
            p.edit().putString("kisiler", a.toString()).apply()
        }

    var referanslar: List<Referans>
        get() {
            val a = JSONArray(p.getString("referanslar", "[]"))
            return (0 until a.length()).mapNotNull { runCatching { referansOku(a.getJSONObject(it)) }.getOrNull() }
        }
        set(l) {
            val a = JSONArray()
            l.forEach { a.put(referansYaz(it)) }
            p.edit().putString("referanslar", a.toString()).apply()
        }

    private fun dizi(a: DoubleArray) = JSONArray().apply { a.forEach { put(it) } }
    private fun dizi(a: FloatArray) = JSONArray().apply { a.forEach { put(it.toDouble()) } }

    private fun referansYaz(r: Referans): JSONObject = JSONObject()
        .put("ad", r.ad).put("sensor", r.sensor)
        .put("durus", r.durus?.let { JSONArray().put(it.x).put(it.y).put(it.z) })
        .put("st", dizi(r.st)).put("r", dizi(r.rGenlik)).put("nabiz", r.nabiz)
        .put("zaman", r.zaman).put("fs", r.fs)
        .put("atim", r.atim?.let { dizi(it) })

    private fun referansOku(o: JSONObject): Referans {
        val d = o.optJSONArray("durus")
        val st = o.getJSONArray("st")
        val r = o.getJSONArray("r")
        val at = o.optJSONArray("atim")
        return Referans(
            ad = o.getString("ad"),
            sensor = o.getString("sensor"),
            durus = d?.let { Durus(it.getDouble(0), it.getDouble(1), it.getDouble(2)) },
            st = DoubleArray(st.length()) { st.getDouble(it) },
            rGenlik = DoubleArray(r.length()) { r.getDouble(it) },
            nabiz = o.getDouble("nabiz"),
            zaman = o.getLong("zaman"),
            fs = o.getDouble("fs"),
            atim = at?.let { FloatArray(it.length()) { i -> it.getDouble(i).toFloat() } },
        )
    }
}
