package com.kalpizleyici.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Telefon yeniden başlayınca, izleme açık bırakılmışsa kaldığı yerden devam eder. */
class BaslangicAlici : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val a = intent.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Ayarlar(ctx).izlemeAcik) {
            try { IzlemeServisi.gonder(ctx, IzlemeServisi.BASLAT) } catch (_: Exception) {}
        }
    }
}
