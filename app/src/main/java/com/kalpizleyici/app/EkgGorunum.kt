package com.kalpizleyici.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Canlı EKG şeridi: EKG kağıdı ölçeğinde (25 mm/sn, 10 mm/mV), son 6 saniye. */
class EkgGorunum(ctx: Context) : View(ctx) {
    private val izgaraInce = Paint().apply { color = Color.parseColor("#FBE3E3"); strokeWidth = 1f }
    private val izgaraKalin = Paint().apply { color = Color.parseColor("#F3B6B6"); strokeWidth = 1.5f }
    private val cizgi = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B1F24"); strokeWidth = ctx.dpf(1.6f); style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val yazi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9E9E9E"); textSize = ctx.dpf(11f) }
    private val yol = Path()
    private var gorunur = false

    private val yenile = object : Runnable {
        override fun run() { invalidate(); if (gorunur) postDelayed(this, 50) }
    }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        removeCallbacks(yenile)
        gorunur = v == VISIBLE
        if (gorunur) post(yenile)
    }
    override fun onDetachedFromWindow() { gorunur = false; removeCallbacks(yenile); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(Color.WHITE)
        val mm = w / 150f   // 6 sn × 25 mm/sn
        var x = 0f; var i = 0
        while (x <= w) { c.drawLine(x, 0f, x, h, if (i % 5 == 0) izgaraKalin else izgaraInce); x += mm; i++ }
        var y = h / 2; i = 0
        while (y >= 0) { c.drawLine(0f, y, w, y, if (i % 5 == 0) izgaraKalin else izgaraInce); y -= mm; i++ }
        y = h / 2; i = 0
        while (y <= h) { c.drawLine(0f, y, w, y, if (i % 5 == 0) izgaraKalin else izgaraInce); y += mm; i++ }

        val d = Durum.canliKopya()
        if (d.isEmpty() || d.all { it.isNaN() }) {
            c.drawText("EKG bekleniyor…", mm * 3, h / 2 - mm * 2, yazi)
            return
        }
        // taban: son 6 sn'nin medyanı
        val gecerli = d.filter { !it.isNaN() }.sorted()
        val taban = gecerli[gecerli.size / 2]
        val olcek = 10 * mm / 1000f    // 1 mV = 10 mm
        yol.reset()
        var basladi = false
        val adim = w / d.size
        for (k in d.indices) {
            val v = d[k]
            if (v.isNaN()) { basladi = false; continue }
            val px = k * adim
            val py = (h / 2 - (v - taban) * olcek).coerceIn(0f, h)
            if (!basladi) { yol.moveTo(px, py); basladi = true } else yol.lineTo(px, py)
        }
        c.drawPath(yol, cizgi)
        c.drawText("25 mm/sn · 10 mm/mV", mm * 2, h - mm * 2, yazi)
    }
}

/** Şimdiki ortalama atım ile referans atımın üst üste çizimi (ST farkını gözle görmek için). */
class AtimGorunum(ctx: Context) : View(ctx) {
    private val simdiki = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B1F24"); strokeWidth = ctx.dpf(2.2f); style = Paint.Style.STROKE
    }
    private val referans = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1565C0"); strokeWidth = ctx.dpf(2f); style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(ctx.dpf(6f), ctx.dpf(4f)), 0f)
    }
    private val izo = Paint().apply { color = Color.parseColor("#BDBDBD"); strokeWidth = 1f }
    private val stIsaret = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF6C00"); strokeWidth = ctx.dpf(1.5f) }
    private val yazi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5F6B76"); textSize = ctx.dpf(12f) }

    var atim: FloatArray? = null
    var ref: FloatArray? = null
    var fs = 130.0

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(Color.WHITE)
        val a = atim
        if (a == null) { c.drawText("Ortalama atım hesaplanıyor…", ctx(12f), h / 2, yazi); return }
        val olc = EkgAnaliz.atimiOlc(a, fs, null)
        val r = ref
        val ro = r?.takeIf { it.size == a.size }?.let { EkgAnaliz.atimiOlc(it, fs, null) }
        // dikey ölçek: R yüksekliği yüksekliğin %55'i
        val rg = maxOf(kotlin.math.abs(olc.rGenlik), 300.0).toFloat()
        val olcek = h * 0.55f / rg
        val y0 = h * 0.68f
        c.drawLine(0f, y0, w, y0, izo)
        fun ciz(b: FloatArray, iz: Double, p: Paint) {
            val yol = Path()
            for (i in b.indices) {
                val x = i * w / (b.size - 1)
                val y = (y0 - (b[i] - iz.toFloat()) * olcek).coerceIn(0f, h)
                if (i == 0) yol.moveTo(x, y) else yol.lineTo(x, y)
            }
            c.drawPath(yol, p)
        }
        if (r != null && ro != null && r.size == a.size) ciz(r, ro.izo, referans)
        ciz(a, olc.izo, simdiki)
        val sx = olc.stIndeks * w / (a.size - 1)
        c.drawLine(sx, 0f, sx, h, stIsaret)
        c.drawText("ST", sx + ctx(4f), ctx(14f), yazi)
        c.drawText(if (r != null) "— şimdi   - - referans" else "— şimdi (referans yok)", ctx(8f), h - ctx(8f), yazi)
    }

    private fun ctx(x: Float) = context.dpf(x)
}
