package com.ab0x.spatial.core

import kotlin.math.*

/** FFT of one fixed size with its sines worked out once. */
class Fft(val n: Int) {
    private val c = DoubleArray(n / 2) { cos(2 * PI * it / n) }; private val s = DoubleArray(n / 2) { -sin(2 * PI * it / n) }
    private val rev = IntArray(n).also { r -> var j = 0; for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j xor b; r[i] = j } }
    fun run(re: DoubleArray, im: DoubleArray) {
        for (i in 1 until n) { val j = rev[i]; if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b } }
        var len = 2
        while (len <= n) { val half = len / 2; val step = n / len; var i = 0
            while (i < n) { var k = 0; for (a in i until i + half) { val b = a + half; val x = re[b] * c[k] - im[b] * s[k]; val y = re[b] * s[k] + im[b] * c[k]; re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y; k += step }; i += len }
            len = len shl 1 }
    }
    /** Inverse, by swapping real and imaginary parts. */
    fun back(re: DoubleArray, im: DoubleArray) { run(im, re); for (i in 0 until n) { re[i] /= n.toDouble(); im[i] /= n.toDouble() } }
}

/** Sidelobes 92 dB down, so a loud carrier does not bury the faint echo beside it. */
fun blackmanHarris(n: Int) = DoubleArray(n) { val x = 2 * PI * it / n; .35875 - .48829 * cos(x) + .14128 * cos(2 * x) - .01168 * cos(3 * x) }

/** Decibel spectrum of a real signal, 0 dB being a full-scale sine. */
class RealSpectrum(val n: Int, val fs: Int) {
    private val f = Fft(n); private val w = blackmanHarris(n); private val g = w.sum() / 2; private val re = DoubleArray(n); private val im = DoubleArray(n)
    val hzPerBin = fs.toDouble() / n
    fun run(x: FloatArray, from: Int = 0): FloatArray { for (i in 0 until n) { re[i] = x[from + i] * w[i]; im[i] = 0.0 }; f.run(re, im); return FloatArray(n / 2) { (20 * log10(hypot(re[it], im[it]) / g + 1e-9)).toFloat() } }
}

/** Movement by Doppler: a steady tone goes out, and anything moving sends back a slightly different pitch. */
class Doppler(val fs: Int, val tone: Double, private val c: Double = 343.0) {
    val size = 8192; val reach = 56
    private val sp = RealSpectrum(size, fs); private val mid = (tone / sp.hzPerBin).roundToInt()
    private val quiet = FloatArray(2 * reach + 1); private var learned = 0
    val ready get() = learned >= LEARN
    companion object { private const val LEARN = 20
        /** Below this the tone is not reaching the microphone, and everything beside it is only noise. */
        const val DEAF = -72.0 }
    /** Metres per second for one bin of shift. Halved because the echo is shifted going out and coming back. */
    val speedPerBin = sp.hzPerBin * c / (2 * tone)

    class Echo(val slice: FloatArray, val towards: Double, val away: Double, val speed: Double, val carrier: Double) { val strength get() = max(towards, away); val moving get() = strength > 5; val heard get() = carrier > DEAF }

    fun relearn() { learned = 0; quiet.fill(0f) }

