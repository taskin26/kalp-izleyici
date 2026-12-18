package com.kalpizleyici.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReferansEkrani : Activity() {
    private lateinit var ayarlar: Ayarlar
    private lateinit var liste: LinearLayout
    private lateinit var durumYazi: android.widget.TextView
    private val dinleyici: () -> Unit = { durumYaz() }

    private val duruslar = arrayOf("Oturur / ayakta", "Sırtüstü yatar", "Sağ yana yatar", "Sol yana yatar", "Diğer")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ayarlar = Ayarlar(this)
        val k = sayfa("Referans EKG")
        val bilgi = k.kart(kenar = Renk.MAVI)
        bilgi.metin("Referans nedir?", 17f, kalin = true)
        bilgi.metin("ST değişimi, sizin \"normal\" EKG'nize göre ölçülür. Kendinizi iyi hissettiğiniz, ağrısız bir anda " +
            "referans kaydedin.\n\n" +
            "• Kayıt 1 dakika sürer, bu sürede kıpırdamadan durun.\n" +
            "• Yatarken EKG biraz değişir. Bu yüzden en çok bulunduğunuz duruşlar için ayrı ayrı kaydedin " +
            "(en azından \"Oturur\" ve \"Sırtüstü\").\n" +
            "• Elektrotları her değiştirdiğinizde ya da bandı farklı yere taktığınızda referansları yenileyin.\n" +
            "• Doktorunuz kendi EKG'nizde zaten bir ST değişikliği olduğunu söylediyse ona da danışın.", 15f)
        durumYazi = k.metin("", 16f, kalin = true, renk = Renk.MAVI)
        k.dugme("Yeni referans kaydet", Renk.YESIL) { yeni() }
        k.bosluk(8)
        k.metin("Kayıtlı referanslar", 17f, kalin = true)
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(liste)
    }

    override fun onResume() { super.onResume(); Durum.dinle(dinleyici); listeyiCiz(); durumYaz() }
    override fun onPause() { Durum.birak(dinleyici); super.onPause() }

    private fun durumYaz() {
        val ri = Durum.referansIlerleme
        durumYazi.text = when {
            ri != null -> "%${(ri * 100).toInt()}  —  ${Durum.referansMesaji}"
            Durum.referansMesaji.isNotBlank() -> Durum.referansMesaji
            else -> ""
        }
        if (ri == null) listeyiCiz()
    }

    private fun yeni() {
        if (!Durum.izleniyor || Durum.baglanti != Durum.Baglanti.BAGLI) {
            AlertDialog.Builder(this).setMessage("Önce izlemeyi başlatın ve sensörün bağlanmasını bekleyin.")
                .setPositiveButton("Tamam", null).show()
            return
        }
        if (Durum.temas == false) {
            AlertDialog.Builder(this).setMessage("Sensör cildinize temas etmiyor. Bandı/elektrotları kontrol edin.")
                .setPositiveButton("Tamam", null).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Şu anki duruşunuz")
            .setItems(duruslar) { _, i ->
                AlertDialog.Builder(this)
                    .setTitle("Kendinizi iyi hissediyor musunuz?")
                    .setMessage("Şu an göğüs ağrınız yoksa ve sakinseniz \"Başla\"ya dokunun, sonra 1 dakika kıpırdamadan " +
                        "\"${duruslar[i]}\" durun.")
                    .setPositiveButton("Başla") { _, _ ->
                        IzlemeServisi.gonder(this, IzlemeServisi.REFERANS) { putExtra(IzlemeServisi.EK_REFERANS_ADI, duruslar[i]) }
                    }
                    .setNegativeButton("Vazgeç", null).show()
            }.show()
    }

    private fun listeyiCiz() {
        liste.removeAllViews()
        val refs = ayarlar.referanslar.sortedByDescending { it.zaman }
        if (refs.isEmpty()) { liste.metin("Henüz referans yok.", 15f, renk = Renk.SOLUK); return }
        val bicim = SimpleDateFormat("d MMM yyyy HH:mm", Locale("tr"))
        val aktifSensor = ayarlar.sensorTuru?.let { if (it == Ayarlar.SensorTuru.DENEME) "DENEME" else ayarlar.sensorAdres }
        for (r in refs) {
            val c = liste.kart()
            c.metin(r.ad, 18f, kalin = true)
            val sensor = when (r.sensor) {
                "DENEME" -> "Deneme modu"
                aktifSensor -> "Şu anki sensör"
                else -> "Başka sensör (${r.sensor})"
            }
            c.metin("${bicim.format(Date(r.zaman))}  ·  $sensor", 13f, renk = Renk.SOLUK)
            c.metin("ST: ${r.st.joinToString(" / ") { "%.0f µV".format(it) }}   ·   Nabız: ${r.nabiz.toInt()}", 14f)
            c.dugme("Sil", Renk.GRI, 40, 14f) {
                AlertDialog.Builder(this).setMessage("\"${r.ad}\" referansı silinsin mi?")
                    .setPositiveButton("Sil") { _, _ ->
                        ayarlar.referanslar = ayarlar.referanslar.filterNot { it.zaman == r.zaman && it.sensor == r.sensor }
                        if (Durum.izleniyor) IzlemeServisi.gonder(this, IzlemeServisi.YENILE)
                        listeyiCiz()
                    }.setNegativeButton("Vazgeç", null).show()
            }
        }
    }
}
