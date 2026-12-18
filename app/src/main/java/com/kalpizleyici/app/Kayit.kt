package com.kalpizleyici.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Telefonda kayıt tutar (yalnızca uygulamanın kendi klasöründe):
 *  ekg/GG-AA-YYYY/SS.kek  ham EKG (saatlik)  - biçim: README'de
 *  ozet/YYYY-AA-GG.csv     10 saniyelik özetler
 *  olaylar.jsonl           uyarılar, ağrı bildirimleri, referanslar
 *  olaylar/<zaman>.csv     olay anındaki son 60 saniyelik EKG
 * Tüm çağrılar analiz iş parçacığından yapılır.
 */
class Kayit(private val ctx: Context) {
    private val kok = File(ctx.filesDir, "kayit").apply { mkdirs() }
    private val gunBicim = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val saatBicim = SimpleDateFormat("HH", Locale.US)

    private var ekgDosya: File? = null
    private var ekgAkis: DataOutputStream? = null
    private var fs = 130.0
    private var kanal = 1
    private var sonFlush = 0L

    // olay anı için son 60 sn (1. kanal)
    private var halka = FloatArray(60 * 250)
    private var halkaN = 0L

    fun bicim(fs: Double, kanal: Int) {
        if (fs != this.fs || kanal != this.kanal) { kapatEkg() }
        this.fs = fs; this.kanal = kanal
        val n = (60 * fs).toInt()
        if (halka.size != n) { halka = FloatArray(n); halkaN = 0 }
    }

    fun ekg(kanallar: Array<FloatArray>, zaman: Long, anaKanal: Int = 0) {
        val adet = kanallar[0].size
        for (v in kanallar[anaKanal]) { halka[(halkaN % halka.size).toInt()] = v; halkaN++ }
        try {
            val d = Date(zaman)
            val f = File(kok, "ekg/${gunBicim.format(d)}/${saatBicim.format(d)}.kek")
            if (f != ekgDosya) {
                kapatEkg()
                f.parentFile?.mkdirs()
                val yeni = !f.exists()
                val a = DataOutputStream(BufferedOutputStream(FileOutputStream(f, true), 64 * 1024))
                if (yeni) {
                    a.writeBytes("KEKG"); a.writeByte(1); a.writeFloat(fs.toFloat()); a.writeByte(kanallar.size)
                }
                ekgDosya = f; ekgAkis = a
            }
            val a = ekgAkis ?: return
            a.writeLong(zaman); a.writeShort(adet); a.writeByte(kanallar.size)
            for (i in 0 until adet) for (c in kanallar.indices) a.writeInt(kanallar[c][i].toInt())
            if (zaman - sonFlush > 10_000) { a.flush(); sonFlush = zaman }
        } catch (e: Exception) {
            Log.e("Kayit", "EKG yazılamadı", e)
            kapatEkg()
        }
    }

    private fun kapatEkg() {
        try { ekgAkis?.close() } catch (_: Exception) {}
        ekgAkis = null; ekgDosya = null
    }

    fun ozet(zaman: Long, nabiz: Double?, st: List<Double?>, sapma: Double?, stDurum: String,
             referans: String?, durus: Durus?, aktivite: Aktivite, duzensizlik: Double?, temas: Boolean?, pil: Int?) {
        try {
            val d = Date(zaman)
            val f = File(kok, "ozet/${gunBicim.format(d)}.csv")
            f.parentFile?.mkdirs()
            val yeni = !f.exists()
            FileOutputStream(f, true).bufferedWriter().use { w ->
                if (yeni) w.write("zaman_ms,saat,nabiz,st1_uv,st2_uv,st_sapma_uv,st_durum,referans,durus_x,durus_y,durus_z,aktivite,duzensizlik,temas,pil\n")
                fun s(x: Double?) = x?.let { "%.1f".format(Locale.US, it) } ?: ""
                w.write(listOf(
                    zaman.toString(), SimpleDateFormat("HH:mm:ss", Locale.US).format(d), s(nabiz),
                    s(st.getOrNull(0)), s(st.getOrNull(1)), s(sapma), stDurum, referans ?: "",
                    s(durus?.x), s(durus?.y), s(durus?.z), aktivite.name, duzensizlik?.let { "%.3f".format(Locale.US, it) } ?: "",
                    temas?.toString() ?: "", pil?.toString() ?: "",
                ).joinToString(",") + "\n")
            }
        } catch (e: Exception) { Log.e("Kayit", "özet yazılamadı", e) }
    }

    /** Olayı kaydeder ve son 60 saniyelik EKG'yi ayrı dosyaya yazar. */
    fun olay(tur: String, seviye: String?, mesaj: String, zaman: Long, ek: JSONObject? = null, ekgKaydet: Boolean = true) {
        try {
            val o = JSONObject().put("zaman", zaman).put("tur", tur).put("mesaj", mesaj)
            if (seviye != null) o.put("seviye", seviye)
            if (ek != null) o.put("ek", ek)
            if (ekgKaydet && halkaN > 0) {
                val ad = "olaylar/$zaman.csv"
                val f = File(kok, ad); f.parentFile?.mkdirs()
                f.bufferedWriter().use { w ->
                    w.write("# fs=$fs\n")
                    val n = minOf(halkaN, halka.size.toLong()).toInt()
                    val bas = halkaN - n
                    for (i in 0 until n) w.write("${halka[((bas + i) % halka.size).toInt()].toInt()}\n")
                }
                o.put("ekg", ad)
            }
            File(kok, "olaylar.jsonl").appendText(o.toString() + "\n")
        } catch (e: Exception) { Log.e("Kayit", "olay yazılamadı", e) }
    }

    fun kapat() = kapatEkg()

    /** gun günden eski ham EKG klasörlerini siler (özetler ve olaylar kalır). */
    fun temizle(gun: Int) {
        val sinir = System.currentTimeMillis() - gun * 86_400_000L
        File(kok, "ekg").listFiles()?.forEach { k ->
            val t = runCatching { gunBicim.parse(k.name)?.time }.getOrNull() ?: return@forEach
            if (t < sinir - 86_400_000L) k.deleteRecursively()
        }
    }

    companion object {
        fun kok(ctx: Context) = File(ctx.filesDir, "kayit")

        fun olaylariOku(ctx: Context, enFazla: Int = 300): List<JSONObject> {
            val f = File(kok(ctx), "olaylar.jsonl")
            if (!f.exists()) return emptyList()
            return f.readLines().takeLast(enFazla).mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.reversed()
        }

        /** Son saat kadar ham EKG + tüm özetler + olaylar -> zip */
        fun disaAktar(ctx: Context, saat: Int): File {
            val k = kok(ctx)
            val cikis = File(ctx.cacheDir, "paylas").apply { mkdirs() }
            val zip = File(cikis, "kalp-kayit-${SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())}.zip")
            val sinir = System.currentTimeMillis() - saat * 3_600_000L - 3_600_000L
            ZipOutputStream(FileOutputStream(zip)).use { z ->
                k.walkTopDown().filter { it.isFile }.forEach { f ->
                    val goreli = f.relativeTo(k).path
                    if (goreli.startsWith("ekg") && f.lastModified() < sinir) return@forEach
                    z.putNextEntry(ZipEntry(goreli))
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            return zip
        }
    }
}
