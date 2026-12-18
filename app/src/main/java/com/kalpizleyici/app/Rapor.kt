package com.kalpizleyici.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** Doktora götürmek için PDF rapor (son 24 saat). Yazı birimi: PDF noktası (1/72 inç). A4 = 595 × 842. */
object Rapor {
    private const val G = 595
    private const val Y = 842
    private const val K = 40f   // kenar boşluğu

    private val baslik = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
    private val alt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
    private val yazi = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.BLACK }
    private val soluk = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = Color.DKGRAY }
    private val cizgi = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f; style = Paint.Style.STROKE; color = Color.BLACK }
    private val ince = Paint().apply { strokeWidth = 0.4f; color = Color.LTGRAY; style = Paint.Style.STROKE }

    private class Satir(val t: Long, val nabiz: Double?, val sapma: Double?)

    fun olustur(ctx: Context): File {
        val ayarlar = Ayarlar(ctx)
        val simdi = System.currentTimeMillis()
        val bas = simdi - 24 * 3_600_000L
        val satirlar = ozetleriOku(ctx, bas)
        val olaylar = Kayit.olaylariOku(ctx, 2000).filter { it.optLong("zaman") >= bas }.reversed()
        val e = ayarlar.esikler
        val tf = SimpleDateFormat("d MMMM yyyy HH:mm", Locale("tr"))
        val sf = SimpleDateFormat("HH:mm", Locale("tr"))

        val pdf = PdfDocument()
        var sayfaNo = 1
        fun yeniSayfa(): PdfDocument.Page = pdf.startPage(PdfDocument.PageInfo.Builder(G, Y, sayfaNo++).create())
        fun bitir(p: PdfDocument.Page) {
            p.canvas.drawText("Kalp İzleyici kişisel kayıt cihazıdır, tıbbi cihaz değildir. Değerler doktor tarafından EKG ile doğrulanmalıdır.",
                K, Y - 22f, soluk)
            p.canvas.drawText("Sayfa ${sayfaNo - 1}", G - K - 40, Y - 22f, soluk)
            pdf.finishPage(p)
        }

        // ---------- Sayfa 1: özet ve grafikler ----------
        var p = yeniSayfa()
        var c = p.canvas
        var y = 56f
        c.drawText("EKG Takip Raporu", K, y, baslik); y += 20
        c.drawText("Hasta: ${ayarlar.kullaniciAdi.ifBlank { "—" }}", K, y, yazi); y += 14
        c.drawText("Dönem: ${tf.format(Date(bas))} – ${tf.format(Date(simdi))}", K, y, yazi); y += 14
        c.drawText("Sensör: ${ayarlar.sensorAdi ?: "—"}  (tek kanal; Polar H10 için 130 Hz, Kalp Sensörü için 250 Hz)", K, y, yazi); y += 22

        val nabizlar = satirlar.mapNotNull { it.nabiz }
        val sapmalar = satirlar.mapNotNull { it.sapma }
        val esikUstu = satirlar.count { (it.sapma ?: 0.0).let { s -> kotlin.math.abs(s) >= e.stTuruncu } } * 10
        c.drawText("Özet", K, y, alt); y += 16
        val ozet = listOf(
            "Ölçüm süresi: ${saatDk(satirlar.size * 10L)}  (10 sn'lik ${satirlar.size} özet)",
            if (nabizlar.isEmpty()) "Nabız: veri yok" else
                "Nabız (atım/dk): en düşük ${nabizlar.min().toInt()}, ortalama ${nabizlar.average().toInt()}, en yüksek ${nabizlar.max().toInt()}",
            if (sapmalar.isEmpty()) "ST sapması: referans yok ya da ölçülemedi" else
                "ST sapması (referansa göre, mm): en düşük %+.1f, en yüksek %+.1f".format(sapmalar.min() / 100, sapmalar.max() / 100),
            "ST sapması ≥ %.1f mm olan toplam süre: %s".format(e.stTuruncu / 100, saatDk(esikUstu.toLong())),
            "Uyarılar: " + listOf(Seviye.KIRMIZI, Seviye.TURUNCU, Seviye.SARI).joinToString(", ") { s ->
                "${s.ad} ${olaylar.count { it.optString("tur") == "uyari" && it.optString("seviye") == s.name }}"
            } + "  ·  Ağrı bildirimi: ${olaylar.count { it.optString("tur") == "agri" }}  ·  SOS: ${olaylar.count { it.optString("tur") == "sos" }}",
            "Uyarı eşikleri: ST dikkat %.1f mm / acil %.1f mm (%d sn), nabız %d–%d (acil %d–%d)".format(
                e.stTuruncu / 100, e.stKirmizi / 100, e.stSureSn, e.nabizDusuk, e.nabizYuksek, e.nabizCokDusuk, e.nabizCokYuksek),
        )
        ozet.forEach { c.drawText("• $it", K + 4, y, yazi); y += 14 }
        y += 10

        val ilkVeri = satirlar.firstOrNull()?.t ?: bas
        val gBas = maxOf(bas, minOf(ilkVeri, simdi - 3_600_000L))
        val agriZamanlari = olaylar.filter { it.optString("tur") == "agri" }.map { it.optLong("zaman") }
        c.drawText("Nabız (atım/dk)", K, y, alt); y += 6
        grafik(c, K, y, G - 2 * K, 150f, gBas, simdi, satirlar.map { it.t to it.nabiz }, 30.0, 180.0,
            listOf(e.nabizDusuk.toDouble(), e.nabizYuksek.toDouble()), agriZamanlari, sf, "")
        y += 175
        c.drawText("ST sapması (mm, referansa göre; eksi = çökme)", K, y, alt); y += 6
        val stMax = max(3.0, (sapmalar.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0) / 100 + 0.5)
        grafik(c, K, y, G - 2 * K, 150f, gBas, simdi, satirlar.map { it.t to it.sapma?.div(100) }, -stMax, stMax,
            listOf(-e.stTuruncu / 100, 0.0, e.stTuruncu / 100), agriZamanlari, sf, "")
        y += 175
        c.drawText("Kırmızı çizgi: ağrı bildirimi.  Kesikli çizgiler: uyarı eşikleri.", K, y, soluk)
        y += 18
        // ortalama atım karşılaştırması
        val atim = Durum.medyanAtim
        val ref = Durum.referansAtim
        if (atim != null) {
            c.drawText("Son ortalama atım (siyah) ve referans (mavi kesikli)", K, y, alt); y += 6
            atimCiz(c, K, y, 240f, 120f, atim, ref, Durum.fs)
        }
        bitir(p)

        // ---------- Sayfa 2: olay listesi ----------
        p = yeniSayfa(); c = p.canvas; y = 56f
        c.drawText("Olaylar (son 24 saat)", K, y, baslik); y += 22
        val onemli = olaylar.filter { it.optString("tur") in setOf("uyari", "agri", "sos", "referans", "sms", "yanit", "baglanti") }
        if (onemli.isEmpty()) c.drawText("Olay yok.", K, y, yazi)
        for (o in onemli.reversed()) {
            if (y > Y - 60) break
            val t = sf.format(Date(o.optLong("zaman")))
            val sev = o.optString("seviye", "")
            val renkli = Paint(yazi).apply {
                color = when (sev) { "KIRMIZI" -> Color.rgb(198, 40, 40); "TURUNCU" -> Color.rgb(239, 108, 0); else -> Color.BLACK }
            }
            val metin = o.optString("mesaj")
            c.drawText(t, K, y, renkli)
            var kalan = metin
            var ilk = true
            while (kalan.isNotEmpty() && y < Y - 60) {
                val n = renkli.breakText(kalan, true, G - 2 * K - 50, null)
                c.drawText(kalan.substring(0, n), K + 50, y, renkli)
                kalan = kalan.substring(n).trimStart()
                y += 13
                if (!ilk && y > Y - 60) break
                ilk = false
            }
            o.optJSONObject("ek")?.let { ek ->
                val nb = ek.opt("nabiz"); val st = ek.opt("st_sapma_uv")
                val parca = ArrayList<String>()
                if (nb is Number) parca += "nabız ${nb.toInt()}"
                if (st is Number) parca += "ST %+.1f mm".format(st.toDouble() / 100)
                if (parca.isNotEmpty()) { c.drawText(parca.joinToString(", "), K + 50, y, soluk); y += 12 }
            }
            y += 3
        }
        bitir(p)

        // ---------- Sayfa 3+: olay anlarındaki EKG ----------
        val ekgOlaylari = olaylar.filter {
            it.has("ekg") && (it.optString("tur") in setOf("agri", "sos") || it.optString("seviye") in setOf("KIRMIZI", "TURUNCU"))
        }.takeLast(6)
        for (grup in ekgOlaylari.chunked(2)) {
            p = yeniSayfa(); c = p.canvas; y = 56f
            for (o in grup) {
                val f = File(Kayit.kok(ctx), o.getString("ekg"))
                val (fs, veri) = ekgOku(f) ?: continue
                c.drawText("${tf.format(Date(o.optLong("zaman")))} — ${o.optString("mesaj").take(80)}", K, y, alt); y += 8
                c.drawText("Olaydan önceki son 30 saniye. 25 mm/sn, 10 mm/mV.", K, y + 10, soluk); y += 16
                val n10 = (10 * fs).toInt()
                val son = veri.size
                for (sira in 0 until 3) {
                    val b = son - (3 - sira) * n10
                    if (b + n10 <= 0) { y += 105; continue }
                    serit(c, K, y, G - 2 * K, 100f, veri, max(0, b), b + n10)
                    y += 105
                }
                y += 20
            }
            bitir(p)
        }

        val cikis = File(ctx.cacheDir, "paylas").apply { mkdirs() }
        val f = File(cikis, "kalp-rapor-${SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())}.pdf")
        FileOutputStream(f).use { pdf.writeTo(it) }
        pdf.close()
        return f
    }

    private fun saatDk(sn: Long) = "${sn / 3600} sa ${(sn % 3600) / 60} dk"

    private fun ozetleriOku(ctx: Context, bas: Long): List<Satir> {
        val l = ArrayList<Satir>()
        val gf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (gunAdi in listOf(gf.format(Date(bas)), gf.format(Date())).distinct()) {
            val f = File(Kayit.kok(ctx), "ozet/$gunAdi.csv")
            if (!f.exists()) continue
            f.forEachLine { s ->
                val p = s.split(",")
                val t = p.getOrNull(0)?.toLongOrNull() ?: return@forEachLine
                if (t < bas) return@forEachLine
                l += Satir(t, p.getOrNull(2)?.toDoubleOrNull(), p.getOrNull(5)?.toDoubleOrNull())
            }
        }
        return l.distinctBy { it.t }.sortedBy { it.t }
    }

    private fun ekgOku(f: File): Pair<Double, FloatArray>? {
        if (!f.exists()) return null
        var fs = 130.0
        val v = ArrayList<Float>()
        f.forEachLine { s ->
            if (s.startsWith("# fs=")) fs = s.removePrefix("# fs=").toDoubleOrNull() ?: fs
            else s.toFloatOrNull()?.let { v += it }
        }
        return fs to v.toFloatArray()
    }

    private fun grafik(c: Canvas, x: Float, y: Float, w: Float, h: Float, t0: Long, t1: Long,
                       veri: List<Pair<Long, Double?>>, min: Double, max: Double, cizgiler: List<Double>,
                       isaretler: List<Long>, sf: SimpleDateFormat, birim: String) {
        c.drawRect(x, y, x + w, y + h, cizgi)
        val kesik = Paint(ince).apply { pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f); color = Color.GRAY; strokeWidth = 0.7f }
        fun py(v: Double) = (y + h - (v - min) / (max - min) * h).toFloat().coerceIn(y, y + h)
        fun px(t: Long) = x + (t - t0).toFloat() / (t1 - t0) * w
        for (s in 0..8) {
            val t = t0 + (t1 - t0) * s / 8
            c.drawLine(px(t), y, px(t), y + h, ince)
            c.drawText(sf.format(Date(t)), px(t) - 12, y + h + 11, soluk)
        }
        for (v in cizgiler) c.drawLine(x, py(v), x + w, py(v), kesik)
        c.drawText("%.0f$birim".format(max), x - 24, y + 8, soluk)
        c.drawText("%.0f$birim".format(min), x - 24, y + h, soluk)
        val kirmizi = Paint().apply { color = Color.rgb(198, 40, 40); strokeWidth = 1.2f }
        isaretler.filter { it in t0..t1 }.forEach { c.drawLine(px(it), y, px(it), y + h, kirmizi) }
        val yol = Path()
        var acik = false
        var onceki = 0L
        for ((t, v) in veri) {
            if (v == null || t - onceki > 60_000) acik = false
            onceki = t
            if (v == null) continue
            if (!acik) { yol.moveTo(px(t), py(v)); acik = true } else yol.lineTo(px(t), py(v))
        }
        c.drawPath(yol, Paint(cizgi).apply { strokeWidth = 0.9f; color = Color.rgb(21, 101, 192) })
    }

    private fun serit(c: Canvas, x: Float, y: Float, w: Float, h: Float, v: FloatArray, b: Int, s: Int) {
        val mm = w / 250f   // 10 sn × 25 mm
        val acik = Paint().apply { color = Color.rgb(250, 215, 215); strokeWidth = 0.3f }
        val koyu = Paint().apply { color = Color.rgb(240, 160, 160); strokeWidth = 0.6f }
        var i = 0; var xx = x
        while (xx <= x + w) { c.drawLine(xx, y, xx, y + h, if (i % 5 == 0) koyu else acik); xx += mm; i++ }
        i = 0; var yy = y
        while (yy <= y + h) { c.drawLine(x, yy, x + w, yy, if (i % 5 == 0) koyu else acik); yy += mm; i++ }
        if (s <= b) return
        val parca = v.copyOfRange(b, minOf(s, v.size))
        if (parca.isEmpty()) return
        val sirali = parca.sorted()
        val taban = sirali[sirali.size / 2]
        val adim = w / (s - b)
        val yol = Path()
        for (k in parca.indices) {
            val px = x + k * adim
            val py = (y + h * 0.6f - (parca[k] - taban) * 10 * mm / 1000f).coerceIn(y, y + h)
            if (k == 0) yol.moveTo(px, py) else yol.lineTo(px, py)
        }
        c.drawPath(yol, Paint(cizgi).apply { strokeWidth = 0.8f })
    }

    private fun atimCiz(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: FloatArray, r: FloatArray?, fs: Double) {
        c.drawRect(x, y, x + w, y + h, ince)
        val oa = EkgAnaliz.atimiOlc(a, fs, null)
        val olcek = h * 0.55f / max(kotlin.math.abs(oa.rGenlik), 300.0).toFloat()
        val y0 = y + h * 0.68f
        fun ciz(b: FloatArray, iz: Double, p: Paint) {
            val yol = Path()
            for (i in b.indices) {
                val px = x + i * w / (b.size - 1)
                val py = (y0 - (b[i] - iz.toFloat()) * olcek).coerceIn(y, y + h)
                if (i == 0) yol.moveTo(px, py) else yol.lineTo(px, py)
            }
            c.drawPath(yol, p)
        }
        if (r != null && r.size == a.size) ciz(r, EkgAnaliz.atimiOlc(r, fs, null).izo,
            Paint(cizgi).apply { color = Color.rgb(21, 101, 192); pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f) })
        ciz(a, oa.izo, Paint(cizgi).apply { strokeWidth = 1.3f })
        val sx = x + oa.stIndeks * w / (a.size - 1)
        c.drawLine(sx, y, sx, y + h, Paint().apply { color = Color.rgb(239, 108, 0); strokeWidth = 0.8f })
    }
}
