package com.kalpizleyici.app

import android.app.Activity
import android.app.KeyguardManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** Kilit ekranının üstünde açılan kırmızı alarm ekranı. */
class AlarmEkrani : Activity() {
    companion object { @Volatile var acik = false }

    private lateinit var baslik: TextView
    private lateinit var mesaj: TextView
    private lateinit var sayac: TextView
    private val h = Handler(Looper.getMainLooper())
    private val tik = object : Runnable {
        override fun run() { guncelle(); h.postDelayed(this, 500) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val k = sayfa()
        (k.parent as android.view.View).setBackgroundColor(Renk.KIRMIZI)
        k.gravity = Gravity.CENTER_HORIZONTAL
        baslik = k.metin("", 30f, kalin = true, renk = Color.WHITE)
        k.bosluk(10)
        mesaj = k.metin("", 19f, renk = Color.WHITE)
        k.bosluk(16)
        sayac = k.metin("", 18f, kalin = true, renk = Color.WHITE)
        k.bosluk(20)
        k.dugme("İYİYİM (alarmı kapat)", Renk.YESIL, 72, 20f) {
            IzlemeServisi.gonder(this, IzlemeServisi.IYIYIM)
            finish()
        }
        k.dugme("YAKINLARIMA HABER VER", Renk.TURUNCU, 72, 20f) { IzlemeServisi.gonder(this, IzlemeServisi.YARDIM) }
        k.dugme("112'Yİ ARA", Color.parseColor("#7F0000"), 72, 22f) {
            IzlemeServisi.gonder(this, IzlemeServisi.YARDIM)
            AnaEkran.ara112(this)
        }
        k.bosluk(12)
        k.metin("Göğüs ağrısı, nefes darlığı, soğuk terleme, bayılma hissi varsa beklemeden 112'yi arayın. " +
            "Kapıyı açık bırakın, yalnızsanız oturun ya da uzanın.", 15f, renk = Color.WHITE)
    }

    override fun onResume() { super.onResume(); acik = true; h.post(tik) }
    override fun onPause() { acik = false; h.removeCallbacks(tik); super.onPause() }

    private fun guncelle() {
        val u = Durum.aktifAlarm
        if (u == null && !Durum.smsGonderildi) { finish(); return }
        if (u != null) {
            baslik.text = "⚠ ${u.tur.ad.uppercase()}"
            mesaj.text = u.mesaj + (Durum.nabiz?.let { "\n\nNabız: ${it.toInt()}/dk" } ?: "")
        }
        val kalan = ((Durum.geriSayimBitis - System.currentTimeMillis()) / 1000).toInt()
        sayac.text = when {
            Durum.smsGonderildi -> "Yakınlarınıza mesaj gönderildi."
            u != null && kalan > 0 -> "Yanıt vermezseniz $kalan saniye sonra yakınlarınıza mesaj gönderilecek."
            else -> ""
        }
        if (u == null) { finish() }
    }
}
