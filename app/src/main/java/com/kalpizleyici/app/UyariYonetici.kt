package com.kalpizleyici.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telephony.SmsManager
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Bildirimler, alarm sesi, titreşim ve SMS. Ana iş parçacığında kullanılır. */
class UyariYonetici(private val ctx: Context, private val ayarlar: Ayarlar) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val ana = Handler(Looper.getMainLooper())
    private var zil: Ringtone? = null
    private var geriSayim: Runnable? = null
    private var zilDurdur: Runnable? = null

    /** Kırmızı alarmın geri sayımı bitti ve SMS gitti / kullanıcı yanıt verdi gibi durumlar için */
    var olayKaydet: ((tur: String, mesaj: String) -> Unit)? = null

    init { kanallariKur(ctx) }

    fun goster(u: Uyari, nabiz: Double?) {
        when (u.seviye) {
            Seviye.SARI -> bildirim(u, KANAL_SARI, false)
            Seviye.TURUNCU -> {
                bildirim(u, KANAL_TURUNCU, false)
                if (ayarlar.turuncuSesli) { zilCal(); ana.postDelayed({ if (Durum.aktifAlarm == null) zilSustur() }, 8000) }
                titret(false)
                smsGonder(u, nabiz, ayarlar.kisiler.filter { it.turuncu }, yanitYok = false)
            }
            Seviye.KIRMIZI -> kirmiziBaslat(u, nabiz)
        }
    }

    /** Ayarlar'daki "Alarmı dene": ses ve ekran, SMS yok. */
    fun testAlarm() = kirmiziBaslat(Uyari(UyariTuru.SOS, Seviye.KIRMIZI,
        "Bu bir DENEME alarmıdır. Geri sayım bitince SMS GÖNDERİLMEZ. \"İyiyim\" ile kapatın.", System.currentTimeMillis()), null, test = true)

    private fun kirmiziBaslat(u: Uyari, nabiz: Double?, test: Boolean = false) {
        val oncekiVar = Durum.aktifAlarm != null
        Durum.aktifAlarm = u
        Durum.smsGonderildi = false
        bildirim(u, KANAL_ALARM, true)
        zilCal()
        titret(true)
        try { ctx.startActivity(Intent(ctx, AlarmEkrani::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        if (!oncekiVar) {
            val sn = ayarlar.esikler.geriSayimSn
            Durum.geriSayimBitis = System.currentTimeMillis() + sn * 1000L
            val r = Runnable {
                if (!test && Durum.aktifAlarm != null && !Durum.smsGonderildi) {
                    Durum.smsGonderildi = true
                    smsGonder(u, nabiz, ayarlar.kisiler.filter { it.kirmizi }, yanitYok = true)
                    olayKaydet?.invoke("sms", "$sn saniye yanıt verilmedi, yakınlara mesaj gönderildi")
                    Durum.bildir()
                }
            }
            geriSayim = r
            ana.postDelayed(r, sn * 1000L)
            // sesi en fazla 10 dakika çal
            val z = Runnable { zilSustur() }
            zilDurdur = z
            ana.postDelayed(z, 10 * 60_000L)
        }
        Durum.bildir()
    }

    /** Kullanıcı "İyiyim" dedi */
    fun iyiyim() {
        val u = Durum.aktifAlarm
        alarmiBitir()
        if (u != null) olayKaydet?.invoke("yanit", "Kullanıcı 'İyiyim' dedi: ${u.tur.ad}")
    }

    /** Kullanıcı "Yardım çağır" dedi: geri sayımı beklemeden SMS */
    fun yardimCagir(nabiz: Double?) {
        val u = Durum.aktifAlarm ?: Uyari(UyariTuru.SOS, Seviye.KIRMIZI, "Yardım istiyor.", System.currentTimeMillis())
        geriSayim?.let { ana.removeCallbacks(it) }
        if (!Durum.smsGonderildi) {
            Durum.smsGonderildi = true
            smsGonder(u, nabiz, ayarlar.kisiler.filter { it.kirmizi || it.sos }, yanitYok = false)
        }
        zilSustur()
        Durum.bildir()
    }

    /** SOS düğmesi */
    fun sos(nabiz: Double?) {
        val u = Uyari(UyariTuru.SOS, Seviye.KIRMIZI, "Yardım istiyor (SOS düğmesine bastı).", System.currentTimeMillis())
        val kisiler = ayarlar.kisiler.filter { it.sos }
        smsGonder(u, nabiz, kisiler, yanitYok = false, zorla = true)
        bildirim(Uyari(UyariTuru.SOS, Seviye.TURUNCU,
            if (kisiler.isEmpty()) "SOS için kayıtlı kişi yok. Ayarlar > Kişiler'den ekleyin."
            else "${kisiler.size} kişiye yardım mesajı gönderiliyor.", u.zaman), KANAL_TURUNCU, false)
    }

    fun alarmiBitir() {
        geriSayim?.let { ana.removeCallbacks(it) }
        zilDurdur?.let { ana.removeCallbacks(it) }
        geriSayim = null
        Durum.aktifAlarm = null
        Durum.geriSayimBitis = 0
        zilSustur()
        titresimDurdur()
        nm.cancel(BILDIRIM_ALARM)
        Durum.bildir()
    }

    // ---------------- ses / titreşim ----------------

    private fun zilCal() {
        if (zil?.isPlaying == true) return
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val r = RingtoneManager.getRingtone(ctx, uri) ?: return
            r.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
            r.play()
            zil = r
        } catch (e: Exception) { Log.e(TAG, "zil çalınamadı", e) }
    }

    fun zilSustur() {
        try { zil?.stop() } catch (_: Exception) {}
        zil = null
    }

    private fun titresimci(): Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)

    private fun titret(surekli: Boolean) {
        val v = titresimci() ?: return
        val desen = longArrayOf(0, 800, 400, 800, 400, 800)
        try { v.vibrate(VibrationEffect.createWaveform(desen, if (surekli) 0 else -1)) } catch (_: Exception) {}
    }

    private fun titresimDurdur() { try { titresimci()?.cancel() } catch (_: Exception) {} }

    // ---------------- bildirim ----------------

    private fun bildirim(u: Uyari, kanal: String, tamEkran: Boolean) {
        val ac = PendingIntent.getActivity(ctx, 1,
            Intent(ctx, if (tamEkran) AlarmEkrani::class.java else AnaEkran::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(ctx, kanal)
            .setSmallIcon(R.drawable.ic_kalp)
            .setContentTitle("${u.seviye.ad}: ${u.tur.ad}")
            .setContentText(u.mesaj)
            .setStyle(Notification.BigTextStyle().bigText(u.mesaj))
            .setContentIntent(ac)
            .setAutoCancel(!tamEkran)
            .setCategory(if (tamEkran) Notification.CATEGORY_ALARM else Notification.CATEGORY_STATUS)
        if (tamEkran) {
            b.setFullScreenIntent(ac, true).setOngoing(true)
            b.addAction(Notification.Action.Builder(null, "İyiyim", servisIstegi(IzlemeServisi.IYIYIM, 2)).build())
            b.addAction(Notification.Action.Builder(null, "Yardım çağır", servisIstegi(IzlemeServisi.YARDIM, 3)).build())
        }
        try { nm.notify(if (tamEkran) BILDIRIM_ALARM else u.tur.ordinal + 100, b.build()) } catch (e: SecurityException) {
            Log.e(TAG, "bildirim izni yok", e)
        }
    }

    private fun servisIstegi(eylem: String, kod: Int): PendingIntent =
        PendingIntent.getService(ctx, kod, Intent(ctx, IzlemeServisi::class.java).setAction(eylem),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ---------------- SMS ----------------

    @SuppressLint("MissingPermission")
    fun smsGonder(u: Uyari, nabiz: Double?, kisiler: List<Kisi>, yanitYok: Boolean, zorla: Boolean = false) {
        if (kisiler.isEmpty() || (!ayarlar.smsAcik && !zorla)) return
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            olayKaydet?.invoke("hata", "SMS izni verilmemiş, mesaj gönderilemedi")
            return
        }
        konumAl { konum ->
            val ad = ayarlar.kullaniciAdi.ifBlank { "Kalp İzleyici kullanıcısı" }
            val saat = SimpleDateFormat("HH:mm", Locale("tr")).format(Date(u.zaman))
            val sb = StringBuilder()
            sb.append("KALP IZLEYICI ${u.seviye.ad.uppercase(Locale("tr"))}: $ad. ${u.tur.ad}. ${u.mesaj.substringBefore(". ")}.")
            nabiz?.let { sb.append(" Nabiz: ${it.toInt()}.") }
            sb.append(" Saat $saat.")
            if (yanitYok) sb.append(" Alarma ${ayarlar.esikler.geriSayimSn} sn yanit vermedi!")
            if (konum != null) sb.append(" Konum: https://maps.google.com/?q=%.5f,%.5f".format(Locale.US, konum.latitude, konum.longitude))
            sb.append(" (otomatik mesaj)")
            val metin = sb.toString()
            val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            for (k in kisiler) {
                try {
                    val parcalar = sms.divideMessage(metin)
                    sms.sendMultipartTextMessage(k.telefon, null, parcalar, null, null)
                    olayKaydet?.invoke("sms", "SMS gönderildi: ${k.ad} (${k.telefon})")
                } catch (e: Exception) {
                    Log.e(TAG, "SMS gönderilemedi", e)
                    olayKaydet?.invoke("hata", "SMS gönderilemedi: ${k.ad} - ${e.message}")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun konumAl(sonuc: (Location?) -> Unit) {
        val izin = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ayarlar.konumEkle || !izin) { sonuc(null); return }
        val lm = ctx.getSystemService(LocationManager::class.java)
        fun sonBilinen(): Location? = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        var bitti = false
        fun bitir(l: Location?) { if (!bitti) { bitti = true; sonuc(l ?: sonBilinen()) } }
        if (Build.VERSION.SDK_INT >= 30) {
            val iptal = CancellationSignal()
            val saglayici = if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) LocationManager.NETWORK_PROVIDER
            else LocationManager.GPS_PROVIDER
            try {
                lm.getCurrentLocation(saglayici, iptal, ctx.mainExecutor) { bitir(it) }
            } catch (e: Exception) { bitir(null) }
            ana.postDelayed({ iptal.cancel(); bitir(null) }, 10_000)
        } else bitir(null)
    }

    companion object {
        const val TAG = "KalpUyari"
        const val KANAL_IZLEME = "izleme"
        const val KANAL_SARI = "sari"
        const val KANAL_TURUNCU = "turuncu"
        const val KANAL_ALARM = "alarm"
        const val BILDIRIM_IZLEME = 1
        const val BILDIRIM_ALARM = 2

        fun kanallariKur(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(KANAL_IZLEME, "İzleme durumu", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(KANAL_SARI, "Bilgi uyarıları", NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(KANAL_TURUNCU, "Dikkat uyarıları", NotificationManager.IMPORTANCE_HIGH))
            nm.createNotificationChannel(NotificationChannel(KANAL_ALARM, "ACİL alarmlar", NotificationManager.IMPORTANCE_HIGH).apply {
                setBypassDnd(true)
                setSound(null, null)   // sesi uygulama kendisi alarm olarak çalar
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        }
    }
}
