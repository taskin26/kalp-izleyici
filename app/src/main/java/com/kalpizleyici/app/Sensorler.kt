package com.kalpizleyici.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Sensörden gelen verileri alan taraf (izleme servisi). Çağrılar sensörün kendi iş parçacığından gelir. */
interface SensorDinleyici {
    /** kanallar[k] = k. kanalın yeni örnekleri (µV) */
    fun ekg(kanallar: Array<FloatArray>)
    /** ivme (mg) */
    fun ivme(x: FloatArray, y: FloatArray, z: FloatArray)
    fun baglanti(durum: Durum.Baglanti, mesaj: String)
    fun temas(var_: Boolean?)
    fun pil(yuzde: Int)
    /** Örnekleme hızı veya kanal sayısı belli oldu / değişti */
    fun bicim(fs: Double, kanal: Int)
}

abstract class Sensor(val dinleyici: SensorDinleyici) {
    abstract val kimlik: String
    abstract fun baslat()
    abstract fun durdur()
}

private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private fun u16(s: String): UUID = UUID.fromString("0000$s-0000-1000-8000-00805f9b34fb")

/**
 * Bluetooth LE bağlantısı. GATT işlemleri sırayla yapılır (Android aynı anda birden fazlasını kabul etmez).
 * Bağlantı koparsa kendiliğinden yeniden bağlanır.
 */
