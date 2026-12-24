package com.ab0x.spatial.core

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.*

enum class Mode(val title: String, val what: String, val half: Double) {
    WFM("FM wide", "Broadcast stations", 90_000.0), NFM("FM narrow", "Walkie-talkies", 6_000.0), AM("AM", "Aircraft, medium wave", 4_500.0),
    USB("USB", "Upper sideband", 1_400.0), LSB("LSB", "Lower sideband", 1_400.0)
}

/** Low-pass filter that also thins out the samples. */
class Fir(cut: Double, fs: Double, private val every: Int, n: Int) {
    private val h = FloatArray(n) { val k = it - (n - 1) / 2.0; val x = 2 * cut / fs; ((if (abs(k) < 1e-9) x else sin(PI * x * k) / (PI * k)) * (.54 - .46 * cos(2 * PI * it / (n - 1)))).toFloat() }.also { h -> val s = h.sum(); for (i in h.indices) h[i] /= s }
    private var bi = FloatArray(n - 1); private var bq = FloatArray(n - 1); private var skip = 0
    var oi = FloatArray(0); var oq = FloatArray(0)
    fun run(i: FloatArray, q: FloatArray, n: Int): Int {
        val k = h.size - 1; if (bi.size < k + n) { bi = bi.copyOf(k + n); bq = bq.copyOf(k + n) }
        System.arraycopy(i, 0, bi, k, n); System.arraycopy(q, 0, bq, k, n); val most = n / every + 1; if (oi.size < most) { oi = FloatArray(most); oq = FloatArray(most) }
        var o = 0; var at = skip
        while (at < n) { var a = 0f; var b = 0f; for (j in h.indices) { a += bi[at + j] * h[j]; b += bq[at + j] * h[j] }; oi[o] = a; oq[o++] = b; at += every }
        skip = at - n; System.arraycopy(bi, n, bi, 0, k); System.arraycopy(bq, n, bq, 0, k); return o
    }
}

/** Turns a slice of spectrum into sound, entirely in software. Input at 960 000 or 48 000 samples a second, output always 48 000. */
class Receiver(val fs: Int, val mode: Mode) {
    @Volatile var offset = 0.0
    private val wide = fs > 48000; private val shift = when (mode) { Mode.USB -> 1650.0; Mode.LSB -> -1650.0; else -> 0.0 }
    private val f1 = if (wide) Fir(if (mode == Mode.WFM) 90e3 else 22e3, fs.toDouble(), 5, 61) else null
    private val f2 = if (mode == Mode.WFM) Fir(15e3, 192e3, 4, 81) else if (wide) Fir(mode.half, 192e3, 4, 161) else Fir(mode.half, 48e3, 1, 161)
    private var ph = 0.0; private var ph2 = 0.0; private var pi = 0f; private var pq = 0f; private var dc = 0f; private var gain = 1f; private var de = 0f
    private var mi = FloatArray(0); private var mq = FloatArray(0)
    /** Strength inside the tuned channel, dB below full scale. */
    var level = -120.0; private set

