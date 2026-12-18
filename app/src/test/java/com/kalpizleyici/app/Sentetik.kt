package com.kalpizleyici.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Test için yapay EKG (bilgisayar/sentetik.py ile aynı). */
object Sentetik {
    private fun gauss(t: Double, merkez: Double, gen: Double, genlik: Double) =
        genlik * exp(-0.5 * ((t - merkez) / gen) * ((t - merkez) / gen))

    private fun stKayma(t: Double): Double = when {
        t < 0.04 || t > 0.36 -> 0.0
        t < 0.06 -> 0.5 - 0.5 * cos(PI * (t - 0.04) / 0.02)
        t < 0.26 -> 1.0
        else -> 0.5 + 0.5 * cos(PI * (t - 0.26) / 0.10)
    }

    fun atim(t: Double, stUv: Double): Double =
        gauss(t, -0.20, 0.025, 120.0) + gauss(t, -0.035, 0.010, -120.0) +
            gauss(t, 0.0, 0.011, 1300.0) + gauss(t, 0.035, 0.012, -300.0) +
            gauss(t, 0.28, 0.050, 300.0) + stUv * stKayma(t)

    fun uret(
        fs: Double, sureS: Double, nabiz: Double = 72.0,
        st: (Double) -> Double = { 0.0 },
        rr: ((Int, Random) -> Double)? = null,
        gurultu: Double = 15.0, kayma: Double = 150.0, tohum: Int = 1,
    ): DoubleArray {
        val rng = Random(tohum)
        val n = (sureS * fs).toInt()
        val s = DoubleArray(n)
        var tr = 0.5
        var i = 0
        while (tr < sureS + 1) {
            val stv = st(tr)
            val bas = maxOf(0, ((tr - 0.35) * fs).toInt())
            val son = minOf(n, ((tr + 0.55) * fs).toInt())
            for (k in bas until son) s[k] += atim(k / fs - tr, stv)
            tr += rr?.invoke(i, rng) ?: (60.0 / nabiz * (1 + 0.03 * (rng.nextDouble() * 2 - 1)))
            i++
        }
        for (k in 0 until n) {
            val g = java.util.Random(tohum * 1000L + k).nextGaussian()
            s[k] += kayma * sin(2 * PI * 0.25 * k / fs) + gurultu * g
        }
        return s
    }
}
