package com.kalpizleyici.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telephony.SmsManager
import android.widget.LinearLayout
import android.widget.Toast

class KisilerEkrani : Activity() {
    private lateinit var ayarlar: Ayarlar
    private lateinit var liste: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ayarlar = Ayarlar(this)
        val k = sayfa("Acil durum kişileri")
        k.metin("Her kişi için hangi durumda SMS gideceğini seçin. SMS'te uyarının türü, nabzınız, saat ve " +
            "(izin verdiyseniz) konumunuzun harita bağlantısı bulunur.", 15f, renk = Renk.SOLUK)
        k.bosluk(8)
        val genel = k.kart()
        genel.onay("Otomatik SMS gönderimi açık", ayarlar.smsAcik) { ayarlar.smsAcik = it }
        genel.metin("Kapalıyken yalnızca SOS düğmesine bastığınızda SMS gider.", 13f, renk = Renk.SOLUK)
        genel.onay("SMS'e konumumu ekle", ayarlar.konumEkle) { ayarlar.konumEkle = it }
        k.dugme("Kişi ekle", Renk.YESIL) { duzenle(null) }
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(liste)
        listeyiCiz()
    }

    private fun listeyiCiz() {
        liste.removeAllViews()
        val l = ayarlar.kisiler
        if (l.isEmpty()) { liste.metin("Henüz kişi yok.", 15f, renk = Renk.SOLUK); return }
        l.forEachIndexed { i, kisi ->
            val c = liste.kart()
            c.metin(kisi.ad, 18f, kalin = true)
            c.metin(kisi.telefon, 15f, renk = Renk.SOLUK)
            val ne = ArrayList<String>()
            if (kisi.turuncu) ne += "Dikkat uyarıları"
            if (kisi.kirmizi) ne += "ACİL alarmlar"
            if (kisi.sos) ne += "SOS"
            c.metin("SMS gider: " + (if (ne.isEmpty()) "hiçbir durumda" else ne.joinToString(", ")), 14f)
            c.satir("Düzenle" to { duzenle(i) }, "Deneme SMS'i" to { deneme(kisi) }, yukseklik = 44)
        }
    }

    private fun duzenle(indeks: Int?) {
        val eski = indeks?.let { ayarlar.kisiler[it] }
        val k = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val ad = k.alan("Ad", eski?.ad ?: "")
        val tel = k.alan("Telefon (ör. 05xx xxx xx xx)", eski?.telefon ?: "").apply {
            inputType = android.text.InputType.TYPE_CLASS_PHONE
        }
        var turuncu = eski?.turuncu ?: false
        var kirmizi = eski?.kirmizi ?: true
        var sos = eski?.sos ?: true
        k.onay("Dikkat (turuncu) uyarılarında", turuncu) { turuncu = it }
        k.onay("ACİL (kırmızı) alarmlarda", kirmizi) { kirmizi = it }
        k.onay("SOS düğmesine basınca", sos) { sos = it }
        val d = AlertDialog.Builder(this)
            .setTitle(if (eski == null) "Kişi ekle" else "Kişiyi düzenle")
            .setView(android.widget.ScrollView(this).apply { addView(k) })
            .setPositiveButton("Kaydet") { _, _ ->
                val a = ad.text.toString().trim()
                val t = tel.text.toString().filter { it.isDigit() || it == '+' }
                if (a.isEmpty() || t.length < 7) {
                    Toast.makeText(this, "Ad ve geçerli bir telefon girin", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val yeni = Kisi(a, t, turuncu, kirmizi, sos)
                val l = ayarlar.kisiler.toMutableList()
                if (indeks == null) l.add(yeni) else l[indeks] = yeni
                ayarlar.kisiler = l
                listeyiCiz()
            }
            .setNegativeButton("Vazgeç", null)
        if (indeks != null) d.setNeutralButton("Sil") { _, _ ->
            ayarlar.kisiler = ayarlar.kisiler.toMutableList().also { it.removeAt(indeks) }
            listeyiCiz()
        }
        d.show()
    }

    private fun deneme(kisi: Kisi) {
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 5); return
        }
        AlertDialog.Builder(this).setMessage("${kisi.ad} kişisine deneme SMS'i gönderilsin mi?")
            .setPositiveButton("Gönder") { _, _ ->
                try {
                    val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java)
                    else @Suppress("DEPRECATION") SmsManager.getDefault()
                    val ad = ayarlar.kullaniciAdi.ifBlank { "Kalp Izleyici kullanicisi" }
                    sms.sendTextMessage(kisi.telefon, null,
                        "Kalp Izleyici DENEME mesaji: $ad sizi acil durum kisisi olarak ekledi. Bu bir denemedir, bir sey yapmaniza gerek yok.",
                        null, null)
                    Toast.makeText(this, "Gönderildi", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Gönderilemedi: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton("Vazgeç", null).show()
    }
}