    fun run(i: FloatArray, q: FloatArray, n: Int): FloatArray {
        if (mi.size < n) { mi = FloatArray(n); mq = FloatArray(n) }
        val w = -2 * PI * (offset + shift) / fs; var cr = cos(ph); var ci = sin(ph); val sr = cos(w); val si = sin(w)
        for (k in 0 until n) { mi[k] = (i[k] * cr - q[k] * ci).toFloat(); mq[k] = (i[k] * ci + q[k] * cr).toFloat(); val t = cr * sr - ci * si; ci = cr * si + ci * sr; cr = t }
        ph = (ph + w * n) % (2 * PI)
        var a = mi; var b = mq; var m = n
        if (f1 != null) { m = f1.run(a, b, m); a = f1.oi; b = f1.oq }
        if (mode == Mode.WFM) { power(a, b, m); val d = fm(a, b, m, 192e3 / (2 * PI * 75e3)); m = f2.run(d, FloatArray(m), m); val o = f2.oi.copyOf(m); for (k in 0 until m) { de += (o[k] - de) * .342f; o[k] = de * .7f }; return o } // 50 µs de-emphasis
        m = f2.run(a, b, m); a = f2.oi; b = f2.oq; power(a, b, m)
        return when (mode) {
            Mode.NFM -> fm(a, b, m, 48e3 / (2 * PI * 5e3)).also { for (k in it.indices) it[k] *= .5f }
            Mode.AM -> agc(FloatArray(m) { k -> val e = hypot(a[k], b[k]); dc += (e - dc) * .0008f; e - dc })
            else -> { val v = 2 * PI * shift / 48000; agc(FloatArray(m) { k -> val o = (a[k] * cos(ph2) - b[k] * sin(ph2)).toFloat(); ph2 = (ph2 + v) % (2 * PI); o }) }
        }
    }
    private fun power(a: FloatArray, b: FloatArray, n: Int) { var p = 1e-12; for (k in 0 until n) p += a[k] * a[k] + b[k] * b[k]; val d = 10 * log10(p / max(1, n)); level += (d - level) * if (d > level) .5 else .15 }
    private fun fm(a: FloatArray, b: FloatArray, n: Int, g: Double) = FloatArray(n) { k -> val x = a[k] * pi + b[k] * pq; val y = b[k] * pi - a[k] * pq; pi = a[k]; pq = b[k]; (atan2(y, x) * g).toFloat() }
    private fun agc(x: FloatArray): FloatArray { for (k in x.indices) { val y = x[k] * gain; val e = abs(y); gain = (gain * if (e > .4f) .992f else 1.00006f).coerceIn(.5f, 20000f); x[k] = y.coerceIn(-1f, 1f) }; return x }
}

/** Averaged spectrum of complex samples, lowest frequency first. */
class ComplexSpectrum(val n: Int) {
    private val f = Fft(n); private val w = blackmanHarris(n); private val g = w.sum()
    fun run(i: FloatArray, q: FloatArray, len: Int): FloatArray {
        val p = DoubleArray(n); val rounds = max(1, min(6, len / n)); val re = DoubleArray(n); val im = DoubleArray(n)
        for (r in 0 until rounds) { if ((r + 1) * n > len) break; for (k in 0 until n) { re[k] = i[r * n + k] * w[k]; im[k] = q[r * n + k] * w[k] }; f.run(re, im); for (k in 0 until n) p[(k + n / 2) % n] += re[k] * re[k] + im[k] * im[k] }
        return FloatArray(n) { (10 * log10(p[it] / rounds / (g * g) + 1e-14)).toFloat() }
    }
}

/** The small language spoken by rtl_tcp, which serves a USB receiver's samples over a socket. */
class RtlTcp(input: InputStream, private val out: OutputStream) {
    private val d = DataInputStream(input.buffered(1 shl 17)); val tuner: String; private var raw = ByteArray(0)
    init { val m = ByteArray(4); d.readFully(m); require(String(m) == "RTL0") { "Not an rtl_tcp server" }; val t = d.readInt(); d.readInt(); tuner = listOf("unknown tuner", "E4000", "FC0012", "FC0013", "FC2580", "R820T", "R828D").getOrElse(t) { "tuner $t" } }
    @Synchronized private fun send(c: Int, v: Int) { out.write(ByteBuffer.allocate(5).put(c.toByte()).putInt(v).array()); out.flush() }
    fun frequency(hz: Long) = send(1, hz.toInt())
    fun rate(hz: Int) = send(2, hz)
    /** Null lets the tuner choose; otherwise tenths of a decibel. */
    fun gain(tenths: Int?) { send(3, if (tenths == null) 0 else 1); if (tenths != null) send(4, tenths) }
    fun ppm(v: Int) = send(5, v)
    fun read(i: FloatArray, q: FloatArray, n: Int) { if (raw.size != n * 2) raw = ByteArray(n * 2); d.readFully(raw); for (k in 0 until n) { i[k] = ((raw[2 * k].toInt() and 255) - 127.4f) / 128f; q[k] = ((raw[2 * k + 1].toInt() and 255) - 127.4f) / 128f } }
}
