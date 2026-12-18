package com.kalpizleyici.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** Uygulamanın düzgün çalışması için gereken izin ve telefon ayarları. */
object Izinler {
    const val ISTEK = 41

    class Madde(val ad: String, val aciklama: String, val tamam: Boolean, val zorunlu: Boolean, val duzelt: (Activity) -> Unit)

    fun calismaIzinleri(): Array<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            l += Manifest.permission.BLUETOOTH_SCAN; l += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
        l += Manifest.permission.ACCESS_FINE_LOCATION
        l += Manifest.permission.ACCESS_COARSE_LOCATION
        l += Manifest.permission.SEND_SMS
        l += Manifest.permission.CALL_PHONE
        return l.toTypedArray()
    }

    private fun var_(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun iste(a: Activity) = a.requestPermissions(calismaIzinleri(), ISTEK)

    @SuppressLint("BatteryLife")
    fun liste(ctx: Context): List<Madde> {
        val l = ArrayList<Madde>()
        val izinIste: (Activity) -> Unit = { a -> iste(a) }
        if (Build.VERSION.SDK_INT >= 31) {
            l += Madde("Bluetooth (yakındaki cihazlar)", "Sensöre bağlanmak için", var_(ctx, Manifest.permission.BLUETOOTH_CONNECT) &&
                var_(ctx, Manifest.permission.BLUETOOTH_SCAN), true, izinIste)
        }
        l += Madde("Konum", "Acil SMS'e konumunuzu eklemek için" + if (Build.VERSION.SDK_INT < 31) " ve Bluetooth taraması için" else "",
            var_(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || var_(ctx, Manifest.permission.ACCESS_COARSE_LOCATION),
            Build.VERSION.SDK_INT < 31, izinIste)
        if (Build.VERSION.SDK_INT >= 33) {
            l += Madde("Bildirimler", "Uyarıları gösterebilmek için", var_(ctx, Manifest.permission.POST_NOTIFICATIONS), true, izinIste)
        }
        l += Madde("SMS gönderme", "Yakınlarınıza otomatik mesaj için", var_(ctx, Manifest.permission.SEND_SMS), false, izinIste)
        l += Madde("Telefon araması", "Alarm ekranından tek dokunuşla 112 için", var_(ctx, Manifest.permission.CALL_PHONE), false, izinIste)
        val pm = ctx.getSystemService(PowerManager::class.java)
        l += Madde("Pil kısıtlaması kapalı", "Telefon uykudayken izleme durmasın diye (çok önemli)",
            pm.isIgnoringBatteryOptimizations(ctx.packageName), true) { a ->
            try {
                a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}")))
            } catch (_: Exception) {
                a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            l += Madde("Tam ekran alarm", "Telefon kilitliyken alarm ekranı açılabilsin diye", nm.canUseFullScreenIntent(), true) { a ->
                try {
                    a.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${a.packageName}")))
                } catch (_: Exception) { uygulamaAyarlari(a) }
            }
        }
        return l
    }

    fun eksikZorunluVar(ctx: Context) = liste(ctx).any { it.zorunlu && !it.tamam }

    fun uygulamaAyarlari(a: Activity) {
        a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}")))
    }
}