    fun run(x: FloatArray, from: Int = 0): Echo {
        val s = sp.run(x, from); val car = (mid - 2..mid + 2).maxOf { s[it] }.toDouble()
        // Three neighbouring bins together jitter less than one.
        val v = FloatArray(2 * reach + 1) { val b = mid - reach + it; ((s[b - 1] + s[b] + s[b + 1]) / 3 - car).toFloat() }
        if (car < DEAF) return Echo(FloatArray(v.size) { -200f }, 0.0, 0.0, 0.0, car)
        if (!ready) { learned++; for (i in v.indices) quiet[i] += (v[i] - quiet[i]) / learned; return Echo(v, 0.0, 0.0, 0.0, car) }
        for (i in v.indices) { val o = v[i] - quiet[i]; if (o < 5) quiet[i] += o * .01f }
        // Total energy beside the carrier compared with the quiet room, in dB. Pure noise stays within about 3.
        fun side(r: IntProgression): Pair<Double, Double> { var sum = 0.0; var e = 0.0; var m = 0.0
            for (k in r) { val o = v[reach + k] - quiet[reach + k]; sum += 10.0.pow(o / 10.0); if (o > 6) { val p = 10.0.pow(v[reach + k] / 10.0); e += p; m += p * abs(k) } }
            return max(0.0, 10 * log10(sum / r.count() / 1.7)) to (if (e > 0) m / e else 0.0) }
        val up = side(5..reach); val dn = side(-reach..-5); val best = if (up.first >= dn.first) up else dn
        return Echo(v, up.first, dn.first, best.second * speedPerBin * (if (best === up) 1 else -1), car)
    }
}

/** One chirp: a tone that slides from [f0] to [f1], easy to find to a fraction of a sample even under noise. */
class Chirp(val fs: Int, f0: Double, f1: Double, val n: Int = 2048) {
    private val ph = DoubleArray(n) { val t = it.toDouble() / fs; val d = n.toDouble() / fs; 2 * PI * (f0 * t + (f1 - f0) * t * t / (2 * d)) }
    private val win = DoubleArray(n) { .5 - .5 * cos(2 * PI * it / (n - 1)) }
    val wave = FloatArray(n) { (win[it] * sin(ph[it])).toFloat() }
    private val hr = DoubleArray(SIZE); private val hi = DoubleArray(SIZE)
    init { for (i in 0 until n) { hr[i] = win[i] * cos(ph[i]); hi[i] = win[i] * sin(ph[i]) }; fft.run(hr, hi) }

    /** Smooth correlation strength at each offset, from the transform of a recording. */
    fun match(xr: DoubleArray, xi: DoubleArray): FloatArray {
        val a = DoubleArray(SIZE); val b = DoubleArray(SIZE)
        for (i in 0 until SIZE) { a[i] = xr[i] * hr[i] + xi[i] * hi[i]; b[i] = xi[i] * hr[i] - xr[i] * hi[i] }
        fft.back(a, b); return FloatArray(SIZE - n) { hypot(a[it], b[it]).toFloat() }
    }

    class Hit(val at: Double, val clear: Double)

    companion object {
        const val SIZE = 8192; const val HOP = 4096
        /** New offsets start here, leaving earlier ones to look back over for the direct arrival. */
        const val BACK = 1024
        val fft = Fft(SIZE)
        private fun peak(e: FloatArray, i: Int): Double { if (i < 1 || i > e.size - 2) return i.toDouble(); val a = e[i - 1]; val b = e[i]; val c = e[i + 1]; val d = a - 2 * b + c; return i + if (d < 0) .5 * (a - c) / d else 0.0 }
        /** The direct arrival: the first clear peak, not a later and louder echo. */
        fun first(e: FloatArray, lo: Int = BACK, hi: Int = BACK + HOP, need: Double = 9.0): Hit? {
            var top = lo; for (i in lo until hi) if (e[i] > e[top]) top = i
            val mid = e.copyOf().also { it.sort() }[e.size / 2] + 1e-12f; val clear = e[top] / mid.toDouble(); if (clear < need) return null
            for (i in max(1, top - 480) until top) if (e[i] > .4f * e[top] && e[i] > mid * need && i > 0 && e[i] >= e[i - 1] && e[i] >= e[i + 1]) return Hit(peak(e, i), clear)
            return Hit(peak(e, top), clear)
        }
    }
}

/**
 * Distance between two phones by sound. The leader chirps up, the follower answers with a chirp down, and both phones time the gap in their own recording.
 * The difference between the two gaps is the there-and-back flight, so neither clock nor any audio delay matters.
 */
