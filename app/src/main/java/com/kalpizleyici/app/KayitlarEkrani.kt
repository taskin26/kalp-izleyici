package com.kalpizleyici.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class KayitlarEkrani : Activity() {
    private lateinit var liste: LinearLayout
    private val is_ = HandlerThread("rapor").apply { start() }
    private val arka = Handler(is_.looper)
    private val ana = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val k = sayfa("Kayıtlar")
        k.dugme("Doktor raporu oluştur (PDF)", Renk.MAVI) { rapor() }
        k.metin("Son 24 saatin nabız ve ST grafikleri, olaylar ve ağrı anlarındaki EKG örnekleri.", 13f, renk = Renk.SOLUK)
        k.bosluk(8)
        k.dugme("Ham kayıtları dışa aktar (ZIP)", Renk.GRI) { zip() }
        k.metin("Bilgisayarda incelemek için. Tüm kayıtlar yalnızca bu telefonda tutulur.", 13f, renk = Renk.SOLUK)
        k.bosluk(12)
        k.metin("Son olaylar", 18f, kalin = true)
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(liste)
    }

    override fun onResume() {
        super.onResume()
        liste.removeAllViews()
        val olaylar = Kayit.olaylariOku(this, 200)
        if (olaylar.isEmpty()) { liste.metin("Henüz olay yok.", 15f, renk = Renk.SOLUK); return }
        val bicim = SimpleDateFormat("d MMM HH:mm:ss", Locale("tr"))
        for (o in olaylar) {
            val sev = o.optString("seviye", "").let { s -> Seviye.values().firstOrNull { it.name == s } }
            val tur = o.optString("tur")
            val renk = when {
                sev != null -> seviyeRengi(sev)
                tur == "agri" || tur == "sos" -> Renk.KIRMIZI
                tur == "referans" -> Renk.MAVI
                else -> null
            }
            val c = liste.kart(kenar = renk)
            c.metin(bicim.format(Date(o.optLong("zaman"))) + "  ·  " + turAdi(tur), 13f, renk = Renk.SOLUK)
            c.metin(o.optString("mesaj"), 15f)
            o.optJSONObject("ek")?.let { ek ->
                val nb = ek.opt("nabiz")
                val st = ek.opt("st_sapma_uv")
                val p = ArrayList<String>()
                if (nb is Number) p += "Nabız ${nb.toInt()}"
                if (st is Number) p += "ST %+.1f mm".format(st.toDouble() / 100)
                if (p.isNotEmpty()) c.metin(p.joinToString("  ·  "), 13f, renk = Renk.SOLUK)
            }
        }
    }

    private fun turAdi(t: String) = when (t) {
        "uyari" -> "Uyarı"; "agri" -> "Ağrı bildirimi"; "sos" -> "SOS"; "referans" -> "Referans"
        "sms" -> "SMS"; "yanit" -> "Yanıt"; "baglanti" -> "Bağlantı"; "hata" -> "Hata"; else -> t
    }

    private fun rapor() {
        Toast.makeText(this, "Rapor hazırlanıyor…", Toast.LENGTH_SHORT).show()
        arka.post {
            val sonuc = runCatching { Rapor.olustur(this) }
            ana.post {
                sonuc.onSuccess { f ->
                    AlertDialog.Builder(this).setTitle("Rapor hazır")
                        .setMessage("Raporu şimdi görüntüleyebilir ya da WhatsApp, e-posta, Drive ile paylaşabilirsiniz.")
                        .setPositiveButton("Görüntüle") { _, _ -> goruntule(f) }
                        .setNeutralButton("Paylaş") { _, _ -> paylas(f, "application/pdf") }
                        .setNegativeButton("Kapat", null).show()
                }
                    .onFailure { Toast.makeText(this, "Rapor oluşturulamadı: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun zip() {
        val secenek = arrayOf("Son 1 saat", "Son 24 saat", "Tümü")
        val saat = intArrayOf(1, 24, 24 * 365)
        AlertDialog.Builder(this).setTitle("Ham EKG ne kadar eklensin?").setItems(secenek) { _, i ->
            Toast.makeText(this, "Hazırlanıyor…", Toast.LENGTH_SHORT).show()
            arka.post {
                val s = runCatching { Kayit.disaAktar(this, saat[i]) }
                ana.post {
                    s.onSuccess { paylas(it, "application/zip") }
                        .onFailure { Toast.makeText(this, "Hata: ${it.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }.show()
    }

    private fun goruntule(f: File) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(DosyaSaglayici.uri(this, f), "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (_: Exception) {
            Toast.makeText(this, "Telefonda PDF açan uygulama bulunamadı, paylaş menüsü açılıyor.", Toast.LENGTH_LONG).show()
            paylas(f, "application/pdf")
        }
    }

    private fun paylas(f: File, tip: String) {
        val uri = DosyaSaglayici.uri(this, f)
        val i = Intent(Intent.ACTION_SEND).setType(tip).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Paylaş / kaydet"))
    }

    override fun onDestroy() { is_.quitSafely(); super.onDestroy() }
}
