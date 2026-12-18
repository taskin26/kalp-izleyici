package com.kalpizleyici.app

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

@SuppressLint("MissingPermission")
class SensorEkrani : Activity() {
    private lateinit var ayarlar: Ayarlar
    private lateinit var liste: LinearLayout
    private lateinit var tarayici: Button
    private lateinit var secili: TextView
    private lateinit var denemeKap: LinearLayout
    private var taraniyor = false
    private val bulunan = LinkedHashMap<String, Pair<String, Int>>()
    private val h = Handler(Looper.getMainLooper())
    private var tur: Ayarlar.SensorTuru = Ayarlar.SensorTuru.POLAR_H10

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ayarlar = Ayarlar(this)
        tur = ayarlar.sensorTuru ?: Ayarlar.SensorTuru.POLAR_H10
        val k = sayfa("Sensör")
        secili = k.metin("", 15f, renk = Renk.SOLUK)
        k.bosluk(8)
        val kart = k.kart()
        kart.metin("Sensör türü", 15f, kalin = true)
        val grup = RadioGroup(this)
        Ayarlar.SensorTuru.values().forEachIndexed { i, t ->
            grup.addView(RadioButton(this).apply {
                id = 1000 + i; text = t.ad; textSize = 16f; isChecked = t == tur
            })
        }
        grup.setOnCheckedChangeListener { _, id ->
            tur = Ayarlar.SensorTuru.values()[id - 1000]
            bulunan.clear(); listeyiCiz(); turDegisti()
        }
        kart.addView(grup)

        denemeKap = k.kart(kenar = Renk.MAVI)
        denemeKap.metin("Deneme modu, telefonda yapay bir EKG üretir. Donanım gelmeden uygulamayı, referans kaydını, " +
            "alarmları ve SMS'i denemek için kullanın.", 15f)
        denemeKap.dugme("Deneme modunu seç", Renk.MAVI) {
            sec(Ayarlar.SensorTuru.DENEME, null, "Deneme modu")
        }
        denemeKap.onay("ST çökmesini başlat (alarm testi)", ayarlar.denemeStCokmesi) { ayarlar.denemeStCokmesi = it }
        denemeKap.metin("Önce bunu kapalıyken referans kaydedin. Sonra açın: 1-2 dakika içinde ACİL alarm çalar ve " +
            "geri sayım bitince kişilerinize gerçek SMS gider. Denemeden önce onlara haber verin.", 13f, renk = Renk.SOLUK)

        tarayici = k.dugme("Sensörü ara", Renk.MAVI) { if (taraniyor) taramaDurdur() else taramaBaslat() }
        k.metin("Sensör takılı ve açık olmalı. Polar H10 bandın elektrotları nemli ve göğsünüzde olunca uyanır.", 13f, renk = Renk.SOLUK)
        k.bosluk(8)
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k.addView(liste)
        turDegisti()
        seciliYaz()
    }

    private fun turDegisti() {
        val deneme = tur == Ayarlar.SensorTuru.DENEME
        denemeKap.visibility = if (deneme) android.view.View.VISIBLE else android.view.View.GONE
        tarayici.visibility = if (deneme) android.view.View.GONE else android.view.View.VISIBLE
        if (deneme) taramaDurdur()
    }

    private fun seciliYaz() {
        val t = ayarlar.sensorTuru
        secili.text = if (t == null) "Henüz sensör seçilmedi." else
            "Seçili: ${ayarlar.sensorAdi ?: t.ad}" + (ayarlar.sensorAdres?.let { if (t != Ayarlar.SensorTuru.DENEME) " ($it)" else "" } ?: "")
    }

    private fun uygunMu(ad: String) = when (tur) {
        Ayarlar.SensorTuru.POLAR_H10 -> ad.contains("Polar", true)
        Ayarlar.SensorTuru.KALP_SENSORU -> ad.contains("KalpSensor", true)
        Ayarlar.SensorTuru.DENEME -> false
    }

    private val geriCagri = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, r: ScanResult) {
            val ad = r.scanRecord?.deviceName ?: try { r.device.name } catch (_: SecurityException) { null } ?: return
            if (!uygunMu(ad)) return
            bulunan[r.device.address] = ad to r.rssi
            h.post { listeyiCiz() }
        }
        override fun onScanFailed(errorCode: Int) {
            h.post { Toast.makeText(this@SensorEkrani, "Tarama başlatılamadı ($errorCode)", Toast.LENGTH_LONG).show(); taramaDurdur() }
        }
    }

    private fun taramaBaslat() {
        val ad = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (ad == null || !ad.isEnabled) {
            Toast.makeText(this, "Bluetooth'u açın", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: Exception) {}
            return
        }
        try {
            val tarama = ad.bluetoothLeScanner ?: run {
                Toast.makeText(this, "Bluetooth taraması kullanılamıyor", Toast.LENGTH_LONG).show(); return
            }
            tarama.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), geriCagri)
        } catch (e: SecurityException) {
            Izinler.iste(this); return
        }
        taraniyor = true
        tarayici.text = "Aramayı durdur"
        h.postDelayed({ taramaDurdur() }, 20_000)
        listeyiCiz()
    }

    private fun taramaDurdur() {
        if (!taraniyor) return
        taraniyor = false
        try { (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner?.stopScan(geriCagri) } catch (_: Exception) {}
        tarayici.text = "Sensörü ara"
        listeyiCiz()
    }

    private fun listeyiCiz() {
        liste.removeAllViews()
        if (tur == Ayarlar.SensorTuru.DENEME) return
        if (bulunan.isEmpty()) {
            liste.metin(if (taraniyor) "Aranıyor…" else "", 15f, renk = Renk.SOLUK)
            return
        }
        for ((adres, v) in bulunan) {
            val c = liste.kart()
            c.metin(v.first, 18f, kalin = true)
            c.metin("$adres  ·  sinyal ${v.second} dBm", 13f, renk = Renk.SOLUK)
            c.setOnClickListener { sec(tur, adres, v.first) }
        }
    }

    private fun sec(t: Ayarlar.SensorTuru, adres: String?, ad: String) {
        taramaDurdur()
        val degisti = ayarlar.sensorTuru != t || ayarlar.sensorAdres != adres
        ayarlar.sensorTuru = t
        ayarlar.sensorAdres = adres
        ayarlar.sensorAdi = ad
        seciliYaz()
        Toast.makeText(this, "$ad seçildi", Toast.LENGTH_SHORT).show()
        if (degisti && Durum.izleniyor) {
            val app = applicationContext
            IzlemeServisi.gonder(app, IzlemeServisi.DURDUR)
            h.postDelayed({ IzlemeServisi.gonder(app, IzlemeServisi.BASLAT) }, 1500)
        }
        finish()
    }

    override fun onDestroy() { taramaDurdur(); super.onDestroy() }
}
