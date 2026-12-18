package com.kalpizleyici.app

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Kodla arayüz kurmak için küçük yardımcılar (XML yerine). */
object Renk {
    val ARKA = Color.parseColor("#F4F6F8")
    val KART = Color.WHITE
    val METIN = Color.parseColor("#1B1F24")
    val SOLUK = Color.parseColor("#5F6B76")
    val YESIL = Color.parseColor("#2E7D32")
    val SARI = Color.parseColor("#F9A825")
    val TURUNCU = Color.parseColor("#EF6C00")
    val KIRMIZI = Color.parseColor("#C62828")
    val MAVI = Color.parseColor("#1565C0")
    val GRI = Color.parseColor("#90A4AE")
}

fun Context.dp(x: Int): Int = (x * resources.displayMetrics.density).toInt()
fun Context.dpf(x: Float): Float = x * resources.displayMetrics.density

/** Kaydırılabilir dikey sayfa kurar ve içerik kabını döndürür. */
fun Activity.sayfa(baslik: String? = null): LinearLayout {
    val kap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(32))
    }
    val sv = ScrollView(this).apply {
        setBackgroundColor(Renk.ARKA)
        isFillViewport = true
        addView(kap)
        // Android 15+ kenardan kenara: sistem çubuklarının altında kalmasın
        setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            ins
        }
    }
    setContentView(sv)
    if (baslik != null) {
        title = baslik
        kap.metin(baslik, 24f, kalin = true).also { it.setPadding(0, 0, 0, dp(12)) }
    }
    return kap
}

fun LinearLayout.metin(s: CharSequence, boyut: Float = 16f, kalin: Boolean = false, renk: Int = Renk.METIN): TextView {
    val t = TextView(context).apply {
        text = s
        textSize = boyut
        setTextColor(renk)
        if (kalin) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }
    addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return t
}

fun LinearLayout.bosluk(yukseklik: Int = 12) {
    addView(View(context), LinearLayout.LayoutParams(1, context.dp(yukseklik)))
}

fun arkaPlan(ctx: Context, renk: Int, kenar: Int? = null, yaricap: Int = 14): GradientDrawable =
    GradientDrawable().apply {
        setColor(renk)
        cornerRadius = ctx.dpf(yaricap.toFloat())
        if (kenar != null) setStroke(ctx.dp(2), kenar)
    }

fun LinearLayout.kart(renk: Int = Renk.KART, kenar: Int? = null): LinearLayout {
    val k = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = arkaPlan(context, renk, kenar)
        setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
        elevation = context.dpf(1f)
    }
    addView(k, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = context.dp(12)
    })
    return k
}

fun LinearLayout.dugme(s: String, renk: Int = Renk.MAVI, yukseklik: Int = 56, boyut: Float = 17f, tikla: () -> Unit): Button {
    val b = Button(context).apply {
        text = s
        isAllCaps = false
        textSize = boyut
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        background = arkaPlan(context, renk)
        setOnClickListener { tikla() }
    }
    addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(yukseklik)).apply {
        bottomMargin = context.dp(10)
    })
    return b
}

/** Yan yana eşit genişlikte düğmeler */
fun LinearLayout.satir(vararg dugmeler: Pair<String, () -> Unit>, renk: Int = Renk.MAVI, yukseklik: Int = 52): LinearLayout {
    val s = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    dugmeler.forEachIndexed { i, (ad, f) ->
        val b = Button(context).apply {
            text = ad
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = arkaPlan(context, renk)
            setOnClickListener { f() }
        }
        s.addView(b, LinearLayout.LayoutParams(0, context.dp(yukseklik), 1f).apply {
            if (i > 0) leftMargin = context.dp(8)
        })
    }
    addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = context.dp(10)
    })
    return s
}

fun LinearLayout.onay(s: String, secili: Boolean, degisti: (Boolean) -> Unit): CheckBox {
    val c = CheckBox(context).apply {
        text = s
        textSize = 16f
        isChecked = secili
        setTextColor(Renk.METIN)
        setOnCheckedChangeListener { _, b -> degisti(b) }
    }
    addView(c)
    return c
}

fun LinearLayout.alan(etiket: String, deger: String, sayi: Boolean = false, ondalik: Boolean = false): EditText {
    metin(etiket, 14f, renk = Renk.SOLUK)
    val e = EditText(context).apply {
        setText(deger)
        textSize = 17f
        inputType = when {
            ondalik -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            sayi -> InputType.TYPE_CLASS_NUMBER
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
    }
    addView(e)
    return e
}

fun LinearLayout.yatay(): LinearLayout {
    val s = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return s
}

fun seviyeRengi(s: Seviye?): Int = when (s) {
    Seviye.SARI -> Renk.SARI
    Seviye.TURUNCU -> Renk.TURUNCU
    Seviye.KIRMIZI -> Renk.KIRMIZI
    null -> Renk.GRI
}