@SuppressLint("MissingPermission")
abstract class BleSensor(
    protected val ctx: Context,
    protected val adres: String,
    dinleyici: SensorDinleyici,
) : Sensor(dinleyici) {

    override val kimlik get() = adres

    private val is_ = HandlerThread("ble").apply { start() }
    protected val h = Handler(is_.looper)
    private var gatt: BluetoothGatt? = null
    private var calisiyor = false
    private var ilkDeneme = true

    protected sealed class Islem {
        class Mtu(val boyut: Int) : Islem()
        class Bildirim(val servis: UUID, val kar: UUID, val indication: Boolean = false) : Islem()
        class Yaz(val servis: UUID, val kar: UUID, val veri: ByteArray) : Islem()
        class Oku(val servis: UUID, val kar: UUID) : Islem()
        class Bekle(val ms: Long) : Islem()
    }

    private val kuyruk = ArrayDeque<Islem>()
    private var mesgul = false
    private val zamanAsimi = Runnable { Log.w(TAG, "GATT işlemi zaman aşımı"); bitti() }

    protected abstract fun kur()
    protected abstract fun degisti(kar: UUID, deger: ByteArray)
    protected open fun okundu(kar: UUID, deger: ByteArray) = degisti(kar, deger)
    protected open fun baglandi() {}

    override fun baslat() {
        h.post {
            calisiyor = true
            ilkDeneme = true
            baglan()
        }
    }

    override fun durdur() {
        h.post {
            calisiyor = false
            h.removeCallbacksAndMessages(null)
            try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
            gatt = null
            kuyruk.clear(); mesgul = false
            dinleyici.baglanti(Durum.Baglanti.KAPALI, "")
        }
        is_.quitSafely()
    }

    private fun baglan() {
        if (!calisiyor) return
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = bm.adapter
        if (adapter == null || !adapter.isEnabled) {
            dinleyici.baglanti(Durum.Baglanti.ARANIYOR, "Bluetooth kapalı")
            h.postDelayed({ baglan() }, 5000)
            return
        }
        try {
            val cihaz: BluetoothDevice = adapter.getRemoteDevice(adres)
            dinleyici.baglanti(Durum.Baglanti.BAGLANIYOR, "")
            // İlk denemede hızlı bağlan; olmazsa cihaz görünür olunca bağlanacak şekilde bekle
            gatt = cihaz.connectGatt(ctx, !ilkDeneme, geriCagri, BluetoothDevice.TRANSPORT_LE)
            if (ilkDeneme) {
                h.postDelayed({
                    if (calisiyor && Durum.baglanti != Durum.Baglanti.BAGLI) {
                        ilkDeneme = false
                        yenidenBaglan("Sensör bulunamadı, bekleniyor")
                    }
                }, 20_000)
            }
        } catch (e: Exception) {
            Log.e(TAG, "bağlantı hatası", e)
            dinleyici.baglanti(Durum.Baglanti.ARANIYOR, "Bağlantı hatası: ${e.message}")
            h.postDelayed({ baglan() }, 5000)
        }
    }

    private fun yenidenBaglan(mesaj: String) {
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
        kuyruk.clear(); mesgul = false
        h.removeCallbacks(zamanAsimi)
        dinleyici.baglanti(Durum.Baglanti.ARANIYOR, mesaj)
        dinleyici.temas(null)
        if (calisiyor) h.postDelayed({ baglan() }, 2000)
    }

    protected fun ekle(i: Islem) { h.post { kuyruk.addLast(i); sonraki() } }

    private fun bitti() { h.post { h.removeCallbacks(zamanAsimi); mesgul = false; sonraki() } }

    private fun sonraki() {
        if (mesgul) return
        val g = gatt ?: return
        val i = kuyruk.removeFirstOrNull() ?: return
        mesgul = true
        h.postDelayed(zamanAsimi, 5000)
        try {
            when (i) {
                is Islem.Mtu -> if (!g.requestMtu(i.boyut)) bitti()
                is Islem.Bekle -> { h.removeCallbacks(zamanAsimi); h.postDelayed({ mesgul = false; sonraki() }, i.ms) }
                is Islem.Bildirim -> {
                    val k = g.getService(i.servis)?.getCharacteristic(i.kar)
                    val d = k?.getDescriptor(CCCD)
                    if (k == null || d == null || !g.setCharacteristicNotification(k, true)) { bitti(); return }
                    val v = if (i.indication) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    if (Build.VERSION.SDK_INT >= 33) {
                        if (g.writeDescriptor(d, v) != BluetoothGatt.GATT_SUCCESS) bitti()
                    } else {
                        @Suppress("DEPRECATION")
                        d.value = v
                        @Suppress("DEPRECATION")
                        if (!g.writeDescriptor(d)) bitti()
                    }
                }
                is Islem.Yaz -> {
                    val k = g.getService(i.servis)?.getCharacteristic(i.kar)
                    if (k == null) { bitti(); return }
                    val tip = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    if (Build.VERSION.SDK_INT >= 33) {
                        if (g.writeCharacteristic(k, i.veri, tip) != BluetoothGatt.GATT_SUCCESS) bitti()
                    } else {
                        @Suppress("DEPRECATION")
                        k.value = i.veri
                        k.writeType = tip
                        @Suppress("DEPRECATION")
                        if (!g.writeCharacteristic(k)) bitti()
                    }
                }
                is Islem.Oku -> {
                    val k = g.getService(i.servis)?.getCharacteristic(i.kar)
                    if (k == null || !g.readCharacteristic(k)) bitti()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "GATT işlemi hatası", e)
            bitti()
        }
    }

    private val geriCagri = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, yeni: Int) {
            h.post {
                if (g != gatt) return@post
                if (yeni == BluetoothProfile.STATE_CONNECTED) {
                    ilkDeneme = false
                    dinleyici.baglanti(Durum.Baglanti.BAGLANIYOR, "Servisler okunuyor…")
                    h.postDelayed({ try { g.discoverServices() } catch (_: Exception) {} }, 600)
                } else if (yeni == BluetoothProfile.STATE_DISCONNECTED) {
                    ilkDeneme = false
                    yenidenBaglan("Bağlantı koptu, yeniden bağlanılıyor")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            h.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { yenidenBaglan("Servis okunamadı"); return@post }
                dinleyici.baglanti(Durum.Baglanti.BAGLI, "")
                baglandi()
                kur()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { bitti() }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { bitti() }
        override fun onCharacteristicWrite(g: BluetoothGatt, k: BluetoothGattCharacteristic, status: Int) { bitti() }

        override fun onCharacteristicRead(g: BluetoothGatt, k: BluetoothGattCharacteristic, v: ByteArray, status: Int) {
            val kar = k.uuid
            val kopya = v.copyOf()
            h.post { if (status == BluetoothGatt.GATT_SUCCESS) okundu(kar, kopya) }
            bitti()
        }

        @Deprecated("Android 13 öncesi")
        override fun onCharacteristicRead(g: BluetoothGatt, k: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION")
            val v = k.value ?: ByteArray(0)
            val kar = k.uuid
            val kopya = v.copyOf()
            h.post { if (status == BluetoothGatt.GATT_SUCCESS) okundu(kar, kopya) }
            bitti()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, k: BluetoothGattCharacteristic, v: ByteArray) {
            val kar = k.uuid
            val kopya = v.copyOf()
            h.post { degisti(kar, kopya) }
        }

        @Deprecated("Android 13 öncesi")
        override fun onCharacteristicChanged(g: BluetoothGatt, k: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION")
            val v = k.value ?: return
            val kar = k.uuid
            val kopya = v.copyOf()
            h.post { degisti(kar, kopya) }
        }
    }

    companion object { const val TAG = "KalpBLE" }
}

/** Polar H10 göğüs bandı: ham EKG (130 Hz), ivme (200 Hz), nabız/temas, pil. */
class PolarH10(ctx: Context, adres: String, d: SensorDinleyici) : BleSensor(ctx, adres, d) {
    private val HR_SERVIS = u16("180d")
    private val HR = u16("2a37")
    private val PIL_SERVIS = u16("180f")
    private val PIL = u16("2a19")
    private val PMD_SERVIS = UUID.fromString("fb005c80-02e7-f387-1cad-8acd2d8df0c8")
    private val PMD_KONTROL = UUID.fromString("fb005c81-02e7-f387-1cad-8acd2d8df0c8")
    private val PMD_VERI = UUID.fromString("fb005c82-02e7-f387-1cad-8acd2d8df0c8")

    private val ekgBaslat = byteArrayOf(0x02, 0x00, 0x00, 0x01, 0x82.toByte(), 0x00, 0x01, 0x01, 0x0E, 0x00)
    private val ivmeBaslat = byteArrayOf(0x02, 0x02, 0x00, 0x01, 0xC8.toByte(), 0x00, 0x01, 0x01, 0x10, 0x00, 0x02, 0x01, 0x02, 0x00)

    private val pilOku = object : Runnable {
        override fun run() { ekle(Islem.Oku(PIL_SERVIS, PIL)); h.postDelayed(this, 10 * 60_000L) }
    }

    override fun baglandi() { dinleyici.bicim(130.0, 1) }

    override fun kur() {
        ekle(Islem.Mtu(232))
        ekle(Islem.Bildirim(HR_SERVIS, HR))
        ekle(Islem.Bildirim(PMD_SERVIS, PMD_KONTROL, indication = true))
        ekle(Islem.Bildirim(PMD_SERVIS, PMD_VERI))
        ekle(Islem.Yaz(PMD_SERVIS, PMD_KONTROL, ekgBaslat))
        ekle(Islem.Bekle(500))
        ekle(Islem.Yaz(PMD_SERVIS, PMD_KONTROL, ivmeBaslat))
        h.removeCallbacks(pilOku)
        h.postDelayed(pilOku, 3000)
    }

    override fun degisti(kar: UUID, deger: ByteArray) {
        when (kar) {
            HR -> if (deger.isNotEmpty()) {
                val f = deger[0].toInt()
                dinleyici.temas(if (f and 0x04 != 0) (f and 0x02 != 0) else null)
            }
            PIL -> if (deger.isNotEmpty()) dinleyici.pil(deger[0].toInt() and 0xFF)
            PMD_KONTROL -> if (deger.size >= 4 && deger[0] == 0xF0.toByte() && deger[3].toInt() != 0) {
                Log.w(TAG, "PMD hata kodu ${deger[3]} (tür ${deger[2]})")
            }
            PMD_VERI -> if (deger.size > 10) {
                val tur = deger[0].toInt()
                val cerceve = deger[9].toInt() and 0xFF
                if (tur == 0 && cerceve == 0) {
                    val adet = (deger.size - 10) / 3
                    val e = FloatArray(adet)
                    for (i in 0 until adet) {
                        val o = 10 + 3 * i
                        var v = (deger[o].toInt() and 0xFF) or ((deger[o + 1].toInt() and 0xFF) shl 8) or
                            ((deger[o + 2].toInt() and 0xFF) shl 16)
                        if (v and 0x800000 != 0) v = v or -0x1000000
                        e[i] = v.toFloat()
                    }
                    dinleyici.ekg(arrayOf(e))
                } else if (tur == 2 && cerceve == 1) {
                    val adet = (deger.size - 10) / 6
                    val x = FloatArray(adet); val y = FloatArray(adet); val z = FloatArray(adet)
                    for (i in 0 until adet) {
                        val o = 10 + 6 * i
                        x[i] = i16(deger, o).toFloat(); y[i] = i16(deger, o + 2).toFloat(); z[i] = i16(deger, o + 4).toFloat()
                    }
                    dinleyici.ivme(x, y, z)
                }
            }
        }
    }

    override fun okundu(kar: UUID, deger: ByteArray) = degisti(kar, deger)
}

private fun i16(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)).toShort().toInt()

/**
 * Kendi yaptığımız ESP32 + ADS1292R sensörü (firmware/kalp-sensor).
 * Veri paketi: [sıra u16][kopukluk u8][kanal u8][adet u8] + adet × kanal × int24 (µV)
 *   kopukluk bitleri (1 = elektrot temas etmiyor): 0 IN1P, 1 IN1N, 2 IN2P, 3 IN2N, 4 RLD
 * Durum paketi: [pil % u8][fs u16][kanal u8][sürüm u8]
 * İvme paketi: [adet u8] + adet × (x,y,z int16 mg)
 */
class KalpSensoru(ctx: Context, adres: String, d: SensorDinleyici) : BleSensor(ctx, adres, d) {
    companion object {
        val SERVIS: UUID = UUID.fromString("7a1e0001-5f3c-4c2e-9b1a-6b616c703031")
        val VERI: UUID = UUID.fromString("7a1e0002-5f3c-4c2e-9b1a-6b616c703031")
        val DURUM: UUID = UUID.fromString("7a1e0003-5f3c-4c2e-9b1a-6b616c703031")
        val IVME: UUID = UUID.fromString("7a1e0004-5f3c-4c2e-9b1a-6b616c703031")
    }

    private var fs = 250.0
    private var kanal = 1
    private var sonSira = -1

    override fun kur() {
        ekle(Islem.Mtu(247))
        ekle(Islem.Oku(SERVIS, DURUM))
        ekle(Islem.Bildirim(SERVIS, DURUM))
        ekle(Islem.Bildirim(SERVIS, IVME))
        ekle(Islem.Bildirim(SERVIS, VERI))
    }

    override fun degisti(kar: UUID, deger: ByteArray) {
        when (kar) {
            DURUM -> if (deger.size >= 4) {
                val p = deger[0].toInt() and 0xFF
                if (p <= 100) dinleyici.pil(p)
                val yeniFs = ((deger[1].toInt() and 0xFF) or ((deger[2].toInt() and 0xFF) shl 8)).toDouble()
                val yeniK = deger[3].toInt() and 0xFF
                if (yeniFs > 0 && yeniK > 0 && (yeniFs != fs || yeniK != kanal)) {
                    fs = yeniFs; kanal = yeniK
                }
                dinleyici.bicim(fs, kanal)
            }
            VERI -> if (deger.size >= 5) {
                val sira = (deger[0].toInt() and 0xFF) or ((deger[1].toInt() and 0xFF) shl 8)
                if (sonSira >= 0 && ((sonSira + 1) and 0xFFFF) != sira) Log.w(TAG, "paket kaybı: $sonSira -> $sira")
                sonSira = sira
                val loff = deger[2].toInt() and 0x1F
                // en az bir kanalın iki elektrodu da temas ediyorsa ölçüm yapılabilir
                dinleyici.temas((loff and 0x0C) == 0 || (loff and 0x03) == 0)
                val k = deger[3].toInt() and 0xFF
                val adet = deger[4].toInt() and 0xFF
                if (k == 0 || deger.size < 5 + adet * k * 3) return
                if (k != kanal) { kanal = k; dinleyici.bicim(fs, kanal) }
                val out = Array(k) { FloatArray(adet) }
                var o = 5
                for (i in 0 until adet) for (c in 0 until k) {
                    var v = (deger[o].toInt() and 0xFF) or ((deger[o + 1].toInt() and 0xFF) shl 8) or
                        ((deger[o + 2].toInt() and 0xFF) shl 16)
                    if (v and 0x800000 != 0) v = v or -0x1000000
                    out[c][i] = v.toFloat()
                    o += 3
                }
                dinleyici.ekg(out)
            }
            IVME -> if (deger.isNotEmpty()) {
                val adet = deger[0].toInt() and 0xFF
                if (deger.size < 1 + adet * 6) return
                val x = FloatArray(adet); val y = FloatArray(adet); val z = FloatArray(adet)
                for (i in 0 until adet) {
                    val o = 1 + 6 * i
                    x[i] = i16(deger, o).toFloat(); y[i] = i16(deger, o + 2).toFloat(); z[i] = i16(deger, o + 4).toFloat()
                }
                dinleyici.ivme(x, y, z)
            }
        }
    }
}

/**
 * Donanım olmadan uygulamayı denemek için yapay EKG üretir (250 Hz).
 * stCokmesi() doğru olduğu sürece ST 1.8 mm çöker: alarmları ve SMS'i denemek için.
 */
class DenemeSensoru(d: SensorDinleyici, private val stCokmesi: () -> Boolean) : Sensor(d) {
    override val kimlik = "DENEME"
    private val fs = 250.0
    private val is_ = HandlerThread("deneme").apply { start() }
    private val h = Handler(is_.looper)
    private var k = 0L
    private var sonrakiR = 0.5
    private var oncekiR = -10.0
    private var oncekiSt = 0.0
    private var sonrakiSt = 0.0
    private val rnd = java.util.Random(7)

    private fun gauss(t: Double, m: Double, g: Double, a: Double) = a * exp(-0.5 * ((t - m) / g) * ((t - m) / g))
    private fun stPencere(t: Double): Double = when {
        t < 0.04 || t > 0.36 -> 0.0
        t < 0.06 -> 0.5 - 0.5 * cos(PI * (t - 0.04) / 0.02)
        t < 0.26 -> 1.0
        else -> 0.5 + 0.5 * cos(PI * (t - 0.26) / 0.10)
    }
    private fun atim(t: Double, st: Double) = gauss(t, -0.20, 0.025, 120.0) + gauss(t, -0.035, 0.010, -120.0) +
        gauss(t, 0.0, 0.011, 1300.0) + gauss(t, 0.035, 0.012, -300.0) + gauss(t, 0.28, 0.050, 300.0) +
        st * stPencere(t)

    private val dongu = object : Runnable {
        override fun run() {
            val adet = 25
            val e = FloatArray(adet)
            for (i in 0 until adet) {
                val t = k / fs
                if (t >= sonrakiR) {
                    oncekiR = sonrakiR; oncekiSt = sonrakiSt
                    sonrakiR += 60.0 / 72 * (1 + 0.03 * (rnd.nextDouble() * 2 - 1))
                    sonrakiSt = if (stCokmesi()) -180.0 else 0.0
                }
                val v = atim(t - oncekiR, oncekiSt) + atim(t - sonrakiR, sonrakiSt) +
                    80 * sin(2 * PI * 0.25 * t) + 12 * rnd.nextGaussian()
                e[i] = v.toFloat()
                k++
            }
            dinleyici.ekg(arrayOf(e))
            val n = 3
            dinleyici.ivme(FloatArray(n) { 20f }, FloatArray(n) { -990f + 10 * rnd.nextGaussian().toFloat() }, FloatArray(n) { 60f })
            h.postDelayed(this, 100)
        }
    }

    override fun baslat() {
        h.post {
            dinleyici.baglanti(Durum.Baglanti.BAGLI, "Deneme modu")
            dinleyici.bicim(fs, 1)
            dinleyici.temas(true)
            dinleyici.pil(100)
            h.post(dongu)
        }
    }

    override fun durdur() {
        h.removeCallbacksAndMessages(null)
        dinleyici.baglanti(Durum.Baglanti.KAPALI, "")
        is_.quitSafely()
    }
}