class SoundRanger(val fs: Int, val leader: Boolean, quiet: Boolean) {
    enum class Act { NONE, PLAY_UP, PLAY_DOWN }
    private val lo = if (quiet) 16500.0 else 2500.0; private val hi = if (quiet) 20000.0 else 6500.0
    val up = Chirp(fs, lo, hi); val down = Chirp(fs, hi, lo)
    private val a = FloatArray(Chirp.SIZE); private val b = FloatArray(Chirp.SIZE); private var base = -(Chirp.SIZE - Chirp.HOP).toLong(); private var stereo = false
    private var tUp = Double.NaN; private var next = fs.toLong(); private var answer = -1L; private var lagSeen = Double.NaN
    var seq = 0; private set
    var gap = 0.0; private set
    /** Samples by which the partner's chirp reached the second microphone after the first. */
    var lag = Double.NaN; private set
    var clear = 0.0; private set

    fun feed(x: FloatArray, y: FloatArray?): Act {
        stereo = y != null; val keep = Chirp.SIZE - Chirp.HOP
        System.arraycopy(a, Chirp.HOP, a, 0, keep); System.arraycopy(x, 0, a, keep, Chirp.HOP)
        if (y != null) { System.arraycopy(b, Chirp.HOP, b, 0, keep); System.arraycopy(y, 0, b, keep, Chirp.HOP) }
        base += Chirp.HOP; val start = base - keep; if (start < 0) return Act.NONE
        val (r, i) = spectrum(a)
        // Each chirp also stirs the other's matcher a little; only the stronger match is the real one.
        val eu = up.match(r, i); val ed = down.match(r, i); val kind = if (top(eu) >= top(ed)) up else down
        val e = if (kind === up) eu else ed
        // Still climbing at the far edge: the chirp is only partly recorded, and the next block will see it whole.
        val whole = e.max() < 1.3f * top(e)
        if (whole) Chirp.first(e)?.let { h -> val at = start + h.at
            if (kind === up) { if (leader || answer < 0) { if (tUp.isNaN() || abs(at - tUp) > 3000) { tUp = at; if (!leader) { answer = at.toLong() + (fs * .3).toLong(); clear = h.clear; lagSeen = side(kind, h.at) } } } }
            else if (at - tUp > fs * .15 && at - tUp < fs * 1.6) {
                if (leader) { clear = h.clear; lagSeen = side(kind, h.at) }
                gap = at - tUp; lag = lagSeen; seq = (seq + 1) and 255; tUp = Double.NaN; answer = -1
            }
        }
        val now = start + Chirp.SIZE
        if (leader && now > next) { next = now + (fs * 2.2).toLong(); tUp = Double.NaN; return Act.PLAY_UP }
        if (!leader && answer in 1..now) { answer = Long.MAX_VALUE; return Act.PLAY_DOWN }
        if (!leader && now - tUp > fs * 1.8) { tUp = Double.NaN; answer = -1 }
        return Act.NONE
    }

    private fun top(e: FloatArray): Float { var m = 0f; for (k in Chirp.BACK until Chirp.BACK + Chirp.HOP) if (e[k] > m) m = e[k]; return m }
    private fun spectrum(x: FloatArray): Pair<DoubleArray, DoubleArray> { val r = DoubleArray(Chirp.SIZE) { x[it].toDouble() }; val i = DoubleArray(Chirp.SIZE); Chirp.fft.run(r, i); return r to i }
    private fun side(k: Chirp, at: Double): Double { if (!stereo) return Double.NaN; val (r, i) = spectrum(b); val e = k.match(r, i); val c = at.roundToInt(); return (Chirp.first(e, max(0, c - 40), min(e.size, c + 41), 6.0) ?: return Double.NaN).at - at }

    companion object {
        fun metres(leaderGap: Double, followerGap: Double, fs: Int, c: Double = 343.0) = (leaderGap - followerGap) * c / (2 * fs)
        /** Angle off the phone's broadside from the lag between microphones [apart] metres from each other. */
        fun angle(lag: Double, fs: Int, apart: Double, c: Double = 343.0) = Math.toDegrees(asin((lag * c / fs / apart).coerceIn(-1.0, 1.0)))
    }
}
